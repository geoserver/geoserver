/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.stac;

import org.geoserver.ogcapi.APIService;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.ApplicationContextException;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.Environment;

/**
 * Stops the startup with a message naming the properties to set when the PgSTAC service name or path is already used by
 * another OGC API service, such as the OSEO STAC API, or the path is one no request can reach.
 */
public class PgStacServiceCheck implements BeanFactoryPostProcessor, EnvironmentAware {

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    /** Runs before any bean is created, so a clash does not surface later as an ambiguous Spring mapping. */
    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        String name = environment.resolvePlaceholders(PgStacService.SERVICE_NAME);
        String path = trimSlashes(environment.resolvePlaceholders(PgStacService.SERVICE_PATH));
        // the OGC API dispatcher only receives the requests under ogc/
        if (!path.startsWith("ogc/")) throw failure("path " + path + " does not start with ogc/");
        for (String bean : beanFactory.getBeanDefinitionNames()) {
            Class<?> type = beanFactory.getType(bean, false);
            APIService other = type == null ? null : AnnotationUtils.findAnnotation(type, APIService.class);
            if (other == null || type == PgStacService.class) continue;
            // service names are matched ignoring case when GeoServer looks a service up
            if (environment.resolvePlaceholders(other.service()).equalsIgnoreCase(name)) {
                throw failure("name " + name + " is already used by " + type.getName());
            }
            if (trimSlashes(environment.resolvePlaceholders(other.landingPage()))
                    .equals(path)) {
                throw failure("path " + path + " is already used by " + type.getName());
            }
        }
    }

    private static String trimSlashes(String path) {
        return path.replaceAll("^/+|/+$", "");
    }

    private static ApplicationContextException failure(String reason) {
        return new ApplicationContextException("The PgSTAC STAC API service " + reason
                + ": set the pgstac.service.name and pgstac.service.path system properties, or the"
                + " PGSTAC_SERVICE_NAME and PGSTAC_SERVICE_PATH environment variables, to unused values");
    }
}
