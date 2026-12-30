/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import javax.xml.namespace.QName;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.ResourceInfo;
import org.geoserver.data.test.MockData;
import org.geoserver.data.test.SystemTestData;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.jsoup.select.Elements;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/** The MapML HTML preview of a layer named for its language, e.g. Lakes-fr, offers its parallel layers. */
public class MapMLLanguageAlternatesTest extends MapMLTestSupport {

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        Catalog catalog = getCatalog();
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-en", "Lakes");
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-fr", "Lacs");
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-fr-CA", "Lacs (Canada)");
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-zh-Hant", "湖泊");
        // not alternates: disabled, not named for a language, in another workspace
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-de", "Seen");
        LayerInfo disabled = catalog.getLayerByName("cite:Lakes-de");
        disabled.setEnabled(false);
        catalog.save(disabled);
        addLakes(testData, catalog, MockData.CITE_PREFIX, MockData.CITE_URI, "Lakes-legacy", "Old lakes");
        addLakes(testData, catalog, MockData.SF_PREFIX, MockData.SF_URI, "Lakes-es", "Lagos");
    }

    private static void addLakes(
            SystemTestData testData, Catalog catalog, String prefix, String uri, String name, String title)
            throws Exception {
        testData.addVectorLayer(
                new QName(uri, name, prefix), new HashMap<>(), "Lakes.properties", MockData.class, catalog);
        ResourceInfo resource = catalog.getLayerByName(prefix + ":" + name).getResource();
        resource.setTitle(title);
        catalog.save(resource);
    }

    private static String htmlPath(String service, String layer, String extra) {
        return htmlPath(service, layer, 150, 150, extra);
    }

    private static String htmlPath(String service, String layer, int width, int height, String extra) {
        return service + "?LAYERS=" + layer + "&FORMAT=" + MapMLConstants.MAPML_HTML_MIME_TYPE
                + "&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&SRS=MapML:WGS84"
                + "&BBOX=-180,-90,180,90&WIDTH=" + width + "&HEIGHT=" + height + extra;
    }

    /** The HTML page, decoded as its meta charset says */
    private Document getHTML(String path) throws Exception {
        MockHttpServletResponse response = getAsServletResponse(path);
        assertEquals(200, response.getStatus());
        return Jsoup.parse(new String(response.getContentAsByteArray(), StandardCharsets.UTF_8));
    }

    /** Fetches a map-layer's src, which must be a MapML document, and returns it */
    private Document fetch(Element layer) throws Exception {
        String src = layer.attr("src");
        MockHttpServletResponse response = getAsServletResponse(src.substring(src.indexOf("/geoserver/") + 11));
        assertEquals(src, 200, response.getStatus());
        assertEquals(src, MapMLConstants.MAPML_MIME_TYPE, response.getContentType());
        String content = new String(response.getContentAsByteArray(), StandardCharsets.UTF_8);
        Document mapml = Jsoup.parse(content, "", Parser.xmlParser());
        assertNull(content, mapml.selectFirst("ServiceExceptionReport, ServiceException"));
        return mapml;
    }

    private static String param(String src, String name) {
        for (String kvp : src.substring(src.indexOf('?') + 1).split("&")) {
            String[] pair = kvp.split("=", 2);
            if (pair[0].equalsIgnoreCase(name)) return URLDecoder.decode(pair[1], StandardCharsets.UTF_8);
        }
        return null;
    }

    @Test
    public void testAlternatesOfLocalizedLayer() throws Exception {
        String cql = "&CQL_FILTER=NAME%3D%27Blue%20Lake%27";
        Document doc = getHTML(htmlPath("wms", "cite:Lakes-fr", "&STYLES=Lakes" + cql));
        Elements layers = doc.select("mapml-viewer > map-layer");
        assertEquals(List.of("fr", "en", "fr-CA", "zh-Hant"), layers.eachAttr("srclang"));
        assertEquals(List.of("Lacs", "Lakes", "Lacs (Canada)", "湖泊"), layers.eachAttr("label"));
        for (Element layer : layers) {
            assertTrue(layer.hasAttr("checked"));
        }
        // the current layer's request is unchanged
        assertEquals("Lakes", param(layers.get(0).attr("src"), "STYLES"));

        for (Element alternate : layers.subList(1, layers.size())) {
            String src = alternate.attr("src");
            assertThat(src, startsWith("http://localhost:8080/geoserver/wms?"));
            // the alternate's own default style, the current layer's filter
            assertEquals("", param(src, "STYLES"));
            assertEquals("NAME='Blue Lake'", param(src, "CQL_FILTER"));
            assertEquals(param(layers.get(0).attr("src"), "format_options"), param(src, "format_options"));
            // the link works, and is to the alternate layer
            assertEquals(
                    alternate.attr("label"),
                    fetch(alternate).selectFirst("map-head > map-title").text());
        }
    }

    @Test
    public void testAlternatesOfRectangularRequest() throws Exception {
        Document doc = getHTML(htmlPath("wms", "cite:Lakes-fr", 300, 150, "&STYLES="));
        Elements layers = doc.select("mapml-viewer > map-layer");
        assertEquals(4, layers.size());
        String bbox = param(layers.get(0).attr("src"), "BBOX");
        // the current layer and its alternates are requested at the requested size, for the same bounds
        for (Element layer : layers) {
            String src = layer.attr("src");
            assertEquals(src, "300", param(src, "WIDTH"));
            assertEquals(src, "150", param(src, "HEIGHT"));
            assertEquals(src, bbox, param(src, "BBOX"));
        }
    }

    @Test
    public void testAlternatesInWorkspaceService() throws Exception {
        Document doc = getHTML(htmlPath("cite/wms", "Lakes-en", "&STYLES="));
        Elements layers = doc.select("mapml-viewer > map-layer");
        assertEquals(List.of("en", "fr", "fr-CA", "zh-Hant"), layers.eachAttr("srclang"));
        for (Element alternate : layers.subList(1, layers.size())) {
            assertThat(alternate.attr("src"), startsWith("http://localhost:8080/geoserver/cite/wms?"));
            assertEquals(
                    alternate.attr("label"),
                    fetch(alternate).selectFirst("map-head > map-title").text());
        }
    }

    @Test
    public void testLanguageTagOfSeveralSubtags() throws Exception {
        Document doc = getHTML(htmlPath("wms", "cite:Lakes-fr-CA", "&STYLES="));
        // Lakes and fr-CA, not Lakes-fr and Catalan
        assertEquals(
                List.of("fr-CA", "en", "fr", "zh-Hant"),
                doc.select("mapml-viewer > map-layer").eachAttr("srclang"));
    }

    @Test
    public void testNoAlternates() throws Exception {
        // the un-suffixed layer is no alternate, and has none
        for (String layer : List.of("cite:Lakes", "cite:Lakes-legacy", "sf:Lakes-es", "cite:Lakes-fr,cite:Lakes-en")) {
            Document doc = getHTML(htmlPath("wms", layer, "&STYLES="));
            Elements layers = doc.select("mapml-viewer > map-layer");
            assertEquals(layer, 1, layers.size());
            assertFalse(layer, layers.first().hasAttr("srclang"));
            assertThat(layer, layers.first().attr("src"), not(containsString("Lakes-de")));
        }
    }

    @Test
    public void testInlineLayerHasLang() throws Exception {
        Document doc = getHTML(htmlPath("wms", "cite:Lakes-fr", "&STYLES=&format_options=mapmlcontent:inline"));
        Elements layers = doc.select("mapml-viewer > map-layer");
        assertEquals(4, layers.size());
        Element inline = layers.first();
        assertFalse(inline.hasAttr("src"));
        assertFalse(inline.hasAttr("srclang"));
        assertEquals("fr", inline.attr("lang"));
        // the alternates are remote, whatever the content option
        assertEquals(
                List.of("en", "fr-CA", "zh-Hant"),
                layers.subList(1, 4).stream().map(l -> l.attr("srclang")).toList());
        assertTrue(layers.subList(1, 4).stream().allMatch(l -> l.hasAttr("src")));
    }

    @Test
    public void testLanguageTag() {
        assertEquals("fr", MapMLLanguageAlternates.languageTag("FR"));
        assertEquals("fr-CA", MapMLLanguageAlternates.languageTag("fr-ca"));
        assertEquals("zh-Hant-TW", MapMLLanguageAlternates.languageTag("zh-hant-tw"));
        assertEquals("es-419", MapMLLanguageAlternates.languageTag("es-419"));
        assertEquals("fil", MapMLLanguageAlternates.languageTag("fil"));
        assertNull(MapMLLanguageAlternates.languageTag("legacy"));
        assertNull(MapMLLanguageAlternates.languageTag("roads-fr"));
        assertNull(MapMLLanguageAlternates.languageTag("fr-"));
    }
}
