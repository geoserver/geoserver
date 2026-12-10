/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.Serializable;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geotools.jdbc.JDBCDataStoreFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Checks the summaries and extent recomputed from the items, with transactions disabled. */
public class CollectionSummariesTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final String COLLECTION =
            """
            {"type": "Collection", "id": "%s", "stac_version": "1.0.0", "description": "test", "license": "proprietary",
             "links": [], "summaries": {"platform": ["sat-a"], "eo:cloud_cover": {"minimum": 0, "maximum": 0}},
             "extent": {"spatial": {"bbox": [[-180, -90, 180, 90]]},
                        "temporal": {"interval": [["2020-01-01T00:00:00Z", null]]}}}
            """;

    private static final String ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "%s", "collection": "sum", "links": [], "assets": {},
             "geometry": {"type": "Point", "coordinates": [%s, %s]}, "bbox": [%2$s, %3$s, %2$s, %3$s],
             "properties": {"datetime": "%s"%s}}
            """;

    private static final JsonMapper MAPPER = new JsonMapper();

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
        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        // sorted as numbers, not as text where "50" comes before "9"
        String queryable = "{\"definition\": {\"type\": \"number\"}, \"property_wrapper\": \"to_float\"}";
        facade.upsertQueryable("eo:cloud_cover", json(queryable));
        facade.createCollection(json(COLLECTION.formatted("sum")));
        facade.createCollection(json(COLLECTION.formatted("empty")));
        facade.createItem(json(ITEM.formatted("i1", 10, 20, "2024-01-01T00:00:00Z", ", \"eo:cloud_cover\": 9")));
        facade.createItem(json(ITEM.formatted("i2", 12, 22, "2024-03-01T00:00:00Z", ", \"eo:cloud_cover\": 50")));
        // without the property, left out of the summary
        facade.createItem(json(ITEM.formatted("i3", 11, 21, "2024-02-01T00:00:00Z", "")));
    }

    @Before
    public void login() {
        loginAsAdmin();
    }

    @After
    public void cleanUp() {
        logout();
    }

    @Test
    public void testRecompute() throws Exception {
        JsonNode collection = summaries().recompute("sum");
        JsonNode cloudCover = collection.at("/summaries/eo:cloud_cover");
        assertEquals(9, cloudCover.path("minimum").asInt());
        assertEquals(50, cloudCover.path("maximum").asInt());
        // not computed, kept as stored
        assertEquals("sat-a", collection.at("/summaries/platform/0").asString());
        JsonNode bbox = collection.at("/extent/spatial/bbox/0");
        double[] expected = {10, 20, 12, 22};
        for (int i = 0; i < expected.length; i++)
            assertEquals(expected[i], bbox.path(i).asDouble(), 1e-3);
        assertEquals(
                "2024-01-01",
                collection.at("/extent/temporal/interval/0/0").asString().substring(0, 10));
    }

    @Test
    public void testRecomputeInUTC() throws Exception {
        TimeZone jvm = TimeZone.getDefault();
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        try {
            // the driver gives new sessions the JVM time zone, and changed parameters make the pool open new ones
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome"));
            Map<String, Serializable> parameters = new HashMap<>(PGSTAC.getConnectionParameters());
            parameters.put(JDBCDataStoreFactory.MAXCONN.key, 5);
            info.setConnectionParameters(parameters);
            gs.save(info);

            // as STAC asks, not +01:00
            JsonNode interval = summaries().recompute("sum").at("/extent/temporal/interval/0");
            assertEquals("2024-01-01T00:00:00+00:00", interval.path(0).asString());
            assertEquals("2024-03-01T00:00:00+00:00", interval.path(1).asString());
        } finally {
            TimeZone.setDefault(jvm);
            info.setConnectionParameters(PGSTAC.getConnectionParameters());
            gs.save(info);
        }
    }

    @Test
    public void testNoItems() throws Exception {
        JsonNode collection = summaries().recompute("empty");
        assertEquals(0, collection.at("/summaries/eo:cloud_cover/maximum").asInt());
        // the stored extent, kept
        assertEquals(-180, collection.at("/extent/spatial/bbox/0/0").asInt());
    }

    @Test
    public void testFailures() throws Exception {
        assertEquals(
                404,
                assertThrows(PgStacException.class, () -> summaries().recompute("missing"))
                        .getHttpStatus());
        login("user", "pwd", "ROLE_USER");
        assertEquals(
                403,
                assertThrows(PgStacException.class, () -> summaries().recompute("sum"))
                        .getHttpStatus());
    }

    private static ObjectNode json(String text) {
        return (ObjectNode) MAPPER.readTree(text);
    }

    private CollectionSummaries summaries() {
        return applicationContext.getBean(CollectionSummaries.class);
    }
}
