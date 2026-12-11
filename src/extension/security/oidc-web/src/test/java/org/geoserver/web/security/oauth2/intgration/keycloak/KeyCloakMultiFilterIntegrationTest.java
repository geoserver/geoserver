/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.web.security.oauth2.intgration.keycloak;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import org.apache.hc.core5.http.NameValuePair;
import org.apache.hc.core5.net.URIBuilder;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.security.GeoServerSecurityFilterChain;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.RequestFilterChain;
import org.geoserver.security.config.SecurityManagerConfig;
import org.geoserver.security.filter.GeoServerLogoutFilter;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.geoserver.security.oauth2.config.OpenIdRoleSource;
import org.geoserver.security.oauth2.login.GeoServerOAuth2LoginAuthenticationFilter;
import org.geoserver.web.GeoServerHomePage;
import org.geoserver.web.LoginFormInfo;
import org.geoserver.web.security.oauth2.login.OAuth2LoginAuthProviderPanel;
import org.geotools.util.logging.Logging;
import org.junit.BeforeClass;
import org.junit.Test;
import org.kordamp.json.JSONObject;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/**
 * Verifies that two GeoServer OAuth2/OIDC filters of the same chain stay independent of each other.
 *
 * <p>Companion to the single-filter {@link KeyCloakIntegrationTest}. Each filter talks to its own Keycloak realm, as
 * two identity providers would: {@code primary-idp} to {@code gs-realm} and {@code secondary-idp} to {@code partner}.
 * The two realms sign their tokens with different keys, and each filter has its own role mapping.
 *
 * <p>The tests cover:
 *
 * <ol>
 *   <li>The home page renders <em>one button per active filter</em>, each with a filter-scoped login path of the form
 *       {@code /web/oauth2/authorization/<filterName>__oidc}.
 *   <li>Each filter builds the authorization request and completes the login of its own registration, with its own
 *       settings.
 *   <li>A Bearer token is accepted when one of the two filters can validate it, and gets the roles of that filter.
 * </ol>
 */
public class KeyCloakMultiFilterIntegrationTest extends KeyCloakIntegrationTestSupport {

    private static final Logger LOGGER = Logging.getLogger(KeyCloakMultiFilterIntegrationTest.class);

    /** First filter of the chain, on {@code gs-realm}. Its scoped registration ID is {@code primary-idp__oidc}. */
    private static final String FILTER_PRIMARY = "primary-idp";

    /** Second filter of the chain, on the {@code partner} realm. */
    private static final String FILTER_SECONDARY = "secondary-idp";

    private static final String GS_REALM = "gs-realm";
    private static final String PARTNER_REALM = "partner";

    // defined in partner-realm.json
    private static final String PARTNER_CLIENT_SECRET = "partner-secret";

    private static final String BASE_URL = "http://localhost:8080/geoserver/";
    private static final String AUTHORIZATION_PATH = "web/oauth2/authorization/";
    private static final String CALLBACK_PATH = "web/login/oauth2/code/";

    private static final String ROLE_ADMINISTRATOR = "ROLE_ADMINISTRATOR";
    private static final String ROLE_AUTHENTICATED = "ROLE_AUTHENTICATED";

    private static String scopedRegId(String filterName) {
        return filterName + "__oidc";
    }

    @Override
    protected String getLogConfiguration() {
        return "VERBOSE_LOGGING";
    }

    @BeforeClass
    public static void beforeClassLocal() {
        // Mock-server base URL — must match baseRedirectUri set in onSetUp() so resolveBaseRedirectUri()
        // returns the same value after XStream deserialization.
        System.setProperty("OPENID_TEST_GS_PROXY_BASE", "http://localhost:8080/geoserver");
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        GeoServerSecurityManager manager = getSecurityManager();
        manager.saveFilter(primaryFilter());
        manager.saveFilter(secondaryFilter());

        // Bind both filters to the /web/** chain so GeoServerBasePage's isFilterInChain check passes
        // for both buttons. Anonymous stays last so it cannot pre-empt the OIDC filters.
        SecurityManagerConfig config = manager.getSecurityConfig();
        GeoServerSecurityFilterChain chain = config.getFilterChain();
        RequestFilterChain web = chain.getRequestChainByName("web");
        web.setFilterNames(FILTER_PRIMARY, FILTER_SECONDARY, "anonymous");
        manager.saveSecurityConfig(config);
    }

