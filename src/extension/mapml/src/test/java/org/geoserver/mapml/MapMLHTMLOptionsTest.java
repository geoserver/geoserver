/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import static org.geoserver.mapml.MapMLConstants.MAPML_CONTENT;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_FEATURES;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES;
import static org.geoserver.mapml.MapMLConstants.MAPML_VIEWER;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.geoserver.catalog.MetadataMap;
import org.geoserver.mapml.MapMLHTMLOptions.Content;
import org.geoserver.mapml.MapMLHTMLOptions.Viewer;
import org.geoserver.mapml.xml.Base;
import org.geoserver.mapml.xml.BodyContent;
import org.geoserver.mapml.xml.Extent;
import org.geoserver.mapml.xml.HeadContent;
import org.geoserver.mapml.xml.Input;
import org.geoserver.mapml.xml.InputType;
import org.geoserver.mapml.xml.Link;
import org.geoserver.mapml.xml.Mapml;
import org.geoserver.mapml.xml.Meta;
import org.geoserver.mapml.xml.RelType;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.junit.Test;

public class MapMLHTMLOptionsTest {

    @Test
    public void testRequestThenLayerThenGlobalThenBuiltIn() {
        MetadataMap layer = new MetadataMap();
        layer.put(MAPML_VIEWER, "openlayers");
        layer.put(MAPML_USE_TILES, Boolean.TRUE);
        MetadataMap global = new MetadataMap();
        global.put(MAPML_VIEWER, "maplibre");
        global.put(MAPML_CONTENT, "inline");
        global.put(MAPML_USE_FEATURES, "true");

        MapMLHTMLOptions options = MapMLHTMLOptions.resolve(Map.of("MAPMLVIEWER", "Leaflet"), layer, global);
        assertEquals(Viewer.LEAFLET, options.getViewer());
        assertEquals(Content.INLINE, options.getContent());
        assertTrue(options.isUseTiles());
        assertTrue(options.isUseFeatures());
        assertFalse(options.isUseMultiExtents());

        options = MapMLHTMLOptions.defaults(layer, global);
        assertEquals(Viewer.OPENLAYERS, options.getViewer());

        // multi-layer requests have no layer settings
        options = MapMLHTMLOptions.defaults(null, global);
        assertEquals(Viewer.MAPLIBRE, options.getViewer());
        assertFalse(options.isUseTiles());

        options = MapMLHTMLOptions.defaults(null, null);
        assertEquals(Viewer.LEAFLET, options.getViewer());
        assertEquals(Content.REMOTE, options.getContent());
    }

    @Test
    public void testInvalidValuesFallBack() {
        MetadataMap layer = new MetadataMap();
        layer.put(MAPML_VIEWER, "openlayers");
        MapMLHTMLOptions options = MapMLHTMLOptions.resolve(
                Map.of("mapmlviewer", "googlemaps", "mapmlcontent", "both", "mapmlusetiles", "yes"), layer, null);
        assertEquals(Viewer.OPENLAYERS, options.getViewer());
        assertEquals(Content.REMOTE, options.getContent());
        assertFalse(options.isUseTiles());
    }

    @Test
    public void testSeedFromGlobalKeepsLayerValues() {
        MetadataMap layer = new MetadataMap();
        layer.put(MAPML_USE_TILES, Boolean.FALSE);
        MetadataMap global = new MetadataMap();
        global.put(MAPML_VIEWER, "maplibre");
        global.put(MAPML_USE_TILES, Boolean.TRUE);
        MapMLHTMLOptions.seedFromGlobal(layer, global);
        assertEquals("maplibre", layer.get(MAPML_VIEWER));
        assertEquals("remote", layer.get(MAPML_CONTENT));
        assertEquals(Boolean.FALSE, layer.get(MAPML_USE_TILES));
        assertEquals(Boolean.FALSE, layer.get(MAPML_USE_FEATURES));
    }

    @Test
    public void testAreMapMLFormatOptions() {
        assertTrue(MapMLHTMLOptions.areMapMLFormatOptions(Set.of("MAPMLVIEWER", "mapmlcontent", "mapmlusetiles")));
        assertFalse(MapMLHTMLOptions.areMapMLFormatOptions(Set.of("mapmlviewer", "dpi")));
    }

    @Test
    public void testEncodeAsLayer() throws Exception {
        Mapml mapml = new Mapml();
        HeadContent head = new HeadContent();
        head.setTitle("Lakes & Ponds");
        Base base = new Base();
        base.setHref("http://localhost/wms");
        head.setBase(base);
        Meta charset = new Meta();
        charset.setCharset("utf-8");
        head.getMetas().add(charset);
        Meta projection = new Meta();
        projection.setName("projection");
        projection.setContent("OSMTILE");
        head.getMetas().add(projection);
        mapml.setHead(head);
        BodyContent body = new BodyContent();
        Extent extent = new Extent();
        Input zoom = new Input();
        zoom.setName("z");
        zoom.setType(InputType.ZOOM);
        extent.getInputOrDatalistOrLink().add(zoom);
        Link link = new Link();
        link.setRel(RelType.IMAGE);
        link.setTref("http://localhost/wms?a=1&b={z}");
        extent.getInputOrDatalistOrLink().add(link);
        body.setExtents(java.util.List.of(extent));
        mapml.setBody(body);

        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("label", "Lakes \"and\" Ponds");
        attributes.put("checked", "");
        String layer = new MapMLEncoder().encodeAsLayer(mapml, attributes, true);

        assertThat(layer, not(containsString("/>")));
        assertThat(layer, not(containsString("xmlns")));
        assertThat(layer, not(containsString("map-head")));
        assertThat(layer, not(containsString("map-body")));
        assertThat(layer, not(containsString("map-base")));
        assertThat(layer, not(containsString("charset")));
        // the HTML parser nests the elements as the XML parser would
        Element parsed = Jsoup.parseBodyFragment(layer).body().child(0);
        assertEquals("map-layer", parsed.tagName());
        assertEquals("Lakes \"and\" Ponds", parsed.attr("label"));
        assertTrue(parsed.hasAttr("checked"));
        assertEquals("Lakes & Ponds", parsed.selectFirst("> map-title").text());
        assertEquals(
                "OSMTILE", parsed.selectFirst("> map-meta[name=projection]").attr("content"));
        Element parsedExtent = parsed.selectFirst("> map-extent");
        assertEquals(0, parsedExtent.selectFirst("> map-input").childrenSize());
        assertEquals(
                "http://localhost/wms?a=1&b={z}",
                parsedExtent.selectFirst("> map-link").attr("tref"));
    }
}
