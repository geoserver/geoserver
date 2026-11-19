/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.ows.LocalWorkspace;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.junit.After;
import org.junit.ClassRule;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks the access rule cases the STAC API tests cannot reach: rules combined with workspaces, the admin-only
 * queryable rows, and broken rules. The plain visibility and write checks are in the STAC API security tests.
 */
public class SecurePgStacFacadeIntegrationTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final String COLLECTION =
            """
            {"type": "Collection", "id": "%s", "stac_version": "1.0.0", "description": "test", "license": "proprietary",
             "links": [],
             "extent": {"spatial": {"bbox": [[-180, -90, 180, 90]]},
                        "temporal": {"interval": [["2024-01-01T00:00:00Z", null]]}}}
            """;

    private static final String ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "%s", "collection": "%s", "links": [], "assets": {},
             "geometry": {"type": "Point", "coordinates": [10, 20]}, "bbox": [10, 20, 10, 20],
             "properties": {"datetime": "2024-01-15T00:00:00Z", "eo:cloud_cover": %d}}
            """;

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        // no catalog layers needed, only the security setup
        testData.setUpSecurity();
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        info.setConnectionParameters(PGSTAC.getConnectionParameters());
        // id is an ECQL keyword (feature id filters), so the property must be quoted
        info.getCollectionAccessRules().add(rule(null, "\"id\" = 'restricted'", "ROLE_S2"));
        info.getItemAccessRules().add(rule("open", "\"eo:cloud_cover\" >= 20", "ROLE_FULL"));
        gs.save(info);
        addWorkspace("cite");
        addWorkspace("sf");

        PgStacFacade facade = applicationContext.getBean(DefaultPgStacFacade.class);
        facade.createCollection(collection("open", null));
        facade.createCollection(collection("restricted", null));
        facade.createCollection(collection("cite-only", "cite"));
        facade.createItem(item("open", "clear", 5));
        facade.createItem(item("open", "cloudy", 50));
        facade.createItem(item("restricted", "r1", 5));
        facade.createItem(item("cite-only", "c1", 5));
    }

    @After
    public void cleanUp() {
        logout();
        LocalWorkspace.remove();
    }

    @Test
    public void testWorkspaceFilter() throws Exception {
        // looked up first: with a local workspace set, the catalog hides the other ones
        WorkspaceInfo cite = getCatalog().getWorkspaceByName("cite");
        WorkspaceInfo sf = getCatalog().getWorkspaceByName("sf");

        LocalWorkspace.set(cite);
        assertThat(collectionIds(), containsInAnyOrder("open", "cite-only"));

        LocalWorkspace.set(sf);
        assertThat(collectionIds(), contains("open"));
        assertThat(searchIds(), contains("clear"));
        assertNull(facade().getCollection("cite-only"));

        // workspaces scope administrators too
        loginAsAdmin();
        assertThat(collectionIds(), containsInAnyOrder("open", "restricted"));
    }

    @Test
    public void testQueryableRowsNeedAdmin() throws Exception {
        login("s2", "pwd", "ROLE_S2");
        assertForbidden(() -> facade().getQueryableRows(null));
        assertForbidden(() -> facade().upsertQueryable("sat:orbit_state", MAPPER.createObjectNode()));
        assertForbidden(() -> facade().deleteQueryable("sat:orbit_state", null));

        loginAsAdmin();
        assertEquals(1, facade().getQueryableRows("id").path("queryables").size());
    }

    @Test
    public void testBrokenRuleNotShown() throws Exception {
        // saved around the validation, e.g. a hand-edited configuration file
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        List<AccessRule> rules = info.getCollectionAccessRules();
        info.setCollectionAccessRules(new ArrayList<>(List.of(rule(null, "\"id\" = = 'restricted'", "ROLE_S2"))));
        gs.save(info);
        try {
            PgStacException e = assertThrows(PgStacException.class, () -> searchIds());
            assertEquals(500, e.getHttpStatus());
            assertThat(e.getMessage(), not(containsString("restricted")));
        } finally {
            info = gs.getService(PgStacServiceInfo.class);
            info.setCollectionAccessRules(rules);
            gs.save(info);
        }
    }

    @Test
    public void testRuleFailingInPgStacNotShown() throws Exception {
        // valid ECQL that PgSTAC rejects only when it runs it, casting the literal to a timestamp
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        List<AccessRule> rules = info.getItemAccessRules();
        info.setItemAccessRules(new ArrayList<>(List.of(rule("open", "datetime > 'secret-value'", "ROLE_FULL"))));
        gs.save(info);
        try {
            PgStacException e = assertThrows(PgStacException.class, () -> searchIds());
            assertEquals(500, e.getHttpStatus());
            assertThat(e.getMessage(), not(containsString("secret-value")));
            // a client error is still reported as such, from the search without the rules
            ObjectNode badDate = MAPPER.createObjectNode().put("datetime", "not-a-date");
            e = assertThrows(PgStacException.class, () -> facade().search(badDate));
            assertEquals(400, e.getHttpStatus());
            assertThat(e.getMessage(), not(containsString("secret-value")));
        } finally {
            info = gs.getService(PgStacServiceInfo.class);
            info.setItemAccessRules(rules);
            gs.save(info);
        }
    }

    @Test
    public void testRuleHidesItemsMissingItsProperty() throws Exception {
        // NOT(rule) is unknown in SQL for an item without the property, so the item is hidden too, as in OSEO
        ObjectNode noCloud = item("open", "no-cloud", 0);
        noCloud.withObject("properties").remove("eo:cloud_cover");
        PgStacFacade unsecured = applicationContext.getBean(DefaultPgStacFacade.class);
        unsecured.createItem(noCloud);
        try {
            assertThat(openIds(), contains("clear"));
            login("full", "pwd", "ROLE_FULL");
            assertThat(openIds(), containsInAnyOrder("clear", "cloudy", "no-cloud"));
        } finally {
            unsecured.deleteItem("open", "no-cloud");
        }
    }

    private List<String> openIds() throws Exception {
        ObjectNode request = MAPPER.createObjectNode();
        request.putArray("collections").add("open");
        return ids(facade().search(request).path("features"));
    }

    private PgStacFacade facade() {
        return applicationContext.getBean(PgStacFacade.class);
    }

    private List<String> searchIds() throws Exception {
        return ids(facade().search(MAPPER.createObjectNode()).path("features"));
    }

    private List<String> collectionIds() throws Exception {
        return ids(facade().collectionSearch(MAPPER.createObjectNode()).path("collections"));
    }

    private static List<String> ids(JsonNode objects) {
        List<String> ids = new ArrayList<>();
        for (JsonNode object : objects) {
            ids.add(object.path("id").asString());
        }
        return ids;
    }

    private static void assertForbidden(ThrowingRunnable write) {
        assertEquals(403, assertThrows(PgStacException.class, write).getHttpStatus());
    }

    private void addWorkspace(String name) {
        Catalog catalog = getCatalog();
        if (catalog.getWorkspaceByName(name) != null) return;
        WorkspaceInfo workspace = catalog.getFactory().createWorkspace();
        workspace.setName(name);
        catalog.add(workspace);
    }

    private static AccessRule rule(String collection, String cqlFilter, String role) {
        AccessRule rule = new AccessRule();
        rule.setCollection(collection);
        rule.setCqlFilter(cqlFilter);
        rule.getRoles().add(role);
        return rule;
    }

    private static ObjectNode collection(String id, String workspace) {
        ObjectNode collection = (ObjectNode) MAPPER.readTree(COLLECTION.formatted(id));
        if (workspace != null)
            collection.putObject(GeoServerMetadata.KEY).putArray("workspaces").add(workspace);
        return collection;
    }

    private static ObjectNode item(String collection, String id, int cloudCover) {
        return (ObjectNode) MAPPER.readTree(ITEM.formatted(id, collection, cloudCover));
    }
}
