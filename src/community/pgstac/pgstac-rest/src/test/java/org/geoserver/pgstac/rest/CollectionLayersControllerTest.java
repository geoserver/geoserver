/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.pgstac.CollectionLayer;
import org.geoserver.pgstac.CollectionLayerManager;
import org.geoserver.pgstac.CollectionLayers;
import org.geoserver.pgstac.DefaultPgStacFacade;
import org.geoserver.pgstac.TestCollection;
import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

public class CollectionLayersControllerTest extends PgStacRestTestSupport {

    private static final String WORKSPACE = "pgstac";

    private static final String LAYERS = REST + "collections/taz/layers";

    private static final String DEFAULT = REST + "collections/taz/layer";

    private static final String LAYER = """
            {"workspace": "pgstac", "layer": "%s", "timeRanges": %s}""";

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        TestCollection.create("taz", getDataDirectory(), applicationContext.getBean(DefaultPgStacFacade.class));
        TestCollection.addWorkspace(getCatalog(), WORKSPACE);
    }

    @After
    public void removeLayers() throws Exception {
        CollectionLayerManager manager = applicationContext.getBean(CollectionLayerManager.class);
        for (CollectionLayer layer : layers().getLayers("taz")) manager.remove("taz", layer.layer());
    }

    @Test
    public void testLayers() throws Exception {
        MockHttpServletResponse created = postJson(LAYERS, LAYER.formatted("taz-rgb", false));
        assertEquals(created.getContentAsString(), 201, created.getStatus());
        assertThat(created.getHeader("Location"), endsWith(LAYERS + "/taz-rgb"));
        assertNotNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-rgb"));
        DocumentContext list = JsonPath.parse(getAsString(LAYERS));
        assertThat(list.read("layers[*].name"), contains("taz-rgb"));
        assertThat(list.read("layers[*].href"), contains(endsWith(LAYERS + "/taz-rgb")));
        // the only layer is the default one
        assertEquals("taz-rgb", JsonPath.read(getAsString(DEFAULT), "layer"));
        assertError(409, "of collection taz exists already", postJson(LAYERS, LAYER.formatted("taz-rgb", false)));

        assertEquals(
                200,
                putJson(LAYERS + "/taz-rgb", LAYER.formatted("taz-rgb", true)).getStatus());
        assertTrue(JsonPath.read(getAsString(LAYERS + "/taz-rgb"), "timeRanges"));
        assertError(400, "names layer other", putJson(LAYERS + "/taz-rgb", LAYER.formatted("other", false)));

        assertEquals(200, deleteAsServletResponse(LAYERS + "/taz-rgb").getStatus());
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-rgb"));
        assertError(404, "Layer taz-rgb of collection taz not found", getAsServletResponse(LAYERS + "/taz-rgb"));
        assertError(404, "Collection taz has no layers", getAsServletResponse(DEFAULT));
        assertError(404, "Collection not found: missing", getAsServletResponse(REST + "collections/missing/layers"));
    }

    @Test
    public void testDefaultLayer() throws Exception {
        assertEquals(201, putJson(DEFAULT, LAYER.formatted("taz-a", false)).getStatus());
        // a new default replaces the previous one, whatever its name
        assertEquals(200, putJson(DEFAULT, LAYER.formatted("taz-b", false)).getStatus());
        assertThat(JsonPath.read(getAsString(LAYERS), "layers[*].name"), contains("taz-b"));
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-a"));
        assertTrue(JsonPath.read(getAsString(DEFAULT), "defaultLayer"));

        assertEquals(200, deleteAsServletResponse(DEFAULT).getStatus());
        assertNull(getCatalog().getCoverageStoreByName(WORKSPACE, "taz-b"));
        assertError(404, "has no layers", deleteAsServletResponse(DEFAULT));
    }

    @Test
    public void testCogPasswordNotReturned() throws Exception {
        // stored only, a COG mosaic would read the granules remotely
        CollectionLayer cog = new CollectionLayer(
                WORKSPACE, "taz-cog", false, null, null, false, null, true, false, true, "user", "secret", null, null,
                null);
        layers().saveLayer("taz", cog);
        assertThat(getAsString(LAYERS + "/taz-cog"), not(containsString("cogPassword")));
    }

    private MockHttpServletResponse postJson(String path, String body) throws Exception {
        return postAsServletResponse(path, body, "application/json");
    }

    private MockHttpServletResponse putJson(String path, String body) throws Exception {
        return putAsServletResponse(path, body, "application/json");
    }

    private CollectionLayers layers() {
        return applicationContext.getBean(CollectionLayers.class);
    }
}
