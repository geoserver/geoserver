/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.geotools.jdbc.JDBCJNDIDataStoreFactory.JNDI_REFNAME;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.Serializable;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.commons.dbcp.BasicDataSource;
import org.geoserver.config.GeoServer;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geotools.util.factory.GeoTools;
import org.junit.AfterClass;
import org.junit.ClassRule;
import org.junit.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Runs the facade on a pool of the container, found through JNDI. */
public class PgStacJndiTest extends GeoServerSystemTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final String NAME = "java:comp/env/jdbc/pgstac";

    private static final String OTHER_NAME = "java:comp/env/jdbc/pgstac-other";

    private static final JsonMapper MAPPER = new JsonMapper();

    private static BasicDataSource containerPool;

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        // no catalog layers needed, only the security setup
        testData.setUpSecurity();
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        containerPool = PGSTAC.createDataSource();
        // a single connection, every request borrows the same one; a wait limit turns a deadlock into a failure
        containerPool.setMaxActive(1);
        containerPool.setMaxWait(5000);
        PgStacTestResource.bindJndi(Map.of(NAME, containerPool, OTHER_NAME, containerPool));
        useJndiName(NAME);
        facade().createCollection(
                        json(
                                """
                {"type": "Collection", "id": "jndi", "stac_version": "1.0.0", "description": "test",
                 "license": "proprietary", "links": [],
                 "extent": {"spatial": {"bbox": [[-180, -90, 180, 90]]},
                            "temporal": {"interval": [["2024-01-01T00:00:00Z", null]]}}}
                """));
    }

    @AfterClass
    public static void closeContainerPool() throws Exception {
        GeoTools.clearInitialContext();
        if (containerPool != null) containerPool.close();
    }

    @Test
    public void testSearchPathSetOncePerConnection() throws Exception {
        DefaultPgStacFacade facade = facade();
        assertEquals("jndi", facade.getCollection("jndi").path("id").asString());
        SearchRequest request = new SearchRequest().collections(List.of("jndi"));
        assertEquals(0, facade.search(request).features().size());
        // the pool wraps its connection anew on each borrow, the physical one underneath is still recognized
        assertEquals(1, facade.onSearchPath.size());
    }

    @Test
    public void testContainerPoolNotClosed() throws Exception {
        // the change replaces the store GeoServer built on the first name, without closing the pool it found there
        useJndiName(OTHER_NAME);
        try {
            assertEquals("jndi", facade().getCollection("jndi").path("id").asString());
            assertFalse(containerPool.isClosed());
        } finally {
            useJndiName(NAME);
        }
    }

    private void useJndiName(String name) {
        Map<String, Serializable> params = new HashMap<>();
        params.put("dbtype", "postgis");
        params.put(JNDI_REFNAME.key, name);
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        info.setConnectionParameters(params);
        gs.save(info);
    }

    private DefaultPgStacFacade facade() {
        // the unsecured one, the primary bean is SecurePgStacFacade
        return applicationContext.getBean(DefaultPgStacFacade.class);
    }

    private static ObjectNode json(String text) {
        return (ObjectNode) MAPPER.readTree(text);
    }
}
