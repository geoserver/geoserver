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
import static org.geotools.referencing.crs.DefaultGeographicCRS.WGS84;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.CoverageStoreInfo;
import org.geoserver.catalog.DataStoreInfo;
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
import org.geotools.data.simple.SimpleFeatureCollection;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.feature.visitor.FeatureCalc;
import org.geotools.feature.visitor.MaxVisitor;
import org.geotools.feature.visitor.MinVisitor;
import org.geotools.feature.visitor.NearestVisitor;
import org.geotools.filter.text.ecql.ECQL;
import org.geotools.gce.geotiff.GeoTiffReader;
import org.geotools.gce.imagemosaic.ImageMosaicFormat;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the granule store, and an image mosaic reading its granules from PgSTAC through a granule store registered in
 * the catalog.
 */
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
        facade.createItem(item("o3", "{\"datetime\": \"2024-05-01T00:00:00Z\"}", "{}"));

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
        String layers =
                """
                {"geoserver": {"layers": [
                  {"layer": "bands", "separateBands": true, "bands": ["B04", "B08"], "bandAssetKeys": {"B08": "nir"}}]}}
                """;
        facade.setCollectionPrivate("bands", TestCollection.json(layers));
        // no layers, its id only looks like the one of a band
        facade.createCollection(TestCollection.json(COLLECTION.formatted("two__parts", -180, -90, 180, 90)));

        Catalog catalog = getCatalog();
        WorkspaceInfo workspace = TestCollection.addWorkspace(catalog, "pgstac");
        DataStoreInfo granules = catalog.getFactory().createDataStore();
        granules.setName("granules");
        granules.setWorkspace(workspace);
        granules.setType(new PgStacGranuleDataStoreFactory().getDisplayName());
        granules.setEnabled(true);
        granules.getConnectionParameters().put("dbtype", PgStacGranuleDataStoreFactory.TYPE);
        catalog.add(granules);

        // the configuration a published layer will get, the granules found through the catalog store
        Resource mosaic = getDataDirectory().get("taz-mosaic");
        Map<String, String> indexer = Map.of(
                "UseExistingSchema", "true",
                "Name", "taz",
                "TypeName", "taz",
                "AbsolutePath", "true",
                "TimeAttribute", "datetime");
        store(mosaic.get("indexer.properties"), indexer);
        store(mosaic.get("datastore.properties"), Map.of("StoreName", "pgstac:granules"));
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
            // through the store of the catalog, as the mosaic reads it: the same granules whoever asks, so that
            // tile caches hold for every user
            DataStoreInfo granules = getCatalog().getDataStoreByName("pgstac", "granules");
            SimpleFeatureSource source = ((DataStore) granules.getDataStore(null)).getFeatureSource("taz");
            assertThat(ids(source.getFeatures()), containsInAnyOrder("taz-2024-01", "taz-2024-02"));
        } finally {
            info = gs.getService(PgStacServiceInfo.class);
            info.getItemAccessRules().clear();
            gs.save(info);
        }
    }

    @Test
    public void testPagingAndCount() throws Exception {
        SimpleFeatureSource other = granules(2);
        Query query = new Query("other");
        query.setSortBy(FF.sort("datetime", SortOrder.ASCENDING));
        // three items on pages of two, in the order PgSTAC sorted them
        assertEquals(List.of("o1", "o2", "o3"), ids(other.getFeatures(query)));

        // counted by PgSTAC, more than a page, then limited by GeoTools
        assertEquals(3, other.getCount(Query.ALL));
        assertEquals(1, other.getCount(new Query("other", ECQL.toFilter("item_id = 'o1'"))));
        Query limited = new Query("other");
        limited.setMaxFeatures(2);
        assertEquals(2, other.getCount(limited));
        // a filter running in memory cannot be counted without reading every granule
        assertEquals(-1, other.getCount(new Query("other", ECQL.toFilter("location IS NOT NULL"))));
    }

    @Test
    public void testMaxFeaturesPage() throws Exception {
        PgStacFacade facade = spy(applicationContext.getBean(DefaultPgStacFacade.class));
        SimpleFeatureSource source = new PgStacGranuleDataStore(facade).getFeatureSource("other");
        // as the mosaic checks for granules out of the requested time
        Query query = new Query("other");
        query.setMaxFeatures(1);
        assertEquals(1, ids(source.getFeatures(query)).size());
        // a single page of one item, not a full one: GeoTools stops at maxFeatures without asking for more
        assertEquals(1, searches(facade, 1).get(0).json().path("limit").asInt());
    }

    @Test
    public void testBoundsWithoutPlainBbox() throws Exception {
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("dateline", 170, -20, -170, -10)));
        String withoutBbox = COLLECTION.formatted("nobbox", 0, 0, 0, 0).replace("[[0, 0, 0, 0]]", "[]");
        facade.createCollection(TestCollection.json(withoutBbox));
        DataStore store = new PgStacGranuleDataStore(facade);
        // all longitudes, not the ones between the two sides of the antimeridian
        ReferencedEnvelope dateline = store.getFeatureSource("dateline").getBounds();
        assertEquals(new ReferencedEnvelope(-180, 180, -20, -10, WGS84), dateline);
        // the world, not the 0,0 point clipping every granule out
        ReferencedEnvelope nobbox = store.getFeatureSource("nobbox").getBounds();
        assertEquals(new ReferencedEnvelope(-180, 180, -90, 90, WGS84), nobbox);
        facade.deleteCollection("dateline");
        facade.deleteCollection("nobbox");
    }

    @Test
    public void testAttributes() throws Exception {
        Map<String, SimpleFeature> granules = DataUtilities.list(granules(10).getFeatures()).stream()
                .collect(Collectors.toMap(f -> (String) f.getAttribute("item_id"), Function.identity()));

        SimpleFeature o1 = granules.get("o1");
        assertEquals("EPSG:32633", o1.getAttribute("crs"));
        // the data asset, though not the first one
        assertEquals("/x/o1.tif", o1.getAttribute("location"));

        // a range item, and projection extension 1.x
        SimpleFeature o2 = granules.get("o2");
        assertEquals(date("2024-04-01T00:00:00Z"), o2.getAttribute("datetime"));
        assertEquals(date("2024-04-30T00:00:00Z"), o2.getAttribute("end_datetime"));
        assertEquals("EPSG:4326", o2.getAttribute("crs"));
        assertEquals("/x/o2.tif", o2.getAttribute("location"));

        assertNull(granules.get("o3").getAttribute("crs"));
        assertNull(granules.get("o3").getAttribute("location"));
    }

    @Test
    public void testFilterSplit() throws Exception {
        PgStacFacade facade = spy(applicationContext.getBean(DefaultPgStacFacade.class));
        SimpleFeatureSource source = new PgStacGranuleDataStore(facade).getFeatureSource("other");
        String filter = "datetime > 2024-03-15T00:00:00Z AND crs = 'EPSG:4326'";
        assertEquals(List.of("o2"), ids(source.getFeatures(ECQL.toFilter(filter))));

        // the time part ran in PgSTAC, the crs one, unknown to PgSTAC, in memory
        String sent = searches(facade, 1).get(0).json().path("filter").toString();
        assertThat(sent, containsString("datetime"));
        assertThat(sent, not(containsString("crs")));
    }

    @Test
    public void testExtrema() throws Exception {
        PgStacFacade facade = spy(applicationContext.getBean(DefaultPgStacFacade.class));
        SimpleFeatureSource source = new PgStacGranuleDataStore(facade).getFeatureSource("other");
        assertEquals(date("2024-03-01T00:00:00Z"), extreme(source, new MinVisitor("datetime"), Filter.INCLUDE));
        // o3 is an instant, ending when it starts, after the end of the o2 range
        assertEquals(date("2024-05-01T00:00:00Z"), extreme(source, new MaxVisitor("end_datetime"), Filter.INCLUDE));
        assertEquals("o1", extreme(source, new MinVisitor("item_id"), Filter.INCLUDE));
        // a single item read for each
        searches(facade, 3).forEach(r -> assertEquals(1, r.json().path("limit").asInt()));

        // filtered in PgSTAC, then in memory
        Filter pushed = ECQL.toFilter("datetime < 2024-04-15T00:00:00Z");
        assertEquals(date("2024-04-01T00:00:00Z"), extreme(source, new MaxVisitor("datetime"), pushed));
        Filter local = ECQL.toFilter("crs = 'EPSG:4326'");
        assertEquals(date("2024-04-01T00:00:00Z"), extreme(source, new MaxVisitor("datetime"), local));

        // between o2 and o3, nearer to o3
        NearestVisitor nearest = new NearestVisitor(FF.property("datetime"), date("2024-04-20T00:00:00Z"));
        assertEquals(date("2024-05-01T00:00:00Z"), extreme(source, nearest, Filter.INCLUDE));
    }

    private static Object extreme(SimpleFeatureSource source, FeatureCalc visitor, Filter filter) throws IOException {
        source.getFeatures(filter).accepts(visitor, null);
        return visitor.getResult().getValue();
    }

    @Test
    public void testBands() throws Exception {
        DataStore store = new PgStacGranuleDataStore(applicationContext.getBean(DefaultPgStacFacade.class));
        assertThat(List.of(store.getTypeNames()), hasItems("bands", "bands__B04", "bands__B08", "two__parts"));
        // the location of the band, else the href of the band asset
        Map<String, String> b04 = Map.of("b1", "/data/b1_B04.tif", "b2", "/x/b2_B04.tif");
        assertEquals(b04, locations(store.getFeatureSource("bands__B04")));
        // the asset named in the layer, which b2 does not have
        assertEquals(Map.of("b1", "/x/b1_nir.tif"), locations(store.getFeatureSource("bands__B08")));
        // read as the collection it is, not as a band of "two"
        assertNotNull(store.getFeatureSource("two__parts").getBounds());

        // the latest date of a band from a few items, not a full page
        PgStacFacade facade = spy(applicationContext.getBean(DefaultPgStacFacade.class));
        SimpleFeatureSource b08 = new PgStacGranuleDataStore(facade).getFeatureSource("bands__B08");
        assertEquals(date("2024-06-01T00:00:00Z"), extreme(b08, new MaxVisitor("datetime"), Filter.INCLUDE));
        assertEquals(10, searches(facade, 1).get(0).json().path("limit").asInt());
    }

    /** The searches the spied {@code facade} received, failing unless there were {@code count}. */
    private static List<SearchRequest> searches(PgStacFacade facade, int count) throws IOException {
        ArgumentCaptor<SearchRequest> requests = ArgumentCaptor.forClass(SearchRequest.class);
        verify(facade, times(count)).search(requests.capture());
        return requests.getAllValues();
    }

    private static Map<String, Object> locations(SimpleFeatureSource source) throws IOException {
        return DataUtilities.list(source.getFeatures()).stream()
                .collect(Collectors.toMap(f -> (String) f.getAttribute("item_id"), f -> f.getAttribute("location")));
    }

    private SimpleFeatureSource granules(int pageSize) throws IOException {
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        return new PgStacGranuleDataStore(facade, pageSize).getFeatureSource("other");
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