    /** Makes administrators of the users holding the client role {@code geoserverAdmin} in {@code gs-realm}. */
    private GeoServerOAuth2LoginFilterConfig primaryFilter() {
        GeoServerOAuth2LoginFilterConfig cfg = oidcFilter(FILTER_PRIMARY, GS_REALM, oidcClientSecret);
        cfg.setTokenRolesClaim("resource_access.gs-client.roles");
        cfg.setRoleConverterString("geoserverAdmin=" + ROLE_ADMINISTRATOR);
        return cfg;
    }

    /** Makes administrators of the users holding the realm role {@code gis-admin} in the partner realm. */
    private GeoServerOAuth2LoginFilterConfig secondaryFilter() {
        GeoServerOAuth2LoginFilterConfig cfg = oidcFilter(FILTER_SECONDARY, PARTNER_REALM, PARTNER_CLIENT_SECRET);
        cfg.setTokenRolesClaim("realm_access.roles");
        cfg.setRoleConverterString("gis-admin=" + ROLE_ADMINISTRATOR);
        cfg.setOidcResponseMode("query");
        return cfg;
    }

    /** An OIDC filter on a realm of the running Keycloak container, reading the roles from the access token. */
    private GeoServerOAuth2LoginFilterConfig oidcFilter(String filterName, String realm, String clientSecret) {
        GeoServerOAuth2LoginFilterConfig cfg = new GeoServerOAuth2LoginFilterConfig();
        cfg.setName(filterName);
        cfg.setClassName(GeoServerOAuth2LoginAuthenticationFilter.class.getName());
        cfg.setOidcEnabled(true);
        cfg.setOidcClientId(oidcClient);
        cfg.setOidcClientSecret(clientSecret);
        cfg.setBaseRedirectUri(BASE_URL);
        cfg.calculateRedirectUris();
        cfg.setOidcTokenUri(endpoint(realm, "token"));
        cfg.setOidcAuthorizationUri(endpoint(realm, "auth"));
        cfg.setOidcUserInfoUri(endpoint(realm, "userinfo"));
        cfg.setOidcLogoutUri(endpoint(realm, "logout"));
        cfg.setOidcJwkSetUri(endpoint(realm, "certs"));
        cfg.setOidcScopes("openid profile email phone address");
        cfg.setOidcUserNameAttribute("email");
        cfg.setRoleSource(OpenIdRoleSource.AccessToken);
        cfg.setOnlyExternalListedRoles(true);
        cfg.setEnableResourceServerMode(true);
        cfg.setEnableRedirectAuthenticationEntryPoint(false);
        cfg.setOidcForceAuthorizationUriHttps(false);
        cfg.setOidcForceTokenUriHttps(false);
        return cfg;
    }

    private static String endpoint(String realm, String name) {
        return authServerUrl + "/realms/" + realm + "/protocol/openid-connect/" + name;
    }

