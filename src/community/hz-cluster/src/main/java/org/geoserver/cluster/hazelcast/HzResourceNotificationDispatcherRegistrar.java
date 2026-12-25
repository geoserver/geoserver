/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.cluster.hazelcast;

import java.util.Arrays;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.geotools.util.logging.Logging;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor;
import org.springframework.core.PriorityOrdered;

/**
 * Makes sure the {@code resourceNotificationDispatcher} bean name resolves to the
 * {@link HzResourceNotificationDispatcher}, regardless of the order in which the {@code applicationContext.xml} files
 * of the modules are loaded.
 *
 * <p>{@code gs-main} declares a plain, node-local {@code resourceNotificationDispatcher} bean, which this module used
 * to override only with an XML {@code <alias>}. Spring resolves the clash by "last registration wins": when the
 * {@code gs-main} context file is parsed <em>after</em> the {@code gs-hz-cluster} one (the order of
 * {@code classpath*:/applicationContext.xml} follows the, unspecified, order of the jars in {@code WEB-INF/lib}), the
 * alias is dropped and alternative resource stores such as JDBCStore get the local dispatcher. Resource change
 * notifications (e.g. for {@code security/layers.properties}) are then never published to the cluster, and the other
 * nodes keep serving stale cached metadata for these resources.
 *
 * <p>This post processor runs once all bean definitions are loaded, so it fixes the wiring deterministically.
 */
public class HzResourceNotificationDispatcherRegistrar implements BeanDefinitionRegistryPostProcessor, PriorityOrdered {

    private static final Logger LOGGER = Logging.getLogger(HzResourceNotificationDispatcherRegistrar.class);

    static final String DISPATCHER_NAME = "resourceNotificationDispatcher";

    static final String HZ_DISPATCHER_NAME = "hzResourceNotificationDispatcher";

    @Override
    public void postProcessBeanDefinitionRegistry(BeanDefinitionRegistry registry) throws BeansException {
        if (!registry.containsBeanDefinition(HZ_DISPATCHER_NAME)) {
            return;
        }
        boolean wasClustered =
                Arrays.asList(registry.getAliases(HZ_DISPATCHER_NAME)).contains(DISPATCHER_NAME);
        if (registry.containsBeanDefinition(DISPATCHER_NAME)) {
            // shadowed by the alias if wasClustered, otherwise it's the one that would be used
            registry.removeBeanDefinition(DISPATCHER_NAME);
        }
        // no-op if the alias is already registered for the Hazelcast dispatcher
        registry.registerAlias(HZ_DISPATCHER_NAME, DISPATCHER_NAME);
        if (wasClustered) {
            LOGGER.log(
                    Level.INFO,
                    "Bean ''{0}'' already resolved to ''{1}'', resource notifications are clustered",
                    new Object[] {DISPATCHER_NAME, HZ_DISPATCHER_NAME});
        } else {
            LOGGER.log(
                    Level.WARNING,
                    "Bean ''{0}'' resolved to a node-local dispatcher (module load order), resource notifications"
                            + " would NOT have been clustered. Re-pointed it to ''{1}''",
                    new Object[] {DISPATCHER_NAME, HZ_DISPATCHER_NAME});
        }
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) throws BeansException {
        // nothing to do
    }

    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE;
    }
}
