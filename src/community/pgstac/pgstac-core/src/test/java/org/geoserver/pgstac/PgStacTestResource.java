/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.Serializable;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.naming.InitialContext;
import javax.naming.NameNotFoundException;
import javax.naming.NamingException;
import javax.sql.DataSource;
import org.apache.commons.dbcp.BasicDataSource;
import org.geotools.data.postgis.PostgisNGDataStoreFactory;
import org.geotools.util.factory.GeoTools;
import org.junit.Assume;
import org.junit.rules.ExternalResource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * An empty PgSTAC 0.10.1 database of its own for each test class, copied from one PostgreSQL + PostGIS container shared
 * by the JVM, skipping the tests when Docker is missing.
 */
public class PgStacTestResource extends ExternalResource {

    // postgis/postgis:18-3.6-alpine pinned by digest: PostgreSQL 18.6, PostGIS 3.6.4, GEOS 3.14.1
    private static final String IMAGE =
            "postgis/postgis@sha256:c53a483fc274072dfa02cd491efa79f3c8ae0a10774a0ece6c9c53b6a632cdef";

    // src/pgstac/pgstac.sql of PgSTAC v0.10.1 (MIT license), unmodified,
    // sha256 d2ab8b3647b82895b06abd6b83e64f6e8b31bd76618237c82ecb07186c8a8cb2
    private static final String PGSTAC_SQL = "org/geoserver/pgstac/pgstac-0.10.1.sql";

    private static final AtomicInteger COPIES = new AtomicInteger();

    private static PostgreSQLContainer container;

    private String database;

    @Override
    protected void before() throws SQLException {
        Assume.assumeTrue(
                "Docker is required for PgSTAC tests",
                DockerClientFactory.instance().isDockerAvailable());
        String name = "pgstac_" + COPIES.incrementAndGet();
        // a template copy takes well under a second, loading pgstac.sql in a new container several
        execute("CREATE DATABASE " + name + " TEMPLATE " + container().getDatabaseName());
        database = name;
    }

    @Override
    protected void after() {
        if (database == null) return;
        try {
            // FORCE closes the connections a pool of the test class may have left open
            execute("DROP DATABASE " + database + " WITH (FORCE)");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not drop test database " + database, e);
        }
    }

    @SuppressWarnings("PMD.CloseResource") // shared by the JVM, stopped by the shutdown hook
    private static synchronized PostgreSQLContainer container() {
        if (container == null) {
            DockerImageName image = DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres");
            // scripts in docker-entrypoint-initdb.d run once on the empty database, before the container reports
            // ready; the long password is needed by SCRAM under a FIPS provider, see PostGISTestResource
            PostgreSQLContainer started = new PostgreSQLContainer(image)
                    .withPassword("geoserver-pgstac-test")
                    .withCopyFileToContainer(
                            MountableFile.forClasspathResource(PGSTAC_SQL),
                            "/docker-entrypoint-initdb.d/999_pgstac.sql");
            started.start();
            // Testcontainers' Ryuk removes it at the JVM exit too, the hook covers runs with Ryuk disabled
            Runtime.getRuntime().addShutdownHook(new Thread(started::stop));
            container = started;
        }
        return container;
    }

    /** Runs {@code sql} on the maintenance database, as PostgreSQL does not copy a database with open connections. */
    private static void execute(String sql) throws SQLException {
        PostgreSQLContainer c = container();
        String url = "jdbc:postgresql://" + c.getHost() + ":" + c.getMappedPort(5432) + "/postgres";
        try (Connection cx = DriverManager.getConnection(url, c.getUsername(), c.getPassword());
                Statement st = cx.createStatement()) {
            st.execute(sql);
        }
    }

    /** PostGIS store parameters for the database of the test class, usable as {@link PgStacServiceInfo} ones. */
    public Map<String, Serializable> getConnectionParameters() {
        Map<String, Serializable> params = new HashMap<>();
        params.put(PostgisNGDataStoreFactory.DBTYPE.key, "postgis");
        params.put(PostgisNGDataStoreFactory.HOST.key, container.getHost());
        params.put(PostgisNGDataStoreFactory.PORT.key, container.getMappedPort(5432));
        params.put(PostgisNGDataStoreFactory.DATABASE.key, database);
        params.put(PostgisNGDataStoreFactory.USER.key, container.getUsername());
        params.put(PostgisNGDataStoreFactory.PASSWD.key, container.getPassword());
        return params;
    }

    /**
     * A pool on the database of the test class standing for a container one, wrapping each connection it lends. The
     * caller closes it.
     */
    public BasicDataSource createDataSource() {
        BasicDataSource dataSource = new BasicDataSource();
        dataSource.setDriverClassName("org.postgresql.Driver");
        dataSource.setUrl(
                "jdbc:postgresql://" + container.getHost() + ":" + container.getMappedPort(5432) + "/" + database);
        dataSource.setUsername(container.getUsername());
        dataSource.setPassword(container.getPassword());
        // as the GeoTools PostGIS stores require
        dataSource.setAccessToUnderlyingConnectionAllowed(true);
        return dataSource;
    }

    /** Makes GeoTools find the data sources by their JNDI names, until {@link GeoTools#clearInitialContext()}. */
    public static void bindJndi(Map<String, DataSource> dataSources) throws NamingException {
        GeoTools.init(new InitialContext(true) {
            @Override
            public Object lookup(String name) throws NamingException {
                DataSource dataSource = dataSources.get(name);
                if (dataSource == null) throw new NameNotFoundException(name);
                return dataSource;
            }
        });
    }
}
