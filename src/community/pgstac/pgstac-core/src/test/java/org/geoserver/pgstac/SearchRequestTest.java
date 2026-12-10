/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.util.List;
import org.junit.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

public class SearchRequestTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String LOW_CLOUD =
            """
            {"op": "<", "args": [{"property": "eo:cloud_cover"}, 20]}""";

    private static final String PLATFORM =
            """
            {"op": "=", "args": [{"property": "platform"}, "sentinel-2a"]}""";

    @Test
    public void testAnd() throws Exception {
        SearchRequest request = new SearchRequest(json("{\"collections\": [\"s2\"]}"));
        request.and(null);
        assertEquals(json("{\"collections\": [\"s2\"]}"), request.json());

        request.and(json(LOW_CLOUD));
        String filtered = "{\"collections\": [\"s2\"], \"filter-lang\": \"cql2-json\", \"filter\": %s}";
        assertEquals(json(filtered.formatted(LOW_CLOUD)), request.json());

        request.and(json(PLATFORM));
        String both = "{\"op\": \"and\", \"args\": [%s, %s]}".formatted(LOW_CLOUD, PLATFORM);
        assertEquals(json(filtered.formatted(both)), request.json());
    }

    @Test
    public void testAndRejectsOtherFilterLanguages() {
        List<String> requests = List.of(
                """
                {"filter-lang": "cql-json", "filter": {"eq": [{"property": "platform"}, "sentinel-2a"]}}
                """,
                """
                {"query": {"eo:cloud_cover": {"lt": 20}}}
                """);
        for (String text : requests) {
            SearchRequest request = new SearchRequest(json(text));
            PgStacException e = assertThrows(text, PgStacException.class, () -> request.and(json(LOW_CLOUD)));
            assertEquals(text, 400, e.getHttpStatus());
        }
    }

    private static ObjectNode json(String text) {
        return (ObjectNode) MAPPER.readTree(text);
    }
}
