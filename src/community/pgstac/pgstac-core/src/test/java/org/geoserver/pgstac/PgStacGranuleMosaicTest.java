/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.geoserver.pgstac.TestCollection.COLLECTION;
import static org.geotools.coverage.grid.io.GridCoverage2DReader.HAS_TIME_DOMAIN;
import static org.geotools.coverage.grid.io.GridCoverage2DReader.TIME_DOMAIN;
import static org.geotools.coverage.grid.io.GridCoverage2DReader.TIME_DOMAIN_MAXIMUM;
import static org.geotools.coverage.grid.io.GridCoverage2DReader.TIME_DOMAIN_MINIMUM;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Serializable;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.CoverageStoreInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.platform.resource.Resource;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.Query;
import org.geotools.api.data.SimpleFeatureSource;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.api.filter.sort.SortOrder;
import org.geotools.api.parameter.ParameterValue;
import org.geotools.coverage.grid.GridCoverage2D;
import org.geotools.coverage.grid.io.GridCoverage2DReader;
import org.geotools.data.DataUtilities;
import org.geotools.data.postgis.PostgisNGDataStoreFactory;
import org.geotools.data.simple.SimpleFeatureCollection;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.feature.visitor.FeatureCalc;
import org.geotools.feature.visitor.MaxVisitor;
import org.geotools.feature.visitor.UniqueVisitor;
import org.geotools.filter.text.ecql.ECQL;
import org.geotools.gce.geotiff.GeoTiffReader;
import org.geotools.gce.imagemosaic.ImageMosaicFormat;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Test;
import tools.jackson.databind.node.ObjectNode;

