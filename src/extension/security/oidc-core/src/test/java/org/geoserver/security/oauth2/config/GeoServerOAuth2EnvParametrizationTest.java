/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.config;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import jakarta.servlet.ServletRequestEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.geoserver.ows.util.KvpUtils;
import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.platform.resource.Resource;
import org.geoserver.security.GeoServerSecurityFilterChainProxy;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.config.SecurityManagerConfig;
import org.geoserver.security.oauth2.login.GeoServerOAuth2LoginAuthenticationFilter;
import org.geoserver.security.oauth2.login.MicrosoftEntraTenant;
import org.geoserver.security.validation.FilterConfigException;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geoserver.test.TestSetup;
import org.geoserver.test.TestSetupFrequency;
import org.hamcrest.CoreMatchers;
import org.hamcrest.Matchers;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.RequestContextListener;

/**
 * Environment parametrization of the OIDC filter configurations: with {@code -DALLOW_ENV_PARAMETRIZATION=true} the
 * <code>${...}</code> placeholders of their text fields are resolved for the running filter, while the configuration
 * that is saved and shown keeps them.
 */
@TestSetup(run = TestSetupFrequency.REPEAT)
public class GeoServerOAuth2EnvParametrizationTest extends GeoServerSystemTestSupport {

    private static final String FILTER = "oidcEnv";
    private static final String REGISTRATION_ID = FILTER + "__oidc";

    private static final String IDP = "OIDC_TEST_IDP";
    private static final String CLIENT_ID = "OIDC_TEST_CLIENT_ID";
    private static final String CLIENT_SECRET = "OIDC_TEST_CLIENT_SECRET";
    private static final String VALUE = "OIDC_TEST_VALUE";

    @Before
    public void setEnvironment() {
        System.setProperty(IDP, "https://idp.example.org/realms/test");
        System.setProperty(CLIENT_ID, "the-client");
        System.setProperty(CLIENT_SECRET, "the-secret");
        System.setProperty(VALUE, "resolved");
        setEnvParametrization(true);
    }

    @After
    public void clearEnvironment() {
        System.clearProperty(IDP);
        System.clearProperty(CLIENT_ID);
        System.clearProperty(CLIENT_SECRET);
        System.clearProperty(VALUE);
        setEnvParametrization(false);
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    /** No text field may be left out, whatever is added to the configuration later. */
    @Test
    public void testEveryTextFieldIsResolved() throws Exception {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        List<Field> textFields = textFields();
        List<String> names = textFields.stream().map(Field::getName).collect(Collectors.toList());
        assertThat(names, CoreMatchers.hasItems("oidcClientSecret", "oidcTokenUri", "msTenantId", "tokenRolesClaim"));
        for (Field field : textFields) {
            field.set(config, "a-${" + VALUE + "}");
        }

        GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        GeoServerOAuth2LoginFilterConfig copy = (GeoServerOAuth2LoginFilterConfig) config.clone(false);

        for (Field field : textFields) {
            assertEquals(field.getName(), "a-resolved", field.get(resolved));
            assertEquals(field.getName(), "a-${" + VALUE + "}", field.get(copy));
            assertEquals(field.getName(), "a-${" + VALUE + "}", field.get(config));
        }
    }

    @Test
    public void testResolvedValues() {
        GeoServerOAuth2LoginFilterConfig resolved =
                (GeoServerOAuth2LoginFilterConfig) placeholderConfig().clone(true);

        assertEquals("the-client", resolved.getOidcClientId());
        assertEquals("the-secret", resolved.getOidcClientSecret());
        assertEquals(
                "https://idp.example.org/realms/test/.well-known/openid-configuration", resolved.getOidcDiscoveryUri());
        assertEquals("https://idp.example.org/realms/test/authorize", resolved.getOidcAuthorizationUri());
        assertEquals("https://idp.example.org/realms/test/token", resolved.getOidcTokenUri());
        assertEquals("https://idp.example.org/realms/test/userinfo", resolved.getOidcUserInfoUri());
        assertEquals("https://idp.example.org/realms/test/jwks", resolved.getOidcJwkSetUri());
        assertEquals("https://idp.example.org/realms/test/logout", resolved.getOidcLogoutUri());
        // values without placeholders are untouched
        assertEquals("email", resolved.getOidcUserNameAttribute());
        assertEquals(FILTER, resolved.getName());
    }

    @Test
    public void testPlaceholdersKeptWithoutParametrization() {
        setEnvParametrization(false);

        GeoServerOAuth2LoginFilterConfig copy =
                (GeoServerOAuth2LoginFilterConfig) placeholderConfig().clone(true);

        assertEquals("${" + CLIENT_ID + "}", copy.getOidcClientId());
        assertEquals("${" + IDP + "}/token", copy.getOidcTokenUri());
    }

    @Test
    public void testUnknownPlaceholderLeftInPlace() {
        GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
        config.setTokenRolesClaim("${OIDC_TEST_NOT_DEFINED}");

        GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);

        assertEquals("${OIDC_TEST_NOT_DEFINED}", resolved.getTokenRolesClaim());
        assertEquals("the-client", resolved.getOidcClientId());
    }

