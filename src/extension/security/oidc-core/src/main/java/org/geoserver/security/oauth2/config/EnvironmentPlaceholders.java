/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.config;

import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.platform.GeoServerExtensions;

/**
 * Resolves the <code>${...}</code> placeholders of a configuration value through {@link GeoServerEnvironment}, as
 * GeoServer does for the rest of its configuration when started with {@code -DALLOW_ENV_PARAMETRIZATION=true}.
 */
final class EnvironmentPlaceholders {

    private EnvironmentPlaceholders() {}

    /**
     * @param value a configuration value, may be {@code null}
     * @return the value with its placeholders resolved. It is returned as it is when environment parametrization is not
     *     active, and a placeholder with no matching property is left in place. So is one that would leave the value
     *     empty: a variable that is defined, but empty, counts as one that is not defined, so that it cannot silently
     *     switch off what the value is there for.
     */
    static String resolve(String value) {
        if (value == null || !GeoServerEnvironment.allowEnvParametrization()) {
            return value;
        }
        GeoServerEnvironment environment = GeoServerExtensions.bean(GeoServerEnvironment.class);
        if (environment == null) {
            return value;
        }
        Object resolved = environment.resolveValue(value);
        return resolved != null && !resolved.toString().isBlank() ? resolved.toString() : value;
    }
}
