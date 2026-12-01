/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.geoserver.config.util.XStreamPersister;
import org.geoserver.config.util.XStreamPersisterFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Unit tests for {@link GeoServerOAuth2LoginFilterConfig}, specifically covering the fixes in GEOS-11994:
 *
 * <ul>
 *   <li>Bug 1: {@code Optional.toString()} leak producing literal {@code "Optional[http://...]"} in redirect URIs
 *   <li>Bug 2: {@code PROXY_BASE_URL} environment variable / system property not consulted
 *   <li>JIRA #2: Stale redirect URIs after Proxy Base URL change (dynamic resolution)
 *   <li>JIRA #6: {@code oidcUserInfoUri} (and other optional fields) missing from {@code config.xml} on first save
 * </ul>
 */
public class GeoServerOAuth2LoginFilterConfigTest {

    private static final String CONFIG_XML_HEADER =
            "<org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig>\n" + "  <name>oidc</name>\n";

    private static final String CONFIG_XML_FOOTER =
            "</org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig>\n";

    private String testProxyBase;

    @Before
    public void setup() {
        // Ensure a clean state — no leftover system properties from other tests
        testProxyBase = System.clearProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE);
        System.clearProperty("PROXY_BASE_URL");
    }

    @After
    public void tearDown() {
        // put back the base the build sets for the whole module: the test classes that run next count on it
        if (testProxyBase != null) {
            System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, testProxyBase);
        } else {
            System.clearProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE);
        }
        System.clearProperty("PROXY_BASE_URL");
    }

    // ── Bug 1: Optional.toString() leak ─────────────────────────────────────

    /** Verify that baseRedirectUri never contains the literal "Optional[" wrapper. */
    @Test
    public void testBaseRedirectUri_noOptionalToStringLeak() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        String base = config.getBaseRedirectUri();
        assertNotNull(base);
        assertFalse("baseRedirectUri must not contain Optional.toString() wrapper", base.contains("Optional["));
    }

    /** Verify that per-provider redirect URIs never contain the literal "Optional[" wrapper. */
    @Test
    public void testRedirectUris_noOptionalToStringLeak() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertFalse(config.getOidcRedirectUri().contains("Optional["));
        assertFalse(config.getGoogleRedirectUri().contains("Optional["));
        assertFalse(config.getGitHubRedirectUri().contains("Optional["));
        assertFalse(config.getMsRedirectUri().contains("Optional["));
    }

    // ── Bug 2: PROXY_BASE_URL takes priority ────────────────────────────────

    /** PROXY_BASE_URL system property should take priority over the test fallback. */
    @Test
    public void testProxyBaseUrlSystemProperty_takesPriority() {
        System.setProperty("PROXY_BASE_URL", "https://proxy.example.com/geoserver");
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://fallback/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("https://proxy.example.com/geoserver/", config.getBaseRedirectUri());
    }

    /**
     * A PROXY_BASE_URL made of request headers cannot be resolved without a request: the template must not come out as
     * it is, the next source applies.
     */
    @Test
    public void testProxyBaseUrlTemplate_notReturnedRaw() {
        System.setProperty("PROXY_BASE_URL", "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver");
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://fallback/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("http://fallback/geoserver/", config.getBaseRedirectUri());
        assertEquals("http://fallback/geoserver/web/login/oauth2/code/oidc", config.getOidcRedirectUri());
        assertEquals("http://fallback/geoserver/web/", config.getPostLogoutRedirectUri());
    }

    /** With a request, and nothing to resolve the template with, the URL of the request applies. */
    @Test
    public void testProxyBaseUrlTemplate_fallsBackToRequestUrl() {
        System.setProperty("PROXY_BASE_URL", "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setScheme("https");
        request.setServerName("gs.example.com");
        request.setServerPort(443);
        request.setContextPath("/geoserver");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
            assertEquals("https://gs.example.com/geoserver/", config.getBaseRedirectUri());
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    public void testRedirectUri_byRegistrationId() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://example/gs");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setName("myFilter");

        assertEquals(config.getOidcRedirectUri(), config.getRedirectUri("myFilter__oidc"));
        assertEquals(config.getGoogleRedirectUri(), config.getRedirectUri("myFilter__google"));
        assertEquals(config.getGitHubRedirectUri(), config.getRedirectUri("myFilter__gitHub"));
        assertEquals(config.getMsRedirectUri(), config.getRedirectUri("myFilter__microsoft"));
        assertEquals(config.getOidcRedirectUri(), config.getRedirectUri("oidc"));
        assertNull(config.getRedirectUri("myFilter__unknown"));
        assertNull(config.getRedirectUri(null));

        // the registration of another filter, whose requests can come through this one
        assertEquals("http://example/gs/web/login/oauth2/code/other__oidc", config.getRedirectUri("other__oidc"));
        assertEquals("http://example/gs/web/login/oauth2/code/other__google", config.getRedirectUri("other__google"));
        assertNull(config.getRedirectUri("other__unknown"));
    }

    /**
     * A filter saved by a version that did not resolve the Proxy Base URL may hold its template as the base. With
     * nothing else to go by, as when the filter is built at startup, the template must not be used.
     */
    @Test
    public void testStoredBaseRedirectUriTemplate_notUsed() throws Exception {
        String template = "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver/";
        GeoServerOAuth2LoginFilterConfig config = load(CONFIG_XML_HEADER
                + "  <baseRedirectUri>" + template + "</baseRedirectUri>\n"
                + "  <oidcEnabled>true</oidcEnabled>\n"
                + CONFIG_XML_FOOTER);

        assertNull(config.getBaseRedirectUri());
        assertFalse(config.getOidcRedirectUri().contains("${"));
        assertFalse(config.getGoogleRedirectUri().contains("${"));

        // a stored URL is still the fallback
        config = load(CONFIG_XML_HEADER
                + "  <baseRedirectUri>https://stored.example.org/geoserver/</baseRedirectUri>\n"
                + CONFIG_XML_FOOTER);
        assertEquals("https://stored.example.org/geoserver/", config.getBaseRedirectUri());
    }

    /** What a request may contribute as the public URL of GeoServer: an http or https URL, and nothing more. */
    @Test
    public void testIsPublicUrl() {
        for (String url : List.of(
                "http://localhost:8080/geoserver/",
                "https://gs.example.org/geoserver",
                "HTTPS://GS.Example.org",
                "https://my_host.internal:8443/a/b%20c/",
                "https://10.0.0.1/geoserver//",
                "https://[2001:db8::1]:8443/geoserver/")) {
            assertTrue(url, GeoServerOAuth2LoginFilterConfig.isPublicUrl(url));
        }
        for (String url : Arrays.asList(
                null,
                "",
                "/geoserver/",
                "gs.example.org/geoserver",
                "ftp://gs.example.org/geoserver",
                "javascript://alert(1)/geoserver",
                "https:///geoserver/",
                "https://user:password@gs.example.org/geoserver",
                "https://gs.example.org/geoserver?a=b",
                "https://gs.example.org#fragment/geoserver",
                "https://gs.example.org, internal.example.org/geoserver",
                "https://gs{0}.example.org/geoserver",
                "https://gs example.org/geoserver",
                "https://gs.example.org/geo\r\nserver",
                "https://gs.example.org/a%zz",
                "https://${X-Forwarded-Host}/geoserver",
                "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver")) {
            assertFalse(url, GeoServerOAuth2LoginFilterConfig.isPublicUrl(url));
        }
    }

    /** PROXY_BASE_URL should have a trailing slash appended if missing. */
    @Test
    public void testProxyBaseUrl_trailingSlashAppended() {
        System.setProperty("PROXY_BASE_URL", "https://proxy.example.com/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertTrue(config.getBaseRedirectUri().endsWith("/"));
    }

    /** PROXY_BASE_URL should not double-add a trailing slash if already present. */
    @Test
    public void testProxyBaseUrl_trailingSlashNotDoubled() {
        System.setProperty("PROXY_BASE_URL", "https://proxy.example.com/geoserver/");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("https://proxy.example.com/geoserver/", config.getBaseRedirectUri());
    }

    // ── JIRA #2: Dynamic redirect URI resolution ────────────────────────────

    /** Redirect URIs should reflect the current base dynamically, without needing calculateRedirectUris(). */
    @Test
    public void testRedirectUris_dynamicallyReflectCurrentBase() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://host-a/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("http://host-a/geoserver/web/login/oauth2/code/oidc", config.getOidcRedirectUri());

        // Simulate a Proxy Base URL change (e.g. admin updated global settings)
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://host-b/geoserver");

        // Getters are now dynamic — they immediately reflect the new base without
        // requiring a call to calculateRedirectUris()
        assertEquals("http://host-b/geoserver/web/login/oauth2/code/oidc", config.getOidcRedirectUri());
    }

    /** When setBaseRedirectUri is called explicitly, the set value should be honored. */
    @Test
    public void testSetBaseRedirectUri_honorsExplicitValue() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://dynamic/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setBaseRedirectUri("http://explicit:8080/geoserver/");
        config.calculateRedirectUris();

        assertEquals("http://explicit:8080/geoserver/", config.getBaseRedirectUri());
        assertEquals("http://explicit:8080/geoserver/web/login/oauth2/code/oidc", config.getOidcRedirectUri());
    }

    /** All four provider redirect URIs should use the same dynamic base. */
    @Test
    public void testAllProviderRedirectUris_useSameBase() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://example/gs");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        String base = "http://example/gs/web/login/oauth2/code/";
        assertEquals(base + "oidc", config.getOidcRedirectUri());
        assertEquals(base + "google", config.getGoogleRedirectUri());
        assertEquals(base + "gitHub", config.getGitHubRedirectUri());
        assertEquals(base + "microsoft", config.getMsRedirectUri());
    }

    /**
     * The single-provider auto-redirect entry-point URL must be properly delimited and scoped: a slash between
     * {@code /authorization} and the registration ID, and the registration ID must use the scoped
     * {@code <filterName>__<provider>} form introduced by PR #9499. Before this fix the method produced
     * {@code .../web/oauth2/authorizationoidc} (no slash, unscoped) which broke the auto-redirect loop when only one
     * provider was enabled.
     */
    @Test
    public void testAuthenticationEntryPointRedirectUri_isScopedAndProperlyDelimited() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://example/gs");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setName("myfilter");
        config.setOidcEnabled(true);

        assertEquals(
                "http://example/gs/web/oauth2/authorization/myfilter__oidc",
                config.getAuthenticationEntryPointRedirectUri());
    }

    /**
     * With no filter name set, the entry-point URL falls back to the un-scoped form (the scoped-registration helper
     * degrades gracefully when name is null/blank). This keeps construction-time invocations working before XStream
     * populates the {@code name} field.
     */
    @Test
    public void testAuthenticationEntryPointRedirectUri_noFilterNameFallsBackUnscoped() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://example/gs");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setOidcEnabled(true);

        assertEquals(
                "http://example/gs/web/oauth2/authorization/oidc", config.getAuthenticationEntryPointRedirectUri());
    }

    // ── JIRA #6: Empty-to-null normalization ────────────────────────────────

    /** Setting an optional URI to empty string should normalize to null. */
    @Test
    public void testSetOidcUserInfoUri_emptyNormalizesToNull() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setOidcUserInfoUri("http://example.com/userinfo");
        assertEquals("http://example.com/userinfo", config.getOidcUserInfoUri());

        config.setOidcUserInfoUri("");
        assertNull(config.getOidcUserInfoUri());
    }

    /** Setting an optional URI to blank string should normalize to null. */
    @Test
    public void testSetOidcUserInfoUri_blankNormalizesToNull() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setOidcUserInfoUri("   ");
        assertNull(config.getOidcUserInfoUri());
    }

    /** Setting an optional URI to null should stay null (not throw). */
    @Test
    public void testSetOidcUserInfoUri_nullStaysNull() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setOidcUserInfoUri(null);
        assertNull(config.getOidcUserInfoUri());
    }

    /** Verify normalization applies to all optional string setters. */
    @Test
    public void testEmptyNormalization_allOptionalSetters() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setOidcLogoutUri("");
        assertNull("oidcLogoutUri", config.getOidcLogoutUri());

        config.setOidcResponseMode("");
        assertNull("oidcResponseMode", config.getOidcResponseMode());

        config.setOidcDiscoveryUri("");
        assertNull("oidcDiscoveryUri", config.getOidcDiscoveryUri());

        config.setOidcJwsAlgorithmName("");
        assertNull("oidcJwsAlgorithmName", config.getOidcJwsAlgorithmName());

        config.setOidcIntrospectionUrl("");
        assertNull("oidcIntrospectionUrl", config.getOidcIntrospectionUrl());

        config.setPostLogoutRedirectUri("");
        assertNull("postLogoutRedirectUri", config.getPostLogoutRedirectUri());

        config.setTokenRolesClaim("");
        assertNull("tokenRolesClaim", config.getTokenRolesClaim());

        config.setRoleConverterString("");
        assertNull("roleConverterString", config.getRoleConverterString());

        config.setMsGraphAppRoleAssignmentsObjectId("");
        assertNull("msGraphAppRoleAssignmentsObjectId", config.getMsGraphAppRoleAssignmentsObjectId());
    }

    /** Valid non-empty values should be preserved, not normalized away. */
    @Test
    public void testNormalization_validValuesPreserved() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setOidcUserInfoUri("http://example.com/userinfo");
        assertEquals("http://example.com/userinfo", config.getOidcUserInfoUri());

        config.setOidcLogoutUri("http://example.com/logout");
        assertEquals("http://example.com/logout", config.getOidcLogoutUri());

        config.setOidcResponseMode("query");
        assertEquals("query", config.getOidcResponseMode());
    }

    // ── Dropdown selector (new in v2) ───────────────────────────────────────

    /** Verify that setSelectedProvider enables only the selected provider. */
    @Test
    public void testSelectedProvider_mutuallyExclusive() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setSelectedProvider("google");
        assertTrue(config.isGoogleEnabled());
        assertFalse(config.isOidcEnabled());
        assertFalse(config.isGitHubEnabled());
        assertFalse(config.isMsEnabled());
        assertEquals("google", config.getSelectedProvider());

        config.setSelectedProvider("oidc");
        assertTrue(config.isOidcEnabled());
        assertFalse(config.isGoogleEnabled());
        assertEquals("oidc", config.getSelectedProvider());
    }

    /** Default provider should be OIDC when none is explicitly enabled. */
    @Test
    public void testSelectedProvider_defaultsToOidc() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        assertEquals("oidc", config.getSelectedProvider());
    }

    // ── unwrapToString: handles Optional<String> from GeoServer 3.x ─────────

    /** unwrapToString should extract the inner value from Optional.of(string). */
    @Test
    public void testUnwrapToString_unwrapsOptionalString() {
        Object optValue = Optional.of("https://example.com/geoserver");
        String result = GeoServerOAuth2LoginFilterConfig.unwrapToString(optValue);
        assertEquals("https://example.com/geoserver", result);
        assertFalse("Must not contain Optional[ wrapper", result.contains("Optional["));
    }

    /** unwrapToString should return null for Optional.empty(). */
    @Test
    public void testUnwrapToString_emptyOptionalReturnsNull() {
        assertNull(GeoServerOAuth2LoginFilterConfig.unwrapToString(Optional.empty()));
    }

    /** unwrapToString should pass through a plain String unchanged. */
    @Test
    public void testUnwrapToString_plainStringPassesThrough() {
        assertEquals(
                "https://example.com/geoserver",
                GeoServerOAuth2LoginFilterConfig.unwrapToString("https://example.com/geoserver"));
    }

    /** unwrapToString should return null for null input. */
    @Test
    public void testUnwrapToString_nullReturnsNull() {
        assertNull(GeoServerOAuth2LoginFilterConfig.unwrapToString(null));
    }

    // ── Dynamic postLogoutRedirectUri ───────────────────────────────────────

    /** postLogoutRedirectUri should dynamically reflect the current base URI. */
    @Test
    public void testPostLogoutRedirectUri_dynamicallyReflectsCurrentBase() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://host-a/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("http://host-a/geoserver/web/", config.getPostLogoutRedirectUri());

        // Simulate a Proxy Base URL change
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://host-b/geoserver");

        // Should reflect the new base immediately
        assertEquals("http://host-b/geoserver/web/", config.getPostLogoutRedirectUri());
    }

    /**
     * Each filter instance produces redirect URIs scoped to its name. Without scoping, multiple OIDC filters in the
     * same GeoServer would share an identical callback URL — Keycloak / IdP cannot route the callback to the right
     * Spring {@code ClientRegistration} by URL alone, and the system has to rely entirely on the session-stored state
     * parameter, which is fragile across browser tabs and IdP behaviours. With scoping, each filter's callback URL
     * carries its own scoped registration ID (e.g. {@code keycloak-prod__oidc}) and the routing is unambiguous.
     */
    @Test
    public void testRedirectUris_scopedToFilterName() {
        System.setProperty(
                GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://gs.example.com/geoserver");

        GeoServerOAuth2LoginFilterConfig primary = new GeoServerOAuth2LoginFilterConfig();
        primary.setName("keycloak-prod");
        primary.calculateRedirectUris();

        GeoServerOAuth2LoginFilterConfig secondary = new GeoServerOAuth2LoginFilterConfig();
        secondary.setName("auth0-staging");
        secondary.calculateRedirectUris();

        String base = "http://gs.example.com/geoserver/web/login/oauth2/code/";
        assertEquals(base + "keycloak-prod__oidc", primary.getOidcRedirectUri());
        assertEquals(base + "keycloak-prod__google", primary.getGoogleRedirectUri());
        assertEquals(base + "keycloak-prod__gitHub", primary.getGitHubRedirectUri());
        assertEquals(base + "keycloak-prod__microsoft", primary.getMsRedirectUri());

        assertEquals(base + "auth0-staging__oidc", secondary.getOidcRedirectUri());

        // Pairwise distinctness — the per-filter routing depends on this.
        assertNotEquals(primary.getOidcRedirectUri(), secondary.getOidcRedirectUri());
    }

    /**
     * Backwards-compatibility: when the filter has no name yet (e.g. just-constructed config, before the security
     * manager assigns the name from the saved XML), the redirect URI falls back to the un-scoped base form. This keeps
     * the no-name code path well-defined; once the filter name is set and
     * {@link GeoServerOAuth2LoginFilterConfig#calculateRedirectUris()} is called by the provider, the URI is upgraded
     * to the scoped form.
     */
    @Test
    public void testRedirectUris_unscopedWhenFilterNameMissing() {
        System.setProperty(
                GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://gs.example.com/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        // intentionally no setName() — simulates the just-constructed / pre-deserialize state
        config.calculateRedirectUris();

        assertEquals("http://gs.example.com/geoserver/web/login/oauth2/code/oidc", config.getOidcRedirectUri());
    }

    /** All three UI fields should use the same dynamic base. */
    @Test
    public void testAllThreeUiFields_useSameDynamicBase() {
        System.setProperty(
                GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE,
                "https://geoserver-dev.corp.example.com/geoserver");
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals("https://geoserver-dev.corp.example.com/geoserver/", config.getBaseRedirectUri());
        assertEquals("https://geoserver-dev.corp.example.com/geoserver/web/", config.getPostLogoutRedirectUri());
        assertEquals(
                "https://geoserver-dev.corp.example.com/geoserver/web/login/oauth2/code/oidc",
                config.getOidcRedirectUri());
    }

    // -- allowAdminLogin ----------------------------------------------------

    /** A config that was never told otherwise allows the provider to assert "admin". */
    @Test
    public void testAllowAdminLogin_defaultsToTrue() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertEquals(Boolean.TRUE, config.getAllowAdminLogin());
    }

    /** An explicit false is honoured, and so is an explicit true. */
    @Test
    public void testAllowAdminLogin_explicitValuesHonoured() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        config.setAllowAdminLogin(Boolean.FALSE);
        assertEquals(Boolean.FALSE, config.getAllowAdminLogin());

        config.setAllowAdminLogin(Boolean.TRUE);
        assertEquals(Boolean.TRUE, config.getAllowAdminLogin());
    }

    /** Clearing the value returns to the default rather than to false. */
    @Test
    public void testAllowAdminLogin_nullFallsBackToTrue() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setAllowAdminLogin(Boolean.FALSE);

        config.setAllowAdminLogin(null);

        assertEquals(Boolean.TRUE, config.getAllowAdminLogin());
    }

    /** "root" is never assertable by a provider, whatever allowAdminLogin says. */
    @Test
    public void testIsPrincipalBlocked_rootAlwaysBlocked() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertTrue(config.isPrincipalBlocked("root"));
        assertTrue(config.isPrincipalBlocked("ROOT"));

        config.setAllowAdminLogin(Boolean.TRUE);
        assertTrue(config.isPrincipalBlocked("root"));

        config.setAllowAdminLogin(Boolean.FALSE);
        assertTrue(config.isPrincipalBlocked("root"));
    }

    /** "admin" is blocked only when the option is off, and the comparison ignores case. */
    @Test
    public void testIsPrincipalBlocked_adminFollowsTheFlag() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();

        assertFalse(config.isPrincipalBlocked("admin"));
        assertFalse(config.isPrincipalBlocked("Admin"));

        config.setAllowAdminLogin(Boolean.FALSE);
        assertTrue(config.isPrincipalBlocked("admin"));
        assertTrue(config.isPrincipalBlocked("ADMIN"));
    }

    /** Ordinary principals are never blocked, and a missing principal is not a built-in account. */
    @Test
    public void testIsPrincipalBlocked_regularPrincipalsUnaffected() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setAllowAdminLogin(Boolean.FALSE);

        assertFalse(config.isPrincipalBlocked("james"));
        assertFalse(config.isPrincipalBlocked("administrator"));
        assertFalse(config.isPrincipalBlocked("rooted"));
        assertFalse(config.isPrincipalBlocked(null));
    }

    /**
     * A config.xml written before this option existed has no allowAdminLogin element. Security configurations are
     * deserialized through an Unsafe-based reflection provider, so neither the constructor nor the field initializers
     * run: the value has to come from the getter, not from a field default. This is the upgrade path, so it is worth
     * asserting against the real persister rather than a hand-built object.
     */
    @Test
    public void testAllowAdminLogin_absentFromXmlDeserializesToTrue() throws Exception {
        String xml = CONFIG_XML_HEADER + "  <oidcEnabled>true</oidcEnabled>\n" + CONFIG_XML_FOOTER;

        GeoServerOAuth2LoginFilterConfig config = load(xml);

        assertEquals("oidc", config.getName());
        assertEquals(Boolean.TRUE, config.getAllowAdminLogin());
    }

    /** An explicitly disabled option is read back as disabled. */
    @Test
    public void testAllowAdminLogin_falseInXmlDeserializesToFalse() throws Exception {
        String xml = CONFIG_XML_HEADER
                + "  <oidcEnabled>true</oidcEnabled>\n"
                + "  <allowAdminLogin>false</allowAdminLogin>\n"
                + CONFIG_XML_FOOTER;

        GeoServerOAuth2LoginFilterConfig config = load(xml);

        assertEquals(Boolean.FALSE, config.getAllowAdminLogin());
        assertTrue(config.isPrincipalBlocked("admin"));
    }

    private GeoServerOAuth2LoginFilterConfig load(String xml) throws Exception {
        XStreamPersister persister = new XStreamPersisterFactory().createXMLPersister();
        try (ByteArrayInputStream in = new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))) {
            return persister.load(in, GeoServerOAuth2LoginFilterConfig.class);
        }
    }
}