    /** The forms a placeholder can take, and what becomes of each. */
    @Test
    public void testPlaceholderForms() {
        System.setProperty("OIDC_TEST_EMPTY", "");
        System.setProperty("OIDC_TEST_NESTED", "outer-${" + VALUE + "}");
        try {
            GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
            config.setOidcScopes("${OIDC_TEST_NOT_DEFINED:openid}");
            config.setTokenRolesClaim("${OIDC_TEST_EMPTY}");
            config.setOidcUserNameAttribute("${OIDC_TEST_NESTED}");
            config.setOidcLogoutUri("https://idp.example.org/${not closed");

            GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);

            // a default applies when nothing gives the placeholder a value
            assertEquals("openid", resolved.getOidcScopes());
            // a variable that is set, but empty, counts as one that is not set: the placeholder stays
            assertEquals("${OIDC_TEST_EMPTY}", resolved.getTokenRolesClaim());
            assertThat(resolved.unresolvedPlaceholders(), CoreMatchers.hasItem("tokenRolesClaim"));
            // a placeholder inside the value of a variable is resolved too
            assertEquals("outer-resolved", resolved.getOidcUserNameAttribute());
            // text that only looks like the start of a placeholder is left alone
            assertEquals("https://idp.example.org/${not closed", resolved.getOidcLogoutUri());
        } finally {
            System.clearProperty("OIDC_TEST_EMPTY");
            System.clearProperty("OIDC_TEST_NESTED");
        }
    }

    /**
     * A variable left empty must not lift a restriction without notice. The tenant of a Microsoft filter is one: with
     * no tenant, the accounts of any tenant can log in.
     */
    @Test
    public void testEmptyVariableDoesNotLiftTheTenantRestriction() {
        System.setProperty("OIDC_TEST_EMPTY", "");
        try {
            GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
            config.setOidcEnabled(false);
            config.setMsEnabled(true);
            config.setMsClientId("${" + CLIENT_ID + "}");
            config.setMsClientSecret("${" + CLIENT_SECRET + "}");
            config.setMsTenantId("${OIDC_TEST_EMPTY}");

            GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);

            assertEquals("the-client", resolved.getMsClientId());
            assertEquals("${OIDC_TEST_EMPTY}", resolved.getMsTenantId());
            assertNotNull(MicrosoftEntraTenant.normalize(resolved.getMsTenantId()));

            // and such a filter is not accepted when it is saved
            FilterConfigException e = assertThrows(
                    FilterConfigException.class, () -> getSecurityManager().saveFilter(config));
            assertEquals(OAuth2FilterConfigException.MS_TENANT_ID_INVALID, e.getId());
        } finally {
            System.clearProperty("OIDC_TEST_EMPTY");
        }
    }

    /** The placeholders nothing gave a value to are named, for the warning logged when the filter is set up. */
    @Test
    public void testUnresolvedPlaceholders() {
        GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
        config.setTokenRolesClaim("${OIDC_TEST_NOT_DEFINED}");

        GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        assertEquals(List.of("tokenRolesClaim"), resolved.unresolvedPlaceholders());

        // with environment parametrization switched off, every placeholder is one
        setEnvParametrization(false);
        resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        assertThat(
                resolved.unresolvedPlaceholders(),
                CoreMatchers.hasItems("oidcClientId", "oidcClientSecret", "oidcTokenUri", "tokenRolesClaim"));

        assertTrue(
                new GeoServerOAuth2LoginFilterConfig().unresolvedPlaceholders().isEmpty());
    }

    /**
     * An earlier version saved the redirect URIs as they came out of a Proxy Base URL made of request headers. They are
     * worked out again for every request: what the data directory holds in them is no placeholder left without a value.
     */
    @Test
    public void testUnresolvedPlaceholdersLeaveOutTheRedirectUris() throws Exception {
        String template = "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver/";
        GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
        config.setTokenRolesClaim("roles");

        // as XStream does when it reads config.xml: straight into the fields
        List<String> redirectUris = new ArrayList<>();
        for (Field field : GeoServerOAuth2LoginFilterConfig.class.getDeclaredFields()) {
            if (field.getType() == String.class
                    && !Modifier.isStatic(field.getModifiers())
                    && field.getName().endsWith("RedirectUri")) {
                field.setAccessible(true);
                field.set(config, template + field.getName());
                redirectUris.add(field.getName());
            }
        }
        assertThat(
                redirectUris,
                Matchers.containsInAnyOrder(
                        "baseRedirectUri",
                        "googleRedirectUri",
                        "gitHubRedirectUri",
                        "msRedirectUri",
                        "oidcRedirectUri",
                        "postLogoutRedirectUri"));

        GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        assertEquals(List.of(), resolved.unresolvedPlaceholders());
        // and none of them is used as it was saved
        for (String uri : List.of(
                resolved.getBaseRedirectUri(),
                resolved.getGoogleRedirectUri(),
                resolved.getGitHubRedirectUri(),
                resolved.getMsRedirectUri(),
                resolved.getOidcRedirectUri(),
                resolved.getPostLogoutRedirectUri())) {
            assertThat(uri, CoreMatchers.not(CoreMatchers.containsString("${")));
        }

        // the placeholders of the other fields are still told
        config.setTokenRolesClaim("${OIDC_TEST_NOT_DEFINED}");
        resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        assertEquals(List.of("tokenRolesClaim"), resolved.unresolvedPlaceholders());
    }

    /**
     * A copy is made through serialization, which drops the transient fields: the marks of the redirect URIs set by
     * hand. None may be lost, whatever is added to the configuration later.
     */
    @Test
    public void testTransientFieldsAreCopied() throws Exception {
        GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
        List<Field> marks = new ArrayList<>();
        for (Field field : GeoServerOAuth2LoginFilterConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isTransient(modifiers) && !Modifier.isStatic(modifiers)) {
                assertEquals(field.getName(), boolean.class, field.getType());
                field.setAccessible(true);
                field.setBoolean(config, true);
                marks.add(field);
            }
        }
        List<String> names = marks.stream().map(Field::getName).collect(Collectors.toList());
        assertThat(names, CoreMatchers.hasItems("baseRedirectUriExplicitlySet", "oidcRedirectUriExplicitlySet"));

        for (boolean resolve : new boolean[] {true, false}) {
            Object copy = config.clone(resolve);
            for (Field mark : marks) {
                assertTrue(mark.getName(), mark.getBoolean(copy));
            }
        }
    }

    /**
     * The redirect URIs follow the Proxy Base URL unless one has been set by hand. Resolving the placeholders must not
     * turn the computed ones into hand-set ones, and a copy must keep the hand-set ones.
     */
    @Test
    public void testRedirectUrisKeepFollowingTheBase() {
        GeoServerOAuth2LoginFilterConfig config = placeholderConfig();
        String computedBase = config.getBaseRedirectUri();

        GeoServerOAuth2LoginFilterConfig resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        System.setProperty("PROXY_BASE_URL", "https://moved.example.org/geoserver");
        try {
            assertEquals("https://moved.example.org/geoserver/", resolved.getBaseRedirectUri());
            assertEquals(
                    "https://moved.example.org/geoserver/web/login/oauth2/code/" + REGISTRATION_ID,
                    resolved.getOidcRedirectUri());
        } finally {
            System.clearProperty("PROXY_BASE_URL");
        }
        assertEquals(computedBase, resolved.getBaseRedirectUri());

        config.setBaseRedirectUri("https://by-hand.example.org/geoserver/");
        resolved = (GeoServerOAuth2LoginFilterConfig) config.clone(true);
        assertEquals("https://by-hand.example.org/geoserver/", resolved.getBaseRedirectUri());
        assertEquals(
                "https://by-hand.example.org/geoserver/web/login/oauth2/code/" + REGISTRATION_ID,
                resolved.getOidcRedirectUri());
    }

    @Test
    public void testResourceServerIssuer() {
        GeoServerOAuth2ResourceServerFilterConfig config = new GeoServerOAuth2ResourceServerFilterConfig();
        config.setName("${" + VALUE + "}-filter");
        config.setIssuerUri("${" + IDP + "}");

        GeoServerOAuth2ResourceServerFilterConfig resolved =
                (GeoServerOAuth2ResourceServerFilterConfig) config.clone(true);
        GeoServerOAuth2ResourceServerFilterConfig copy =
                (GeoServerOAuth2ResourceServerFilterConfig) config.clone(false);

        assertEquals("https://idp.example.org/realms/test", resolved.getIssuerUri());
        assertEquals("resolved-filter", resolved.getName());
        assertEquals("${" + IDP + "}", copy.getIssuerUri());
        assertEquals("${" + IDP + "}", config.getIssuerUri());

        setEnvParametrization(false);
        resolved = (GeoServerOAuth2ResourceServerFilterConfig) config.clone(true);
        assertEquals("${" + IDP + "}", resolved.getIssuerUri());
    }

    /** What is written to the data directory, and loaded again for editing, keeps the placeholders. */
    @Test
    public void testSavedConfigurationKeepsThePlaceholders() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();
        manager.saveFilter(placeholderConfig());

        Resource file = manager.security().get("filter").get(FILTER).get("config.xml");
        String xml = new String(file.getContents(), StandardCharsets.UTF_8);
        assertThat(xml, CoreMatchers.containsString("<oidcClientSecret>${" + CLIENT_SECRET + "}</oidcClientSecret>"));
        assertThat(xml, CoreMatchers.containsString("<oidcTokenUri>${" + IDP + "}/token</oidcTokenUri>"));
        assertThat(xml, CoreMatchers.not(CoreMatchers.containsString("the-secret")));

        GeoServerOAuth2LoginFilterConfig edited =
                (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(FILTER, false);
        assertEquals("${" + CLIENT_ID + "}", edited.getOidcClientId());
        GeoServerOAuth2LoginFilterConfig used =
                (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(FILTER, true);
        assertEquals("the-client", used.getOidcClientId());

        // saving it again, as the administration page does after an edit, keeps them too
        edited.setOidcScopes("openid email");
        manager.saveFilter(edited);
        xml = new String(file.getContents(), StandardCharsets.UTF_8);
        assertThat(xml, CoreMatchers.containsString("<oidcClientId>${" + CLIENT_ID + "}</oidcClientId>"));
        assertThat(xml, CoreMatchers.containsString("<oidcScopes>openid email</oidcScopes>"));
    }

    /** The checks made when saving apply to the values the filter will work with. */
    @Test
    public void testValidationOfTheResolvedValues() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();

        // the placeholder resolves to a plain http endpoint, while https is asked for
        System.setProperty(IDP, "http://idp.example.org/realms/test");
        FilterConfigException e =
                assertThrows(FilterConfigException.class, () -> manager.saveFilter(placeholderConfig()));
        assertEquals(OAuth2FilterConfigException.OAUTH2_USERAUTHURI_NOT_HTTPS, e.getId());

        // nothing defines the placeholder: what is left of it is no URL
        System.clearProperty(IDP);
        e = assertThrows(FilterConfigException.class, () -> manager.saveFilter(placeholderConfig()));
        assertEquals(OAuth2FilterConfigException.OAUTH2_USERAUTHURI_MALFORMED, e.getId());

        // and so it is with environment parametrization switched off
        System.setProperty(IDP, "https://idp.example.org/realms/test");
        setEnvParametrization(false);
        e = assertThrows(FilterConfigException.class, () -> manager.saveFilter(placeholderConfig()));
        assertEquals(OAuth2FilterConfigException.OAUTH2_USERAUTHURI_MALFORMED, e.getId());

        setEnvParametrization(true);
        manager.saveFilter(placeholderConfig());
    }

    /** The filter GeoServer builds sends the browser to the resolved endpoint, with the resolved client id. */
    @Test
    public void testFilterUsesTheResolvedValues() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();
        manager.saveFilter(placeholderConfig());
        SecurityManagerConfig securityConfig = manager.getSecurityConfig();
        securityConfig.getFilterChain().getRequestChainByName("web").setFilterNames(FILTER, "anonymous");
        manager.saveSecurityConfig(securityConfig);

        MockHttpServletRequest request = createRequest("web/oauth2/authorization/" + REGISTRATION_ID);
        new RequestContextListener().requestInitialized(new ServletRequestEvent(request.getServletContext(), request));
        MockHttpServletResponse response = new MockHttpServletResponse();
        GeoServerExtensions.bean(GeoServerSecurityFilterChainProxy.class)
                .doFilter(request, response, new MockFilterChain());

        assertEquals(302, response.getStatus());
        String location = response.getHeader("Location");
        assertThat(location, CoreMatchers.startsWith("https://idp.example.org/realms/test/authorize?"));
        Map<String, Object> kvp = KvpUtils.parseQueryString(location);
        assertThat(kvp, Matchers.hasEntry("client_id", "the-client"));
    }

    private static GeoServerOAuth2LoginFilterConfig placeholderConfig() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setName(FILTER);
        config.setClassName(GeoServerOAuth2LoginAuthenticationFilter.class.getName());
        config.setOidcEnabled(true);
        config.setOidcClientId("${" + CLIENT_ID + "}");
        config.setOidcClientSecret("${" + CLIENT_SECRET + "}");
        config.setOidcDiscoveryUri("${" + IDP + "}/.well-known/openid-configuration");
        config.setOidcAuthorizationUri("${" + IDP + "}/authorize");
        config.setOidcTokenUri("${" + IDP + "}/token");
        config.setOidcUserInfoUri("${" + IDP + "}/userinfo");
        config.setOidcJwkSetUri("${" + IDP + "}/jwks");
        config.setOidcLogoutUri("${" + IDP + "}/logout");
        config.setOidcUserNameAttribute("email");
        config.setRoleSource(OpenIdRoleSource.IdToken);
        config.setEnableRedirectAuthenticationEntryPoint(true);
        return config;
    }

    /** The fields of the login filter configuration that hold text written by the administrator */
    private static List<Field> textFields() {
        List<Field> fields = new ArrayList<>();
        for (Field field : GeoServerOAuth2LoginFilterConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (field.getType() == String.class && !Modifier.isStatic(modifiers) && !Modifier.isTransient(modifiers)) {
                field.setAccessible(true);
                fields.add(field);
            }
        }
        assertTrue(fields.size() > 30);
        return fields;
    }

    private static void setEnvParametrization(boolean allow) {
        if (allow) {
            System.setProperty("ALLOW_ENV_PARAMETRIZATION", "true");
        } else {
            System.clearProperty("ALLOW_ENV_PARAMETRIZATION");
        }
        GeoServerEnvironment.reloadAllowEnvParametrization();
    }
}
