/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.pgstac.DefaultPgStacFacade;
import org.geoserver.pgstac.TestCollection;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

public class CollectionSummariesControllerTest extends PgStacRestTestSupport {

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        TestCollection.create("taz", getDataDirectory(), applicationContext.getBean(DefaultPgStacFacade.class));
    }

    @Test
    public void testRecompute() throws Exception {
        MockHttpServletResponse response = postAsServletResponse(REST + "collections/taz/summaries/recompute", "");
        assertEquals(response.getContentAsString(), 200, response.getStatus());
        DocumentContext json = JsonPath.parse(response.getContentAsString());
        // no numeric property on the items, the extent comes from their footprints and dates
        assertTrue(json.read("summaries", Map.class).isEmpty());
        assertEquals(146.5, json.read("extent.spatial.bbox[0][0]", Double.class), 1e-3);
        assertEquals(
                "2024-01-01",
                json.read("extent.temporal.interval[0][0]", String.class).substring(0, 10));

        assertError(
                404,
                "Collection not found: missing",
                postAsServletResponse(REST + "collections/missing/summaries/recompute", ""));
    }
}
