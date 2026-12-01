/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import jakarta.servlet.ServletRequestEvent;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.geoserver.config.GeoServerInfo;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.ows.HTTPHeadersCollector;
import org.geoserver.ows.util.KvpUtils;
import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.security.GeoServerSecurityFilterChainProxy;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.config.SecurityManagerConfig;
import org.geoserver.security.filter.GeoServerLogoutFilter;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.geoserver.security.oauth2.config.OpenIdRoleSource;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.hamcrest.CoreMatchers;
import org.hamcrest.Matchers;
import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.RequestContextListener;

/**
 * Checks where the OIDC login filter sends the browser for every form the Proxy Base URL of GeoServer can take: a fixed
 * URL, a template made of request headers, a value with environment placeholders, and the two together.
 */
public class GeoServerOAuth2LoginProxyBaseUrlTest extends GeoServerSystemTestSupport {

    private static final String FILTER = "oidcProxyBase";
    private static final String REGISTRATION_ID = FILTER + "__oidc";
    private static final String IDP = "https://idp.example.org";

    /** The URL of the requests {@link #createRequest(String)} makes, when nothing says otherwise */
    private static final String REQUEST_BASE = "http://localhost:8080/geoserver/";

    private static final String HEADER_TEMPLATE = "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver";

    private static final String ENV_PUBLIC_URL = "OIDC_TEST_PUBLIC_URL";
    private static final String ENV_PUBLIC_HOST = "OIDC_TEST_PUBLIC_HOST";

    private static final Map<String, String> NO_HEADERS = Map.of();

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        // the base to use where there is no request, as when the filter is saved below
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");

