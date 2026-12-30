/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import static org.custommonkey.xmlunit.XMLAssert.assertXpathEvaluatesTo;
import static org.custommonkey.xmlunit.XMLAssert.assertXpathExists;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_FEATURES;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES;
import static org.geoserver.mapml.tcrs.TiledCRSConstants.BUILT_IN_TILED_CRS;
import static org.geoserver.mapml.template.MapMLMapTemplate.MAPML_PREVIEW_HEAD_FTL;
import static org.geoserver.mapml.template.MapMLMapTemplate.MAPML_XML_HEAD_FTL;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.endsWith;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.startsWith;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasEntry;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.xml.bind.DataBindingException;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UnsupportedEncodingException;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.io.FileUtils;
import org.custommonkey.xmlunit.XMLUnit;
import org.custommonkey.xmlunit.XpathEngine;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.MetadataMap;
import org.geoserver.catalog.ProjectionPolicy;
import org.geoserver.catalog.PublishedInfo;
import org.geoserver.catalog.ResourceInfo;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.config.GeoServerDataDirectory;
import org.geoserver.config.GeoServerInfo;
import org.geoserver.data.test.MockData;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.gwc.GWC;
import org.geoserver.gwc.config.GWCConfig;
import org.geoserver.mapml.tcrs.Bounds;
import org.geoserver.mapml.xml.AxisType;
import org.geoserver.mapml.xml.BodyContent;
import org.geoserver.mapml.xml.Extent;
import org.geoserver.mapml.xml.Feature;
import org.geoserver.mapml.xml.Input;
import org.geoserver.mapml.xml.InputType;
import org.geoserver.mapml.xml.Link;
import org.geoserver.mapml.xml.MapMLElement;
import org.geoserver.mapml.xml.Mapml;
import org.geoserver.mapml.xml.ProjType;
import org.geoserver.mapml.xml.RelType;
import org.geoserver.ows.kvp.BBoxKvpParser;
import org.geoserver.ows.util.KvpUtils;
import org.geoserver.platform.resource.Resource;
import org.geoserver.wms.WMSInfo;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.api.referencing.operation.MathTransform;
import org.geotools.api.referencing.operation.TransformException;
import org.geotools.geometry.Position2D;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.geotools.util.GrowableInternationalString;
import org.hamcrest.BaseMatcher;
import org.hamcrest.CoreMatchers;
import org.hamcrest.Description;
import org.hamcrest.Matchers;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.NodeList;

public class MapMLWMSTest extends MapMLTestSupport {

    protected XpathEngine xpath;

    @Override
    protected void registerNamespaces(Map<String, String> namespaces) {
        namespaces.put("wms", "http://www.opengis.net/wms");
        namespaces.put("ows", "http://www.opengis.net/ows");
        namespaces.put("html", "http://www.w3.org/1999/xhtml");
    }

    @Before
    public void setup() throws IOException {
        xpath = XMLUnit.newXpathEngine();
        Catalog catalog = getCatalog();
        // restore data set up default
        ResourceInfo layerMeta =
                catalog.getLayerByName(MockData.ROAD_SEGMENTS.getLocalPart()).getResource();

        layerMeta.getMetadata().put("mapml.useTiles", false);
        catalog.save(layerMeta);

        // disable background tile saving, some tests check for the presence of the tiles on disk
        GWC gwc = GWC.get();
        GWCConfig config = gwc.getConfig();
        config.setMetaTilingThreads(0);
        gwc.saveConfig(config);
    }

    @After
    public void tearDown() {
        // restore default MapMLMultilayerAsMultiextent
        GeoServer geoServer = getGeoServer();
        WMSInfo wms = geoServer.getService(WMSInfo.class);
        wms.getMetadata()
                .put(
                        MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT,
                        MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT_DEFAULT);
        // restore default max request memory
        wms.setMaxRequestMemory(0);
        geoServer.save(wms);
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, false);
        cat.save(li);

        LayerInfo li2 = cat.getLayerByName(MockData.LINES.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, false);
        cat.save(li2);

        LayerInfo li3 = cat.getLayerByName(MockData.WORLD.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, false);
        cat.save(li3);
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        Catalog catalog = getCatalog();
        testData.addStyle("scaleRange", "scaleRange.sld", getClass(), catalog);
        testData.addStyle("scaleRangeExtremes", "scaleRangeExtremes.sld", getClass(), catalog);
        testData.addStyle("scaleRangeNoMax", "scaleRangeNoMax.sld", getClass(), catalog);

        String points = MockData.POINTS.getLocalPart();
        String lines = MockData.LINES.getLocalPart();
        String polygons = MockData.POLYGONS.getLocalPart();
        String world = MockData.WORLD.getLocalPart();
        CatalogBuilder cb = new CatalogBuilder(catalog);
        ResourceInfo ri =
                catalog.getLayerByName(MockData.BASIC_POLYGONS.getLocalPart()).getResource();

        GrowableInternationalString title = new GrowableInternationalString();
        title.add(Locale.ENGLISH, "A i18n title for polygons");
        title.add(Locale.CANADA_FRENCH, "Le titre français");
        ri.setInternationalTitle(title);

        cb.setupBounds(ri);
        catalog.save(ri);
        cb.setupBounds(catalog.getLayerByName(points).getResource());
        cb.setupBounds(catalog.getLayerByName(lines).getResource());
        cb.setupBounds(catalog.getLayerByName(polygons).getResource());
        assertNotNull(cb.getNativeBounds(catalog.getLayerByName(polygons).getResource()));
        assertNotNull(catalog.getLayerByName(polygons).getResource().getLatLonBoundingBox());

        LayerGroupInfo lg = catalog.getFactory().createLayerGroup();
        lg.setName("layerGroup");
        lg.getLayers().add(catalog.getLayerByName(points));
        lg.getLayers().add(catalog.getLayerByName(lines));
        lg.getLayers().add(catalog.getLayerByName(polygons));
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.calculateLayerGroupBounds(lg, DefaultGeographicCRS.WGS84);
        catalog.add(lg);

        LayerGroupInfo lgi = catalog.getLayerGroupByName(NATURE_GROUP);
        lgi.setInternationalTitle(title);
        CoordinateReferenceSystem webMerc = BUILT_IN_TILED_CRS.get("OSMTILE").getCRS();
        Bounds webMercBounds = BUILT_IN_TILED_CRS.get("OSMTILE").getBounds();
        double x1 = webMercBounds.getMin().x;
        double x2 = webMercBounds.getMax().x;
        double y1 = webMercBounds.getMin().y;
        double y2 = webMercBounds.getMax().y;
        ReferencedEnvelope webMercEnv = new ReferencedEnvelope(x1, x2, y1, y2, webMerc);
        lgi.setBounds(webMercEnv);
        catalog.save(lgi);

