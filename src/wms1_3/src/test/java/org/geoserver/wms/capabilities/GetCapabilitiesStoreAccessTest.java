/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wms.capabilities;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertTrue;

import org.geoserver.catalog.ResourcePool;
import org.geoserver.wms.WMSTestSupport;
import org.junit.Test;

/**
 * Checks the WMS capabilities do not connect again to every data store once the soft referenced resource pool caches
 * get cleared by the garbage collector.
 */
public class GetCapabilitiesStoreAccessTest extends WMSTestSupport {

    @Test
    public void testCapabilities111DoNotReopenStores() throws Exception {
        checkCapabilitiesDoNotReopenStores("1.1.1");
    }

    @Test
    public void testCapabilities130DoNotReopenStores() throws Exception {
        checkCapabilitiesDoNotReopenStores("1.3.0");
    }

    private void checkCapabilitiesDoNotReopenStores(String version) throws Exception {
        String request = "wms?service=WMS&request=GetCapabilities&version=" + version;
        String caps = getAsString(request);
        // geometryless feature types are not advertised, vector ones are
        assertThat(caps, containsString("<Name>cite:Lakes</Name>"));
        assertThat(caps, not(containsString("<Name>cite:Geometryless</Name>")));

        // simulate the garbage collector clearing the soft referenced caches
        ResourcePool pool = getCatalog().getResourcePool();
        pool.getFeatureTypeAttributeCache().clear();
        pool.getFeatureTypeCache().clear();
        pool.getDataStoreCache().clear();

        caps = getAsString(request);
        assertThat(caps, containsString("<Name>cite:Lakes</Name>"));
        assertThat(caps, not(containsString("<Name>cite:Geometryless</Name>")));
        assertTrue(
                "GetCapabilities connected again to the data stores: "
                        + pool.getDataStoreCache().keySet(),
                pool.getDataStoreCache().isEmpty());
    }
}
