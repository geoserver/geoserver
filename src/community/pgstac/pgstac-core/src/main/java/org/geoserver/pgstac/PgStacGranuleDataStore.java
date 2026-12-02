/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import javax.sql.DataSource;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.FeatureReader;
import org.geotools.api.data.FeatureWriter;
import org.geotools.api.data.LockingManager;
import org.geotools.api.data.Query;
import org.geotools.api.data.ServiceInfo;
import org.geotools.api.data.SimpleFeatureSource;
import org.geotools.api.data.Transaction;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.feature.simple.SimpleFeatureType;
import org.geotools.api.feature.type.Name;
import org.geotools.api.filter.Filter;
import org.geotools.data.DefaultServiceInfo;
import org.geotools.data.jdbc.datasource.ManageableDataSource;
import org.geotools.data.postgis.PostgisNGDataStoreFactory;
import org.geotools.feature.NameImpl;
import org.geotools.jdbc.JDBCDataStore;
import org.geotools.jdbc.JDBCDataStoreFactory;
import org.geotools.jdbc.VirtualTable;
import org.locationtech.jts.geom.Geometry;

/**
 * The granules of one mosaic as SQL views over the PgSTAC items, so that PostgreSQL runs every filter, sort and
 * aggregate: a feature type named as the collection for a single-file layer, one per band otherwise.
 */
public class PgStacGranuleDataStore implements DataStore {

    /** Attribute holding the path or URL of the granule file. */
    public static final String LOCATION = "location";

    /** Attribute holding the CRS code of the granule file, for mosaics of granules in different CRSs. */
    public static final String CRS = "crs";

    /** Attribute holding the item date, or the start of its time range. */
    public static final String DATETIME = "datetime";

    /** Attribute holding the end of the item time range, its date when it has none. */
    public static final String END_DATETIME = "end_datetime";

    /** Separates collection and band in the type names of separate-band layer bands. */
    public static final String BAND_SEPARATOR = "__";

    // PgSTAC fills datetime and end_datetime for instants too; proj:epsg is what projection extension 1.x items have.
    // The stored assets are stripped against the collection item_assets, an asset missing from the item becomes a
    // marker string there, so only an object is an asset
    private static final String VIEW =
            """
            SELECT i.id AS fid, i.id AS item_id, i.geometry, i.datetime, i.end_datetime,
              coalesce(%1$s->'_geoserver'%2$s, %1$s->>'href') AS location,
              coalesce(i.content->'properties'->>'proj:code', 'EPSG:' || (i.content->'properties'->>'proj:epsg')) AS crs
            FROM pgstac.items i
            WHERE i.collection = %3$s AND jsonb_typeof(%1$s) = 'object'
            """;

    /** The views registered on one connection pool. */
    private record Views(DataSource source, JDBCDataStore store) {}

    private final PgStacConnectionManager connections;

    // the SQL of each type name
    private final Map<String, String> views = new LinkedHashMap<>();

    private volatile Views current;

    /**
     * The granules of the items of {@code collection} holding the asset {@code assetKey}, or with {@code assetKey} null
     * those of each band of {@code bandAssetKeys}, read from the asset it maps to.
     */
    public PgStacGranuleDataStore(
            PgStacConnectionManager connections,
            String collection,
            String assetKey,
            Map<String, String> bandAssetKeys) {
        this.connections = connections;
        if (assetKey != null) {
            views.put(collection, view(collection, assetKey, "->>'location'"));
            return;
        }
        for (Map.Entry<String, String> band : bandAssetKeys.entrySet()) {
            String location = "->'locations'->>" + literal(band.getKey());
            views.put(collection + BAND_SEPARATOR + band.getKey(), view(collection, band.getValue(), location));
        }
    }

    /** The items holding the asset, read from the GeoServer entry at {@code location} in it, else from its href. */
    private static String view(String collection, String assetKey, String location) {
        String asset = "i.content->'assets'->" + literal(assetKey);
        return VIEW.formatted(asset, location, literal(collection));
    }

