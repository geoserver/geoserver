/* (c) 2017 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.Arrays;
import java.util.List;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerGroupInfo.Mode;
import org.geoserver.catalog.LayerGroupVisibilityPolicy;
import org.geoserver.catalog.PublishedInfo;
import org.geoserver.catalog.impl.AdvertisedCatalog;
import org.geoserver.catalog.impl.FeatureTypeInfoImpl;
import org.geoserver.catalog.impl.LayerInfoImpl;
import org.geoserver.ows.Dispatcher;
import org.geoserver.ows.Request;
import org.geoserver.security.decorators.SecuredLayerGroupInfo;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class AdvertisedCatalogTest extends AbstractAuthorizationTest {

    @Override
    @Before
    public void setUp() throws Exception {
        super.setUp();

        Dispatcher.REQUEST.set(new Request());
        Dispatcher.REQUEST.get().setRequest("GetCapabilities");

        populateCatalog();
    }

    @After
    public void tearDown() throws Exception {
        Dispatcher.REQUEST.set(null);
    }

    @Test
    public void testNotAdvertisedLayersInGroupWithHideGroupIfEmptyPolicy() throws Exception {
        AdvertisedCatalog sc = new AdvertisedCatalog(catalog);
        sc.setLayerGroupVisibilityPolicy(LayerGroupVisibilityPolicy.HIDE_EMPTY);

        assertNull(sc.getLayerByName("topp:states"));
        assertNull(sc.getLayerByName("topp:roads"));
        LayerGroupInfo layerGroup = sc.getLayerGroupByName("topp", "layerGroupWithSomeLockedLayer");
        assertNull(layerGroup);
    }

    @Test
    public void testNotAdvertisedLayersInGroupWithNeverHideGroupPolicy() throws Exception {
        AdvertisedCatalog sc = new AdvertisedCatalog(catalog);
        sc.setLayerGroupVisibilityPolicy(LayerGroupVisibilityPolicy.HIDE_NEVER);

        assertNull(sc.getLayerByName("topp:states"));
        assertNull(sc.getLayerByName("topp:roads"));
        LayerGroupInfo layerGroup = sc.getLayerGroupByName("topp", "layerGroupWithSomeLockedLayer");
        assertNotNull(layerGroup);
        assertEquals(0, layerGroup.getLayers().size());
    }

    @Test
    public void testNotAdvertisedLayerGroup() throws Exception {
        AdvertisedCatalog sc = new AdvertisedCatalog(catalog);
        assertFalse(namedTreeC.isAdvertised());
        assertNull(sc.getLayerGroupByName(namedTreeC.getName()));
        /*assertTrue(lgA.getLayers().size()>0);
        LayerGroupInfo lgB = sc.getLayerGroupByName("namedTreeB");
        assertFalse(lgB.isAdvertised());
        assertFalse(lgB.getLayers().size()>0);*/

    }

    @Test
    public void testLayerSpecificCapabilities() throws Exception {
        AdvertisedCatalog sc = new AdvertisedCatalog(catalog);
        Dispatcher.REQUEST.get().setContext("topp/states");

        assertNotNull(sc.getLayerByName("topp:states"));
    }

    // The layer list of a secured group calls equals() even on identical layers, and catalog proxies copy collections
    @Test
    public void testGroupLayersNotCompared() throws Exception {
        FeatureTypeInfoImpl resource = new FeatureTypeInfoImpl(catalog);
        resource.setName("counted");
        resource.setNamespace(states.getNamespace());
        resource.setStore(states.getStore());
        ComparisonCountingLayer layer = new ComparisonCountingLayer();
        layer.setResource(resource);
        LayerGroupInfo group = buildLayerGroup("countedGroup", Mode.NAMED, null, layer);
        List<PublishedInfo> securedLayers = List.of(layer);
        LayerGroupInfo securedGroup = new SecuredLayerGroupInfo(group, null, securedLayers, group.getStyles());
        layerGroups = Arrays.asList(securedGroup);
        populateCatalog();

        AdvertisedCatalog sc = new AdvertisedCatalog(catalog);

        assertSame(securedGroup, sc.getLayerGroupByName("countedGroup"));
        assertEquals(0, layer.comparisons);
    }

    private static class ComparisonCountingLayer extends LayerInfoImpl {

        int comparisons;

        @Override
        public boolean equals(Object obj) {
            comparisons++;
            return super.equals(obj);
        }

        @Override
        public int hashCode() {
            return super.hashCode();
        }
    }
}
