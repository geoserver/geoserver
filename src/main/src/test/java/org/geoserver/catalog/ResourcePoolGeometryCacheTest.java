/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.catalog;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import javax.xml.namespace.QName;
import org.geoserver.data.test.MockData;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.junit.After;
import org.junit.Test;

/** Tests {@link ResourcePool#hasGeometry(FeatureTypeInfo)} and its cache. */
public class ResourcePoolGeometryCacheTest extends GeoServerSystemTestSupport {

    @Test
    public void testHasGeometryCachedAcrossSoftCacheClearing() throws Exception {
        Catalog catalog = getCatalog();
        ResourcePool pool = catalog.getResourcePool();
        FeatureTypeInfo lakes =
                catalog.getFeatureTypeByName(MockData.LAKES.getNamespaceURI(), MockData.LAKES.getLocalPart());
        FeatureTypeInfo geometryless = catalog.getFeatureTypeByName(
                MockData.GEOMETRYLESS.getNamespaceURI(), MockData.GEOMETRYLESS.getLocalPart());
        // start from empty caches
        pool.clear(lakes);
        pool.clear(geometryless);
        pool.getDataStoreCache().clear();

        assertTrue(pool.hasGeometry(lakes));
        assertFalse(pool.hasGeometry(geometryless));
        assertFalse(pool.getDataStoreCache().isEmpty());

        // simulate the garbage collector clearing the soft referenced caches
        pool.getFeatureTypeAttributeCache().clear();
        pool.getFeatureTypeCache().clear();
        pool.getDataStoreCache().clear();

        // the answer is still known, the store is not opened again
        assertTrue(pool.hasGeometry(lakes));
        assertFalse(pool.hasGeometry(geometryless));
        assertTrue(pool.getDataStoreCache().isEmpty());

        // clearing the feature type (e.g., on modification) forces a new check
        pool.clear(lakes);
        assertTrue(pool.hasGeometry(lakes));
        assertFalse(pool.getDataStoreCache().isEmpty());
    }

    @After
    public void revertLakes() throws Exception {
        revertLayer(MockData.LAKES);
    }

    @Test
    public void testHasGeometryAfterSave() throws Exception {
        Catalog catalog = getCatalog();
        FeatureTypeInfo lakes = featureType(MockData.LAKES);
        assertTrue(catalog.getResourcePool().hasGeometry(lakes));

        // publish only an attribute that is not a geometry, the catalog event must drop the cached answer
        AttributeTypeInfo name = catalog.getFactory().createAttribute();
        name.setName("NAME");
        name.setBinding(String.class);
        name.setFeatureType(lakes);
        lakes.getAttributes().add(name);
        catalog.save(lakes);

        assertFalse(catalog.getResourcePool().hasGeometry(lakes));
    }

    @Test
    public void testHasGeometryAfterReset() throws Exception {
        FeatureTypeInfo lakes = featureType(MockData.LAKES);
        ResourcePool pool = getCatalog().getResourcePool();
        assertTrue(pool.hasGeometry(lakes));
        assertTrue(pool.featureTypeGeometryCache.containsKey(lakes.getId()));

        getGeoServer().reset();

        assertFalse(pool.featureTypeGeometryCache.containsKey(lakes.getId()));
    }

    @Test
    public void testHasGeometryFailureNotRetried() throws Exception {
        AtomicInteger loads = new AtomicInteger();
        ResourcePool pool = new ResourcePool() {
            @Override
            public List<AttributeTypeInfo> getAttributes(FeatureTypeInfo info) throws IOException {
                loads.incrementAndGet();
                throw new IOException("Store cannot be opened");
            }
        };
        FeatureTypeInfo lakes = featureType(MockData.LAKES);

        assertFalse(pool.hasGeometry(lakes));
        assertFalse(pool.hasGeometry(lakes));
        assertEquals(1, loads.get());

        // once the retry delay has passed the load is tried again
        pool.featureTypeGeometryFailures.put(lakes.getId(), System.nanoTime() - ResourcePool.GEOMETRY_RETRY_DELAY);
        assertFalse(pool.hasGeometry(lakes));
        assertEquals(2, loads.get());
    }

    @Test
    public void testHasGeometryLoadsWithClearDoNotDeadlock() throws Exception {
        FeatureTypeInfo lakes = featureType(MockData.LAKES);
        FeatureTypeInfo forests = featureType(MockData.FORESTS);
        ResourcePool catalogPool = getCatalog().getResourcePool();
        CyclicBarrier bothLoading = new CyclicBarrier(2);
        ResourcePool pool = new ResourcePool() {
            @Override
            public List<AttributeTypeInfo> getAttributes(FeatureTypeInfo info) throws IOException {
                try {
                    bothLoading.await(30, SECONDS);
                } catch (Exception e) {
                    throw new IOException(e);
                }
                // like a store disabled on connection failure, whose save clears all its feature types
                clear(info == lakes ? forests : lakes);
                return catalogPool.getAttributes(info);
            }
        };

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> lakesLoad = executor.submit(() -> pool.hasGeometry(lakes));
            Future<Boolean> forestsLoad = executor.submit(() -> pool.hasGeometry(forests));
            assertTrue(lakesLoad.get(30, SECONDS));
            assertTrue(forestsLoad.get(30, SECONDS));
        } finally {
            executor.shutdownNow();
        }

        // each load overlapped a clear, so neither answer is cached
        assertTrue(pool.featureTypeGeometryCache.isEmpty());
    }

    private FeatureTypeInfo featureType(QName name) {
        return getCatalog().getFeatureTypeByName(name.getNamespaceURI(), name.getLocalPart());
    }
}
