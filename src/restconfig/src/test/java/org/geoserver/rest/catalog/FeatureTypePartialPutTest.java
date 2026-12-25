/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rest.catalog;

import static org.geoserver.rest.RestBaseController.ROOT_PATH;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.geoserver.catalog.FeatureTypeInfo;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

public class FeatureTypePartialPutTest extends CatalogRESTTestSupport {

    @Test
    public void testPutNonDestructiveWithStore() throws Exception {
        assertPutKeepsPrimitives(ROOT_PATH + "/workspaces/sf/datastores/sf/featuretypes/PrimitiveGeoFeature");
    }

    @Test
    public void testPutNonDestructiveWithoutStore() throws Exception {
        assertPutKeepsPrimitives(ROOT_PATH + "/workspaces/sf/featuretypes/PrimitiveGeoFeature");
    }

    private void assertPutKeepsPrimitives(String path) throws Exception {
        FeatureTypeInfo ft = catalog.getFeatureTypeByName("sf", "PrimitiveGeoFeature");
        ft.setMaxFeatures(42);
        ft.setNumDecimals(3);
        ft.setOverridingServiceSRS(true);
        ft.setSkipNumberMatched(true);
        ft.setCircularArcPresent(true);
        catalog.save(ft);

        String xml = "<featureType><title>new title</title></featureType>";
        MockHttpServletResponse response = putAsServletResponse(path, xml, "text/xml");
        assertEquals(200, response.getStatus());

        ft = catalog.getFeatureTypeByName("sf", "PrimitiveGeoFeature");
        assertEquals("new title", ft.getTitle());
        assertEquals(42, ft.getMaxFeatures());
        assertEquals(3, ft.getNumDecimals());
        assertTrue(ft.isOverridingServiceSRS());
        assertTrue(ft.getSkipNumberMatched());
        assertTrue(ft.isCircularArcPresent());
    }
}
