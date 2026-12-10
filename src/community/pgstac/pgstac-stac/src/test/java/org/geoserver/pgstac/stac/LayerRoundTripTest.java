/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.stac;

import static org.custommonkey.xmlunit.XMLAssert.assertXpathExists;
import static org.custommonkey.xmlunit.XMLAssert.assertXpathNotExists;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import org.custommonkey.xmlunit.XMLUnit;
import org.geoserver.pgstac.PgStacFacade;
import org.geoserver.pgstac.PgStacServiceInfo;
import org.geoserver.pgstac.PgStacServiceInfo.ServiceLevel;
import org.geoserver.pgstac.StacDocument;
import org.geoserver.pgstac.TestCollection;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Document;

/** Follows a collection from the STAC transactions to the REST layer publishing and the WMS maps, then back. */
public class LayerRoundTripTest extends PgStacApiTestSupport {

    private static final String WORKSPACE = "pgstac";

    private static final String JSON = "application/json";

    private static final String LAYER = """
            {"workspace": "pgstac", "layer": "%s"}""";

    private static final String CAPABILITIES = "wms?service=WMS&version=1.1.1&request=GetCapabilities";

    // inside the test image, styles left to the layer default
    private static final String GET_MAP = "wms?service=WMS&version=1.1.1&request=GetMap&layers=%s&styles="
            + "&srs=EPSG:4326&bbox=146.6,-44.4,147.9,-43.1&width=64&height=64&format=image/png&time=%s";

    private static final int WHITE = 0xFFFFFFFF;

    @Override
    protected void configure(PgStacServiceInfo info) {
        info.setServiceLevel(ServiceLevel.TRANSACTIONAL);
    }

    @Override
    protected void loadData(PgStacFacade facade) throws Exception {
        TestCollection.create("taz", getDataDirectory(), facade);
        TestCollection.create("scoped", getDataDirectory(), facade);
        TestCollection.addWorkspace(getCatalog(), WORKSPACE);
        TestCollection.addWorkspace(getCatalog(), "other");
    }

    @Before
    public void admin() {
        loginAsAdmin();
    }

    @After
    public void cleanUp() {
        logout();
    }

    @Test
    public void testRoundTrip() throws Exception {
        publish("taz", "taz-rgb");
        String time = timeExtent(getAsDOM(CAPABILITIES), "pgstac:taz-rgb");
        assertThat(time, allOf(containsString("2024-01-01"), containsString("2024-02-01")));
        assertNotEquals(WHITE, center(map("pgstac:taz-rgb", "2024-01-01")));
        // no item at that time, refused by the WMS
        MockHttpServletResponse none = getAsServletResponse(GET_MAP.formatted("pgstac:taz-rgb", "2023-01-01"));
        assertThat(none.getContentType(), startsWith("application/vnd.ogc.se_xml"));

        // a new item shows up in the layer, no harvesting step; read from its href, as the STAC API does not return
        // the _geoserver location of the item copied
        String granule = getDataDirectory().get("granules/tazbm.tiff").file().getAbsolutePath();
        String item = JsonPath.parse(getAsString("ogc/stac/v1/collections/taz/items/taz-2024-01"))
                .set("id", "taz-2024-03")
                .set("properties.datetime", "2024-03-01T00:00:00Z")
                .set("assets.data.href", granule)
                .set("links", List.of())
                // added with the links of the published layer
                .delete("stac_extensions")
                .jsonString();
        assertStatus(201, postAsServletResponse("ogc/stac/v1/collections/taz/items", item, JSON));
        assertThat(timeExtent(getAsDOM(CAPABILITIES), "pgstac:taz-rgb"), containsString("2024-03-01"));
        assertNotEquals(WHITE, center(map("pgstac:taz-rgb", "2024-03-01")));

        // linked from the STAC API, the item at its own time
        DocumentContext collection = getAsJSONPath("ogc/stac/v1/collections/taz", 200);
        assertThat(collection.read("links[?(@.rel == 'wms')].href"), contains(ROOT + WORKSPACE + "/wms"));
        assertThat(collection.read("links[?(@.rel == 'wms')]['wms:layers']"), contains(List.of("pgstac:taz-rgb")));
        DocumentContext added = getAsJSONPath("ogc/stac/v1/collections/taz/items/taz-2024-03", 200);
        assertThat(added.read("links[?(@.rel == 'wms')]['wms:dimensions'].TIME"), contains("2024-03-01T00:00:00Z"));

        // the stored extent catches up with the new item
        assertStatus(200, postAsServletResponse("/rest/services/stac/collections/taz/summaries/recompute", "", JSON));
        String end = getAsJSONPath("ogc/stac/v1/collections/taz", 200).read("extent.temporal.interval[0][1]");
        assertThat(end, startsWith("2024-03-01"));

        // deleting the collection removes its layer
        assertStatus(204, deleteAsServletResponse("ogc/stac/v1/collections/taz"));
        assertNull(getCatalog().getLayerByName("pgstac:taz-rgb"));
        assertXpathNotExists("//Layer[Name='pgstac:taz-rgb']", getAsDOM(CAPABILITIES));
    }

    @Test
    public void testWorkspaceLayer() throws Exception {
        // scoped to the workspace with a STAC replace
        String scoped = JsonPath.parse(getAsString("ogc/stac/v1/collections/scoped"))
                .set("links", List.of())
                .put("$", StacDocument.GEOSERVER, Map.of("workspaces", List.of(WORKSPACE)))
                .jsonString();
        assertStatus(200, putAsServletResponse("ogc/stac/v1/collections/scoped", scoped, JSON));
        publish("scoped", "scoped-rgb");

        DocumentContext collection = getAsJSONPath("pgstac/ogc/stac/v1/collections/scoped", 200);
        assertThat(collection.read("links[?(@.rel == 'wms')].href"), contains(ROOT + WORKSPACE + "/wms"));
        getAsJSONPath("other/ogc/stac/v1/collections/scoped", 404);
        // the workspace WMS names its layers without the prefix
        assertXpathExists("//Layer[Name='scoped-rgb']", getAsDOM(WORKSPACE + "/" + CAPABILITIES));
        assertNotEquals(WHITE, center(map(WORKSPACE + "/", "scoped-rgb", "2024-01-01")));
    }

    private void publish(String collection, String layer) throws Exception {
        String layers = "/rest/services/stac/collections/" + collection + "/layers";
        assertStatus(201, postAsServletResponse(layers, LAYER.formatted(layer), JSON));
    }

    private static String timeExtent(Document capabilities, String layer) throws Exception {
        return XMLUnit.newXpathEngine().evaluate("//Layer[Name='" + layer + "']/Extent[@name='time']", capabilities);
    }

    private BufferedImage map(String layer, String time) throws Exception {
        return map("", layer, time);
    }

    private BufferedImage map(String prefix, String layer, String time) throws Exception {
        return getAsImage(prefix + GET_MAP.formatted(layer, time), "image/png");
    }

    private static int center(BufferedImage image) {
        return image.getRGB(image.getWidth() / 2, image.getHeight() / 2);
    }

    private static void assertStatus(int status, MockHttpServletResponse response) throws Exception {
        assertEquals(response.getContentAsString(), status, response.getStatus());
    }
}