    /**
     * Both filters' login buttons must render with their own filter-scoped login paths. The previous static-bean design
     * collapsed both into a single button pointing at "an arbitrary surviving one" — this test guards against any
     * regression that would reintroduce that bug. Also asserts that the dynamic {@link LoginFormInfo} registry exposes
     * one bean per filter, and that the un-scoped legacy URL is absent.
     */
    @Test
    public void testTwoFiltersBothRenderDistinctLoginButtons() {
        tester.startPage(new GeoServerHomePage());
        String html = tester.getLastResponseAsString();

        // The two filter-scoped login URLs must both appear in the rendered HTML.
        for (String filterName : Arrays.asList(FILTER_PRIMARY, FILTER_SECONDARY)) {
            String expected =
                    "href=\"http://localhost/context/web/oauth2/authorization/" + scopedRegId(filterName) + "\"";
            assertTrue(filterName + " button missing — expected " + expected, html.contains(expected));
        }
        // Defence in depth: the un-scoped legacy URL must NOT appear in the rendered HTML.
        assertFalse(
                "un-scoped /web/oauth2/authorization/oidc must not appear",
                html.contains("href=\"http://localhost/context/web/oauth2/authorization/oidc\""));

        // The dynamic registry must have one LoginFormInfo per filter — looked up via GeoServerExtensions so the
        // manager's ExtensionProvider<LoginFormInfo> contribution is included (raw applicationContext.getBeansOfType
        // would miss it).
        List<LoginFormInfo> oidcButtons =
                org.geoserver.platform.GeoServerExtensions.extensions(LoginFormInfo.class, applicationContext).stream()
                        .filter(i -> i.getComponentClass() != null
                                && OAuth2LoginAuthProviderPanel.class
                                        .getName()
                                        .equals(i.getComponentClass().getName()))
                        .toList();
        // Filter identity is encoded in each button's loginPath: /web/oauth2/authorization/<filterName>__<provider>.
        long primary = oidcButtons.stream()
                .filter(i -> i.getLoginPath() != null && i.getLoginPath().contains("/" + FILTER_PRIMARY + "__"))
                .count();
        long secondary = oidcButtons.stream()
                .filter(i -> i.getLoginPath() != null && i.getLoginPath().contains("/" + FILTER_SECONDARY + "__"))
                .count();
        assertEquals("expected exactly one LoginFormInfo bean for " + FILTER_PRIMARY, 1L, primary);
        assertEquals("expected exactly one LoginFormInfo bean for " + FILTER_SECONDARY, 1L, secondary);
    }