/** Checks the granule store, and an image mosaic reading its granules from PgSTAC through the store factory. */
public class PgStacGranuleMosaicTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    private static final String ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "%s", "collection": "other", "links": [],
             "geometry": {"type": "Point", "coordinates": [10, 20]}, "bbox": [10, 20, 10, 20],
             "properties": %s,
             "assets": %s}
            """;

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        // no default layers, the test builds its own mosaic
        testData.setUpSecurity();
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        info.setConnectionParameters(PGSTAC.getConnectionParameters());
        gs.save(info);

        // two monthly items over tazbm.tiff, read from their _geoserver location as their href is not reachable
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        TestCollection.create("taz", getDataDirectory(), facade);

        // items covering the granule attributes, not part of any mosaic
        facade.createCollection(TestCollection.json(COLLECTION.formatted("other", -180, -90, 180, 90)));
        String o1Assets =
                """
                {"a": {"href": "/x/o1.png", "roles": ["thumbnail"]}, "data": {"href": "/x/o1.tif", "roles": ["data"]}}
                """;
        String o1Properties = "{\"datetime\": \"2024-03-01T00:00:00Z\", \"proj:code\": \"EPSG:32633\"}";
        facade.createItem(item("o1", o1Properties, o1Assets));
        String o2Properties =
                """
                {"datetime": null, "start_datetime": "2024-04-01T00:00:00Z", "end_datetime": "2024-04-30T00:00:00Z",
                 "proj:epsg": 4326}
                """;
        facade.createItem(item("o2", o2Properties, "{\"a\": {\"href\": \"/x/o2.tif\"}}"));
        facade.createItem(item("o3", "{\"datetime\": \"2024-05-01T00:00:00Z\"}", "{\"a\": {\"href\": \"/x/o3.tif\"}}"));

        // a separate-band layout, a band read from an asset of another name
        facade.createCollection(TestCollection.json(COLLECTION.formatted("bands", -180, -90, 180, 90)));
        String b1Assets =
                """
                {"B04": {"href": "/x/b1_B04.tif", "_geoserver": {"locations": {"B04": "/data/b1_B04.tif"}}},
                 "nir": {"href": "/x/b1_nir.tif"}}
                """;
        String datetime = "{\"datetime\": \"2024-06-01T00:00:00Z\"}";
        facade.createItem(item("b1", datetime, b1Assets).put("collection", "bands"));
        facade.createItem(
                item("b2", datetime, "{\"B04\": {\"href\": \"/x/b2_B04.tif\"}}").put("collection", "bands"));

        Catalog catalog = getCatalog();
        WorkspaceInfo workspace = TestCollection.addWorkspace(catalog, "pgstac");

        // the configuration a published layer will get, the granules handed out by the store factory
        Resource mosaic = getDataDirectory().get("taz-mosaic");
        Map<String, String> indexer = Map.of(
                "UseExistingSchema", "true",
                "Name", "taz",
                "TypeName", "taz",
                "AbsolutePath", "true",
                "TimeAttribute", "datetime");
        store(mosaic.get("indexer.properties"), indexer);
        Map<String, String> datastore = Map.of(
                "SPI",
                PgStacGranuleDataStoreFactory.class.getName(),
                "dbtype",
                PgStacGranuleDataStoreFactory.TYPE,
                "collection",
                "taz",
                "assetKey",
                "data");
        store(mosaic.get("datastore.properties"), datastore);
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setWorkspace(workspace);
        CoverageStoreInfo store = builder.buildCoverageStore("taz");
        store.setType(new ImageMosaicFormat().getName());
        store.setURL("file:taz-mosaic");
        catalog.add(store);
    }

    private File granuleFile() {
        return getDataDirectory().get("granules/tazbm.tiff").file();
    }

    private static void store(Resource resource, Map<String, String> values) throws IOException {
        Properties properties = new Properties();
        properties.putAll(values);
        try (OutputStream out = resource.out()) {
            properties.store(out, null);
        }
    }

    private static ObjectNode item(String id, String properties, String assets) {
        return TestCollection.json(ITEM.formatted(id, properties, assets));
    }

    @After
    public void cleanUp() {
        logout();
    }

    @Test
    public void testMosaicReadsPgStacGranules() throws Exception {
        CoverageStoreInfo store = getCatalog().getCoverageStoreByName("pgstac", "taz");
        GridCoverage2DReader reader = (GridCoverage2DReader) store.getGridCoverageReader(null, null);
        assertEquals("true", reader.getMetadataValue(HAS_TIME_DOMAIN));
        assertEquals("2024-01-01T00:00:00.000Z,2024-02-01T00:00:00.000Z", reader.getMetadataValue(TIME_DOMAIN));
        assertEquals("2024-01-01T00:00:00.000Z", reader.getMetadataValue(TIME_DOMAIN_MINIMUM));
        assertEquals("2024-02-01T00:00:00.000Z", reader.getMetadataValue(TIME_DOMAIN_MAXIMUM));

        GeoTiffReader source = new GeoTiffReader(granuleFile());
        GridCoverage2D coverage = reader.read();
        try {
            assertEquals(
                    source.getOriginalGridRange().getSpan(0),
                    coverage.getRenderedImage().getWidth());
            assertEquals(
                    source.getOriginalGridRange().getSpan(1),
                    coverage.getRenderedImage().getHeight());
        } finally {
            coverage.dispose(true);
            source.dispose();
        }

        // filtered on time, by the date of one of the items
        @SuppressWarnings("rawtypes")
        ParameterValue<List> time = ImageMosaicFormat.TIME.createValue();
        time.setValue(List.of(date("2024-02-01T00:00:00Z")));
        GridCoverage2D february = reader.read(time);
        assertNotNull(february);
        february.dispose(true);

        // no granule at that time
        time.setValue(List.of(date("2023-01-01T00:00:00Z")));
        assertNull(reader.read(time));
    }

    @Test
    public void testAccessRulesIgnored() throws Exception {
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        AccessRule rule = new AccessRule();
        rule.setCollection("taz");
        rule.setCqlFilter("\"id\" = 'taz-2024-02'");
        rule.getRoles().add("ROLE_FEB");
        info.getItemAccessRules().add(rule);
        gs.save(info);
        try {
            // through the store factory, as the mosaic reads it: the same granules whoever asks, so that tile caches
            // hold for every user
            Map<String, String> params = Map.of("collection", "taz", "assetKey", "data");
            DataStore granules = new PgStacGranuleDataStoreFactory().createDataStore(params);
            SimpleFeatureSource source = granules.getFeatureSource("taz");
            assertThat(ids(source.getFeatures()), containsInAnyOrder("taz-2024-01", "taz-2024-02"));
        } finally {
            info = gs.getService(PgStacServiceInfo.class);
            info.getItemAccessRules().clear();
            gs.save(info);
        }
    }

    @Test
    public void testAttributes() throws Exception {
        Map<String, SimpleFeature> granules = DataUtilities.list(
                        granules("other", "a").getFeatures())
                .stream()
                .collect(Collectors.toMap(f -> (String) f.getAttribute("item_id"), Function.identity()));

        SimpleFeature o1 = granules.get("o1");
        assertEquals("EPSG:32633", o1.getAttribute("crs"));
        // the asset of the layer, though not the data one
        assertEquals("/x/o1.png", o1.getAttribute("location"));

        // a range item, and projection extension 1.x
        SimpleFeature o2 = granules.get("o2");
        assertEquals(date("2024-04-01T00:00:00Z"), o2.getAttribute("datetime"));
        assertEquals(date("2024-04-30T00:00:00Z"), o2.getAttribute("end_datetime"));
        assertEquals("EPSG:4326", o2.getAttribute("crs"));
        assertEquals("/x/o2.tif", o2.getAttribute("location"));

        // an instant ends when it starts, and has no CRS without the projection extension
        SimpleFeature o3 = granules.get("o3");
        assertEquals(date("2024-05-01T00:00:00Z"), o3.getAttribute("end_datetime"));
        assertNull(o3.getAttribute("crs"));

        // only the items holding the asset
        assertEquals(List.of("o1"), ids(granules("other", "data").getFeatures()));
    }

    @Test
    public void testFiltersRunInDatabase() throws Exception {
        SimpleFeatureSource source = granules("other", "a");
        // none of these can go to a PgSTAC search, all of them run in SQL: counted without reading the granules
        Map<String, List<String>> expected = Map.of(
                "crs = 'EPSG:4326'", List.of("o2"),
                "location ILIKE '%/O1.%'", List.of("o1"),
                "strToUpperCase(item_id) = 'O3'", List.of("o3"),
                "crs = 'EPSG:32633' OR datetime > 2024-04-15T00:00:00Z", List.of("o1", "o3"),
                "DWITHIN(geometry, POINT(10 20), 10, kilometers) AND crs IS NULL", List.of("o3"));
        for (Map.Entry<String, List<String>> test : expected.entrySet()) {
            Filter filter = ECQL.toFilter(test.getKey());
            assertThat(
                    test.getKey(),
                    ids(source.getFeatures(filter)),
                    containsInAnyOrder(test.getValue().toArray()));
            assertEquals(test.getKey(), test.getValue().size(), source.getCount(new Query("other", filter)));
        }
    }

    @Test
    public void testSortAndAggregates() throws Exception {
        SimpleFeatureSource source = granules("other", "a");
        Query sorted = new Query("other");
        sorted.setSortBy(FF.sort("crs", SortOrder.ASCENDING), FF.sort("item_id", SortOrder.ASCENDING));
        // nulls last in an ascending PostgreSQL sort
        assertEquals(List.of("o1", "o2", "o3"), ids(source.getFeatures(sorted)));

        assertEquals(3, source.getCount(Query.ALL));
        // a Timestamp never equals a Date, their instants do
        List<Instant> dates = unique(source, "datetime").stream()
                .map(d -> ((Date) d).toInstant())
                .toList();
        assertThat(dates, containsInAnyOrder(instants("2024-03-01", "2024-04-01", "2024-05-01")));
        assertThat(unique(source, "crs"), containsInAnyOrder("EPSG:32633", "EPSG:4326", null));
        assertEquals(date("2024-05-01T00:00:00Z"), aggregate(source, new MaxVisitor("end_datetime")));
    }

    private static Instant[] instants(String... days) {
        return Arrays.stream(days).map(d -> Instant.parse(d + "T00:00:00Z")).toArray(Instant[]::new);
    }

    private static List<Object> unique(SimpleFeatureSource source, String attribute) throws IOException {
        UniqueVisitor visitor = new UniqueVisitor(attribute);
        source.getFeatures().accepts(visitor, null);
        // the null of the items without CRS included
        return new ArrayList<>((Set<?>) visitor.getUnique());
    }

    private static Object aggregate(SimpleFeatureSource source, FeatureCalc visitor) throws IOException {
        source.getFeatures().accepts(visitor, null);
        return visitor.getResult().getValue();
    }

    @Test
    public void testTimeFilterOutsideUtc() throws Exception {
        // the JDBC store writes time literals in the JVM time zone, while the pooled sessions are in UTC for PgSTAC
        TimeZone jvm = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome"));
        try {
            Filter march = FF.equals(FF.property("datetime"), FF.literal(date("2024-03-01T00:00:00Z")));
            assertEquals(List.of("o1"), ids(granules("other", "a").getFeatures(march)));
        } finally {
            TimeZone.setDefault(jvm);
        }
    }

    @Test
    public void testMicroseconds() throws Exception {
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("micro", -180, -90, 180, 90)));
        String datetime = "{\"datetime\": \"2021-12-31T10:24:38.947291Z\"}";
        facade.createItem(
                item("m1", datetime, "{\"a\": {\"href\": \"/x/m1.tif\"}}").put("collection", "micro"));
        SimpleFeatureSource source = granules("micro", "a");

        // the latest date keeps the microseconds, and finds its item
        Timestamp latest = (Timestamp) aggregate(source, new MaxVisitor("datetime"));
        assertEquals(947291000, latest.getNanos());
        assertEquals(List.of("m1"), ids(source.getFeatures(FF.equals(FF.property("datetime"), FF.literal(latest)))));
        // a time GeoServer parsed, as a WMS TIME, has milliseconds only and misses it
        Filter millis = FF.equals(FF.property("datetime"), FF.literal(date("2021-12-31T10:24:38.947Z")));
        assertEquals(List.of(), ids(source.getFeatures(millis)));
        facade.deleteCollection("micro");
    }

    @Test
    public void testBands() throws Exception {
        Map<String, String> bandAssetKeys = Map.of("B04", "B04", "B08", "nir");
        DataStore store = new PgStacGranuleDataStore(connections(), "bands", null, bandAssetKeys);
        assertThat(List.of(store.getTypeNames()), containsInAnyOrder("bands__B04", "bands__B08"));
        // the location of the band, else the href of the band asset
        Map<String, String> b04 = Map.of("b1", "/data/b1_B04.tif", "b2", "/x/b2_B04.tif");
        assertEquals(b04, locations(store.getFeatureSource("bands__B04")));
        // the asset named in the layer, which b2 does not have
        assertEquals(Map.of("b1", "/x/b1_nir.tif"), locations(store.getFeatureSource("bands__B08")));
        // the type names of the mosaic only, never a table of the database
        assertThrows(IOException.class, () -> store.getFeatureSource("bands"));
        assertThrows(IOException.class, () -> store.getFeatureSource("pgstac.items"));
    }

    @Test
    public void testAssetMissingFromItemAssets() throws Exception {
        // PgSTAC stores a marker string, not an object, for an item_assets entry the item does not have
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        ObjectNode collection = TestCollection.json(COLLECTION.formatted("mixed", -180, -90, 180, 90));
        String itemAssets = "{\"a\": {\"roles\": [\"data\"]}, \"b\": {\"roles\": [\"data\"]}}";
        collection.set("item_assets", TestCollection.json(itemAssets));
        facade.createCollection(collection);
        String datetime = "{\"datetime\": \"2024-01-01T00:00:00Z\"}";
        String both = "{\"a\": {\"href\": \"/x/x1_a.tif\"}, \"b\": {\"href\": \"/x/x1_b.tif\"}}";
        facade.createItem(item("x1", datetime, both).put("collection", "mixed"));
        facade.createItem(
                item("x2", datetime, "{\"a\": {\"href\": \"/x/x2_a.tif\"}}").put("collection", "mixed"));
        try {
            assertEquals(Map.of("x1", "/x/x1_b.tif"), locations(granules("mixed", "b")));
            assertEquals(Map.of("x1", "/x/x1_a.tif", "x2", "/x/x2_a.tif"), locations(granules("mixed", "a")));
        } finally {
            facade.deleteCollection("mixed");
        }
    }

    @Test
    public void testQuotesInIds() throws Exception {
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("o'q", -180, -90, 180, 90)));
        String assets = "{\"it's\": {\"href\": \"/x/q1.tif\"}}";
        facade.createItem(
                item("q1", "{\"datetime\": \"2024-01-01T00:00:00Z\"}", assets).put("collection", "o'q"));
        try {
            assertEquals(Map.of("q1", "/x/q1.tif"), locations(granules("o'q", "it's")));
        } finally {
            facade.deleteCollection("o'q");
        }
    }

    @Test
    public void testPoolRebuilt() throws Exception {
        PgStacGranuleDataStore store = new PgStacGranuleDataStore(connections(), "other", "a", Map.of());
        assertEquals(3, store.getFeatureSource("other").getCount(Query.ALL));
        // new connection settings replace the pool, and with it the views registered on it
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        Map<String, Serializable> params = new HashMap<>(PGSTAC.getConnectionParameters());
        params.put(PostgisNGDataStoreFactory.MAXCONN.key, 5);
        info.setConnectionParameters(params);
        gs.save(info);
        try {
            assertEquals(3, store.getFeatureSource("other").getCount(Query.ALL));
        } finally {
            info = gs.getService(PgStacServiceInfo.class);
            info.setConnectionParameters(PGSTAC.getConnectionParameters());
            gs.save(info);
        }
    }

    private PgStacConnectionManager connections() {
        return applicationContext.getBean(PgStacConnectionManager.class);
    }

    private SimpleFeatureSource granules(String collection, String assetKey) throws IOException {
        return new PgStacGranuleDataStore(connections(), collection, assetKey, Map.of()).getFeatureSource(collection);
    }

    private static Map<String, Object> locations(SimpleFeatureSource source) throws IOException {
        return DataUtilities.list(source.getFeatures()).stream()
                .collect(Collectors.toMap(f -> (String) f.getAttribute("item_id"), f -> f.getAttribute("location")));
    }

    private static List<String> ids(SimpleFeatureCollection granules) {
        return DataUtilities.list(granules).stream()
                .map(f -> (String) f.getAttribute("item_id"))
                .toList();
    }

    private static Date date(String text) {
        return Date.from(Instant.parse(text));
    }
}