        getSecurityManager().saveFilter(filterConfig(FILTER));
        setWebChain(FILTER, "anonymous");
    }

    private static GeoServerOAuth2LoginFilterConfig filterConfig(String name) {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        config.setName(name);
        config.setClassName(GeoServerOAuth2LoginAuthenticationFilter.class.getName());
        config.setOidcEnabled(true);
        config.setOidcClientId("client");
        config.setOidcClientSecret("secret");
        config.setOidcAuthorizationUri(IDP + "/authorize");
        config.setOidcTokenUri(IDP + "/token");
        config.setOidcUserInfoUri(IDP + "/userinfo");
        config.setOidcJwkSetUri(IDP + "/jwks");
        config.setOidcLogoutUri(IDP + "/logout");
        config.setOidcUserNameAttribute("email");
        config.setRoleSource(OpenIdRoleSource.IdToken);
        config.setEnableRedirectAuthenticationEntryPoint(true);
        return config;
    }

    private void setWebChain(String... filterNames) throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();
        SecurityManagerConfig securityConfig = manager.getSecurityConfig();
        securityConfig.getFilterChain().getRequestChainByName("web").setFilterNames(filterNames);
        manager.saveSecurityConfig(securityConfig);
    }

    @After
    public void resetProxyBaseUrl() {
        setProxyBaseUrl(null, false);
        setEnvParametrization(false);
        System.clearProperty("PROXY_BASE_URL");
        System.clearProperty("PROXY_BASE_URL_HEADERS");
        System.clearProperty(ENV_PUBLIC_URL);
        System.clearProperty(ENV_PUBLIC_HOST);
    }

    @Test
    public void testNoProxyBaseUrl() throws Exception {
        assertPublicBase(REQUEST_BASE, NO_HEADERS);
    }

    @Test
    public void testFixedProxyBaseUrl() throws Exception {
        setProxyBaseUrl("https://fixed.example.org/gs", false);

        assertPublicBase("https://fixed.example.org/gs/", NO_HEADERS);
        assertPublicBase("https://fixed.example.org/gs/", forwarded("https", "gs.example.org"));
    }

    @Test
    public void testHeaderTemplate() throws Exception {
        setProxyBaseUrl(HEADER_TEMPLATE, true);

        assertPublicBase("https://gs.example.org/geoserver/", forwarded("https", "gs.example.org"));
        // resolved for every request, not once for all
        assertPublicBase("http://other.example.org:8443/geoserver/", forwarded("http", "other.example.org:8443"));
        // a request that did not come through the proxy keeps its own URL
        assertPublicBase(REQUEST_BASE, NO_HEADERS);
    }

    /** Environment parametrization is applied first: it must leave the placeholders of the headers alone. */
    @Test
    public void testHeaderTemplateWithEnvParametrization() throws Exception {
        setEnvParametrization(true);
        setProxyBaseUrl(HEADER_TEMPLATE, true);

        assertPublicBase("https://gs.example.org/geoserver/", forwarded("https", "gs.example.org"));
        assertPublicBase(REQUEST_BASE, NO_HEADERS);
    }

    @Test
    public void testHeaderTemplateInSystemProperty() throws Exception {
        System.setProperty("PROXY_BASE_URL", HEADER_TEMPLATE);
        System.setProperty("PROXY_BASE_URL_HEADERS", "true");

        assertPublicBase("https://gs.example.org/geoserver/", forwarded("https", "gs.example.org"));
    }

    @Test
    public void testEnvironmentPlaceholder() throws Exception {
        setEnvParametrization(true);
        System.setProperty(ENV_PUBLIC_URL, "https://env.example.org");
        setProxyBaseUrl("${" + ENV_PUBLIC_URL + "}/geoserver", false);

        assertPublicBase("https://env.example.org/geoserver/", NO_HEADERS);
        // it does not depend on a request, so it is known when the filter is built at startup too
        assertEquals("https://env.example.org/geoserver/", new GeoServerOAuth2LoginFilterConfig().getBaseRedirectUri());
    }

    @Test
    public void testEnvironmentPlaceholderAndHeaders() throws Exception {
        setEnvParametrization(true);
        System.setProperty(ENV_PUBLIC_HOST, "env.example.org");
        setProxyBaseUrl("${X-Forwarded-Proto}://${" + ENV_PUBLIC_HOST + "}/geoserver", true);

        assertPublicBase("https://env.example.org/geoserver/", forwarded("https", "gs.example.org"));
    }

    /** A placeholder that cannot be resolved must never reach the browser, nor the URI templates of Spring. */
    @Test
    public void testUnresolvedPlaceholder() throws Exception {
        // an environment placeholder, with environment parametrization switched off
        System.setProperty(ENV_PUBLIC_URL, "https://env.example.org");
        setProxyBaseUrl("${" + ENV_PUBLIC_URL + "}/geoserver", false);
        assertPublicBase(REQUEST_BASE, NO_HEADERS);

        // a header template, with the use of the headers switched off
        setProxyBaseUrl(HEADER_TEMPLATE, false);
        assertPublicBase(REQUEST_BASE, forwarded("https", "gs.example.org"));

        // outside a request the test fallback of the module applies, not the template
        String base = new GeoServerOAuth2LoginFilterConfig().getBaseRedirectUri();
        assertThat(base, CoreMatchers.not(CoreMatchers.containsString("${")));
    }

    /** With the header template in place the filter could not be saved: "Syntax error in Redirect URI". */
    @Test
    public void testSaveFilterWithHeaderTemplate() throws Exception {
        setProxyBaseUrl(HEADER_TEMPLATE, true);
        GeoServerSecurityManager manager = getSecurityManager();

        // the administration page and the REST API save the filter inside a request
        MockHttpServletRequest request = createRequest("web/");
        forwarded("https", "gs.example.org").forEach(request::addHeader);
        new RequestContextListener().requestInitialized(new ServletRequestEvent(request.getServletContext(), request));
        try {
            GeoServerOAuth2LoginFilterConfig config =
                    (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(FILTER, false);
            assertEquals(
                    "https://gs.example.org/geoserver/web/login/oauth2/code/" + REGISTRATION_ID,
                    config.getOidcRedirectUri());
            manager.saveFilter(config);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        assertPublicBase("https://gs.example.org/geoserver/", forwarded("https", "gs.example.org"));
    }

    /**
     * The logout handler is set up when the filter is built, with no request around. The URL it tells the identity
     * provider to come back to must be the one of the request that logs out.
     */
    @Test
    public void testPostLogoutRedirectUri() throws Exception {
        setProxyBaseUrl(HEADER_TEMPLATE, true);

        assertEquals(
                "https://gs.example.org/geoserver/web/", postLogoutRedirectUri(forwarded("https", "gs.example.org")));
    }

    /**
     * A header template copies in whatever the headers hold. When the result is not an http or https URL, the URL of
     * the request applies: nothing else may reach the Location header, the redirect URI or the logout, and none of them
     * may fail.
     */
    @Test
    public void testHeadersThatGiveNoUrl() throws Exception {
        setProxyBaseUrl(HEADER_TEMPLATE, true);

        for (Map<String, String> headers : List.of(
                forwarded("javascript", "alert(1)"),
                forwarded("ftp", "gs.example.org"),
                forwarded("https", ""),
                forwarded("https", "user:password@gs.example.org"),
                forwarded("https", "gs.example.org#fragment"),
                forwarded("https", "gs.example.org, internal.example.org"),
                forwarded("https", "gs{0}.example.org"),
                forwarded("https", "gs example.org"),
                forwarded("https", "gs.example.org\r\nX-Injected: 1"))) {
            assertPublicBase(REQUEST_BASE, headers);
            assertEquals(headers.toString(), REQUEST_BASE + "web/", postLogoutRedirectUri(headers));
        }
    }

    /**
     * The login filters of a chain share their client registrations, so the request for a registration of the second
     * filter goes through the first one. Its redirect URI must stay the one of the filter it belongs to.
     */
    @Test
    public void testRedirectUriOfAnotherFilterOnTheChain() throws Exception {
        String second = "oidcSecond";
        GeoServerSecurityManager manager = getSecurityManager();
        manager.saveFilter(filterConfig(second));
        setWebChain(FILTER, second, "anonymous");
        try {
            setProxyBaseUrl(HEADER_TEMPLATE, true);

            MockHttpServletRequest request = createRequest("web/oauth2/authorization/" + second + "__oidc");
            forwarded("https", "gs.example.org").forEach(request::addHeader);
            MockHttpServletResponse response = executeOnSecurityFilters(request);

            assertEquals(302, response.getStatus());
            Map<String, Object> kvp = KvpUtils.parseQueryString(response.getHeader("Location"));
            assertThat(
                    kvp,
                    Matchers.hasEntry(
                            "redirect_uri",
                            "https://gs.example.org/geoserver/web/login/oauth2/code/" + second + "__oidc"));
        } finally {
            setWebChain(FILTER, "anonymous");
            manager.removeFilter(manager.loadFilterConfig(second, false));
        }
    }

    /** The headers used are those of the request at hand, whatever the thread holds, and that is left as it was. */
    @Test
    public void testHeadersOfTheRequestAtHand() throws Exception {
        setProxyBaseUrl(HEADER_TEMPLATE, true);
        Map<String, String> held = forwarded("https", "stale.example.org");

        MockHttpServletRequest request = createRequest("web/");
        forwarded("https", "gs.example.org").forEach(request::addHeader);
        new RequestContextListener().requestInitialized(new ServletRequestEvent(request.getServletContext(), request));
        HTTPHeadersCollector.HEADERS.set(held);
        try {
            assertEquals(
                    "https://gs.example.org/geoserver/", new GeoServerOAuth2LoginFilterConfig().getBaseRedirectUri());
            assertSame(held, HTTPHeadersCollector.HEADERS.get());
        } finally {
            HTTPHeadersCollector.HEADERS.remove();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    /**
     * Logs a user out with a request that carries the given headers.
     *
     * @return the URL the identity provider is told to come back to
     */
    private String postLogoutRedirectUri(Map<String, String> headers) throws Exception {
        GeoServerOAuth2LoginAuthenticationFilter filter =
                (GeoServerOAuth2LoginAuthenticationFilter) getSecurityManager().loadFilter(FILTER);
        Instant now = Instant.now();
        OidcUser user = new DefaultOidcUser(
                AuthorityUtils.NO_AUTHORITIES,
                new OidcIdToken("id-token", now, now.plusSeconds(60), Map.of("sub", "someone")));
        Authentication authentication = new OAuth2AuthenticationToken(user, user.getAuthorities(), REGISTRATION_ID);

        MockHttpServletRequest request = createRequest("j_spring_security_logout");
        headers.forEach(request::addHeader);
        new RequestContextListener().requestInitialized(new ServletRequestEvent(request.getServletContext(), request));
        try {
            filter.logout(request, new MockHttpServletResponse(), authentication);
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        String location = (String) request.getAttribute(GeoServerLogoutFilter.LOGOUT_REDIRECT_ATTR);
        assertThat(location, CoreMatchers.startsWith(IDP + "/logout"));
        Map<String, Object> kvp = KvpUtils.parseQueryString(location);
        assertThat(kvp, Matchers.hasEntry("id_token_hint", "id-token"));
        return (String) kvp.get("post_logout_redirect_uri");
    }

    /**
     * Runs the two redirects of a login, the one to the authorization endpoint of GeoServer and the one from there to
     * the identity provider, and checks that both are built on the expected public URL of GeoServer.
     */
    private void assertPublicBase(String expectedBase, Map<String, String> headers) throws Exception {
        String authorizationPath = "web/oauth2/authorization/" + REGISTRATION_ID;

        MockHttpServletRequest request = createRequest("web/");
        headers.forEach(request::addHeader);
        MockHttpServletResponse response = executeOnSecurityFilters(request);
        assertEquals(302, response.getStatus());
        assertEquals(expectedBase + authorizationPath, response.getHeader("Location"));

        request = createRequest(authorizationPath);
        headers.forEach(request::addHeader);
        response = executeOnSecurityFilters(request);
        assertEquals(302, response.getStatus());
        String location = response.getHeader("Location");
        assertThat(location, CoreMatchers.startsWith(IDP + "/authorize"));
        Map<String, Object> kvp = KvpUtils.parseQueryString(location);
        assertThat(kvp, Matchers.hasEntry("redirect_uri", expectedBase + "web/login/oauth2/code/" + REGISTRATION_ID));
    }

    private MockHttpServletResponse executeOnSecurityFilters(MockHttpServletRequest request) throws Exception {
        // the security filters run before the filter that collects the headers for the URL manglers
        assertNull(HTTPHeadersCollector.HEADERS.get());
        new RequestContextListener().requestInitialized(new ServletRequestEvent(request.getServletContext(), request));
        try {
            MockHttpServletResponse response = new MockHttpServletResponse();
            GeoServerExtensions.bean(GeoServerSecurityFilterChainProxy.class)
                    .doFilter(request, response, new MockFilterChain());
            return response;
        } finally {
            RequestContextHolder.resetRequestAttributes();
            SecurityContextHolder.clearContext();
            // and the headers of this request must not be left behind for the next one on the same thread
            assertNull(HTTPHeadersCollector.HEADERS.get());
        }
    }

    private static Map<String, String> forwarded(String proto, String host) {
        return Map.of("X-Forwarded-Proto", proto, "X-Forwarded-Host", host);
    }

    private void setProxyBaseUrl(String proxyBaseUrl, boolean useHeaders) {
        GeoServerInfo global = getGeoServer().getGlobal();
        global.getSettings().setProxyBaseUrl(proxyBaseUrl);
        global.getSettings().setUseHeadersProxyURL(useHeaders);
        getGeoServer().save(global);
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