    /**
     * Both filters' saved configurations must carry filter-scoped redirect URIs. This is the persistence side of Part
     * C: when an admin saves an OIDC filter, the {@link GeoServerOAuth2LoginFilterConfig#getOidcRedirectUri()} field
     * reflects the filter's scoped registration ID — never the legacy un-scoped form — so that when the filter is built
     * and registers a Spring {@code ClientRegistration}, the Keycloak / IdP side is told exactly which scoped callback
     * URL to redirect back to.
     */
    @Test
    public void testBothFiltersHaveScopedRedirectUrisPersisted() throws Exception {
        GeoServerSecurityManager manager = getSecurityManager();

        for (String filterName : Arrays.asList(FILTER_PRIMARY, FILTER_SECONDARY)) {
            GeoServerOAuth2LoginFilterConfig saved =
                    (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(filterName, true);
            assertNotNull("filter " + filterName + ": config should be loadable", saved);

            String expected = "http://localhost:8080/geoserver/web/login/oauth2/code/" + scopedRegId(filterName);
            assertEquals(
                    "filter " + filterName + ": persisted oidcRedirectUri must be scoped to the filter name",
                    expected,
                    saved.getOidcRedirectUri());

            assertNotEquals(
                    "filter " + filterName + ": must NOT use the un-scoped redirect URI",
                    "http://localhost:8080/geoserver/web/login/oauth2/code/oidc",
                    saved.getOidcRedirectUri());
        }

        GeoServerOAuth2LoginFilterConfig primary =
                (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(FILTER_PRIMARY, true);
        GeoServerOAuth2LoginFilterConfig secondary =
                (GeoServerOAuth2LoginFilterConfig) manager.loadFilterConfig(FILTER_SECONDARY, true);
        assertNotEquals(
                "the two filters must have different oidcRedirectUri values — that is the routing key",
                primary.getOidcRedirectUri(),
                secondary.getOidcRedirectUri());
    }

    /**
     * Clicking the first filter's login button drives Spring to issue a 302 to Keycloak with the filter's own scoped
     * {@code redirect_uri} (not the un-scoped legacy form). This is the end-to-end runtime proof for Part C in a
     * multi-filter setup.
     */
    @Test
    public void testFirstFilterAuthRequestUsesItsOwnScopedRedirectUri() throws Exception {
        MockHttpServletRequest req = createRequest("web/oauth2/authorization/" + scopedRegId(FILTER_PRIMARY), true);
        MockHttpServletResponse resp = executeOnSecurityFilters(req);

        assertEquals("expected 302 to Keycloak", 302, resp.getStatus());
        String location = resp.getHeader("Location");
        assertNotNull("missing Location header", location);
        assertTrue("expected redirect to Keycloak at " + authServerUrl, location.startsWith(authServerUrl));

        List<NameValuePair> params = new URIBuilder(new URI(location), StandardCharsets.UTF_8).getQueryParams();
        String redirectUri = params.stream()
                .filter(p -> "redirect_uri".equals(p.getName()))
                .findFirst()
                .map(NameValuePair::getValue)
                .orElseThrow(() -> new AssertionError("missing redirect_uri"));

        String expectedRedirectSuffix = "/web/login/oauth2/code/" + scopedRegId(FILTER_PRIMARY);
        assertTrue(
                "redirect_uri must end with " + expectedRedirectSuffix + " — got " + redirectUri,
                redirectUri.endsWith(expectedRedirectSuffix));
        LOGGER.fine("filter " + FILTER_PRIMARY + " → " + location);
    }

    /**
     * When OAuth2 / OIDC authentication fails (bad client secret, invalid token, missing session state, IdP refusing
     * the code exchange, ...) Spring's default failure handler redirects to {@code /login?error}. That path has no
     * handler in the GeoServer webapp — no Wicket page mount, no servlet, no static resource — so Tomcat's default
     * servlet serves the path back without a Content-Type and browsers render the response as a downloadable empty file
     * named {@code login}. Reported in the wild by Dorset County Council during a Keycloak integration with a stale
     * client secret (see the support#4578 thread).
     *
     * <p>Fix: {@code GeoServerOAuth2LoginAuthenticationFilterBuilder.createFiltersImpl} now configures
     * {@code oauthConfig.failureUrl("/web/")} so a failed login leaves the user on the GeoServer home page where the
     * standard login form is available.
     *
     * <p>Reproduction path: hit the OAuth2 callback endpoint with a {@code state} parameter that does not match any
     * session-stored {@code OAuth2AuthorizationRequest}. Spring's filter activates on the URL match, fails the state
     * lookup, and invokes the failure handler — exactly the same code path the user hits after a real token-exchange
     * failure against the IdP.
     */
    @Test
    public void testOAuth2FailureRedirectsToWebHomeNotLoginError() throws Exception {
        // No prior OAuth2AuthorizationRequest stored in any session — the state lookup will fail and
        // Spring will invoke the authenticationFailureHandler.
        MockHttpServletRequest req = createRequest("web/login/oauth2/code/" + scopedRegId(FILTER_PRIMARY));
        req.setParameter("code", "fake-authorization-code");
        req.setParameter("state", "fake-state-no-match");

        MockHttpServletResponse resp = executeOnSecurityFilters(req);

        // Spring's failure handler must redirect, not produce an opaque body that the browser downloads.
        assertEquals("expected 302 redirect from the failure handler", 302, resp.getStatus());
        String location = resp.getHeader("Location");
        assertNotNull("failure-handler redirect must include a Location header", location);

        // The crux of the fix: the redirect target must NOT be Spring's default /login?error, which has no
        // handler in the GeoServer webapp and falls through to Tomcat's default servlet → downloadable empty
        // file named "login". Verified against the user-reported symptom on support#4578.
        assertFalse(
                "failure redirect must not target /login?error (no handler in GeoServer webapp, browsers download an empty file): "
                        + location,
                location.endsWith("/login?error") || location.endsWith("/login") || location.contains("/login?"));

        // Positive assertion: the redirect target should be the GeoServer home page (or a sub-path under /web/) so
        // the Wicket admin UI can render the standard login form for the user to retry.
        assertTrue(
                "failure redirect must land somewhere under /web/ — got " + location,
                location.endsWith("/web/")
                        || location.endsWith("/web")
                        || location.contains("/web/")
                        || location.contains("/web?"));
    }

    @Test
    public void loginThroughFirstFilter() throws Exception {
        Authentication admin = loginThrough(FILTER_PRIMARY, "admin", "admin");

        assertEquals("admin@example.com", admin.getName());
        assertRoles(admin, ROLE_ADMINISTRATOR, ROLE_AUTHENTICATED);
    }

    @Test
    public void loginThroughSecondFilter() throws Exception {
        Authentication carol = loginThrough(FILTER_SECONDARY, "carol", "carol");

        assertEquals("carol@example.com", carol.getName());
        assertRoles(carol, ROLE_ADMINISTRATOR, ROLE_AUTHENTICATED);
    }

    @Test
    public void loginUsesRoleMappingOfItsFilter() throws Exception {
        Authentication dave = loginThrough(FILTER_SECONDARY, "dave", "dave");

        assertEquals("dave@example.com", dave.getName());
        assertRoles(dave, ROLE_AUTHENTICATED);
    }

    // a callback is valid on the address of its own filter only
    @Test
    public void callbackOnAddressOfOtherFilter() throws Exception {
        PendingLogin login = authenticateAtKeycloak(FILTER_SECONDARY, "dave", "dave");

        Authentication dave = completeLogin(login, CALLBACK_PATH + scopedRegId(FILTER_PRIMARY));

        assertNull(dave);
    }

    // only the second filter sets a response mode
    @Test
    public void authRequestUsesSettingsOfItsFilter() throws Exception {
        String primaryRedirect = authorizationRedirect(FILTER_PRIMARY);
        String secondaryRedirect = authorizationRedirect(FILTER_SECONDARY);

        assertTrue(primaryRedirect, primaryRedirect.startsWith(endpoint(GS_REALM, "auth")));
        assertNull(queryParam(primaryRedirect, "response_mode"));
        assertTrue(secondaryRedirect, secondaryRedirect.startsWith(endpoint(PARTNER_REALM, "auth")));
        assertEquals("query", queryParam(secondaryRedirect, "response_mode"));
    }

    @Test
    public void logoutGoesToLoginProvider() throws Exception {
        String primaryLogout = logout(loginThrough(FILTER_PRIMARY, "admin", "admin"));
        String secondaryLogout = logout(loginThrough(FILTER_SECONDARY, "carol", "carol"));

        assertTrue(primaryLogout, primaryLogout.startsWith(endpoint(GS_REALM, "logout")));
        assertTrue(secondaryLogout, secondaryLogout.startsWith(endpoint(PARTNER_REALM, "logout")));
    }

    @Test
    public void bearerTokenOfFirstProvider() throws Exception {
        String token = accessToken(GS_REALM, oidcClient, oidcClientSecret, "admin", "admin");

        Authentication admin = authenticateWithBearerToken(token);

        assertRoles(admin, ROLE_ADMINISTRATOR, ROLE_AUTHENTICATED);
    }

    @Test
    public void bearerTokenOfSecondProvider() throws Exception {
        String daveToken = accessToken(PARTNER_REALM, oidcClient, PARTNER_CLIENT_SECRET, "dave", "dave");
        String carolToken = accessToken(PARTNER_REALM, oidcClient, PARTNER_CLIENT_SECRET, "carol", "carol");

        Authentication dave = authenticateWithBearerToken(daveToken);
        Authentication carol = authenticateWithBearerToken(carolToken);

        assertRoles(dave, ROLE_AUTHENTICATED);
        assertRoles(carol, ROLE_ADMINISTRATOR, ROLE_AUTHENTICATED);
    }

    // a token of the master realm is a valid JWT, signed with keys unknown to both filters
    @Test
    public void bearerTokenOfUnknownProvider() throws Exception {
        String token = accessToken("master", "admin-cli", null, masterRealmUser, masterRealmPassword);
        AtomicReference<Authentication> authentication = new AtomicReference<>();

        MockHttpServletResponse response = requestWithBearerToken(token, authentication);

        assertEquals(401, response.getStatus());
        assertTrue(response.getHeader("WWW-Authenticate").startsWith("Bearer error=\"invalid_token\""));
        assertNull(authentication.get());
    }

    /** A login waiting for its callback: the session where it started, and the callback address sent by Keycloak. */
    private record PendingLogin(HttpSession session, URI callback) {}

    /** Logs in through the login button of a filter, following the redirects as a browser does. */
    private Authentication loginThrough(String filterName, String user, String password) throws Exception {
        PendingLogin login = authenticateAtKeycloak(filterName, user, password);
        return completeLogin(login, CALLBACK_PATH + scopedRegId(filterName));
    }

    private PendingLogin authenticateAtKeycloak(String filterName, String user, String password) throws Exception {
        MockHttpServletRequest click = createRequest(AUTHORIZATION_PATH + scopedRegId(filterName), true);
        String keycloakLoginUrl = redirectOf(click);
        WebRequests.WebResponse loginForm = WebRequests.webRequestGET(keycloakLoginUrl);
        assertEquals(200, loginForm.statusCode);

        WebRequests.WebResponse submitted = executeKeycloakResponseSubmitUserPassword(loginForm, user, password);
        assertEquals(302, submitted.statusCode);
        URI callback = new URI(submitted.headers.get("Location").get(0));
        assertTrue(callback.toString(), callback.getPath().endsWith(CALLBACK_PATH + scopedRegId(filterName)));
        return new PendingLogin(click.getSession(), callback);
    }

    /** Sends the callback of a login to GeoServer, on the given path, and returns the authentication of the session. */
    private Authentication completeLogin(PendingLogin login, String callbackPath) throws Exception {
        MockHttpServletRequest callback = createRequest(callbackPath);
        callback.setSession(login.session());
        callback.setQueryString(login.callback().getRawQuery());
        for (NameValuePair parameter : queryParams(login.callback().toString())) {
            callback.setParameter(parameter.getName(), parameter.getValue());
        }
        executeOnSecurityFilters(callback);
        return authenticationIn(login.session());
    }

    private Authentication authenticationIn(HttpSession session) {
        String contextKey = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;
        SecurityContext context = (SecurityContext) session.getAttribute(contextKey);
        return context == null ? null : context.getAuthentication();
    }

    /** The address of the identity provider where the login button of a filter sends the browser. */
    private String authorizationRedirect(String filterName) throws Exception {
        return redirectOf(createRequest(AUTHORIZATION_PATH + scopedRegId(filterName), true));
    }

    private String redirectOf(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = executeOnSecurityFilters(request);
        assertEquals(302, response.getStatus());
        return response.getHeader("Location");
    }

    /** Logs out as the GeoServer logout filter does, and returns the address where it sends the browser. */
    private String logout(Authentication authentication) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(authentication);
        String logoutFilterName = GeoServerSecurityFilterChain.FORM_LOGOUT_FILTER;
        GeoServerLogoutFilter logoutFilter =
                (GeoServerLogoutFilter) getSecurityManager().loadFilter(logoutFilterName);
        MockHttpServletResponse response = new MockHttpServletResponse();
        logoutFilter.doLogout(createRequest("logout"), response);
        return response.getRedirectedUrl();
    }

    private String accessToken(String realm, String clientId, String clientSecret, String user, String password)
            throws Exception {
        JSONObject tokens = getTokenFromKeycloak(realm, clientId, clientSecret, user, password);
        return tokens.getString("access_token");
    }

    private Authentication authenticateWithBearerToken(String token) throws Exception {
        AtomicReference<Authentication> authentication = new AtomicReference<>();
        requestWithBearerToken(token, authentication);
        return authentication.get();
    }

    /** Sends a request with a Bearer token through the security filters, capturing its authentication if it passes. */
    private MockHttpServletResponse requestWithBearerToken(String token, AtomicReference<Authentication> authentication)
            throws Exception {
        MockHttpServletRequest request = createRequest("web/", true);
        request.addHeader("Authorization", "Bearer " + token);
        return executeOnSecurityFiltersCapturingAuth(request, authentication);
    }

    private void assertRoles(Authentication authentication, String... expected) {
        assertNotNull("not authenticated", authentication);
        // Spring marks how a request authenticated with authorities such as FACTOR_BEARER: they are not roles
        Set<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(authority -> !authority.startsWith("FACTOR_"))
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(Arrays.asList(expected)), roles);
    }

    private String queryParam(String url, String name) throws Exception {
        return queryParams(url).stream()
                .filter(parameter -> name.equals(parameter.getName()))
                .map(NameValuePair::getValue)
                .findFirst()
                .orElse(null);
    }

    private List<NameValuePair> queryParams(String url) throws Exception {
        return new URIBuilder(new URI(url), StandardCharsets.UTF_8).getQueryParams();
    }
}
