/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.io.Serializable;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.geoserver.catalog.ResourcePool;
import org.geoserver.config.ConfigurationListenerAdapter;
import org.geoserver.config.GeoServer;
import org.geoserver.config.ServiceInfo;
import org.geoserver.platform.GeoServerResourceLoader;
import org.geotools.api.data.DataStoreFinder;
import org.geotools.jdbc.JDBCDataStore;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

/**
 * Lazily builds and refreshes the DBCP2 connection pool backing {@link PgStacServiceInfo}, reusing the PostGIS
 * {@link JDBCDataStore} factory for pool creation only. The pool is shared with the {@link PgStacGranuleDataStore}s.
 */
@Component
public class PgStacConnectionManager implements DisposableBean {

    /** How long a pool that could not be built fails requests straight away, unless the settings are saved. */
    static final long RETRY_DELAY = TimeUnit.SECONDS.toNanos(10);

    /** The pool on {@code params}, or why it could not be built and when ({@link System#nanoTime()}). */
    private record PoolState(
            Map<String, Serializable> params, JDBCDataStore store, IOException failure, long failedAt) {

        boolean serves(Map<String, Serializable> current) {
            return params.equals(current) && (store != null || System.nanoTime() - failedAt < RETRY_DELAY);
        }

        DataSource dataSource() throws IOException {
            if (store == null) throw new IOException(failure.getMessage(), failure);
            return store.getDataSource();
        }
    }

    private final GeoServer geoServer;
    private final GeoServerResourceLoader resourceLoader;
    private final ConfigurationListenerAdapter saveListener = new ConfigurationListenerAdapter() {
        @Override
        public void handlePostServiceChange(ServiceInfo service) {
            if (service instanceof PgStacServiceInfo) clearFailure();
        }
    };
    private volatile PoolState state;

    public PgStacConnectionManager(GeoServer geoServer, GeoServerResourceLoader resourceLoader) {
        this.geoServer = geoServer;
        this.resourceLoader = resourceLoader;
        geoServer.addListener(saveListener);
    }

    /**
     * Borrows a connection from the current pool; the caller must close it. Fails at once while a pool that could not
     * be built is within its {@link #RETRY_DELAY}.
     */
    public Connection getConnection() throws IOException, SQLException {
        DataSource dataSource = getDataSource();
        try {
            return dataSource.getConnection();
        } catch (SQLException e) {
            // a settings change closed the pool after it was handed out: borrow from the one replacing it
            DataSource current = getDataSource();
            if (current == dataSource) throw e;
            return current.getConnection();
        }
    }

    /**
     * Returns the pooled {@link DataSource} for the current {@link PgStacServiceInfo} connection parameters, rebuilding
     * the pool if the configuration changed since the last call. A rebuild closes the previous pool, so a caller must
     * not keep the returned {@link DataSource} across requests; a rebuild also returns a different instance.
     */
    public DataSource getDataSource() throws IOException {
        PoolState current = state;
        if (current != null && current.serves(currentParams())) return current.dataSource();
        // a single rebuild per change, as creating the pool opens a connection to check the database
        synchronized (this) {
            // re-read under the lock, so a caller holding stale config cannot replace a newer pool
            Map<String, Serializable> params = currentParams();
            current = state;
            if (current != null && current.serves(params)) return current.dataSource();
            PoolState next = build(params);
            state = next;
            if (current != null && current.store() != null) current.store().dispose(); // borrowed ones close on return
            return next.dataSource();
        }
    }

    /** Builds the pool, or records the failure so that requests do not queue on the lock retrying it. */
    private PoolState build(Map<String, Serializable> params) {
        try {
            return new PoolState(params, createStore(params), null, 0);
        } catch (IOException e) {
            return new PoolState(params, null, e, System.nanoTime());
        }
    }

    /**
     * Opens a new pool on {@code params}, resolving environment placeholders and data directory paths (a no-op on
     * already resolved ones); the caller owns the pool and must dispose it.
     */
    JDBCDataStore createStore(Map<String, Serializable> params) throws IOException {
        JDBCDataStore store;
        try {
            store = (JDBCDataStore) DataStoreFinder.getDataStore(ResourcePool.getParams(params, resourceLoader));
        } catch (RuntimeException e) {
            // the factory opens a first connection and reports a failure, e.g. a wrong password, unchecked
            throw new IOException(e.getMessage(), e);
        }
        if (store == null) {
            throw new IOException("Could not create pgstac connection pool, check connection parameters");
        }
        return store;
    }

    private Map<String, Serializable> currentParams() throws IOException {
        PgStacServiceInfo info = geoServer.getFacade().getService(PgStacServiceInfo.class);
        return ResourcePool.getParams(info.getConnectionParameters(), resourceLoader);
    }

    /** Saving the settings retries a failed pool at once, e.g. after the database was fixed on its side. */
    private synchronized void clearFailure() {
        if (state != null && state.store() == null) state = null;
    }

    /** Closes the current pool on GeoServer shutdown; connections still borrowed are closed when returned. */
    @Override
    public synchronized void destroy() {
        geoServer.removeListener(saveListener);
        PoolState current = state;
        state = null;
        if (current != null && current.store() != null) current.store().dispose();
    }
}