    /** A SQL string literal, see the PostgreSQL manual section 4.1.2.1. */
    private static String literal(String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    /** The store of the views on the current pool, registering them again once a settings change replaced it. */
    private JDBCDataStore store() throws IOException {
        DataSource source = connections.getDataSource();
        Views known = current;
        if (known != null && known.source() == source) return known.store();
        return register(source);
    }

    /** Registers the views on {@code source}, once per pool, disposing the store of the pool it replaced. */
    private synchronized JDBCDataStore register(DataSource source) throws IOException {
        Views known = current;
        if (known != null && known.source() == source) return known.store();
        // the JDBC store writes the time literals in the JVM time zone, without offset, while the pool sessions are
        // in UTC for PgSTAC: in the JVM one while borrowed, back to UTC on release
        String zone = TimeZone.getDefault().getID().replace("'", "''");
        Map<String, Object> params = Map.of(
                JDBCDataStoreFactory.DATASOURCE.key,
                unwrap(source),
                JDBCDataStoreFactory.SQL_ON_BORROW.key,
                "SET TIME ZONE '" + zone + "'",
                JDBCDataStoreFactory.SQL_ON_RELEASE.key,
                "SET TIME ZONE 'UTC'");
        JDBCDataStore store = new PostgisNGDataStoreFactory().createDataStore(params);
        try {
            for (Map.Entry<String, String> view : views.entrySet()) {
                VirtualTable table = new VirtualTable(view.getKey(), view.getValue());
                table.addGeometryMetadatata("geometry", Geometry.class, 4326);
                table.setPrimaryKeyColumns(List.of("fid"));
                store.createVirtualTable(table);
            }
        } catch (IOException e) {
            store.dispose();
            throw e;
        }
        current = new Views(source, store);
        if (known != null) known.store().dispose();
        return store;
    }

    /**
     * The pool inside the wrapper the connection manager hands out: a JDBC store closes a {@link ManageableDataSource}
     * when disposed, also by its finalizer, and the pool is shared by every mosaic.
     */
    private static DataSource unwrap(DataSource source) throws IOException {
        if (!(source instanceof ManageableDataSource)) return source;
        try {
            return source.unwrap(DataSource.class);
        } catch (SQLException e) {
            throw new IOException("Could not unwrap the PgSTAC connection pool", e);
        }
    }

    /** The type name, once checked to be a view, as the JDBC store would otherwise read a table of that name. */
    private String view(String typeName) throws IOException {
        if (!views.containsKey(typeName)) throw new IOException("No granules of type " + typeName);
        return typeName;
    }

    @Override
    public String[] getTypeNames() {
        return views.keySet().toArray(String[]::new);
    }

    @Override
    public List<Name> getNames() {
        return views.keySet().stream().map(n -> (Name) new NameImpl(n)).toList();
    }

    @Override
    public SimpleFeatureType getSchema(String typeName) throws IOException {
        return store().getSchema(view(typeName));
    }

    @Override
    public SimpleFeatureType getSchema(Name name) throws IOException {
        return getSchema(name.getLocalPart());
    }

    @Override
    public SimpleFeatureSource getFeatureSource(String typeName) throws IOException {
        return store().getFeatureSource(view(typeName));
    }

    @Override
    public SimpleFeatureSource getFeatureSource(Name typeName) throws IOException {
        return getFeatureSource(typeName.getLocalPart());
    }

    @Override
    public FeatureReader<SimpleFeatureType, SimpleFeature> getFeatureReader(Query query, Transaction transaction)
            throws IOException {
        view(query.getTypeName());
        return store().getFeatureReader(query, transaction);
    }

    /** Releases the views, leaving open the pool of the connection manager; a later use registers them again. */
    @Override
    public synchronized void dispose() {
        if (current != null) current.store().dispose();
        current = null;
    }

    @Override
    public ServiceInfo getInfo() {
        return new DefaultServiceInfo();
    }

    @Override
    public LockingManager getLockingManager() {
        return null;
    }

    @Override
    public void createSchema(SimpleFeatureType featureType) {
        throw readOnly();
    }

    @Override
    public void updateSchema(Name typeName, SimpleFeatureType featureType) {
        throw readOnly();
    }

    @Override
    public void updateSchema(String typeName, SimpleFeatureType featureType) {
        throw readOnly();
    }

    @Override
    public void removeSchema(Name typeName) {
        throw readOnly();
    }

    @Override
    public void removeSchema(String typeName) {
        throw readOnly();
    }

    @Override
    public FeatureWriter<SimpleFeatureType, SimpleFeature> getFeatureWriter(
            String typeName, Filter filter, Transaction transaction) {
        throw readOnly();
    }

    @Override
    public FeatureWriter<SimpleFeatureType, SimpleFeature> getFeatureWriter(String typeName, Transaction transaction) {
        throw readOnly();
    }

    @Override
    public FeatureWriter<SimpleFeatureType, SimpleFeature> getFeatureWriterAppend(
            String typeName, Transaction transaction) {
        throw readOnly();
    }

    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("PgSTAC granules are read only");
    }
}