        LayerGroupInfo lgWithRaster = catalog.getFactory().createLayerGroup();
        lgWithRaster.setName("layerGroupWithRaster");
        lgWithRaster.getLayers().add(catalog.getLayerByName(points));
        lgWithRaster.getLayers().add(catalog.getLayerByName(lines));
        lgWithRaster.getLayers().add(catalog.getLayerByName(polygons));
        lgWithRaster.getLayers().add(catalog.getLayerByName(world));
        builder.calculateLayerGroupBounds(lgWithRaster, DefaultGeographicCRS.WGS84);
        catalog.add(lgWithRaster);
    }

    @Before
    public void resetLayers() throws IOException {
        revertLayer(SystemTestData.ROAD_SEGMENTS);
    }

    @Test
    public void testCRSInCapabilities() throws Exception {
        org.w3c.dom.Document dom = getAsDOM("wms?request=getCapabilities&acceptsVersions=1.3.0");

        assertXpathExists("//wms:CRS[text() = 'MapML:WGS84']", dom);
        assertXpathExists("//wms:CRS[text() = 'MapML:OSMTILE']", dom);
        assertXpathExists("//wms:CRS[text() = 'MapML:APSTILE']", dom);
        assertXpathExists("//wms:CRS[text() = 'MapML:CBMTILE']", dom);
    }

    @Test
    public void testMapMLSingleLayer() throws Exception {
        Catalog cat = getCatalog();

        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        ResourceInfo layerMeta = li.getResource();
        layerMeta.getMetadata().put("mapml.useTiles", true);
        cat.save(layerMeta);

        Mapml m = testLayersAndGroupsMapML(li, null);
        String title = m.getHead().getTitle();
        assertTrue(title.equalsIgnoreCase(li.getName()));

        li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        layerMeta = li.getResource();
        layerMeta.getMetadata().put("mapml.useTiles", false);
        cat.save(layerMeta);
        m = testLayersAndGroupsMapML(li, null);
        title = m.getHead().getTitle();
        assertTrue(title.equalsIgnoreCase(li.getName()));
        List<Link> extentLinksForSingle = getTypeFromInputOrDataListOrLink(
                m.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        assertEquals(
                "Use tiles is set to false so the link should be a image link",
                RelType.IMAGE,
                extentLinksForSingle.get(0).getRel());

        assertTrue(
                "Use tiles is set to false so the link should contain getMap",
                extentLinksForSingle.get(0).getTref().contains("GetMap"));

        LayerGroupInfo lgi = cat.getLayerGroupByName("layerGroup");
        assertSame(DefaultGeographicCRS.WGS84, lgi.getBounds().getCoordinateReferenceSystem());
        m = testLayersAndGroupsMapML(lgi, null);
        title = m.getHead().getTitle();
        assertTrue(title.equalsIgnoreCase(lgi.getName()));

        lgi = cat.getLayerGroupByName("layerGroup");
        lgi.getMetadata().put("mapml.useTiles", true);
        cat.save(lgi);
        m = testLayersAndGroupsMapML(lgi, Locale.CANADA_FRENCH);
        title = m.getHead().getTitle();
        assertTrue(title.equalsIgnoreCase(lgi.getName()));

        lgi = cat.getLayerGroupByName(NATURE_GROUP);
        assertSame(BUILT_IN_TILED_CRS.get("OSMTILE").getCRS(), lgi.getBounds().getCoordinateReferenceSystem());
        m = testLayersAndGroupsMapML(lgi, null);
        title = m.getHead().getTitle();
        String expectedInternationalTitle = lgi.getInternationalTitle().toString();
        assertTrue("A i18n title for polygons".equalsIgnoreCase(expectedInternationalTitle));
        assertTrue(title.equalsIgnoreCase(expectedInternationalTitle));

        lgi = cat.getLayerGroupByName(NATURE_GROUP);
        lgi.getMetadata().put("mapml.useTiles", true);
        cat.save(lgi);
        assertSame(BUILT_IN_TILED_CRS.get("OSMTILE").getCRS(), lgi.getBounds().getCoordinateReferenceSystem());
        m = testLayersAndGroupsMapML(lgi, Locale.CANADA_FRENCH);
        title = m.getHead().getTitle();
        expectedInternationalTitle = lgi.getInternationalTitle().toString(Locale.CANADA_FRENCH);
        assertTrue("Le titre français".equalsIgnoreCase(expectedInternationalTitle));
        assertTrue(title.equalsIgnoreCase(expectedInternationalTitle));
    }

    @Test
    public void testMapMLLayerGroupWithRaster() throws Exception {
        Catalog cat = getCatalog();

        LayerGroupInfo lgi = cat.getLayerGroupByName("layerGroupWithRaster");

        MockRequestResponse requestResponse =
                getMockRequestResponse((lgi).getName(), null, null, "EPSG:3857", null, true, false);

        Mapml mapml = mapml(requestResponse.response);
        String title = mapml.getHead().getTitle();
        assertTrue(title.equalsIgnoreCase("Points,Lines,Polygons,World"));
    }

    @Test
    public void testMapMLMaxImageWidthHeight() throws Exception {
        GeoServer geoServer = getGeoServer();
        WMSInfo wms = geoServer.getService(WMSInfo.class);
        wms.setMaxRequestMemory(0);
        geoServer.save(wms);

        Mapml mapmlOneNotFeatures = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart())
                .srs("EPSG:3857")
                .getAsMapML();
        List<Input> inputs = getTypeFromInputOrDataListOrLink(
                mapmlOneNotFeatures.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> heightInputsSingleLayer = getInputByType(inputs, InputType.HEIGHT);
        List<Input> widthInputsSingleLayer = getInputByType(inputs, InputType.WIDTH);
        assertNull(
                "Height input max should be null when max request memory is zero",
                heightInputsSingleLayer.get(0).getMax());
        assertNull(
                "Width input max should be null when max request memory is zero",
                widthInputsSingleLayer.get(0).getMax());

        wms.setMaxRequestMemory(100);
        geoServer.save(wms);
        mapmlOneNotFeatures = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart())
                .srs("EPSG:3857")
                .getAsMapML();
        inputs = getTypeFromInputOrDataListOrLink(
                mapmlOneNotFeatures.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        heightInputsSingleLayer = getInputByType(inputs, InputType.HEIGHT);
        widthInputsSingleLayer = getInputByType(inputs, InputType.WIDTH);
        assertEquals(
                "Height input max should be 160 pixels when max memory is 100",
                "160",
                heightInputsSingleLayer.get(0).getMax());
        assertEquals(
                "Width input max should be 160 pixels when max memory is 100",
                "160",
                widthInputsSingleLayer.get(0).getMax());

        String maxHeight = heightInputsSingleLayer.get(0).getMax();
        String maxWidth = widthInputsSingleLayer.get(0).getMax();
        MockHttpServletRequest request = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:3857")
                .width(maxWidth)
                .height(maxHeight)
                .format("image/png")
                .toHttpRequest();
        MockHttpServletResponse response = dispatch(request);
        assertFalse(
                "Response should not contain a ServiceException",
                response.getContentAsString().contains("ServiceException"));
    }

    @Test
    public void testMapMLDefaultMimeType() throws Exception {
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        li.getResource().getMetadata().put(MapMLConstants.MAPML_MIME, "img/jpeg");
        cat.save(li);
        Mapml mapmlExtent = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .tile(false)
                .createFeatureLinks(false)
                .multiExtent(true)
                .srs("EPSG:3857")
                .getAsMapML();

        List<Link> extentLinks = getTypeFromInputOrDataListOrLink(
                mapmlExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksForSingle = getLinkByRelType(extentLinks, RelType.IMAGE);
        assertTrue(
                "Image link tref should contain img/jpeg format despite no format passed into request",
                imageLinksForSingle.get(0).getTref().contains("format=img/jpeg"));
        Mapml mapmlExtentWithTwo = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart())
                .tile(false)
                .createFeatureLinks(false)
                .multiExtent(true)
                .srs("EPSG:3857")
                .getAsMapML();
        List<Link> extentLinksOne = getTypeFromInputOrDataListOrLink(
                mapmlExtentWithTwo.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksOne = getLinkByRelType(extentLinksOne, RelType.IMAGE);
        assertTrue(
                "Image link tref should contain img/jpeg format despite no format passed into request",
                imageLinksOne.get(0).getTref().contains("format=img/jpeg"));
        List<Link> extentLinksTwo = getTypeFromInputOrDataListOrLink(
                mapmlExtentWithTwo.getBody().getExtents().get(1).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksTwo = getLinkByRelType(extentLinksTwo, RelType.IMAGE);
        assertTrue(
                "Image link tref should contain img/jpeg format despite no format passed into request "
                        + "and no default set in metadata because first requested layer has default set",
                imageLinksTwo.get(0).getTref().contains("format=img/jpeg"));
    }

    @Test
    public void testMapMLUseFeaturesLinks() throws Exception {
        Mapml mapmlExtent = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart())
                .srs("EPSG:3857")
                .cql("id%3D%27t0002%27;INCLUDE")
                .createFeatureLinks(true)
                .tile(false)
                .multiExtent(true)
                .getAsMapML();

        List<Link> extentLinks = getTypeFromInputOrDataListOrLink(
                mapmlExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksForSingle = getLinkByRelType(extentLinks, RelType.FEATURES);
        assertTrue(
                "Features link tref should contain format_options=mapmlfeatures:true",
                imageLinksForSingle.get(0).getTref().contains("format_options=mapmlfeatures:true"));
        assertTrue(
                "Features link tref should contain format=text/mapml",
                imageLinksForSingle.get(0).getTref().contains("format=text/mapml"));
        assertTrue(
                "Features link tref should contain CQL_FILTER=id%3D%27t0002%27",
                imageLinksForSingle.get(0).getTref().contains("cql_filter=id='t0002'"));

        // now we change to not return features
        Mapml mapmlOneNotFeatures = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart())
                .createFeatureLinks(false)
                .multiExtent(true)
                .srs("EPSG:3857")
                .getAsMapML();

        List<Link> extentLinksOneNotFeatures = getTypeFromInputOrDataListOrLink(
                mapmlOneNotFeatures.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> featureLinksForSingleOneNotFeatures = getLinkByRelType(extentLinksOneNotFeatures, RelType.FEATURES);
        assertEquals(
                "Features link should not be present in the first extent",
                0,
                featureLinksForSingleOneNotFeatures.size());
        List<Link> imageLinksForSingleOneNotFeatures = getLinkByRelType(extentLinksOneNotFeatures, RelType.IMAGE);
        assertEquals(
                "Image link should be present when useFeatures in first extent",
                1,
                imageLinksForSingleOneNotFeatures.size());

        // now we add a raster layer
        Mapml mapmlOneRaster = new MapMLWMSRequest()
                .name("layerGroup" + "," + MockData.POLYGONS.getLocalPart() + "," + MockData.WORLD.getLocalPart())
                .srs("EPSG:3857")
                .createFeatureLinks(true)
                .getAsMapML();

        List<Link> extentLinksOneRaster = getTypeFromInputOrDataListOrLink(
                mapmlOneRaster.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> featureLinksForRaster = getLinkByRelType(extentLinksOneRaster, RelType.FEATURES);
        assertEquals(
                "Features link can be present when useFeatures even if one layer is raster",
                1,
                featureLinksForRaster.size());
        List<Link> imageLinksForRaster = getLinkByRelType(extentLinksOneRaster, RelType.IMAGE);
        assertEquals(
                "Image link should not be present when useFeatures on even one layer is raster",
                0,
                imageLinksForRaster.size());
    }

    @Test
    public void testCQLTiledLinks() throws Exception {
        Mapml mapmlExtent = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:3857")
                .cql("id%3D%27t0002%27;INCLUDE")
                .createFeatureLinks(true)
                .tile(true)
                .getAsMapML();

        List<Link> extentLinks = getTypeFromInputOrDataListOrLink(
                mapmlExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksForSingle = getLinkByRelType(extentLinks, RelType.TILE);
        String url = imageLinksForSingle.get(0).getTref();
        assertThat(url, Matchers.containsString("service=WMS"));
        assertThat(url, Matchers.containsString("format_options=mapmlfeatures:true"));
        assertThat(url, Matchers.containsString("format=text/mapml"));
        assertThat(url, Matchers.containsString("cql_filter=id='t0002'"));
    }

    @Test
    public void testCQLTiledCachedLinks() throws Exception {
        // set up tile caching so that we can check WMTS links
        Catalog cat = getCatalog();
        enableTileCaching(MockData.POLYGONS, cat);

        Mapml mapmlExtent = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:3857")
                .createFeatureLinks(true)
                .tile(true)
                .cql("id%3D%27t0002%27;INCLUDE")
                .getAsMapML();

        List<Link> extentLinks = getTypeFromInputOrDataListOrLink(
                mapmlExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> imageLinksForSingle = getLinkByRelType(extentLinks, RelType.TILE);
        String url = imageLinksForSingle.get(0).getTref();
        assertThat(url, Matchers.containsString("service=WMTS"));
        assertThat(url, Matchers.containsString("format_options=mapmlfeatures:true"));
        assertThat(url, Matchers.containsString("format=text/mapml"));
        assertThat(url, Matchers.containsString("cql_filter=id='t0002'"));
    }

    @Test
    public void testMapMLMultiLayer() throws Exception {
        Mapml mapmlSingleExtent = new MapMLWMSRequest()
                .name("layerGroup" + "," + MockData.POLYGONS.getLocalPart())
                .bbox("-20000000,-20000000,20000000,20000000")
                .srs("EPSG:3857")
                .multiExtent(false)
                .tile(true)
                .getAsMapML();

        List<Link> selfStyleLinksForSingle =
                getLinkByRelType(mapmlSingleExtent.getHead().getLinks(), RelType.SELF_STYLE);
        String selfHref = selfStyleLinksForSingle.get(0).getHref();
        Map<String, Object> parsedSelfLink = KvpUtils.parseQueryString(selfHref);
        assertThat(parsedSelfLink, hasEntry("layers", "layerGroup,Polygons"));
        assertThat(
                parsedSelfLink,
                hasEntry(
                        CoreMatchers.equalTo("bbox"),
                        new BboxMatcher(new Envelope(-20000000, 20000000, -20000000, 20000000), 1)));
        assertThat(parsedSelfLink, hasEntry("width", "150"));
        assertThat(parsedSelfLink, hasEntry("height", "150"));

        List<Link> alternateLinksForSingle =
                getLinkByRelType(mapmlSingleExtent.getHead().getLinks(), RelType.ALTERNATE);
        String alternateHref = alternateLinksForSingle.stream()
                .filter(l -> l.getProjection().equalsIgnoreCase(ProjType.WGS_84.value()))
                .findFirst()
                .get()
                .getHref();
        Map<String, Object> parsedAlternateLink = KvpUtils.parseQueryString(alternateHref);
        assertThat(parsedAlternateLink, hasEntry("width", "150"));
        assertThat(parsedAlternateLink, hasEntry("height", "150"));
        assertThat(
                parsedAlternateLink,
                hasEntry(CoreMatchers.equalTo("bbox"), new BboxMatcher(new Envelope(-179.7, 179.7, -85, 85), 1e-1)));
        assertEquals(
                "There should be one extent object that combines the attributes of all layers",
                1,
                mapmlSingleExtent.getBody().getExtents().size());

        List<Link> extentLinksForSingle = getTypeFromInputOrDataListOrLink(
                mapmlSingleExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> queryLinksForSingle = getLinkByRelType(extentLinksForSingle, RelType.QUERY);
        assertEquals("Query links supported for combined layers", 1, queryLinksForSingle.size());
        assertTrue(
                "query_layers should contain all layer names",
                queryLinksForSingle.get(0).getTref().contains("query_layers=layerGroup,Polygons&"));
        List<Link> tileLinksForSingle = getLinkByRelType(extentLinksForSingle, RelType.TILE);
        assertEquals("Tile links supported for combined layers", 1, tileLinksForSingle.size());
        List<Input> inputsSingleExtent = getTypeFromInputOrDataListOrLink(
                mapmlSingleExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<String> inputNamesSingleExtent =
                inputsSingleExtent.stream().map(input -> input.getName()).collect(java.util.stream.Collectors.toList());
        assertTrue(
                "Input names should include all extent attributes",
                inputNamesSingleExtent.containsAll(List.of("txmin", "tymin", "txmax", "tymax", "i", "j")));

        JAXBContext context = JAXBContext.newInstance(Mapml.class);
        StringWriter reader = new StringWriter();
        context.createMarshaller().marshal(mapmlSingleExtent, reader);
        assertTrue(
                "For single, the extent hidden attribute should contain hidden",
                reader.toString().contains("hidden"));

        // Change To Return Multiple Extents for Multiple Layers
        Mapml mapmlMultiExtent = new MapMLWMSRequest()
                .name("layerGroup" + "," + MockData.POLYGONS.getLocalPart())
                .srs("EPSG:3857")
                .tile(true)
                .multiExtent(true)
                .getAsMapML();

        List<Link> selfStyleLinksForMulti =
                getLinkByRelType(mapmlMultiExtent.getHead().getLinks(), RelType.SELF_STYLE);
        assertTrue(
                "No matter the setting, self style should refer to all layers",
                selfStyleLinksForMulti.get(0).getHref().contains("layers=layerGroup%2CPolygons&"));
        assertTrue(
                "Multi-layer multi-extent first map-extent should have a label",
                mapmlMultiExtent.getBody().getExtents().get(0).getLabel().equalsIgnoreCase("layerGroup"));
        assertTrue(
                "Multi-layer multi-extent second map-extent should have a label",
                mapmlMultiExtent.getBody().getExtents().get(1).getLabel().equalsIgnoreCase("Polygons"));
        assertEquals(
                "There should be one extent object for every layer",
                2,
                mapmlMultiExtent.getBody().getExtents().size());

        List<Link> extentLinks = getTypeFromInputOrDataListOrLink(
                mapmlMultiExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Link.class);
        List<Link> queryLinks = getLinkByRelType(extentLinks, RelType.QUERY);
        assertEquals("There should be one query link for every layer", 1, queryLinks.size());
        assertTrue(
                "The query link TREF should refer to only one layer name",
                queryLinks.get(0).getTref().contains("query_layers=layerGroup&"));
        List<Link> tileLinks = getLinkByRelType(extentLinks, RelType.TILE);
        assertEquals("There should be one tile link for every layer", 1, tileLinks.size());
        assertTrue(
                "The tile link TREF should refer to only one layer name",
                tileLinks.get(0).getTref().contains("layers=layerGroup&"));
        List<Input> inputsMultiExtent = getTypeFromInputOrDataListOrLink(
                mapmlMultiExtent.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<String> inputNamesMultiExtent =
                inputsMultiExtent.stream().map(input -> input.getName()).collect(java.util.stream.Collectors.toList());
        assertTrue(
                "Input names should include all extent attributes",
                inputNamesMultiExtent.containsAll(List.of("z", "tymin", "txmax", "tymax", "txmin", "i", "j")));
        String mapmlString = new MapMLWMSRequest()
                .name("layerGroup" + "," + MockData.POLYGONS.getLocalPart())
                .srs("EPSG:3857")
                .multiExtent(true)
                .tile(true)
                .getAsString();
        assertFalse("For multi-extent, the extent hidden attribute should be excluded", mapmlString.contains("hidden"));
        StyleInfo styleInfo = getCatalog().getStyleByName("BasicPolygons");
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        li.getStyles().add(styleInfo);
        cat.save(li);
        Mapml mapmlMultiExtentWithMultiStyles = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + "layerGroup")
                .srs("EPSG:3857")
                .multiExtent(true)
                .tile(true)
                .styles("BasicPolygons,")
                .getAsMapML();

        assertTrue(
                "Can handle multiple styles, with the last style left as blank",
                mapmlMultiExtentWithMultiStyles
                        .getHead()
                        .getLinks()
                        .get(0)
                        .getHref()
                        .contains("styles=BasicPolygons%2C&"));
    }

    @Test
    public void testMapMLZoomLayer() throws Exception {
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        li.getStyles().add(cat.getStyleByName("scaleRange"));
        li.setDefaultStyle(cat.getStyleByName("scaleRange"));
        cat.save(li);

        Mapml mapmlSingleLayer = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:4326")
                .styles("scaleRange")
                .tile(true)
                .getAsMapML();

        List<Input> inputs = getTypeFromInputOrDataListOrLink(
                mapmlSingleLayer.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> zoomInputsSingleLayer = getInputByType(inputs, InputType.ZOOM);
        assertEquals(
                "The zoom input min should be set to match what is in the style definition",
                "1",
                zoomInputsSingleLayer.get(0).getMin());
        assertEquals(
                "The zoom input max should be set to match what is in the style definition",
                "10",
                zoomInputsSingleLayer.get(0).getMax());

        li.getStyles().clear();
        li.getStyles().add(cat.getStyleByName("scaleRangeNoMax"));
        li.setDefaultStyle(cat.getStyleByName("scaleRangeNoMax"));
        cat.save(li);
        Mapml mapmlSingleLayerNoMax = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:4326")
                .styles("scaleRangeNoMax")
                .tile(true)
                .getAsMapML();

        List<Input> inputsNoMax = getTypeFromInputOrDataListOrLink(
                mapmlSingleLayerNoMax.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> zoomInputsSingleLayerNoMax = getInputByType(inputsNoMax, InputType.ZOOM);
        assertEquals(
                "The zoom input min should be set to match what is in the style definition",
                "1",
                zoomInputsSingleLayerNoMax.get(0).getMin());
        assertEquals(
                "The zoom input max should be the max value of the tiled crs because the style does not have a max",
                "21",
                zoomInputsSingleLayerNoMax.get(0).getMax());

        li.getStyles().clear();
        li.getStyles().add(cat.getStyleByName("scaleRangeExtremes"));
        cat.save(li);
        Mapml mapmlSingleLayerExtremes = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart())
                .srs("EPSG:4326")
                .styles("scaleRangeExtremes")
                .tile(true)
                .getAsMapML();

        List<Input> inputsExtremes = getTypeFromInputOrDataListOrLink(
                mapmlSingleLayerExtremes.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> zoomInputsSingleLayerExtremes = getInputByType(inputsExtremes, InputType.ZOOM);
        assertEquals(
                "The zoom input min should be zero because the style denominator is less than the tiled crs min",
                "0",
                zoomInputsSingleLayerExtremes.get(0).getMin());
        assertEquals(
                "The zoom input max should be the max value of the tiled crs because the style denominator is greater than the tiled crs max",
                "21",
                zoomInputsSingleLayerExtremes.get(0).getMax());

        li.getStyles().clear();
        li.getStyles().add(cat.getStyleByName("scaleRange"));
        li.setDefaultStyle(cat.getStyleByName("scaleRange"));
        cat.save(li);

        Mapml mapmlMultiExtentWithMultiStyles = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + "layerGroup")
                .srs("EPSG:4326")
                .styles("scaleRange,")
                .multiExtent(true)
                .tile(true)
                .getAsMapML();

        List<Input> inputsMultiExtent = getTypeFromInputOrDataListOrLink(
                mapmlMultiExtentWithMultiStyles.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> zoomInputsMultiExtent = getInputByType(inputsMultiExtent, InputType.ZOOM);
        assertEquals(
                "The zoom input min should be set to match what is in the style definition "
                        + "when there are multiple extents",
                "1",
                zoomInputsMultiExtent.get(0).getMin());
        assertEquals(
                "The zoom input max should be set to match what is in the style definition "
                        + "when there are multiple extents",
                "10",
                zoomInputsMultiExtent.get(0).getMax());

        Mapml mapmlSingleExtentWithMultiStyles = new MapMLWMSRequest()
                .name(MockData.POLYGONS.getLocalPart() + "," + "layerGroup")
                .srs("EPSG:4326")
                .styles("scaleRange,")
                .tile(true)
                .multiExtent(false)
                .getAsMapML();

        List<Input> inputsSingleExtent = getTypeFromInputOrDataListOrLink(
                mapmlSingleExtentWithMultiStyles.getBody().getExtents().get(0).getInputOrDatalistOrLink(), Input.class);
        List<Input> zoomInputsSingleExtent = getInputByType(inputsSingleExtent, InputType.ZOOM);
        assertEquals(
                "The zoom input min goes to the tiled crs defaults when there is one extent for multiple layers",
                "0",
                zoomInputsSingleExtent.get(0).getMin());
        assertEquals(
                "The zoom input max goes to the tiled crs defaults when there is one extent for multiple layers",
                "21",
                zoomInputsSingleExtent.get(0).getMax());
    }

    @SuppressWarnings("unchecked") // filtering by clazz
    private <T> List<T> getTypeFromInputOrDataListOrLink(List<MapMLElement> inputOrDatalistOrLink, Class<T> clazz) {
        return (List<T>) inputOrDatalistOrLink.stream()
                .filter(o -> clazz.isInstance(o))
                .collect(java.util.stream.Collectors.toList());
    }

    private List<Link> getLinkByRelType(List<Link> links, RelType relType) {
        return links.stream()
                .filter(link -> link.getRel().equals(relType))
                .collect(java.util.stream.Collectors.toList());
    }

    private List<Input> getInputByType(List<Input> inputs, InputType inputType) {
        return inputs.stream()
                .filter(input -> input.getType().equals(inputType))
                .collect(java.util.stream.Collectors.toList());
    }

    @Test
    public void testNonExistentLayer() throws Exception {
        String response =
                new MapMLWMSRequest().name("nonexistent").srs("EPSG:3857").getAsString();

        assertTrue(response.contains("<ServiceException code=\"LayerNotDefined\" locator=\"layers\">"));
    }

    @Test
    public void testNonExistentProjection() throws Exception {
        String response = new MapMLWMSRequest().name("Polgons").srs("EPSG:9999").getAsString();

        assertTrue(response.contains("<ServiceException code=\"InvalidCRS\" locator=\"crs\">"));
    }

    @Test
    public void testLegacyShardingConfig() throws Exception {
        // Although sharding support has been removed, test that everything is working fine
        // and no configured sharding is being used even if it was configured (simulating
        // an old layer configured in the past with sharding enabled)
        Catalog catalog = getCatalog();
        ResourceInfo layerMeta =
                catalog.getLayerByName(MockData.ROAD_SEGMENTS.getLocalPart()).getResource();
        MetadataMap mm = layerMeta.getMetadata();
        mm.put("mapml.enableSharding", true);
        mm.put("mapml.shardList", "server1,server2,server3");
        mm.put("mapml.shardServerPattern", "{s}.example.com");
        catalog.save(layerMeta);

        MockRequestResponse requestResponse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                null,
                null,
                "EPSG:3857",
                null);

        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);
        String url = xpath.evaluate("//html:map-link[@rel='image']/@tref", doc);
        assertFalse(url.startsWith("http://{s}.example.com"));
        assertXpathEvaluatesTo("0", "count(//html:map-datalist[@id='servers'])", doc);
        assertXpathEvaluatesTo(
                "0", "count(//html:map-input[@list='servers'][@type='hidden'][@shard='true'][@name='s'])", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-datalist/map-option)", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-datalist/map-option[@value='server1'])", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-datalist/map-option[@value='server2'])", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-datalist/map-option[@value='server3'])", doc);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='query'][@tref])", doc);
        url = xpath.evaluate("//html:map-link[@rel='query']/@tref", doc);
        assertFalse(url.startsWith("http://{s}.example.com"));
    }

    @Test
    public void testDefaultConfiguredMapMLLayerEPSG() throws Exception {
        // works with a standard EPSG code, as found in the capabilities document
        testDefaultConfiguredMapMLLayer("EPSG:3857");
    }

    @Test
    public void testDefaultConfiguredMapMLLayerTCRS() throws Exception {
        // but also works with a native MapML TCRS code
        testDefaultConfiguredMapMLLayer("MapML:OSMTILE");
    }

    private void testDefaultConfiguredMapMLLayer(String srs) throws Exception {
        MockRequestResponse requestResponse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                null,
                Locale.FRENCH,
                srs,
                null);

        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);
        URL url = new URL(xpath.evaluate("//html:map-link[@rel='image']/@tref", doc));
        HashMap<String, String> vars = parseQuery(url);

        assertEquals("GetMap", vars.get("request"));
        assertEquals("WMS", vars.get("service"));
        assertEquals("1.3.0", vars.get("version"));
        assertEquals(MockData.ROAD_SEGMENTS.getLocalPart(), vars.get("layers"));
        assertEquals("MapML:OSMTILE", vars.get("crs"));
        assertEquals("{xmin},{ymin},{xmax},{ymax}", vars.get("bbox"));
        assertEquals("image/png", vars.get("format"));
        assertEquals("{w}", vars.get("width"));
        assertEquals("{h}", vars.get("height"));
        assertEquals("true", vars.get("transparent"));
        assertEquals("RoadSegments", vars.get("styles"));
        assertEquals(Locale.FRENCH.getLanguage(), vars.get("language"));

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='query'][@tref])", doc);
        url = new URL(xpath.evaluate("//html:map-link[@rel='query']/@tref", doc));
        vars = parseQuery(url);

        assertEquals("GetFeatureInfo", vars.get("request"));
        assertEquals("WMS", vars.get("service"));
        assertEquals("1.3.0", vars.get("version"));
        assertEquals(MockData.ROAD_SEGMENTS.getLocalPart(), vars.get("layers"));
        assertEquals("MapML:OSMTILE", vars.get("crs"));
        assertEquals("{xmin},{ymin},{xmax},{ymax}", vars.get("bbox"));
        assertEquals("{w}", vars.get("width"));
        assertEquals("{h}", vars.get("height"));
        assertEquals("true", vars.get("transparent"));
        assertEquals("RoadSegments", vars.get("styles"));
        assertEquals("{i}", vars.get("x"));
        assertEquals("{j}", vars.get("y"));
        assertEquals("text/mapml", vars.get("info_format"));
        assertEquals("50", vars.get("feature_count"));
        assertEquals(Locale.FRENCH.getLanguage(), vars.get("language"));
        // make sure there's an input for each template variable
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='xmin'][@type='location'][@units='pcrs'][@axis='easting'][@min][@max])",
                doc);
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='ymin'][@type='location'][@units='pcrs'][@axis='northing'][@min][@max])",
                doc);
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='xmax'][@type='location'][@units='pcrs'][@axis='easting'][@min][@max])",
                doc);
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='ymax'][@type='location'][@units='pcrs'][@axis='northing'][@min][@max])",
                doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='w'][@type='width'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='h'][@type='height'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='i'][@type='location'][@units='map'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='j'][@type='location'][@units='map'])", doc);

        // this is a weird one, probably should not be necessary, but if we
        // remove the requirement to have it, we will have to specify a
        // requirement to specify a zoom range via a <meta> element
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='z'][@type='zoom'][@min][@max])", doc);
    }

    @Test
    public void testGWCTilesConfiguredMapMLLayer() throws Exception {
        String layerId = getLayerId(MockData.ROAD_SEGMENTS);
        MockRequestResponse requestResponse = getMockRequestResponse(layerId, null, null, "EPSG:4326", null);

        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);

        // set up mapml layer to useTiles
        Catalog catalog = getCatalog();
        enableTileCaching(MockData.ROAD_SEGMENTS, catalog);

        // request again
        MockRequestResponse requestResponseJapanese =
                getMockRequestResponse(layerId, null, Locale.JAPANESE, "EPSG:4326", null, false, true);
        doc = dom(new ByteArrayInputStream(requestResponseJapanese.response.getContentAsByteArray()), true);

        String wmtsLayerName = layerId;
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='tile'][@tref])", doc);
        URL url = new URL(xpath.evaluate("//html:map-link[@rel='tile']/@tref", doc));
        HashMap<String, String> vars = parseQuery(url);
        assertEquals("GetTile", vars.get("request"));
        assertEquals("WMTS", vars.get("service"));
        assertEquals("1.0.0", vars.get("version"));
        assertEquals(wmtsLayerName, vars.get("layer"));
        assertEquals("image/png", vars.get("format"));
        assertEquals("WGS84", vars.get("tilematrixset"));
        assertEquals("{z}", vars.get("tilematrix"));
        assertEquals("{y}", vars.get("TileRow"));
        assertEquals("{x}", vars.get("TileCol"));
        assertEquals("RoadSegments", vars.get("style"));
        assertNull(vars.get("language"));

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='query'][@tref])", doc);
        url = new URL(xpath.evaluate("//html:map-link[@rel='query']/@tref", doc));
        vars = parseQuery(url);

        assertEquals("GetFeatureInfo", vars.get("request"));
        assertEquals("WMTS", vars.get("service"));
        assertEquals("1.0.0", vars.get("version"));
        assertEquals(wmtsLayerName, vars.get("layer"));
        assertEquals("image/png", vars.get("format"));
        assertEquals("WGS84", vars.get("tilematrixset"));
        assertEquals("{z}", vars.get("tilematrix"));
        assertEquals("{y}", vars.get("TileRow"));
        assertEquals("{x}", vars.get("TileCol"));
        assertEquals("RoadSegments", vars.get("style"));
        assertNull(vars.get("language"));
        //        assertTrue(vars.get("language").equalsIgnoreCase(Locale.ENGLISH.getLanguage()));

        // make sure there's an input for each template variable
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='x'][@type='location'][@units='tilematrix'][@axis='column'][@min][@max])",
                doc);
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='y'][@type='location'][@units='tilematrix'][@axis='row'][@min][@max])",
                doc);
        assertXpathEvaluatesTo("0", "count(//html:map-input[@name='w'][@type='width'])", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-input[@name='h'][@type='height'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='i'][@type='location'][@units='tile'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='j'][@type='location'][@units='tile'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='z'][@type='zoom'][@min][@max])", doc);

        MockRequestResponse requestResponseOSMTile = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                null,
                Locale.JAPANESE,
                "EPSG:3857",
                null,
                false,
                true);

        org.w3c.dom.Document docOsmTile = dom(
                new ByteArrayInputStream(
                        requestResponseOSMTile.response.getContentAsString().getBytes()),
                true);
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='tile'][@tref])", docOsmTile);
        URL osmTileUrl = new URL(xpath.evaluate("//html:map-link[@rel='tile']/@tref", docOsmTile));
        HashMap<String, String> osmTileVars = parseQuery(osmTileUrl);
        assertTrue(osmTileVars.get("request").equalsIgnoreCase("GetTile"));
        assertTrue(osmTileVars.get("service").equalsIgnoreCase("WMTS"));
        assertTrue(osmTileVars.get("version").equalsIgnoreCase("1.0.0"));
        assertTrue(osmTileVars.get("layer").equalsIgnoreCase(wmtsLayerName));
        assertTrue(osmTileVars.get("format").equalsIgnoreCase("image/png"));
        assertTrue(osmTileVars.get("tilematrixset").equalsIgnoreCase("OSMTILE"));
        assertTrue(osmTileVars.get("tilematrix").equalsIgnoreCase("{z}"));
        assertTrue(osmTileVars.get("TileRow").equalsIgnoreCase("{y}"));
        assertTrue(osmTileVars.get("TileCol").equalsIgnoreCase("{x}"));
    }

    @Test
    public void testGWCTiledFeatureLinks() throws Exception {
        String layerId = getLayerId(MockData.ROAD_SEGMENTS);
        MockRequestResponse requestResponse =
                getMockRequestResponse(layerId, null, null, "EPSG:4326", null, false, false);

        org.w3c.dom.Document doc =
                dom(new ByteArrayInputStream(requestResponse.response.getContentAsByteArray()), true);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);

        // set up mapml layer to useTiles and useFeatures as well
        Catalog catalog = getCatalog();
        enableTileCaching(MockData.ROAD_SEGMENTS, catalog);

        // request again
        MockRequestResponse requestResponseJapanese =
                getMockRequestResponse(layerId, null, Locale.JAPANESE, "EPSG:4326", null, true, true);
        doc = dom(new ByteArrayInputStream(requestResponseJapanese.response.getContentAsByteArray()), true);

        String wmtsLayerName = layerId;
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='tile'][@tref])", doc);
        URL url = new URL(xpath.evaluate("//html:map-link[@rel='tile']/@tref", doc));
        HashMap<String, String> vars = parseQuery(url);
        assertEquals("GetTile", vars.get("request"));
        assertEquals("WMTS", vars.get("service"));
        assertEquals("1.0.0", vars.get("version"));
        assertEquals(wmtsLayerName, vars.get("layer"));
        assertEquals("text/mapml", vars.get("format"));
        assertEquals("WGS84", vars.get("tilematrixset"));
        assertEquals("{z}", vars.get("tilematrix"));
        assertEquals("{y}", vars.get("TileRow"));
        assertEquals("{x}", vars.get("TileCol"));
        assertEquals("RoadSegments", vars.get("style"));
        assertNull(vars.get("language"));

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='query'][@tref])", doc);
        url = new URL(xpath.evaluate("//html:map-link[@rel='query']/@tref", doc));
        vars = parseQuery(url);

        assertEquals("GetFeatureInfo", vars.get("request"));
        assertEquals("WMTS", vars.get("service"));
        assertEquals("1.0.0", vars.get("version"));
        assertEquals(wmtsLayerName, vars.get("layer"));
        assertEquals("WGS84", vars.get("tilematrixset"));
        assertEquals("{z}", vars.get("tilematrix"));
        assertEquals("{y}", vars.get("TileRow"));
        assertEquals("{x}", vars.get("TileCol"));
        assertEquals("RoadSegments", vars.get("style"));
        assertEquals("{i}", vars.get("i"));
        assertEquals("{j}", vars.get("j"));
        assertEquals("text/mapml", vars.get("infoformat"));
        assertEquals("50", vars.get("feature_count"));
        assertNull(vars.get("language"));

        // make sure there's an input for each template variable
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='x'][@type='location'][@units='tilematrix'][@axis='column'][@min][@max])",
                doc);
        assertXpathEvaluatesTo(
                "1",
                "count(//html:map-input[@name='y'][@type='location'][@units='tilematrix'][@axis='row'][@min][@max])",
                doc);
        assertXpathEvaluatesTo("0", "count(//html:map-input[@name='w'][@type='width'])", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-input[@name='h'][@type='height'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='x'][@type='location'][@units='tilematrix'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='y'][@type='location'][@units='tilematrix'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='z'][@type='zoom'][@min][@max])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='i'][@type='location'][@units='tile'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-input[@name='j'][@type='location'][@units='tile'])", doc);
    }

    @Test
    public void testGWCCaching() throws Exception {
        String layerId = getLayerId(MockData.ROAD_SEGMENTS);

        // set up mapml layer to useTiles and useFeatures as well, and with tile caching
        Catalog catalog = getCatalog();
        ResourceInfo layerMeta = catalog.getLayerByName(layerId).getResource();
        layerMeta.getMetadata().put(MAPML_USE_TILES, true);
        layerMeta.getMetadata().put(MAPML_USE_FEATURES, true);
        catalog.save(layerMeta);
        enableTileCaching(MockData.ROAD_SEGMENTS, catalog);

        // check there is no cached tile
        GeoServerDataDirectory dd = getDataDirectory();
        Resource layerCacheDirectory = dd.get("gwc/cite_RoadSegments");
        assertEquals(Resource.Type.UNDEFINED, layerCacheDirectory.getType());

        // GetTile request, should return mapml and return tiles, cache them on disk
        String tileRequest = "gwc/service/wmts?service=WMTS&version=1.0&request=GetTile"
                + "&tilematrixset=WGS84&tileMatrix=0&tileRow=0&tileCol=0"
                + "&format=text/mapml&layer="
                + layerId;
        MockHttpServletResponse response = getAsServletResponse(tileRequest);
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("text/mapml", response.getContentType());
        assertEquals("MISS", response.getHeader("geowebcache-cache-result"));
        assertEquals(Resource.Type.DIRECTORY, layerCacheDirectory.getType());
        assertEquals(
                Resource.Type.RESOURCE,
                layerCacheDirectory.get("WGS84_00/0_0/00_00.mapml").getType());

        // repeat request, this time it should be cached
        response = getAsServletResponse(tileRequest);
        assertEquals(HttpServletResponse.SC_OK, response.getStatus());
        assertEquals("text/mapml", response.getContentType());
        assertEquals("HIT", response.getHeader("geowebcache-cache-result"));

        // check contents
        Mapml mapml = mapml(response);
        List<Feature> features = mapml.getBody().getFeatures();
        assertEquals(2, features.size());
        Map<String, Feature> featureMap =
                features.stream().collect(Collectors.toMap(Feature::getId, Function.identity()));

        // check the features are there, but the attributes have been skipped
        assertThat(featureMap.keySet(), Matchers.hasItems("RoadSegments.1107532045088", "RoadSegments.1107532045091"));
        Feature f1 = featureMap.get("RoadSegments.1107532045088");
        assertNull(f1.getProperties());
        Feature f2 = featureMap.get("RoadSegments.1107532045088");
        assertNull(f2.getProperties());

        // check the styles are applied to features, but are not in the mapml head
        assertNull(mapml.getHead().getStyle());
        assertEquals("RoadSegments-r2-s1", f1.getStyle());
        assertEquals("RoadSegments-r2-s1", f2.getStyle());
    }

    @Test
    public void testGetFeatureInfoMapML() throws Exception {

        // set up mapml layer featurecaption
        Catalog catalog = getCatalog();
        ResourceInfo layerMeta =
                catalog.getLayerByName(getLayerId(MockData.FORESTS)).getResource();
        String featureCaptionTemplate = "${NAME}";
        layerMeta.getMetadata().put("mapml.featureCaption", featureCaptionTemplate);
        catalog.save(layerMeta);

        assertTrue(layerMeta.getMetadata().containsKey("mapml.featureCaption"));
        assertTrue(layerMeta
                .getMetadata()
                .get("mapml.featureCaption")
                .toString()
                .equalsIgnoreCase(featureCaptionTemplate));
        String forests = getLayerId(MockData.FORESTS);
        HashMap<String, String> vars = getRequestVars(forests, "-0.002,-0.002,0.002,0.002", null);
        MockRequestResponse requestResponse = getMockRequestResponse(forests, vars, null, null, null);
        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);
        assertXpathEvaluatesTo("1", "count(//html:map-feature)", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-featurecaption)", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-geometry)", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-properties)", doc);
    }

    @Test
    public void testRasterGetFeatureInfoMapML() throws Exception {
        String world = getLayerId(MockData.WORLD);
        HashMap<String, String> vars = getRequestVars(world, "-0.002,-0.002,0.002,0.002", null);
        MockRequestResponse requestResponse = getMockRequestResponse(world, vars, null, null, null);
        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);

        assertXpathEvaluatesTo("1", "count(//html:map-feature)", doc);
        assertXpathEvaluatesTo("0", "count(//html:map-geometry)", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-properties)", doc);
    }

    @Test
    public void testLayerGroupGetFeatureInfoMapML() throws Exception {
        HashMap<String, String> vars = getRequestVars("layerGroup", "400000,400000,599999,599999", "epsg:32615");
        MockRequestResponse requestResponse = getMockRequestResponse("layerGroup", vars, null, null, null);
        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);
        // check that each of the layers in the group is represented as a feature
        assertXpathEvaluatesTo("2", "count(//html:map-feature)", doc);
    }

    private static HashMap<String, String> getRequestVars(String world, String bbox, String srs) {
        HashMap<String, String> vars = new HashMap<>();
        vars.put("version", "1.1.1");
        vars.put("bbox", bbox);
        vars.put("styles", "");
        vars.put("format", "jpeg");
        vars.put("info_format", "text/mapml");
        vars.put("request", "GetFeatureInfo");
        vars.put("layers", world);
        vars.put("query_layers", world);
        vars.put("width", "20");
        vars.put("height", "20");
        vars.put("x", "10");
        vars.put("y", "10");
        vars.put("feature_count", "50");
        vars.put("srs", srs != null ? srs : "EPSG:4326");
        return vars;
    }

    @Test
    public void testDefaultConfiguredMapMLLayerGetFeatureInfoAsMapML() throws Exception {

        // set up mapml layer featurecaption
        Catalog catalog = getCatalog();
        ResourceInfo layerMeta =
                catalog.getLayerByName(MockData.BASIC_POLYGONS.getLocalPart()).getResource();

        String featureCaptionTemplate = "${ID}";
        layerMeta.getMetadata().put("mapml.featureCaption", featureCaptionTemplate);
        catalog.save(layerMeta);
        assertTrue(layerMeta.getMetadata().containsKey("mapml.featureCaption"));
        assertTrue(layerMeta
                .getMetadata()
                .get("mapml.featureCaption")
                .toString()
                .equalsIgnoreCase(featureCaptionTemplate));

        MockRequestResponse requestResponseEnglish = getMockRequestResponse(
                MockData.BASIC_POLYGONS.getPrefix() + ":" + MockData.BASIC_POLYGONS.getLocalPart(),
                null,
                Locale.ENGLISH,
                "EPSG:3857",
                null);

        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponseEnglish.response.getContentAsString().getBytes()),
                true);

        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='query'][@tref])", doc);
        URL url = new URL(xpath.evaluate("//html:map-link[@rel='query']/@tref", doc));
        HashMap<String, String> vars = parseQuery(url);

        assertEquals("GetFeatureInfo", vars.get("request"));
        assertEquals("WMS", vars.get("service"));
        assertEquals("1.3.0", vars.get("version"));
        assertEquals(MockData.BASIC_POLYGONS.getLocalPart(), vars.get("layers"));
        assertEquals("MapML:OSMTILE", vars.get("crs"));
        assertEquals("{xmin},{ymin},{xmax},{ymax}", vars.get("bbox"));
        assertEquals("{w}", vars.get("width"));
        assertEquals("{h}", vars.get("height"));
        assertEquals("true", vars.get("transparent"));
        assertEquals("BasicPolygons", vars.get("styles"));
        assertEquals("{i}", vars.get("x"));
        assertEquals("{j}", vars.get("y"));
        assertEquals("text/mapml", vars.get("info_format"));
        assertEquals("50", vars.get("feature_count"));
        assertEquals(Locale.ENGLISH.getLanguage(), vars.get("language"));
        vars.put("bbox", "-967387.0299771908,-118630.26789859355,884223.543202919,920913.3167798058");
        vars.put("width", "757");
        vars.put("height", "425");
        vars.put("x", "379");
        vars.put("y", "213");
        MockRequestResponse requestResponse =
                getMockRequestResponse(MockData.BASIC_POLYGONS.getLocalPart(), vars, null, null, null);
        doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);
        assertXpathEvaluatesTo("2", "count(//html:map-feature)", doc);
        // empty attributes (such as ID in this case - all empty) won't be used
        assertXpathEvaluatesTo("0", "count(//html:map-featurecaption)", doc);
        assertXpathEvaluatesTo("", "//html:map-feature/html:map-geometry/@cs", doc);
        assertXpathEvaluatesTo("2", "count(//html:map-feature//html:map-polygon[1])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-meta[@name='projection'])", doc);
        assertXpathEvaluatesTo("1", "count(//html:map-meta[@name='cs'])", doc);
    }

    @Test
    public void testHTML() throws Exception {

        Catalog cat = getCatalog();

        LayerInfo li = cat.getLayerByName(MockData.BASIC_POLYGONS.getLocalPart());
        Document d = testLayersAndGroupsHTML(li, Locale.CANADA_FRENCH);

        assertTrue("HTML layer title must be internationalized", "Le titre français".equalsIgnoreCase(d.title()));

        LayerGroupInfo lgi = cat.getLayerGroupByName(NATURE_GROUP);
        d = testLayersAndGroupsHTML(lgi, null);
        assertTrue(
                "HTML layer group title must be internationalized",
                "A i18n title for polygons".equalsIgnoreCase(d.title()));

        LayerGroupInfo noTitleLG = cat.getLayerGroupByName("layerGroup");
        d = testLayersAndGroupsHTML(noTitleLG, null);
        assertTrue("HTML layer group title must NOT be internationalized", "layerGroup".equalsIgnoreCase(d.title()));
    }

    @Test
    public void testHTMLWorkspaceQualified() throws Exception {
        String path = "cite/wms?LAYERS=Lakes"
                + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_HTML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=epsg:3857"
                + "&BBOX=-13885038,2870337,-7455049,6338174"
                + "&WIDTH=150"
                + "&HEIGHT=150"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                + ":image/png";
        Document doc = getAsJSoup(path);
        Element layer = doc.select("mapml-viewer > map-layer").first();
        String layerSrc = layer.attr("src");
        assertThat(layerSrc, startsWith("http://localhost:8080/geoserver/cite/wms?"));
        assertThat(layerSrc, containsString("LAYERS=Lakes"));
    }

    @Test
    public void testXMLHeadTemplate() throws Exception {
        File template = null;
        try {
            String layerId = getLayerId(MockData.ROAD_SEGMENTS);
            FeatureTypeInfo resource = getCatalog().getResourceByName(layerId, FeatureTypeInfo.class);
            File parent = getDataDirectory().get(resource).dir();
            template = new File(parent, MAPML_XML_HEAD_FTL);
            FileUtils.write(
                    template,
                    """
                    <map-style>.polygon-r1-s1{stroke-opacity:3.0; stroke-dashoffset:4; stroke-width:2.0; fill:#AAAAAA; fill-opacity:3.0; stroke:#DD0000; stroke-linecap:butt}</map-style>
                    <map-link href="${serviceLink("${base}","${path}","${kvp}")}" rel="${rel}" title="templateinsertedstyle"/>""",
                    "UTF-8");

            MockRequestResponse requestResponse = getMockRequestResponse(
                    MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                    null,
                    null,
                    "EPSG:3857",
                    null);
            Mapml mapml = parseMapML(requestResponse);
            List<Link> styleLinks = getLinkByRelType(mapml.getHead().getLinks(), RelType.STYLE);
            Link templateStyleLink = styleLinks.get(0);
            assertEquals("templateinsertedstyle", templateStyleLink.getTitle());
            assertEquals(
                    "http://localhost:8080/geoserver/wms?SRS=EPSG%3A3857&REQUEST=GetMap&FORMAT=text%2Fmapml&FORMAT_OPTIONS=%7BMAPML-WMS-FORMAT%3Dimage%2Fpng%7D&BBOX=SRSEnvelope%5B0.0%20%3A%20111319.49079327357%2C%20-7.081154551613622E-10%20%3A%20111325.14286638486%5D&VERSION=1.3.0&WIDTH=150&SERVICE=WMS&HEIGHT=150&LAYERS=cite%3ARoadSegments",
                    templateStyleLink.getHref());
            String templateStyle = mapml.getHead().getStyle();
            assertEquals(
                    ".bbox {display:none} .RoadSegments-r1-s1{stroke-opacity:1.0; stroke-dashoffset:0; stroke-width:4.0; stroke:#C0A000; stroke-linecap:butt} .RoadSegments-r2-s1{stroke-opacity:1.0; stroke-dashoffset:0; stroke-width:4.0; stroke:#000000; stroke-linecap:butt} .RoadSegments-r3-s1{stroke-opacity:1.0; stroke-dashoffset:0; stroke-width:4.0; stroke:#E04000; stroke-linecap:butt} .polygon-r1-s1{stroke-opacity:3.0; stroke-dashoffset:4; stroke-width:2.0; fill:#AAAAAA; fill-opacity:3.0; stroke:#DD0000; stroke-linecap:butt}",
                    templateStyle);
        } finally {
            if (template != null) {
                template.delete();
            }
        }
    }

    @Test
    public void testPreviewHeadTemplate() throws Exception {
        File template = null;
        try {
            String layerId = getLayerId(MockData.LAKES);
            FeatureTypeInfo resource = getCatalog().getResourceByName(layerId, FeatureTypeInfo.class);
            File parent = getDataDirectory().get(resource).dir();
            template = new File(parent, MAPML_PREVIEW_HEAD_FTL);
            FileUtils.write(template, "<link rel=\"stylesheet\" href=\"mystyle.css\">", "UTF-8");
            FileUtils.write(
                    template,
                    """
                    <style>
                     body {
                      background-color: linen;
                     }
                    </style>""",
                    "UTF-8",
                    true);

            String path = "cite/wms?LAYERS=Lakes"
                    + "&STYLES=&FORMAT="
                    + MapMLConstants.MAPML_HTML_MIME_TYPE
                    + "&SERVICE=WMS&VERSION=1.3.0"
                    + "&REQUEST=GetMap"
                    + "&SRS=epsg:3857"
                    + "&BBOX=-13885038,2870337,-7455049,6338174"
                    + "&WIDTH=150"
                    + "&HEIGHT=150"
                    + "&format_options="
                    + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                    + ":image/png";
            Document doc = getAsJSoup(path);
            Element link = doc.select("link").first();
            String linkRel = link.attr("rel");
            String linkSrc = link.attr("href");
            assertThat(linkRel, containsString("stylesheet"));
            assertThat(linkSrc, containsString("mystyle.css"));
            Element style = doc.select("style").get(2);
            assertEquals("body {\n" + "  background-color: linen;\n" + " }", style.html());
        } finally {
            if (template != null) {
                template.delete();
            }
        }
    }

    @Test
    public void testInvalidProjectionHTML() throws Exception {
        String path = "cite/wms?LAYERS=Lakes"
                + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_HTML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=EPSG:32632"
                + "&BBOX=-13885038,2870337,-7455049,6338174"
                + "&WIDTH=150"
                + "&HEIGHT=150"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                + ":image/png";
        org.w3c.dom.Document dom = getAsDOM(path);
        String message =
                checkLegacyException(dom, "InvalidParameterValue", "crs").trim();
        assertEquals("This projection is not supported by MapML: EPSG:32632", message);
    }

    @Test
    public void testInvalidProjectionMapML() throws Exception {
        String path = "cite/wms?LAYERS=Lakes"
                + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=EPSG:32632"
                + "&BBOX=-13885038,2870337,-7455049,6338174"
                + "&WIDTH=150"
                + "&HEIGHT=150"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                + ":image/png";
        org.w3c.dom.Document dom = getAsDOM(path);
        String message =
                checkLegacyException(dom, "InvalidParameterValue", "crs").trim();
        assertEquals("This projection is not supported by MapML: EPSG:32632", message);
    }

    @Test
    public void testLargeBounds() throws Exception {
        // a layer whose bounds exceed the capabilities of the projected MapML TileCRS,
        // projection handler is needed to cut them down to size
        MockRequestResponse requestResponse = getMockRequestResponse(
                getLayerId(MockData.LAKES),
                null,
                null,
                "MapML:WGS84",
                null,
                new ReferencedEnvelope(-180, 180, -90, 90, DefaultGeographicCRS.WGS84),
                false,
                false);

        Mapml mapml = parseMapML(requestResponse);

        // bounds for self link, same as in the request
        List<Link> selfLinks = getLinkByRelType(mapml.getHead().getLinks(), RelType.SELF_STYLE);
        Link selfLink = selfLinks.get(0);
        Map<String, Object> parsedSelf = KvpUtils.parseQueryString(selfLink.getHref());
        assertThat(parsedSelf, hasEntry(equalTo("bbox"), new BboxMatcher(new Envelope(-180, 180, -90, 90), 1e-6)));

        // check alternate projections have appropriate bounds too
        List<Link> alternateLinks = getLinkByRelType(mapml.getHead().getLinks(), RelType.ALTERNATE);
        testAlternateBounds(alternateLinks, ProjType.OSMTILE, new Envelope(-2E7, 2E7, -2E7, 2E7), 5e6);
        testAlternateBounds(alternateLinks, ProjType.APSTILE, new Envelope(-1E7, 1.4E7, -1E7, 1.4E7), 1e6);
        testAlternateBounds(alternateLinks, ProjType.CBMTILE, new Envelope(-8.1E6, 8.3E6, -3.6E6, 1.23E7), 1e5);
    }

    @Test
    public void testMapMLViewerPreviewLocationHTMLWGS84() throws Exception {
        // Set up a layer with specific bounds
        Catalog catalog = getCatalog();
        LayerInfo layerInfo = catalog.getLayerByName(MockData.POLYGONS.getLocalPart());
        ResourceInfo resourceInfo = layerInfo.getResource();

        double minx = -175.64837790528588;
        double maxx = -10.721894124467468;
        double miny = 34.35220514390023;
        double maxy = 84.22690498087752;
        // Define specific bounds for testing
        ReferencedEnvelope customBounds = new ReferencedEnvelope(minx, maxx, miny, maxy, DefaultGeographicCRS.WGS84);
        resourceInfo.setLatLonBoundingBox(customBounds);
        catalog.save(resourceInfo);

        // Request path with HTML format
        String path = "wms?LAYERS=" + MockData.POLYGONS.getLocalPart() + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_HTML_MIME_TYPE + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=MapML:WGS84"
                + "&BBOX=-175.64837790528588,34.35220514390023,-10.721894124467468,84.22690498087752"
                + "&WIDTH=600"
                + "&HEIGHT=400"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION + ":image/png";

        // Get the HTML response and parse it
        Document doc = getAsJSoup(path);

        Element viewer = doc.select("mapml-viewer").first();
        assertNotNull("mapml-viewer element should be present", viewer);
        String lat = Double.toString(customBounds.getCenterY());
        String lon = Double.toString(customBounds.getCenterX());

        String viewerLat = viewer.attr("lat");
        String viewerLon = viewer.attr("lon");
        assertTrue("Viewer lat should equal centre of bounds of input layer", lat.equalsIgnoreCase(viewerLat));
        assertTrue("Viewer lon should equal centre bounds of input layer", lon.equalsIgnoreCase(viewerLon));
    }

    @Test
    public void testMapMLViewerPreviewLocationHTMLCBMTILE() throws Exception {
        // Set up a layer with the problematic bounds
        Catalog catalog = getCatalog();
        LayerInfo layerInfo = catalog.getLayerByName(MockData.POLYGONS.getLocalPart());
        ResourceInfo resourceInfo = layerInfo.getResource();

        // Define the specific problematic bounds
        double minx = -175.64837790528588;
        double maxx = -10.721894124467468;
        double miny = 34.35220514390023;
        double maxy = 84.22690498087752;
        ReferencedEnvelope geographicBounds =
                new ReferencedEnvelope(minx, maxx, miny, maxy, DefaultGeographicCRS.WGS84);
        resourceInfo.setLatLonBoundingBox(geographicBounds);

        // Configure the layer to use CBMTILE and force reprojection
        resourceInfo.setSRS("MapML:CBMTILE");
        resourceInfo.setProjectionPolicy(ProjectionPolicy.REPROJECT_TO_DECLARED);

        CoordinateReferenceSystem cbmTileCRS = CRS.decode("MapML:CBMTILE");
        ReferencedEnvelope cbmBounds = geographicBounds.transform(cbmTileCRS, true);
        resourceInfo.setNativeBoundingBox(cbmBounds);
        catalog.save(resourceInfo);

        MathTransform transform = CRS.findMathTransform(cbmTileCRS, DefaultGeographicCRS.WGS84, true);
        Position2D expectedViewerLocationWGS84 = new Position2D();
        Position2D projectedBboxCentre = new Position2D(cbmTileCRS, cbmBounds.getCenterX(), cbmBounds.getCenterY());
        transform.transform(projectedBboxCentre, expectedViewerLocationWGS84);

        // Request path with HTML format specifying CBMTILE projection
        String path = "wms?LAYERS=" + MockData.POLYGONS.getLocalPart() + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_HTML_MIME_TYPE + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=MapML:CBMTILE"
                + "&BBOX="
                + cbmBounds.getMinX()
                + "," + cbmBounds.getMinY()
                + "," + cbmBounds.getMaxX()
                + "," + cbmBounds.getMaxY()
                + "&WIDTH=768"
                + "&HEIGHT=387"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION + ":image/png";

        // Get the HTML response and parse it
        Document doc = getAsJSoup(path);

        // Validate the mapml-viewer element
        Element viewer = doc.select("mapml-viewer").first();
        assertNotNull("mapml-viewer element should be present", viewer);
        // Check that the projection attribute is set correctly
        assertEquals("Projection should be set to CBMTILE", "CBMTILE", viewer.attr("projection"));

        String expectedLon = Double.toString(expectedViewerLocationWGS84.getX());
        String expectedLat = Double.toString(expectedViewerLocationWGS84.getY());

        String viewerLat = viewer.attr("lat");
        String viewerLon = viewer.attr("lon");
        assertTrue("Viewer lat should equal centre of bounds of input layer", expectedLat.equalsIgnoreCase(viewerLat));
        assertTrue("Viewer lon should equal centre bounds of input layer", expectedLon.equalsIgnoreCase(viewerLon));
    }

    @Test
    public void testLicenseIsPopulated() throws Exception {
        // set up mapml layer license data
        Catalog catalog = getCatalog();
        ResourceInfo layerMeta =
                catalog.getLayerByName(MockData.BASIC_POLYGONS.getLocalPart()).getResource();

        layerMeta.getMetadata().put(MapMLConstants.LICENSE_TITLE, "Apache-2.0");
        layerMeta.getMetadata().put(MapMLConstants.LICENSE_LINK, "https://opensource.org/license/apache-2-0");

        catalog.save(layerMeta);
        assertTrue(layerMeta.getMetadata().containsKey(MapMLConstants.LICENSE_TITLE));
        assertTrue(layerMeta.getMetadata().containsKey(MapMLConstants.LICENSE_LINK));

        assertTrue(layerMeta
                .getMetadata()
                .get(MapMLConstants.LICENSE_TITLE)
                .toString()
                .equalsIgnoreCase("Apache-2.0"));

        MockRequestResponse requestResponseEnglish = getMockRequestResponse(
                MockData.BASIC_POLYGONS.getPrefix() + ":" + MockData.BASIC_POLYGONS.getLocalPart(),
                null,
                Locale.ENGLISH,
                "EPSG:3857",
                null);

        Mapml mapml = parseMapML(requestResponseEnglish);
        List<Link> licenseLinks = getLinkByRelType(mapml.getHead().getLinks(), RelType.LICENSE);
        assertEquals(1, licenseLinks.size());
        Link licenseLink = licenseLinks.get(0);
        assertEquals("Apache-2.0", licenseLink.getTitle());
        assertEquals("https://opensource.org/license/apache-2-0", licenseLink.getHref());
    }

    @Test
    public void testTransparentParameterInLinks() throws Exception {
        Catalog catalog = getCatalog();
        disableTileCaching(MockData.ROAD_SEGMENTS, catalog);

        String multiExtTrue = MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT + ":" + "true";
        // String multiExtFalse = MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT + ":" + "false";
        String useTilesTrue = MapMLConstants.MAPML_USE_TILES_REP + ":" + "true";
        // String useTilesFalse = MapMLConstants.MAPML_USE_TILES_REP + ":" + "false";
        String useFeaturesTrue = MapMLConstants.MAPML_CREATE_FEATURE_LINKS + ":" + "true";
        // String useFeaturesFalse = MapMLConstants.MAPML_CREATE_FEATURE_LINKS + ":" + "false";

        HashMap<String, String> params = new HashMap<>();
        params.put("version", "1.3.0");
        params.put("layers", MockData.ROAD_SEGMENTS.getLocalPart());
        params.put("styles", "");
        params.put("format", MapMLConstants.MAPML_MIME_TYPE);
        params.put("request", "GetMap");
        params.put("width", "150");
        params.put("height", "150");
        params.put("srs", "EPSG:3857");
        params.put("bbox", "0,0,1,1");
        // default format_options should be multiExtFalse+";"+useTilesFalse+";"+useFeaturesFalse
        // Test default transparency (true)
        MockRequestResponse requestResponse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document doc = dom(
                new ByteArrayInputStream(
                        requestResponse.response.getContentAsString().getBytes()),
                true);

        // default format_options should be multiExtFalse+";"+useTilesFalse+";"+useFeaturesFalse
        // SO the rel will be 'image'
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", doc);
        URL url = new URL(xpath.evaluate("//html:map-link[@rel='image']/@tref", doc));
        HashMap<String, String> vars = parseQuery(url);
        assertEquals("The TRANSPARENT parameter should default to true", "true", vars.get("transparent"));

        // Test with explicit transparency set to false
        params.put("transparent", "false");

        MockRequestResponse requestResponseFalse =
                getMockRequestResponse(MockData.ROAD_SEGMENTS.getLocalPart(), params, null, null, null);

        org.w3c.dom.Document docFalse = dom(
                new ByteArrayInputStream(
                        requestResponseFalse.response.getContentAsString().getBytes()),
                true);

        // default of unspecified format_options should be multiExtFalse+";"+useTilesFalse+";"+useFeaturesFalse
        // SO the rel will be 'image'
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='image'][@tref])", docFalse);
        URL urlFalse = new URL(xpath.evaluate("//html:map-link[@rel='image']/@tref", docFalse));
        HashMap<String, String> varsFalse = parseQuery(urlFalse);
        assertEquals("The TRANSPARENT parameter should be passed as false", "false", varsFalse.get("transparent"));

        assertXpathExists(
                "//html:map-link[@rel='alternate'][@projection][contains(@href,'transparent=false')]", docFalse);

        // Test transparency in rel=tile links
        params.put("format_options", useTilesTrue + ";" + useFeaturesTrue);
        MockRequestResponse tileResponse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document tileDoc = dom(
                new ByteArrayInputStream(
                        tileResponse.response.getContentAsString().getBytes()),
                true);

        // default/unspecified format_options should only be useMultiExtFalse
        // SO the rel will be 'tile'  (because we specified useTilesTrue, useFeaturesTrue)
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='tile'][@tref])", tileDoc);
        assertXpathEvaluatesTo("1", "count(//html:map-extent)", tileDoc);
        // when useFeaturesTrue, the map-link@type attribute should be 'text/mapml'
        assertXpathEvaluatesTo("1", "count(//html:map-link[@rel='tile'][@type='text/mapml'])", tileDoc);
        URL tileUrl = new URL(xpath.evaluate("//html:map-link[@rel='tile']/@tref", tileDoc));
        HashMap<String, String> tileVars = parseQuery(tileUrl);

        // Verify this is a WMS tile-shaped request, not a WMTS GetTile request
        assertEquals("Should be a WMS request", "GetMap", tileVars.get("request"));
        assertEquals(
                "The TRANSPARENT parameter should be passed to WMS tile links", "false", tileVars.get("transparent"));

        // Test multiple layers with multi-extent and transparent=true
        params.clear();
        params.put("version", "1.3.0");
        params.put("layers", MockData.ROAD_SEGMENTS.getLocalPart() + "," + MockData.BUILDINGS.getLocalPart());
        params.put("styles", "");
        params.put("format", MapMLConstants.MAPML_MIME_TYPE);
        params.put("request", "GetMap");
        params.put("width", "150");
        params.put("height", "150");
        params.put("srs", "EPSG:3857");
        params.put("bbox", "0,0,1,1");
        params.put("transparent", "true");

        params.put("format_options", multiExtTrue);

        // Get response for multiple layers with multi-extent
        MockRequestResponse multiExtentResponse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart() + ","
                        + MockData.BUILDINGS.getPrefix() + ":" + MockData.BUILDINGS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document multiExtentDoc = dom(
                new ByteArrayInputStream(
                        multiExtentResponse.response.getContentAsString().getBytes()),
                true);

        // Count the number of image links - should be one per layer
        // We specified two layers, so we should have at least 2 links
        NodeList imageLinks = multiExtentDoc.getElementsByTagNameNS("*", "map-link");
        int imageLinkCount = 0;
        for (int i = 0; i < imageLinks.getLength(); i++) {
            org.w3c.dom.Node node = imageLinks.item(i);
            org.w3c.dom.NamedNodeMap attrs = node.getAttributes();
            org.w3c.dom.Node relAttr = attrs.getNamedItem("rel");
            if (relAttr != null && "image".equals(relAttr.getNodeValue())) {
                imageLinkCount++;
                org.w3c.dom.Node trefAttr = attrs.getNamedItem("tref");
                URL trefUrl = new URL(trefAttr.getNodeValue());
                HashMap<String, String> trefParams = parseQuery(trefUrl);
                assertEquals(
                        "Each extent should have TRANSPARENT=true when transparency is enabled",
                        "true",
                        trefParams.get("transparent"));
            }
        }
        // Verify we have at least 2 image links (one for each layer)
        assertTrue("Should have multiple image links with MULTIEXTENT:true", imageLinkCount >= 2);

        // Test multiple layers with multi-extent and transparent=false
        params.put("transparent", "false");

        MockRequestResponse multiExtentResponseFalse = getMockRequestResponse(
                MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart() + ","
                        + MockData.BUILDINGS.getPrefix() + ":" + MockData.BUILDINGS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document multiExtentDocFalse = dom(
                new ByteArrayInputStream(
                        multiExtentResponseFalse.response.getContentAsString().getBytes()),
                true);

        // Check that each extent has transparent=false
        NodeList imageLinksF = multiExtentDocFalse.getElementsByTagNameNS("*", "map-link");
        int imageLinkCountF = 0;
        for (int i = 0; i < imageLinksF.getLength(); i++) {
            org.w3c.dom.Node node = imageLinksF.item(i);
            org.w3c.dom.NamedNodeMap attrs = node.getAttributes();
            org.w3c.dom.Node relAttr = attrs.getNamedItem("rel");
            if (relAttr != null && "image".equals(relAttr.getNodeValue())) {
                imageLinkCountF++;
                org.w3c.dom.Node trefAttr = attrs.getNamedItem("tref");
                URL trefUrl = new URL(trefAttr.getNodeValue());
                HashMap<String, String> trefParams = parseQuery(trefUrl);
                assertEquals(
                        "Each extent should have TRANSPARENT=false when transparency is disabled",
                        "false",
                        trefParams.get("transparent"));
            }
        }
        // Verify we have at least 2 image links (one for each layer)
        assertTrue("Should have multiple image links with MULTIEXTENT:true", imageLinkCountF >= 2);

        // Test WMS request for raster+vector layers with mapmlfeatures:true to check TRANSPARENT in map-tile src
        params.clear();
        params.put("version", "1.3.0");
        params.put("layers", MockData.WORLD.getLocalPart() + "," + MockData.ROAD_SEGMENTS.getLocalPart());
        params.put("styles", "");
        params.put("format", MapMLConstants.MAPML_MIME_TYPE);
        params.put("request", "GetMap");
        params.put("width", "256");
        params.put("height", "256");
        params.put("srs", "EPSG:3857");
        params.put("bbox", "-20037508,-20037508,20037508,20037508");
        params.put("transparent", "true");
        params.put("format_options", "mapmlfeatures:true;mapmlskipheadstyles:true;mapmlskipattributes:true");

        // Get response for raster layer with features and tiles enabled
        MockRequestResponse rasterFeaturesResponse = getMockRequestResponse(
                MockData.WORLD.getPrefix() + ":" + MockData.WORLD.getLocalPart() + ","
                        + MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document rasterFeaturesDoc = dom(
                new ByteArrayInputStream(
                        rasterFeaturesResponse.response.getContentAsString().getBytes()),
                true);

        // Verify we have a map-tile with a src attribute
        assertXpathEvaluatesTo("1", "count(//html:map-tile[@src])", rasterFeaturesDoc);

        // Get the  URL and check transparent parameter
        URL rasterTileUrl = new URL(xpath.evaluate("//html:map-tile/@src", rasterFeaturesDoc));
        HashMap<String, String> rasterTileParams = parseQuery(rasterTileUrl);
        assertEquals(
                "The TRANSPARENT parameter should be passed as true to the tile src for a raster layer rendered as map-tiles",
                "true",
                rasterTileParams.get("TRANSPARENT"));

        // Now test with transparent=false
        params.put("transparent", "false");

        MockRequestResponse rasterFeaturesFalseResponse = getMockRequestResponse(
                MockData.WORLD.getPrefix() + ":" + MockData.WORLD.getLocalPart() + ","
                        + MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document rasterFeaturesFalseDoc = dom(
                new ByteArrayInputStream(rasterFeaturesFalseResponse
                        .response
                        .getContentAsString()
                        .getBytes()),
                true);

        // Verify we have a map-tile src
        assertXpathEvaluatesTo("1", "count(//html:map-tile[@src])", rasterFeaturesFalseDoc);

        // Get the src URL and check transparent parameter
        URL rasterTileUrlFalse = new URL(xpath.evaluate("//html:map-tile/@src", rasterFeaturesFalseDoc));
        HashMap<String, String> rasterTileParamsFalse = parseQuery(rasterTileUrlFalse);
        assertEquals(
                "The TRANSPARENT parameter should be passed as false to the tile src for a raster layer rendered as map-tiles",
                "false",
                rasterTileParamsFalse.get("TRANSPARENT"));

        // Now test with default transparency
        params.remove("transparent");

        MockRequestResponse rasterFeaturesDefaultResponse = getMockRequestResponse(
                MockData.WORLD.getPrefix() + ":" + MockData.WORLD.getLocalPart() + ","
                        + MockData.ROAD_SEGMENTS.getPrefix() + ":" + MockData.ROAD_SEGMENTS.getLocalPart(),
                params,
                null,
                null,
                null);

        org.w3c.dom.Document rasterFeaturesDefaultDoc = dom(
                new ByteArrayInputStream(rasterFeaturesDefaultResponse
                        .response
                        .getContentAsString()
                        .getBytes()),
                true);

        // Verify we have a map-tile src
        assertXpathEvaluatesTo("1", "count(//html:map-tile[@src])", rasterFeaturesFalseDoc);

        // Get the src URL and check transparent parameter
        URL rasterTileUrlDefault = new URL(xpath.evaluate("//html:map-tile/@src", rasterFeaturesDefaultDoc));
        HashMap<String, String> rasterTileParamsDefault = parseQuery(rasterTileUrlDefault);
        assertEquals(
                "The TRANSPARENT parameter should be set to true by default in the tile src for a raster layer rendered as map-tiles",
                "false",
                rasterTileParamsDefault.get("TRANSPARENT"));
    }

    private void testAlternateBounds(List<Link> alternateLinks, ProjType projType, Envelope bounds, double tolerance) {
        Link osmLink = alternateLinks.stream()
                .filter(l -> l.getProjection().equalsIgnoreCase(projType.value()))
                .findFirst()
                .orElseThrow();
        Map<String, Object> parsedOSM = KvpUtils.parseQueryString(osmLink.getHref());
        assertThat(parsedOSM, hasEntry(equalTo("bbox"), new BboxMatcher(bounds, tolerance)));
    }

    private static Mapml parseMapML(MockRequestResponse requestResponse)
            throws JAXBException, UnsupportedEncodingException {
        MapMLEncoder encoder = new MapMLEncoder();
        StringReader reader = new StringReader(requestResponse.response.getContentAsString());
        Mapml mapmlSingleExtent = null;
        try {
            mapmlSingleExtent = encoder.decode(reader);
        } catch (DataBindingException e) {
            fail("MapML response is not valid XML");
        }
        return mapmlSingleExtent;
    }

    private Document testLayersAndGroupsHTML(PublishedInfo l, Locale locale) throws Exception {
        String layerName;
        String layerLabel;
        LayerInfo lyrInfo = getCatalog().getLayerByName(l.getName());
        LayerGroupInfo lyrGpInfo = getCatalog().getLayerGroupByName(l.getName());
        if (lyrInfo != null) { // layer...
            layerName = lyrInfo.getName();
        } else {
            layerName = lyrGpInfo.getName();
        }
        String path = "wms?LAYERS="
                + layerName
                + "&STYLES=&FORMAT="
                + MapMLConstants.MAPML_HTML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0"
                + "&REQUEST=GetMap"
                + "&SRS=epsg:3857"
                + "&BBOX=-13885038,2870337,-7455049,6338174"
                + "&WIDTH=150"
                + "&HEIGHT=150"
                + "&format_options="
                + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                + ":image/png";
        MockHttpServletRequest request = createRequest(path);
        if (locale != null) {
            request.addPreferredLocale(locale);
        }
        if (lyrInfo != null) { // layer...
            layerLabel = getLabel(lyrInfo, layerName, request);
        } else { // layer group...
            layerLabel = getLabel(lyrGpInfo, layerName, request);
        }
        request.setMethod("GET");
        request.setContent(new byte[] {});
        MockHttpServletResponse response = dispatch(request, "UTF-8");
        String htmlResponse = response.getContentAsString();
        assertNotNull("Html method must return a document", htmlResponse);
        Document doc = Jsoup.parse(htmlResponse);
        Element webmapimport = doc.head().select("script").first();
        assertTrue(
                "HTML document script must use mapml.js module",
                webmapimport.attr("src").matches(".*mapml\\.js"));
        Element map = doc.body().select("mapml-viewer").first();
        Element layer = map.getElementsByTag("map-layer").first();
        assertTrue(
                "Layer must have label equal to title or layer name if no title",
                layer.attr("label").equalsIgnoreCase(layerLabel));
        assertTrue(
                "HTML title and map-layer label attribute should be equal",
                layer.attr("label").equalsIgnoreCase(doc.title()));
        String zoom = doc.select("mapml-viewer").attr("zoom");
        // zoom is calculated based on a display size and the extent of the
        // layer.  In the case of the test layer group "layerGroup", the extent is the
        // maximum extent, so zoom should be 1;
        if (layerName.equalsIgnoreCase("layerGroup")) {
            assertTrue("4".equalsIgnoreCase(zoom));
        } else {
            assertFalse("0".equalsIgnoreCase(zoom));
        }
        return doc;
    }

    @SuppressWarnings("PMD.UnitTestShouldUseTestAnnotation")
    public Mapml testLayersAndGroupsMapML(Object l, Locale locale) throws Exception {

        MockRequestResponse requestResponse =
                getMockRequestResponse(((PublishedInfo) l).getName(), null, locale, "EPSG:3857", null);

        Mapml mapml = mapml(requestResponse.response);

        String layerName = "";
        String layerTitle = "";
        LayerInfo lyrInfo = getCatalog().getLayerByName(((PublishedInfo) l).getName());
        LayerGroupInfo lyrGpInfo = getCatalog().getLayerGroupByName(((PublishedInfo) l).getName());
        if (lyrInfo != null) { // layer...
            layerName = lyrInfo.getName();
            layerTitle = getLabel(lyrInfo, layerName, requestResponse.request);
        } else { // layer group...
            layerName = lyrGpInfo.getName();
            layerTitle = getLabel(lyrGpInfo, layerName, requestResponse.request);
        }
        String result = requestResponse.response.getContentAsString();
        // this tests that the result has had namespaces mapped to minimum possible cruft
        assertTrue(result.contains("<mapml- xmlns=\"http://www.w3.org/1999/xhtml\">"));

        String title = mapml.getHead().getTitle();
        assertTrue("MapML document title must equal layer title", title.equalsIgnoreCase(layerTitle));
        List<Link> links = mapml.getHead().getLinks();
        Link legendLink = null;
        for (Link link : links) {
            if (link.getRel() == RelType.LEGEND) {
                legendLink = link;
                break;
            }
        }
        assertNotNull(legendLink);
        assertTrue("legend link href has http scheme", legendLink.getHref().startsWith("http"));
        BodyContent b = mapml.getBody();
        assertNotNull("mapML method must return MapML body in response", b);
        List<Extent> es = b.getExtents();
        Extent e = es.get(0);
        String checked = e.getChecked();
        assertTrue("extent checked attribute is always checked", checked.equalsIgnoreCase("checked"));

        String hidden = e.getHidden();
        assertTrue("single extent is always hidden", hidden.equalsIgnoreCase("hidden"));

        String label = e.getLabel();
        assertNull(label);

        String projType = e.getUnits();
        assertEquals(ProjType.OSMTILE.value(), projType);

        List<MapMLElement> lo = e.getInputOrDatalistOrLink();
        for (MapMLElement o : lo) {
            if (o instanceof Link link) {
                assertNull("map-extent/map-link@href unexpected.", link.getHref());
                assertNotNull("map-extent/map-link@href must not be null/empty", link.getTref());
                assertFalse(
                        "map-extent/map-link@href must not be null/empty",
                        link.getTref().isEmpty());
                assertTrue(
                        "link rel for this layer group must bel image, query or tile",
                        (link.getRel() == RelType.IMAGE
                                || link.getRel() == RelType.QUERY
                                || link.getRel() == RelType.TILE));
                // lots of stuff that is better covered by validation.
            } else if (o instanceof Input input) {
                assertTrue(
                        "inputs must be of type zoom, location, width or height",
                        input.getType() == InputType.ZOOM
                                || input.getType() == InputType.LOCATION
                                || input.getType() == InputType.WIDTH
                                || input.getType() == InputType.HEIGHT);
                if (input.getType() == InputType.LOCATION && input.getAxis() == AxisType.EASTING) {
                    assertEquals(-2E7, Double.parseDouble(input.getMin()), 1E6);
                } else if (input.getType() == InputType.LOCATION && input.getAxis() == AxisType.NORTHING) {
                    assertEquals(-2.3E7, Double.parseDouble(input.getMin()), 3E6);
                    assertEquals(2.3E7, Double.parseDouble(input.getMax()), 3E6);
                }
            } else {
                fail("Unrecognized test object type:" + o.getClass().getTypeName());
            }
        }
        return mapml;
    }

    private MockRequestResponse getMockRequestResponse(String name, Map kvp, Locale locale, String srs, String styles)
            throws Exception {
        return getMockRequestResponse(name, kvp, locale, srs, styles, false, false);
    }

    private MockRequestResponse getMockRequestResponse(
            String name, Map kvp, Locale locale, String srs, String styles, Boolean useFeatures, Boolean useTiles)
            throws Exception {
        return getMockRequestResponse(
                name,
                kvp,
                locale,
                srs,
                styles,
                new ReferencedEnvelope(0, 1, 0, 1, DefaultGeographicCRS.WGS84),
                useFeatures,
                useTiles);
    }

    private MockRequestResponse getMockRequestResponse(
            String name,
            Map kvp,
            Locale locale,
            String srs,
            String styles,
            ReferencedEnvelope bounds,
            Boolean useFeatures,
            Boolean useTiles)
            throws Exception {
        String path = null;
        MockHttpServletRequest request = null;
        if (kvp != null) {
            path = "wms";
            request = createRequest(path, kvp);
        } else {
            path = "wms?LAYERS="
                    + name
                    + "&STYLES="
                    + (styles != null ? styles : "")
                    + "&FORMAT="
                    + MapMLConstants.MAPML_MIME_TYPE
                    + "&SERVICE=WMS&VERSION=1.3.0"
                    + "&REQUEST=GetMap"
                    + "&SRS="
                    + srs
                    + "&BBOX="
                    + testBounds(srs, bounds)
                    + "&WIDTH=150"
                    + "&HEIGHT=150"
                    + "&format_options="
                    + MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION
                    + ":image/png;"
                    + (useTiles ? (MapMLConstants.MAPML_USE_TILES_REP + ":true;") : "")
                    + (useFeatures ? MapMLConstants.MAPML_CREATE_FEATURE_LINKS + ":true" : "");
            request = createRequest(path);
        }

        if (locale != null) {
            request.addPreferredLocale(locale);
        }
        request.setMethod("GET");
        request.setContent(new byte[] {});
        MockHttpServletResponse response = dispatch(request, "UTF-8");
        MockRequestResponse result = new MockRequestResponse(request, response);
        return result;
    }

    private String testBounds(String srs, ReferencedEnvelope bounds) throws FactoryException, TransformException {
        try {
            CoordinateReferenceSystem crs = CRS.decode(srs);
            ReferencedEnvelope re = bounds.transform(crs, true);
            return re.getMinX() + "," + re.getMinY() + "," + re.getMaxX() + "," + re.getMaxY();
        } catch (Exception e) {
            // some test use non existing projections, so we just return a default value
            return "0,0,1,1";
        }
    }

    private static class MockRequestResponse {
        public final MockHttpServletRequest request;
        public final MockHttpServletResponse response;

        public MockRequestResponse(MockHttpServletRequest request, MockHttpServletResponse response) {
            this.request = request;
            this.response = response;
        }
    }

    /**
     * Get the potentially localized label string for a layer or layer group
     *
     * @param p LayerInfo or LayerGroupInfo object
     * @param def default label string, usually pass in the layer name
     * @param request the localized servlet request
     * @return the potentially localized label string for a layer or layer group
     */
    String getLabel(PublishedInfo p, String def, HttpServletRequest request) {
        if (p instanceof LayerGroupInfo li) {
            if (li.getInternationalTitle() != null
                    && li.getInternationalTitle().toString(request.getLocale()) != null) {
                // use international title per request or default locale
                return li.getInternationalTitle().toString(request.getLocale());
            } else if (li.getTitle() != null && !li.getTitle().trim().isEmpty()) {
                return li.getTitle().trim();
            } else {
                return li.getName().trim().isEmpty() ? def : li.getName().trim();
            }
        } else {
            LayerInfo li = (LayerInfo) p;
            if (li.getInternationalTitle() != null
                    && li.getInternationalTitle().toString(request.getLocale()) != null) {
                // use international title per request or default locale
                return li.getInternationalTitle().toString(request.getLocale());
            } else if (li.getTitle() != null && !li.getTitle().trim().isEmpty()) {
                return li.getTitle().trim();
            } else {
                return li.getName().trim().isEmpty() ? def : li.getName().trim();
            }
        }
    }

    private HashMap<String, String> parseQuery(URL url) {
        String[] variableValues = url.getQuery().split("&");
        HashMap<String, String> vars = new HashMap<>(variableValues.length);
        // int i = variableValues.length;
        for (String variableValue : variableValues) {
            String[] varValue = variableValue.split("=");
            vars.put(varValue[0], varValue.length == 2 ? varValue[1] : "");
        }
        return vars;
    }

    public static class BboxMatcher extends BaseMatcher<Object> {

        Envelope expected;
        double tolerance;

        public BboxMatcher(Envelope expected, double tolerance) {
            this.expected = expected;
            this.tolerance = tolerance;
        }

        @Override
        public boolean matches(Object s) {
            try {
                Envelope parsed = (Envelope) new BBoxKvpParser().parse((String) s);
                return Math.abs(parsed.getMinX() - expected.getMinX()) < tolerance
                        && Math.abs(parsed.getMinY() - expected.getMinY()) < tolerance
                        && Math.abs(parsed.getMaxX() - expected.getMaxX()) < tolerance
                        && Math.abs(parsed.getMaxY() - expected.getMaxY()) < tolerance;
            } catch (Exception e) {
                return false;
            }
        }

        @Override
        public void describeTo(Description description) {
            description.appendText("Bounds matches " + expected + " with tolerance " + tolerance);
        }
    }

    @Test
    public void testMapMLWMSVerboseSettingPrettyPrint() throws Exception {
        // Test that WMS GetMap MapML output is pretty-printed when global verbose setting is true
        GeoServer gs = getGeoServer();
        GeoServerInfo info = gs.getGlobal();
        info.getSettings().setVerbose(true);
        gs.save(info);

        String layerId = getLayerId(MockData.BASIC_POLYGONS);
        MockRequestResponse requestResponse = getMockRequestResponse(layerId, null, null, "EPSG:4326", null);

        String response = requestResponse.response.getContentAsString();

        // Check for pretty-printing indicators
        assertTrue("WMS MapML response should contain newlines for pretty-printing", response.contains("\n"));
        assertTrue("WMS MapML response should contain indentation spaces", response.contains("  <"));

        // Verify XML structure is preserved
        org.w3c.dom.Document doc = dom(new ByteArrayInputStream(response.getBytes()), true);
        assertEquals("mapml-", doc.getDocumentElement().getNodeName());

        // reset to default
        info.getSettings().setVerbose(false);
        gs.save(info);
    }

    @Test
    public void testMapMLWMSVerboseSettingDenseOutput() throws Exception {
        // Test that WMS GetMap MapML output is dense when global verbose setting is false
        GeoServer gs = getGeoServer();
        GeoServerInfo info = gs.getGlobal();
        info.getSettings().setVerbose(false);
        gs.save(info);

        String layerId = getLayerId(MockData.BASIC_POLYGONS);
        MockRequestResponse requestResponse = getMockRequestResponse(layerId, null, null, "EPSG:4326", null);

        String response = requestResponse.response.getContentAsString();

        // Check that output is more compact (minimal indentation)
        assertFalse(
                "Dense WMS MapML output should have minimal indentation spaces",
                response.contains("  <") && response.contains("    <"));

        // Verify XML structure is still valid
        org.w3c.dom.Document doc = dom(new ByteArrayInputStream(response.getBytes()), true);
        assertEquals("mapml-", doc.getDocumentElement().getNodeName());

        // reset to default not necessary - default is false
    }

    @Test
    public void testMapMLGetFeatureInfoVerboseSettingPrettyPrint() throws Exception {
        // Test that WMS GetFeatureInfo MapML output is pretty-printed when global verbose setting is true
        GeoServer gs = getGeoServer();
        GeoServerInfo info = gs.getGlobal();
        info.getSettings().setVerbose(true);
        gs.save(info);

        String response = getAsString("wms?LAYERS=" + getLayerId(MockData.FORESTS) + "&STYLES=&FORMAT=image%2Fpng"
                + "&SERVICE=WMS&VERSION=1.1.1&REQUEST=GetFeatureInfo&SRS=EPSG%3A4326&BBOX=-0.002,-0.002,0.002,0.002"
                + "&WIDTH=20&HEIGHT=20&INFO_FORMAT=text/mapml&QUERY_LAYERS=" + getLayerId(MockData.FORESTS)
                + "&X=10&Y=10");

        // Check for pretty-printing indicators
        assertTrue(
                "GetFeatureInfo MapML response should contain newlines for pretty-printing", response.contains("\n"));
        assertTrue("GetFeatureInfo MapML response should contain indentation spaces", response.contains("  "));

        // Verify XML structure is preserved
        org.w3c.dom.Document doc = dom(new ByteArrayInputStream(response.getBytes()), true);
        assertEquals("mapml-", doc.getDocumentElement().getNodeName());

        // reset to default
        info.getSettings().setVerbose(false);
        gs.save(info);
    }

    @Test
    public void testMapMLGetFeatureInfoVerboseSettingDenseOutput() throws Exception {
        // Test that WMS GetFeatureInfo MapML output is dense when global verbose setting is false
        GeoServer gs = getGeoServer();
        GeoServerInfo info = gs.getGlobal();
        info.getSettings().setVerbose(false);
        gs.save(info);

        String response = getAsString("wms?LAYERS=" + getLayerId(MockData.FORESTS) + "&STYLES=&FORMAT=image%2Fpng"
                + "&SERVICE=WMS&VERSION=1.1.1&REQUEST=GetFeatureInfo&SRS=EPSG%3A4326&BBOX=-0.002,-0.002,0.002,0.002"
                + "&WIDTH=20&HEIGHT=20&INFO_FORMAT=text/mapml&QUERY_LAYERS=" + getLayerId(MockData.FORESTS)
                + "&X=10&Y=10");

        // Check that output is more compact (minimal indentation)
        assertFalse(
                "Dense GetFeatureInfo MapML output should have minimal indentation spaces",
                response.contains("  <") && response.contains("    <"));

        // Verify XML structure is still valid
        org.w3c.dom.Document doc = dom(new ByteArrayInputStream(response.getBytes()), true);
        assertEquals("mapml-", doc.getDocumentElement().getNodeName());

        // reset to default not necessary - default is false
    }

    private static String htmlPath(String layers, String formatOptions) {
        return "wms?LAYERS=" + layers + "&STYLES=&FORMAT=" + MapMLConstants.MAPML_HTML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&SRS=MapML:WGS84"
                + "&BBOX=-180,-90,180,90&WIDTH=300&HEIGHT=150"
                + (formatOptions == null ? "" : "&format_options=" + formatOptions);
    }

    private static String viewerScript(Document doc) {
        return doc.head().select("script").first().attr("src");
    }

    @Test
    public void testHTMLViewer() throws Exception {
        String polygons = MockData.POLYGONS.getLocalPart();
        assertThat(viewerScript(getAsJSoup(htmlPath(polygons, null))), endsWith("/mapml/viewer/widget/mapml.js"));
        assertThat(
                viewerScript(getAsJSoup(htmlPath(polygons, "mapmlviewer:openlayers"))),
                endsWith("/mapml/viewer/widget/mapml-openlayers/mapml.js"));
        assertThat(
                viewerScript(getAsJSoup(htmlPath(polygons, "MAPMLVIEWER:MapLibre"))),
                endsWith("/mapml/viewer/widget/mapml-maplibre/mapml.js"));
        // an invalid value falls back to the default
        assertThat(
                viewerScript(getAsJSoup(htmlPath(polygons, "mapmlviewer:googlemaps"))),
                endsWith("/mapml/viewer/widget/mapml.js"));
    }

    @Test
    public void testHTMLOptionsDefaultToLayerThenGlobal() throws Exception {
        Catalog cat = getCatalog();
        GeoServerInfo global = getGeoServer().getGlobal();
        global.getSettings().getMetadata().put(MapMLConstants.MAPML_VIEWER, "maplibre");
        getGeoServer().save(global);
        LayerInfo li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
        li.getResource().getMetadata().put(MapMLConstants.MAPML_VIEWER, "openlayers");
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, true);
        cat.save(li);
        try {
            String polygons = MockData.POLYGONS.getLocalPart();
            Document doc = getAsJSoup(htmlPath(polygons, null));
            assertThat(viewerScript(doc), endsWith("/mapml-openlayers/mapml.js"));
            assertThat(doc.select("map-layer").attr("src"), containsString("mapmlusefeatures%3Atrue"));
            // the request wins
            doc = getAsJSoup(htmlPath(polygons, "mapmlviewer:leaflet;mapmlusefeatures:false"));
            assertThat(viewerScript(doc), endsWith("/widget/mapml.js"));
            assertThat(doc.select("map-layer").attr("src"), containsString("mapmlusefeatures%3Afalse"));
            // multi-layer requests use the global settings
            doc = getAsJSoup(htmlPath(polygons + "," + MockData.LINES.getLocalPart(), null));
            assertThat(viewerScript(doc), endsWith("/mapml-maplibre/mapml.js"));
            assertThat(doc.select("map-layer").attr("src"), containsString("mapmlusefeatures%3Afalse"));
        } finally {
            global = getGeoServer().getGlobal();
            global.getSettings().getMetadata().remove(MapMLConstants.MAPML_VIEWER);
            getGeoServer().save(global);
            li = cat.getLayerByName(MockData.POLYGONS.getLocalPart());
            li.getResource().getMetadata().remove(MapMLConstants.MAPML_VIEWER);
            cat.save(li);
        }
    }

    @Test
    public void testHTMLInlineContent() throws Exception {
        String layers = MockData.POLYGONS.getLocalPart() + "," + MockData.LINES.getLocalPart();
        String options = "mapmlusemultiextents:true";
        Document remote = getAsJSoup(htmlPath(layers, options));
        Document inline = getAsJSoup(htmlPath(layers, options + ";mapmlcontent:inline"));

        Element remoteLayer = remote.selectFirst("mapml-viewer > map-layer");
        Element inlineLayer = inline.selectFirst("mapml-viewer > map-layer");
        assertFalse(inlineLayer.hasAttr("src"));
        assertTrue(inlineLayer.hasAttr("checked"));
        assertEquals(remoteLayer.attr("label"), inlineLayer.attr("label"));
        // the remote MapML is requested at the requested size
        Map<String, Object> srcParams = KvpUtils.parseQueryString(remoteLayer.attr("src"));
        assertThat(srcParams, hasEntry("WIDTH", "300"));
        assertThat(srcParams, hasEntry("HEIGHT", "150"));
        assertThat(inlineLayer.outerHtml(), not(containsString("xmlns")));
        assertNull(inlineLayer.selectFirst("map-base, map-head, map-body, map-meta[charset], map-meta[http-equiv]"));
        // the HTML parser nests the content as the XML parser nests the remote document
        String src = remoteLayer.attr("src");
        Document mapml =
                Jsoup.parse(getAsString(src.substring(src.indexOf("wms?"))), "", org.jsoup.parser.Parser.xmlParser());
        assertEquals(2, inlineLayer.select("> map-extent").size());
        assertEquals(
                mapml.select("map-extent").size(),
                inlineLayer.select("> map-extent").size());
        assertEquals(
                mapml.select("map-extent > map-input").size(),
                inlineLayer.select("> map-extent > map-input").size());
        assertEquals(links(mapml), links(inlineLayer));
        assertEquals(
                mapml.select("map-meta[name]").eachAttr("content"),
                inlineLayer.select("> map-meta[name]").eachAttr("content"));
    }

    private static List<String> links(Element element) {
        return element.select("map-link").stream()
                .map(l -> l.attr("rel") + " " + l.attr("tref") + l.attr("href"))
                .sorted()
                .collect(Collectors.toList());
    }
}
