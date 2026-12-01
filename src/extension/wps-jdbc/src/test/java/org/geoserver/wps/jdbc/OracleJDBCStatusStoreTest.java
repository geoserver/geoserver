/* (c) 2015 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.jdbc;

import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.io.Serializable;
import java.util.Map;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.DataStoreFinder;
import org.geotools.jdbc.JDBCDataStoreFactory;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.oracle.OracleContainer;

/** Runs only in a build with -Doracle, as the Oracle image is large and slow to start */
public class OracleJDBCStatusStoreTest extends AbstractJDBCStatusStoreTest {

    private static OracleContainer oracle;

    @BeforeClass
    public static void startOracle() {
        assumeTrue("Oracle tests run only with -Doracle", Boolean.getBoolean("oracle"));
        assumeTrue(
                "Docker is required for Oracle tests",
                DockerClientFactory.instance().isDockerAvailable());
        oracle = new OracleContainer("gvenzl/oracle-free:23-faststart");
        oracle.start();
    }

    @AfterClass
    public static void stopOracle() {
        if (oracle != null) {
            oracle.stop();
        }
    }

    @Override
    protected DataStore createDataStore() throws IOException {
        Map<String, Serializable> params = Map.of(
                JDBCDataStoreFactory.DBTYPE.key, "oracle",
                JDBCDataStoreFactory.HOST.key, oracle.getHost(),
                JDBCDataStoreFactory.PORT.key, oracle.getOraclePort(),
                // a leading slash makes the driver connect by service name instead of SID
                JDBCDataStoreFactory.DATABASE.key, "/" + oracle.getDatabaseName(),
                JDBCDataStoreFactory.SCHEMA.key, oracle.getUsername().toUpperCase(),
                JDBCDataStoreFactory.USER.key, oracle.getUsername(),
                JDBCDataStoreFactory.PASSWD.key, oracle.getPassword());
        return DataStoreFinder.getDataStore(params);
    }

    @Override
    protected String getStatusTable() {
        return JDBCStatusStore.STATUS.toUpperCase();
    }
}
