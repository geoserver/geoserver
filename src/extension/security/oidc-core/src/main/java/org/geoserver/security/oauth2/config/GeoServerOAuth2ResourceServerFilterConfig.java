/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.config;

import java.io.Serial;
import org.geoserver.security.config.PreAuthenticatedUserNameFilterConfig;
import org.geoserver.security.config.SecurityAuthFilterConfig;
import org.geoserver.security.config.SecurityConfig;

/**
 * Configuration for {@link GeoServerOAuth2ResourceServerAuthenticationFilter}.
 *
 * <p>Used for the "Resource Server" use case. Implementation is unfinished, because a different GS extension supports
 * this case already. Filter is not offered in UI. This code is never executed.
 *
 * @author awaterme
 */
public class GeoServerOAuth2ResourceServerFilterConfig extends PreAuthenticatedUserNameFilterConfig
        implements SecurityAuthFilterConfig {

    @Serial
    private static final long serialVersionUID = -8581346584859849111L;

    /**
     * Add extra logging. NOTE: this might spill confidential information to the log - do not turn on in normal
     * operation!
     */
    boolean allowUnSecureLogging = false;

    private String issuerUri;

    public GeoServerOAuth2ResourceServerFilterConfig() {
        super();
    }

    /** @return the issuerUri */
    public String getIssuerUri() {
        return issuerUri;
    }

    /** @param pIssuerUri the issuerUri to set */
    public void setIssuerUri(String pIssuerUri) {
        issuerUri = pIssuerUri;
    }

    /**
     * Copies this configuration. When asked to, and with environment parametrization active
     * ({@code -DALLOW_ENV_PARAMETRIZATION=true}), the <code>${...}</code> placeholders of the issuer URI are resolved
     * in the copy, while this configuration keeps them.
     */
    @Override
    public SecurityConfig clone(boolean allowEnvParametrization) {
        GeoServerOAuth2ResourceServerFilterConfig target =
                (GeoServerOAuth2ResourceServerFilterConfig) super.clone(allowEnvParametrization);
        if (allowEnvParametrization) {
            target.issuerUri = EnvironmentPlaceholders.resolve(target.issuerUri);
        }
        return target;
    }
}
