/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.platform.GeoServerExtensionsHelper;
import org.geoserver.platform.resource.Resource;
import org.geoserver.security.config.BasicAuthenticationFilterConfig;
import org.geoserver.security.config.SecurityConfig;
import org.geoserver.security.filter.GeoServerBasicAuthenticationFilter;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.hamcrest.CoreMatchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The migrations of the security configuration, and the change of the encryption of its passwords, load the
 * configurations and save them again. With environment parametrization active, what they save must still hold the
 * placeholders, not the values these have where GeoServer runs.
 */
public class SecurityMigrationPlaceholdersTest extends GeoServerSystemTestSupport {

    private static final String FILTER = "placeholderFilter";
    private static final String VARIABLE = "SECURITY_MIGRATION_TEST_VALUE";

    /** A filter configuration that resolves a placeholder in one of its fields, as those of some extensions do */
    public static class PlaceholderFilterConfig extends BasicAuthenticationFilterConfig {

        @Serial
        private static final long serialVersionUID = 1L;

        private String secret;

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        @Override
        public SecurityConfig clone(boolean allowEnvParametrization) {
            PlaceholderFilterConfig target = (PlaceholderFilterConfig) super.clone(allowEnvParametrization);
            GeoServerEnvironment environment = GeoServerExtensions.bean(GeoServerEnvironment.class);
            if (allowEnvParametrization && environment != null && GeoServerEnvironment.allowEnvParametrization()) {
                target.secret = (String) environment.resolveValue(secret);
            }
            return target;
        }
    }

    @Before
    public void setEnvironment() {
        System.setProperty(VARIABLE, "the-value");
        System.setProperty("ALLOW_ENV_PARAMETRIZATION", "true");
        GeoServerEnvironment.reloadAllowEnvParametrization();
    }

    @After
    public void clearEnvironment() {
        System.clearProperty(VARIABLE);
        System.clearProperty("ALLOW_ENV_PARAMETRIZATION");
        GeoServerEnvironment.reloadAllowEnvParametrization();
    }

    @Test
    public void testMigrationKeepsThePlaceholders() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();
        saveFilterWithPlaceholder(manager);

        manager.migrateFrom24();

        assertStoredWithPlaceholder(manager);
        assertEquals("the-value", ((PlaceholderFilterConfig) manager.loadFilterConfig(FILTER, true)).getSecret());
    }

    /** Changing the encryption of the passwords saves again every configuration that holds one. */
    @Test
    public void testPasswordEncryptionKeepsThePlaceholders() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();
        saveFilterWithPlaceholder(manager);

        // a provider that tells the configuration holds fields to encrypt, as those of LDAP and JDBC do
        GeoServerSecurityProvider provider = new GeoServerSecurityProvider() {
            @Override
            public Map<Class<?>, Set<String>> getFieldsForEncryption() {
                return Map.of(PlaceholderFilterConfig.class, Set.of());
            }
        };
        GeoServerExtensions.extensions(GeoServerSecurityProvider.class);
        GeoServerExtensionsHelper.singleton("placeholderProvider", provider, GeoServerSecurityProvider.class);
        try {
            assertThat(manager.lookupSecurityProviders(), CoreMatchers.hasItem(provider));

            manager.updateConfigurationFilesWithEncryptedFields();

            assertStoredWithPlaceholder(manager);
            assertEquals("the-value", ((PlaceholderFilterConfig) manager.loadFilterConfig(FILTER, true)).getSecret());
        } finally {
            GeoServerExtensionsHelper.clear();
        }
    }

    /** Saves the filter of the tests, in place of the one an earlier test left */
    private static void saveFilterWithPlaceholder(GeoServerSecurityManager manager) throws Exception {
        PlaceholderFilterConfig config = new PlaceholderFilterConfig();
        config.setName(FILTER);
        config.setClassName(GeoServerBasicAuthenticationFilter.class.getName());
        config.setSecret("${" + VARIABLE + "}");
        if (manager.listFilters().contains(FILTER)) {
            config.setId(manager.loadFilterConfig(FILTER, false).getId());
        }
        manager.saveFilter(config);

        // the filter works with the value, the data directory holds the placeholder
        assertEquals("the-value", ((PlaceholderFilterConfig) manager.loadFilterConfig(FILTER, true)).getSecret());
        assertStoredWithPlaceholder(manager);
    }

    private static void assertStoredWithPlaceholder(GeoServerSecurityManager manager) throws Exception {
        Resource file = manager.security().get("filter").get(FILTER).get("config.xml");
        String xml = new String(file.getContents(), StandardCharsets.UTF_8);
        assertThat(xml, CoreMatchers.containsString("<secret>${" + VARIABLE + "}</secret>"));
        assertThat(xml, CoreMatchers.not(CoreMatchers.containsString("the-value")));
    }
}
