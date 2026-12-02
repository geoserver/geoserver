/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static org.geoserver.pgstac.CollectionLayerManager.COLLECTION_KEY;
import static org.geoserver.pgstac.TestCollection.COLLECTION;
import static org.geotools.coverage.grid.io.GridCoverage2DReader.TIME_DOMAIN_MAXIMUM;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.greaterThan;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.geoserver.catalog.CascadeDeleteVisitor;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.CoverageInfo;
import org.geoserver.catalog.CoverageStoreInfo;
import org.geoserver.catalog.CoverageView;
import org.geoserver.catalog.DimensionInfo;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.ResourceInfo;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.pgstac.PgStacServiceInfo.ServiceLevel;
import org.geoserver.platform.resource.Paths;
import org.geoserver.platform.resource.Resource;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geotools.api.parameter.ParameterValue;
import org.geotools.api.style.RasterSymbolizer;
import org.geotools.api.style.SelectedChannelType;
import org.geotools.api.style.Style;
import org.geotools.coverage.grid.GridCoverage2D;
import org.geotools.coverage.grid.GridEnvelope2D;
import org.geotools.coverage.grid.GridGeometry2D;
import org.geotools.coverage.grid.io.AbstractGridFormat;
import org.geotools.coverage.grid.io.GridCoverage2DReader;
import org.geotools.gce.geotiff.GeoTiffFormat;
import org.geotools.gce.geotiff.GeoTiffReader;
import org.geotools.gce.imagemosaic.ImageMosaicFormat;
import org.geotools.gce.imagemosaic.Utils;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.image.ImageWorker;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Checks the collection layers get published as image mosaics, and removed, in step with their storage. */
public class CollectionLayerManagerTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final String WORKSPACE = "pgstac";

    private static final Pattern RANGE = Pattern.compile("bytes=(\\d+)-(\\d+)");

    // a single UTM granule, with the WGS84 bbox of the granule as footprint
    private static final String UTM_ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "utm-1", "collection": "utm", "links": [],
             "geometry": {"type": "Polygon",
                          "coordinates": [[[%1$s, %2$s], [%3$s, %2$s], [%3$s, %4$s], [%1$s, %4$s], [%1$s, %2$s]]]},
             "bbox": [%1$s, %2$s, %3$s, %4$s],
             "properties": {"datetime": "2024-01-01T00:00:00Z", "proj:code": "EPSG:32660"},
             "assets": {"data": {"href": "%5$s", "roles": ["data"]}}}
            """;

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        testData.setUpSecurity();
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        info.setConnectionParameters(PGSTAC.getConnectionParameters());
        // collections are deleted as in a transaction
        info.setServiceLevel(ServiceLevel.TRANSACTIONAL);
        gs.save(info);

        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        TestCollection.create("taz", getDataDirectory(), facade);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("empty", -180, -90, 180, 90)));

        Catalog catalog = getCatalog();
        WorkspaceInfo workspace = TestCollection.addWorkspace(catalog, WORKSPACE);
        // a store the layers cannot replace
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setWorkspace(workspace);
        CoverageStoreInfo busy = builder.buildCoverageStore("busy");
        busy.setType(new ImageMosaicFormat().getName());
        busy.setURL("file:data/pgstac/busy");
        catalog.add(busy);
    }

    @Before
    public void login() {
        loginAsAdmin();
    }

    @After
    public void removeLayers() throws Exception {
        for (CollectionLayer layer : layers().getLayers("taz")) manager().remove("taz", layer.layer());
        logout();
    }

    @Test
    public void testPublishAndRemove() throws Exception {
        manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, false));
        // written at publish from the first granule, else ImageMosaic builds its own reading every granule
        Resource mosaic = mosaicDirectory("taz-rgb");
        assertEquals(Resource.Type.RESOURCE, mosaic.get("taz.properties").getType());
        assertEquals(
                Resource.Type.RESOURCE,
                mosaic.get("taz" + Utils.SAMPLE_IMAGE_NAME).getType());
        assertEquals(
                Resource.Type.UNDEFINED, mosaic.get(Utils.SAMPLE_IMAGE_NAME).getType());
        CoverageInfo coverage = getCatalog().getCoverageByName(WORKSPACE, "taz-rgb");
        assertEquals("taz", coverage.getMetadata().get(COLLECTION_KEY));
        assertTrue(coverage.getMetadata()
                .get(ResourceInfo.TIME, DimensionInfo.class)
                .isEnabled());
        GridCoverage2DReader reader = (GridCoverage2DReader) coverage.getGridCoverageReader(null, null);
        assertEquals("2024-02-01T00:00:00.000Z", reader.getMetadataValue(TIME_DOMAIN_MAXIMUM));
        // the granules come from the store factory, no catalog store
        assertThat(getCatalog().getDataStoresByWorkspace(WORKSPACE), empty());
        // the data asset, found at publish and kept with the layer
        assertEquals("data", layers().getLayers("taz").get(0).assetKey());
        assertEquals("data", load(mosaic.get("datastore.properties")).getProperty("assetKey"));

        // another asset, as named in the layer
        manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, false).withAssetKey("B1"));
        assertEquals("B1", load(mosaic.get("datastore.properties")).getProperty("assetKey"));
        coverage = getCatalog().getCoverageByName(WORKSPACE, "taz-rgb");

        // replaced in place
        String coverageId = coverage.getId();
        manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, true));
        assertNotEquals(
                coverageId, getCatalog().getCoverageByName(WORKSPACE, "taz-rgb").getId());
        assertTrue(layers().getLayers("taz").get(0).timeRanges());

        assertTrue(manager().remove("taz", "taz-rgb"));
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-rgb"));
        assertEquals(Resource.Type.UNDEFINED, mosaicDirectory("taz-rgb").getType());
        assertThat(layers().getLayers("taz"), empty());
        assertFalse(manager().remove("taz", "taz-rgb"));
    }

    @Test
    public void testPublishWithoutReplace() throws Exception {
        assertFalse(manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, false), false));
        assertStatus(409, () -> manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, true), false));
        assertFalse(layers().getLayers("taz").get(0).timeRanges());
        assertTrue(manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, true), true));
        assertTrue(layers().getLayers("taz").get(0).timeRanges());
    }

    @Test
    public void testDeleteCollection() throws Exception {
        TestCollection.create("doomed", getDataDirectory(), applicationContext.getBean(DefaultPgStacFacade.class));
        manager().publish("doomed", layer(WORKSPACE, "doomed-rgb", null, false));

        manager().deleteCollection("doomed");
        assertNull(applicationContext.getBean(PgStacFacade.class).getCollection("doomed"));
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "doomed-rgb"));
        assertEquals(Resource.Type.UNDEFINED, mosaicDirectory("doomed-rgb").getType());
    }

    @Test
    public void testSeparateBands() throws Exception {
        // two RGB files, so six bands, browsed as the first of the second file and the last two of the first
        List<String> browse = List.of("B2[0]", "B1[1]", "B1[2]");
        manager().publish("taz", bands("taz-bands", List.of("B1", "B2"), browse));
        CoverageInfo coverage = getCatalog().getCoverageByName(WORKSPACE, "taz-bands");
        CoverageView view = coverage.getMetadata().get(CoverageView.COVERAGE_VIEW, CoverageView.class);
        assertEquals(6, view.getCoverageBands().size());
        GridCoverage2D read = ((GridCoverage2DReader) coverage.getGridCoverageReader(null, null)).read();
        try {
            assertEquals(6, read.getNumSampleDimensions());
        } finally {
            read.dispose(true);
        }

        LayerInfo layer = getCatalog().getLayerByName(WORKSPACE + ":taz-bands");
        RasterSymbolizer symbolizer = (RasterSymbolizer) layer.getDefaultStyle()
                .getStyle()
                .featureTypeStyles()
                .get(0)
                .rules()
                .get(0)
                .symbolizers()
                .get(0);
        List<String> channels = Arrays.stream(symbolizer.getChannelSelection().getRGBChannels())
                .map(SelectedChannelType::getChannelName)
                .map(name -> name.evaluate(null, String.class))
                .toList();
        assertEquals(List.of("4", "2", "3"), channels);

        // the generated style replaced as default from GeoServer, then generated again on republish
        Catalog catalog = getCatalog();
        layer.setDefaultStyle(catalog.getStyleByName(StyleInfo.DEFAULT_RASTER));
        catalog.save(layer);
        manager().publish("taz", bands("taz-bands", List.of("B1", "B2"), List.of("B1[0]")));
        StyleInfo generated = catalog.getStyleByName(WORKSPACE, "taz-bands");
        LayerInfo republished = catalog.getLayerByName(WORKSPACE + ":taz-bands");
        assertEquals(generated.getId(), republished.getDefaultStyle().getId());

        // removed with the layer, even when no longer its default
        manager().remove("taz", "taz-bands");
        assertNull(catalog.getStyleByName(WORKSPACE, "taz-bands"));
        assertEquals(Resource.Type.UNDEFINED, styleFile("taz-bands").getType());
    }

    @Test
    public void testFailures() throws Exception {
        assertStatus(400, () -> manager().publish("taz", layer("missing", "taz-rgb", null, false)));
        assertStatus(400, () -> manager().publish("taz", layer(WORKSPACE, "taz-rgb", "EPSG:999999", false)));
        assertStatus(400, () -> manager().publish("taz", bands("taz-bands", null, null)));
        assertStatus(409, () -> manager().publish("taz", layer(WORKSPACE, "busy", null, false)));
        Catalog catalog = getCatalog();
        assertStatus(404, () -> manager().publish("missing", layer(WORKSPACE, "taz-rgb", null, false)));
        // no granule to set the mosaic up from
        assertStatus(412, () -> manager().publish("empty", layer(WORKSPACE, "empty-rgb", null, false)));
        assertStatus(417, () -> manager().publish("taz", bands("taz-b9", List.of("B9"), null)));

        // nothing left behind
        assertThat(layers().getLayers("empty"), empty());
        assertThat(layers().getLayers("taz"), empty());
        for (String name : List.of("empty-rgb", "taz-b9")) {
            assertNull(catalog.getCoverageStoreByName(WORKSPACE, name));
            assertEquals(Resource.Type.UNDEFINED, mosaicDirectory(name).getType());
        }

        login("user", "pwd", "ROLE_USER");
        assertStatus(403, () -> manager().publish("taz", layer(WORKSPACE, "taz-rgb", null, false)));
        assertNull(catalog.getCoverageStoreByName(WORKSPACE, "taz-rgb"));
    }

    @Test
    public void testNameOfExistingLayer() throws Exception {
        // a layer from a store of another name, styled with a workspace style named as the layer
        Catalog catalog = getCatalog();
        CoverageStoreInfo store = addGeoTiffStore("geotiff");
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setWorkspace(store.getWorkspace());
        builder.setStore(store);
        CoverageInfo coverage = builder.buildCoverage();
        coverage.setName("taken");
        catalog.add(coverage);
        StyleInfo style = catalog.getFactory().createStyle();
        style.setName("taken");
        style.setWorkspace(store.getWorkspace());
        style.setFilename("taken.sld");
        catalog.add(style);
        LayerInfo published = builder.buildLayer(coverage);
        published.setDefaultStyle(style);
        catalog.add(published);

        assertStatus(409, () -> manager().publish("taz", layer(WORKSPACE, "taken", null, false)));
        assertEquals(
                "taken",
                catalog.getLayerByName(WORKSPACE + ":taken").getDefaultStyle().getName());
        assertThat(layers().getLayers("taz"), empty());
        assertNull(catalog.getCoverageStoreByName(WORKSPACE, "taken"));
        assertEquals(Resource.Type.UNDEFINED, mosaicDirectory("taken").getType());
    }

    @Test
    public void testForeignStoreKept() throws Exception {
        CollectionLayer layer = layer(WORKSPACE, "taz-drift", null, false);
        manager().publish("taz", layer);
        // the mosaic store deleted from GeoServer, then a user store of the same name with its uploaded file
        Catalog catalog = getCatalog();
        new CascadeDeleteVisitor(catalog).visit(catalog.getCoverageStoreByName(WORKSPACE, "taz-drift"));
        addGeoTiffStore("taz-drift");
        Resource upload = mosaicDirectory("taz-drift").get("upload.tif");
        try (OutputStream out = upload.out()) {
            out.write(1);
        }

        assertStatus(409, () -> manager().publish("taz", layer));
        assertTrue(manager().remove("taz", "taz-drift"));
        assertThat(layers().getLayers("taz"), empty());
        assertNotNull(catalog.getCoverageStoreByName(WORKSPACE, "taz-drift"));
        assertEquals(Resource.Type.RESOURCE, upload.getType());
    }

    @Test
    public void testRepublishAfterWorkspaceRename() throws Exception {
        Catalog catalog = getCatalog();
        WorkspaceInfo workspace = TestCollection.addWorkspace(catalog, "before");
        manager().publish("taz", layer("before", "taz-moved", null, false));
        Resource previous = getDataDirectory().get("data/before/taz-moved");
        // the store moves with the workspace, while its mosaic still names the granule store of the old one
        workspace.setName("after");
        catalog.save(workspace);

        manager().publish("taz", layer("after", "taz-moved", null, false));
        CoverageStoreInfo store = catalog.getCoverageStoreByName("after", "taz-moved");
        assertEquals("file:data/after/taz-moved", store.getURL());
        GridCoverage2D read = ((GridCoverage2DReader) store.getGridCoverageReader(null, null)).read();
        assertNotNull(read);
        read.dispose(true);
        assertEquals(Resource.Type.UNDEFINED, previous.getType());
        assertEquals("after", layers().getLayers("taz").get(0).workspace());
    }

    @Test
    public void testStyleNameTaken() throws Exception {
        // a user style named as the layer, with its file
        Catalog catalog = getCatalog();
        StyleInfo style = catalog.getFactory().createStyle();
        style.setName("taz-styled");
        style.setWorkspace(catalog.getWorkspaceByName(WORKSPACE));
        style.setFilename("taz-styled.sld");
        Style raster = catalog.getStyleByName(StyleInfo.DEFAULT_RASTER).getStyle();
        catalog.getResourcePool().writeStyle(style, raster);
        catalog.add(style);
        byte[] content = styleFile("taz-styled").getContents();

        List<String> bands = List.of("B1", "B2");
        List<String> browse = List.of("B2[0]", "B1[1]", "B1[2]");
        assertStatus(409, () -> manager().publish("taz", bands("taz-styled", bands, browse)));
        assertArrayEquals(content, styleFile("taz-styled").getContents());
        assertNull(catalog.getCoverageStoreByName(WORKSPACE, "taz-styled"));
        assertThat(layers().getLayers("taz"), empty());

        // without browse bands no style is generated, and the user one stays on removal
        manager().publish("taz", bands("taz-styled", bands, null));
        manager().remove("taz", "taz-styled");
        assertNotNull(catalog.getStyleByName(WORKSPACE, "taz-styled"));
        assertArrayEquals(content, styleFile("taz-styled").getContents());
    }

    @Test
    public void testBandReadsOneAsset() throws Exception {
        // B2 reads the band2 asset in the first layer, its own name in the second
        CollectionLayer first = bands("taz-first", List.of("B1", "B2"), null);
        manager().publish("taz", first);
        CollectionLayer second = bands("taz-second", List.of("B2"), null, null, null);

        assertStatus(409, () -> manager().publish("taz", second));
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-second"));
        assertEquals(Resource.Type.UNDEFINED, mosaicDirectory("taz-second").getType());
        List<String> names =
                layers().getLayers("taz").stream().map(CollectionLayer::layer).toList();
        assertEquals(List.of("taz-first"), names);
        // not a clash with itself
        manager().publish("taz", first);
    }

    /** A GeoTIFF store in the test workspace, of {@code tazbm.tiff}. */
    private CoverageStoreInfo addGeoTiffStore(String name) {
        Catalog catalog = getCatalog();
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setWorkspace(catalog.getWorkspaceByName(WORKSPACE));
        CoverageStoreInfo store = builder.buildCoverageStore(name);
        store.setType(new GeoTiffFormat().getName());
        store.setURL("file:granules/tazbm.tiff");
        catalog.add(store);
        return catalog.getCoverageStoreByName(WORKSPACE, name);
    }

    @Test
    public void testProjectedGranules() throws Exception {
        // a UTM granule with its WGS84 footprint, as STAC has it, and a layer without CRS settings
        File tiff = getDataDirectory().get("granules/rgb-utm.tif").file();
        try (InputStream in = getClass().getResourceAsStream("rgb-utm.tif")) {
            Files.copy(in, tiff.toPath(), REPLACE_EXISTING);
        }
        GeoTiffReader source = new GeoTiffReader(tiff);
        ReferencedEnvelope utm;
        try {
            utm = ReferencedEnvelope.reference(source.getOriginalEnvelope());
        } finally {
            source.dispose();
        }
        ReferencedEnvelope wgs84 = utm.transform(DefaultGeographicCRS.WGS84, true);
        double[] box = {wgs84.getMinX(), wgs84.getMinY(), wgs84.getMaxX(), wgs84.getMaxY()};
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("utm", box[0], box[1], box[2], box[3])));
        String path = tiff.getAbsolutePath().replace('\\', '/');
        facade.createItem(TestCollection.json(UTM_ITEM.formatted(box[0], box[1], box[2], box[3], path)));
        manager().publish("utm", layer(WORKSPACE, "utm-rgb", null, false));

        CoverageInfo coverage = getCatalog().getCoverageByName(WORKSPACE, "utm-rgb");
        GridCoverage2DReader reader = (GridCoverage2DReader) coverage.getGridCoverageReader(null, null);
        assertReadsData(reader, utm);
        assertReadsData(reader, wgs84);
        // the layer takes the CRS of the granules
        assertEquals("EPSG:32660", coverage.getSRS());
        manager().remove("utm", "utm-rgb");

        // mosaicked in the granule CRS, on the granule grid, with the band resolution in metres
        CollectionLayer bands = bands("utm-bands", List.of("data"), null, null, "EPSG:32660");
        manager().publish("utm", bands);
        coverage = getCatalog().getCoverageByName(WORKSPACE, "utm-bands");
        assertEquals("EPSG:32660", CRS.lookupIdentifier(coverage.getNativeCRS(), false));
        assertReadsData((GridCoverage2DReader) coverage.getGridCoverageReader(null, null), utm);
        Properties config = new Properties();
        try (InputStream in =
                mosaicDirectory("utm-bands").get("data.properties").in()) {
            config.load(in);
        }
        assertEquals("EPSG:32660", config.getProperty("MosaicCRS"));
        double[] levels = Arrays.stream(config.getProperty("Levels").split(","))
                .mapToDouble(Double::parseDouble)
                .toArray();
        assertArrayEquals(new double[] {501.37, 501.37}, levels, 0.01);
        manager().remove("utm", "utm-bands");
    }

    @Test
    public void testCogPasswordInMosaicFiles() throws Exception {
        File tiff = getDataDirectory().get("granules/rgb-utm-cog.tif").file();
        try (InputStream in = getClass().getResourceAsStream("rgb-utm-cog.tif")) {
            Files.copy(in, tiff.toPath(), REPLACE_EXISTING);
        }
        GeoTiffReader source = new GeoTiffReader(tiff);
        ReferencedEnvelope utm;
        try {
            utm = ReferencedEnvelope.reference(source.getOriginalEnvelope());
        } finally {
            source.dispose();
        }
        ReferencedEnvelope wgs84 = utm.transform(DefaultGeographicCRS.WGS84, true);
        double[] box = {wgs84.getMinX(), wgs84.getMinY(), wgs84.getMaxX(), wgs84.getMaxY()};
        AtomicReference<String> password = new AtomicReference<>("secret");
        HttpServer server = cogServer(Files.readAllBytes(tiff.toPath()), password);
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        try {
            facade.createCollection(TestCollection.json(COLLECTION.formatted("cog", box[0], box[1], box[2], box[3])));
            String href = "http://localhost:" + server.getAddress().getPort() + "/rgb.tif";
            String item = UTM_ITEM.replace("utm", "cog").formatted(box[0], box[1], box[2], box[3], href);
            facade.createItem(TestCollection.json(item));
            CollectionLayer layer = new CollectionLayer(
                    WORKSPACE, "cog-rgb", false, null, null, false, null, false, false, true, "user", "secret", null,
                    null, null);
            manager().publish("cog", layer);
            assertEquals("secret", cogPassword("indexer.properties"));
            String coverageId =
                    getCatalog().getCoverageByName(WORKSPACE, "cog-rgb").getId();

            // sent again without password, as a GET returns it
            manager().publish("cog", layer.withCogPassword(null));
            assertEquals("secret", cogPassword("indexer.properties"));

            // a new password only, the same coverage reading with it
            password.set("rotated");
            manager().publish("cog", layer.withCogPassword("rotated"));
            CoverageInfo coverage = getCatalog().getCoverageByName(WORKSPACE, "cog-rgb");
            assertEquals(coverageId, coverage.getId());
            assertEquals("rotated", cogPassword("indexer.properties"));
            assertEquals("rotated", cogPassword("cog.properties"));
            assertReadsData((GridCoverage2DReader) coverage.getGridCoverageReader(null, null), utm);
        } finally {
            server.stop(0);
            manager().deleteCollection("cog");
        }
    }

    private String cogPassword(String file) throws IOException {
        return load(mosaicDirectory("cog-rgb").get(file)).getProperty(Utils.Prop.COG_PASSWORD);
    }

    private static Properties load(Resource resource) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = resource.in()) {
            properties.load(in);
        }
        return properties;
    }

    /** Serves the bytes by ranges, as COG readers fetch them, to requests authenticated as user with the password. */
    private static HttpServer cogServer(byte[] bytes, AtomicReference<String> password) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String credentials = Base64.getEncoder().encodeToString(("user:" + password.get()).getBytes(UTF_8));
            Matcher range =
                    RANGE.matcher(String.valueOf(exchange.getRequestHeaders().getFirst("Range")));
            if (!("Basic " + credentials).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                exchange.sendResponseHeaders(401, -1);
            } else if (!range.matches()) {
                exchange.sendResponseHeaders(416, -1);
            } else {
                int start = Integer.parseInt(range.group(1));
                int end = Math.min(Integer.parseInt(range.group(2)), bytes.length - 1);
                exchange.getResponseHeaders().add("Content-Range", "bytes " + start + "-" + end + "/" + bytes.length);
                exchange.sendResponseHeaders(206, end - start + 1);
                exchange.getResponseBody().write(bytes, start, end - start + 1);
            }
            exchange.close();
        });
        server.start();
        return server;
    }

    /** Reads the area at a small size, failing when no granule is found or only the background comes back. */
    private static void assertReadsData(GridCoverage2DReader reader, ReferencedEnvelope area) throws IOException {
        ParameterValue<GridGeometry2D> geometry = AbstractGridFormat.READ_GRIDGEOMETRY2D.createValue();
        geometry.setValue(new GridGeometry2D(new GridEnvelope2D(0, 0, 50, 50), area));
        GridCoverage2D read = reader.read(geometry);
        assertNotNull("No granule read in " + area, read);
        try {
            double[] maximums = new ImageWorker(read.getRenderedImage()).getMaximums();
            assertThat(Arrays.stream(maximums).max().orElse(0), greaterThan(0d));
        } finally {
            read.dispose(true);
        }
    }

    @Test
    public void testUnreadableGranule() throws Exception {
        File text = getDataDirectory().get("granules/not-raster.txt").file();
        Files.writeString(text.toPath(), "not a raster");
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(TestCollection.json(COLLECTION.formatted("text", 0, 0, 1, 1)));
        String path = text.getAbsolutePath().replace('\\', '/');
        facade.createItem(TestCollection.json(UTM_ITEM.replace("utm", "text").formatted(0, 0, 1, 1, path)));

        // a precondition on the granule, not a server error
        assertStatus(412, () -> manager().publish("text", layer(WORKSPACE, "text-rgb", null, false)));
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "text-rgb"));
        facade.deleteCollection("text");
    }

    @Test
    public void testFailedReplaceKeepsPrevious() throws Exception {
        // stored only, the default until a default layer replaces it
        CollectionLayer other = layer(WORKSPACE, "taz-other", null, false).withDefaultLayer(true);
        layers().saveLayer("taz", other);
        CollectionLayer previous = bands("taz-bands", List.of("B1", "B2"), null);
        manager().publish("taz", previous);

        // two browse bands, neither gray nor RGB
        CollectionLayer broken = bands("taz-bands", List.of("B1", "B2"), List.of("B1[0]", "B1[1]"))
                .withDefaultLayer(true);
        assertStatus(412, () -> manager().publish("taz", broken));

        assertEquals(List.of(other, previous), layers().getLayers("taz"));
        CoverageInfo coverage = getCatalog().getCoverageByName(WORKSPACE, "taz-bands");
        CoverageView view = coverage.getMetadata().get(CoverageView.COVERAGE_VIEW, CoverageView.class);
        assertEquals(6, view.getCoverageBands().size());
        assertNull(getCatalog().getStyleByName(WORKSPACE, "taz-bands"));
    }

    @Test
    public void testSharedGranuleStore() throws Exception {
        manager().publish("taz", layer(WORKSPACE, "taz-a", null, false));
        manager().publish("taz", layer(WORKSPACE, "taz-b", null, false));
        CoverageInfo a = getCatalog().getCoverageByName(WORKSPACE, "taz-a");
        CoverageInfo b = getCatalog().getCoverageByName(WORKSPACE, "taz-b");
        GridCoverage2DReader reader = (GridCoverage2DReader) b.getGridCoverageReader(null, null);
        assertNotNull(a.getGridCoverageReader(null, null));

        // disposes the reader of taz-a and its granule store, which must leave open the pool taz-b reads from
        getCatalog().getResourcePool().clear(a.getStore());
        GridCoverage2D read = reader.read();
        assertNotNull(read);
        read.dispose(true);
    }

    @Test
    public void testPublishDefaultReplacesDefault() throws Exception {
        assertFalse(manager().publishDefault("taz", layer(WORKSPACE, "taz-a", null, false)));
        assertTrue(manager().publishDefault("taz", layer(WORKSPACE, "taz-b", null, false)));
        // the previous default is gone, from the catalog too
        assertEquals(
                List.of("taz-b"),
                layers().getLayers("taz").stream().map(CollectionLayer::layer).toList());
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-a"));
    }

    @Test
    public void testDefaultChangeKeepsLayer() throws Exception {
        // stored only, the default until the published layer becomes it
        layers().saveLayer("taz", layer(WORKSPACE, "taz-other", null, false).withDefaultLayer(true));
        CollectionLayer layer = layer(WORKSPACE, "taz-rgb", null, false);
        manager().publish("taz", layer);
        Catalog catalog = getCatalog();
        String coverageId = catalog.getCoverageByName(WORKSPACE, "taz-rgb").getId();
        LayerGroupInfo group = catalog.getFactory().createLayerGroup();
        group.setName("taz-group");
        group.setWorkspace(catalog.getWorkspaceByName(WORKSPACE));
        group.getLayers().add(catalog.getLayerByName(WORKSPACE + ":taz-rgb"));
        group.getStyles().add(null);
        new CatalogBuilder(catalog).calculateLayerGroupBounds(group);
        catalog.add(group);

        manager().publish("taz", layer.withDefaultLayer(true));
        // the same coverage, still in the group, now the default
        assertEquals(coverageId, catalog.getCoverageByName(WORKSPACE, "taz-rgb").getId());
        assertEquals(
                1,
                catalog.getLayerGroupByName(WORKSPACE, "taz-group").getLayers().size());
        Map<String, Boolean> defaults = layers().getLayers("taz").stream()
                .collect(Collectors.toMap(CollectionLayer::layer, CollectionLayer::defaultLayer));
        assertEquals(Map.of("taz-other", false, "taz-rgb", true), defaults);
    }

    @Test
    public void testSamePublishRefreshesBounds() throws Exception {
        CollectionLayer layer = layer(WORKSPACE, "taz-rgb", null, false);
        manager().publish("taz", layer);
        // an item a degree wider around, added after the publish
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        ObjectNode item = facade.getItem("taz", "taz-2024-01");
        double[] grown = new double[4];
        for (int i = 0; i < 4; i++) grown[i] = item.get("bbox").get(i).asDouble() + (i < 2 ? -1 : 1);
        String polygon =
                """
                {"type": "Polygon",
                 "coordinates": [[[%1$s, %2$s], [%3$s, %2$s], [%3$s, %4$s], [%1$s, %4$s], [%1$s, %2$s]]]}
                """;
        item.put("id", "taz-wider");
        item.set("geometry", TestCollection.json(polygon.formatted(grown[0], grown[1], grown[2], grown[3])));
        ArrayNode bbox = item.putArray("bbox");
        for (double value : grown) bbox.add(value);
        facade.createItem(item);
        try {
            // the same layer, published again
            manager().publish("taz", layer);
            ReferencedEnvelope bounds =
                    getCatalog().getCoverageByName(WORKSPACE, "taz-rgb").getLatLonBoundingBox();
            double[] actual = {bounds.getMinX(), bounds.getMinY(), bounds.getMaxX(), bounds.getMaxY()};
            assertArrayEquals(grown, actual, 1e-6);
        } finally {
            facade.deleteItem("taz", "taz-wider");
        }
    }

    private static CollectionLayer layer(String workspace, String name, String mosaicCRS, boolean timeRanges) {
        return new CollectionLayer(
                workspace,
                name,
                false,
                null,
                null,
                false,
                mosaicCRS,
                false,
                timeRanges,
                false,
                null,
                null,
                null,
                null,
                null);
    }

    private static CollectionLayer bands(String name, List<String> bands, List<String> browseBands) {
        return bands(name, bands, browseBands, Map.of("B2", "band2"), null);
    }

    private static CollectionLayer bands(
            String name, List<String> bands, List<String> browse, Map<String, String> assetKeys, String crs) {
        return new CollectionLayer(
                WORKSPACE, name, true, bands, browse, false, crs, false, false, false, null, null, null, assetKeys,
                null);
    }

    private Resource mosaicDirectory(String name) {
        return getDataDirectory().get("data/" + WORKSPACE + "/" + name);
    }

    private Resource styleFile(String name) {
        return getDataDirectory().get(Paths.path("workspaces", WORKSPACE, "styles", name + ".sld"));
    }

    private static void assertStatus(int status, ThrowingRunnable call) {
        assertEquals(status, assertThrows(PgStacException.class, call).getHttpStatus());
    }

    private CollectionLayerManager manager() {
        return applicationContext.getBean(CollectionLayerManager.class);
    }

    private CollectionLayers layers() {
        return applicationContext.getBean(CollectionLayers.class);
    }
}
