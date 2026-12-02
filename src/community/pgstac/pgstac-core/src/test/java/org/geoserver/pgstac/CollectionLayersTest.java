/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Checks the layer configurations stored in the private metadata of the collections. */
public class CollectionLayersTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String COLLECTION =
            """
            {"type": "Collection", "id": "s2", "stac_version": "1.0.0", "description": "test", "license": "proprietary",
             "links": [],
             "extent": {"spatial": {"bbox": [[-180, -90, 180, 90]]},
                        "temporal": {"interval": [["2024-01-01T00:00:00Z", null]]}}}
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
        gs.save(info);
        unsecured().createCollection((ObjectNode) MAPPER.readTree(COLLECTION));
    }

    @Before
    public void resetPrivateMetadata() throws Exception {
        // something else stored there, to be kept
        unsecured().setCollectionPrivate("s2", MAPPER.createObjectNode().put("other", 1));
        loginAsAdmin();
    }

    @After
    public void cleanUp() {
        logout();
    }

    @Test
    public void testRoundTrip() throws Exception {
        CollectionLayer rgb = layer("rgb", true, "secret");
        CollectionLayer scl = layer("scl", false, null);
        layers().saveLayer("s2", rgb);
        layers().saveLayer("s2", scl);
        // the COG password stays in the mosaic files
        List<CollectionLayer> expected = List.of(rgb.withCogPassword(null), scl);
        assertEquals(expected, layers().getLayers("s2"));

        JsonNode stored = unsecured().getCollectionPrivate("s2");
        assertEquals(1, stored.path("other").asInt());
        assertTrue(stored.at("/geoserver/layers/0/cogPassword").isMissingNode());

        layers().saveLayer("s2", layers().getLayers("s2").get(0));
        assertEquals(expected, layers().getLayers("s2"));
    }

    @Test
    public void testOneDefaultLayer() throws Exception {
        layers().saveLayer("s2", layer("rgb", true, null));
        layers().saveLayer("s2", layer("scl", true, null));
        List<Boolean> defaults = layers().getLayers("s2").stream()
                .map(CollectionLayer::defaultLayer)
                .toList();
        assertEquals(List.of(false, true), defaults);
    }

    @Test
    public void testDefaultLayerKept() throws Exception {
        layers().saveLayer("s2", layer("rgb", false, null));
        assertTrue(layers().getLayers("s2").get(0).defaultLayer());
        layers().saveLayer("s2", layer("scl", true, null));
        layers().removeLayer("s2", "scl");
        assertTrue(layers().getLayers("s2").get(0).defaultLayer());
    }

    @Test
    public void testRemove() throws Exception {
        layers().saveLayer("s2", layer("rgb", true, null));
        assertFalse(layers().removeLayer("s2", "missing"));
        assertTrue(layers().removeLayer("s2", "rgb"));
        assertThat(layers().getLayers("s2"), empty());
    }

    @Test
    public void testFailures() throws Exception {
        assertStatus(404, () -> layers().getLayers("missing"));
        assertStatus(404, () -> layers().saveLayer("missing", layer("rgb", true, null)));
        assertStatus(400, () -> layers().saveLayer("s2", layer(null, true, null)));

        login("user", "pwd", "ROLE_USER");
        assertStatus(403, () -> layers().saveLayer("s2", layer("rgb", true, null)));
        // reading needs no administrator, the published layers read them for every user
        assertThat(layers().getLayers("s2"), empty());
    }

    private static CollectionLayer layer(String name, boolean defaultLayer, String cogPassword) {
        return new CollectionLayer(
                "sf",
                name,
                true,
                List.of("B04", "B03", "B02"),
                null,
                true,
                "EPSG:4326",
                defaultLayer,
                false,
                cogPassword != null,
                cogPassword == null ? null : "user",
                cogPassword,
                null,
                Map.of("B04", "red"),
                null);
    }

    private static void assertStatus(int status, ThrowingRunnable call) {
        assertEquals(status, assertThrows(PgStacException.class, call).getHttpStatus());
    }

    private CollectionLayers layers() {
        return applicationContext.getBean(CollectionLayers.class);
    }

    private PgStacFacade unsecured() {
        return applicationContext.getBean(DefaultPgStacFacade.class);
    }
}
