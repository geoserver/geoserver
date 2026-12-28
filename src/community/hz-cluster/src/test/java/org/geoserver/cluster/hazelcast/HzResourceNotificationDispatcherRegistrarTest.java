/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cluster.hazelcast;

import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.geoserver.platform.resource.ResourceNotificationDispatcher;
import org.geoserver.platform.resource.SimpleResourceNotificationDispatcher;
import org.junit.Test;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.support.GenericApplicationContext;

public class HzResourceNotificationDispatcherRegistrarTest {

    private static void registerMain(BeanDefinitionRegistry registry) {
        // what gs-main's applicationContext.xml declares
        registry.registerBeanDefinition(
                "resourceNotificationDispatcher",
                BeanDefinitionBuilder.genericBeanDefinition(SimpleResourceNotificationDispatcher.class)
                        .getBeanDefinition());
    }

    private static void registerHzCluster(BeanDefinitionRegistry registry, boolean withRegistrar) {
        // what gs-hz-cluster's applicationContext.xml declares
        registry.registerBeanDefinition(
                "hzResourceNotificationDispatcher",
                BeanDefinitionBuilder.genericBeanDefinition(HzResourceNotificationDispatcher.class)
                        .getBeanDefinition());
        registry.registerAlias("hzResourceNotificationDispatcher", "resourceNotificationDispatcher");
        if (withRegistrar) {
            registry.registerBeanDefinition(
                    "hzResourceNotificationDispatcherRegistrar",
                    BeanDefinitionBuilder.genericBeanDefinition(HzResourceNotificationDispatcherRegistrar.class)
                            .getBeanDefinition());
        }
    }

    private static ResourceNotificationDispatcher load(boolean mainFirst, boolean withRegistrar) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            if (mainFirst) {
                registerMain(context);
                registerHzCluster(context, withRegistrar);
            } else {
                registerHzCluster(context, withRegistrar);
                registerMain(context);
            }
            context.refresh();
            return context.getBean("resourceNotificationDispatcher", ResourceNotificationDispatcher.class);
        }
    }

    @Test
    public void testHzClusterLoadedFirstWithoutRegistrarLosesOverride() {
        // documents the original bug: gs-main's bean silently replaces the alias
        assertSame(
                SimpleResourceNotificationDispatcher.class, load(false, false).getClass());
    }

    @Test
    public void testMainLoadedFirst() {
        assertTrue(load(true, true) instanceof HzResourceNotificationDispatcher);
    }

    @Test
    public void testHzClusterLoadedFirst() {
        assertTrue(load(false, true) instanceof HzResourceNotificationDispatcher);
    }
}
