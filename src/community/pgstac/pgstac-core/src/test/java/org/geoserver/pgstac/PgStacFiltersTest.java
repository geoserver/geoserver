/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.geoserver.pgstac.PgStacFilters.toCQL2Json;
import static org.geoserver.pgstac.PgStacFilters.validateRuleFilter;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.List;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.filter.text.ecql.ECQL;
import org.junit.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class PgStacFiltersTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    @Test
    public void testIncludeHasNoFilter() throws Exception {
        assertNull(toCQL2Json(Filter.INCLUDE));
    }

    @Test
    public void testComparisonsAndLogic() throws Exception {
        assertCQL2(
                "\"eo:cloud_cover\" < 20 AND platform = 'sentinel-2a'",
                """
                {"op": "and", "args": [
                  {"op": "<", "args": [{"property": "eo:cloud_cover"}, 20]},
                  {"op": "=", "args": [{"property": "platform"}, "sentinel-2a"]}]}
                """);
    }

    @Test
    public void testInBetweenLike() throws Exception {
        assertCQL2(
                "platform IN ('sentinel-2a', 'sentinel-2b')",
                """
                {"op": "in", "args": [{"property": "platform"}, ["sentinel-2a", "sentinel-2b"]]}
                """);
        assertCQL2(
                "\"eo:cloud_cover\" BETWEEN 10 AND 20",
                """
                {"op": "between", "args": [{"property": "eo:cloud_cover"}, 10, 20]}
                """);
        assertCQL2(
                "platform LIKE 'sentinel%'",
                """
                {"op": "like", "args": [{"property": "platform"}, "sentinel%"]}
                """);
    }

    @Test
    public void testTemporal() throws Exception {
        assertCQL2(
                "datetime AFTER 2024-01-01T00:00:00Z",
                """
                {"op": "t_after", "args": [{"property": "datetime"}, {"timestamp": "2024-01-01T00:00:00Z"}]}
                """);
    }

    @Test
    public void testSpatial() throws Exception {
        JsonNode json = toCQL2Json(ECQL.toFilter("INTERSECTS(geometry, POINT(10 20))"));
        assertEquals("s_intersects", json.get("op").asString());
        assertEquals("geometry", json.at("/args/0/property").asString());
        assertEquals("Point", json.at("/args/1/type").asString());

        // PgSTAC reads a bbox operand only as a bare array, also when nested
        json = toCQL2Json(ECQL.toFilter("BBOX(geometry, 10, 20, 30, 40) AND \"eo:cloud_cover\" < 10"));
        JsonNode bbox = json.at("/args/0/args/1");
        assertEquals(4, bbox.size());
        assertEquals(10, bbox.get(0).asDouble(), 0);
        assertEquals(40, bbox.get(3).asDouble(), 0);
    }

    @Test
    public void testUnsupportedConstructs() throws Exception {
        List<String> filters = List.of(
                "DWITHIN(geometry, POINT(10 20), 1000, meters)",
                "BEYOND(geometry, POINT(10 20), 1000, meters)",
                "datetime DURING 2024-01-01T00:00:00Z/2024-02-01T00:00:00Z",
                "\"file:size\" > 3000000000",
                "strToLowerCase(platform) = 'sentinel-2a'",
                "platform ILIKE 'sentinel%'",
                "\"eo:cloud_cover\" + 1 < 10",
                "\"eo:cloud_cover\" * 2 > \"view:sun_elevation\"",
                "EXCLUDE");
        for (String ecql : filters) {
            Filter filter = ECQL.toFilter(ecql);
            PgStacException e = assertThrows(ecql, PgStacException.class, () -> toCQL2Json(filter));
            assertEquals(ecql, 400, e.getHttpStatus());
        }
    }

    @Test
    public void testAllUnsupportedConstructsReported() throws Exception {
        Filter filter = ECQL.toFilter("DWITHIN(geometry, POINT(10 20), 1000, meters) AND strToLowerCase(a) = 'x'");
        PgStacException e = assertThrows(PgStacException.class, () -> toCQL2Json(filter));
        String expected = "Filter not supported by PgSTAC, it uses DWITHIN, function strToLowerCase: ";
        assertEquals(expected + ECQL.toCQL(filter), e.getMessage());
    }

    @Test
    public void testConverterRefusalIsBadRequest() {
        // the shape SecurePgStacFacade builds for an item rule
        Filter rule = FF.not(FF.and(FF.equals(FF.property("collection"), FF.literal("s2")), Filter.INCLUDE));
        PgStacException e = assertThrows(PgStacException.class, () -> toCQL2Json(rule));
        assertEquals(400, e.getHttpStatus());
    }

    @Test
    public void testValidateRuleFilter() throws Exception {
        validateRuleFilter("\"eo:cloud_cover\" >= 20");
        for (String cql : List.of("INCLUDE", "EXCLUDE", "INCLUDE OR platform = 'sentinel-2a'", "platform =")) {
            PgStacException e = assertThrows(cql, PgStacException.class, () -> validateRuleFilter(cql));
            assertEquals(cql, 400, e.getHttpStatus());
        }
        // the filter is named once
        String unsupported = "strToLowerCase(a) = 'x'";
        PgStacException e = assertThrows(PgStacException.class, () -> validateRuleFilter(unsupported));
        assertEquals("Filter not supported by PgSTAC, it uses function strToLowerCase: " + unsupported, e.getMessage());
    }

    private static void assertCQL2(String ecql, String expected) throws Exception {
        assertEquals(ecql, MAPPER.readTree(expected), toCQL2Json(ECQL.toFilter(ecql)));
    }
}
