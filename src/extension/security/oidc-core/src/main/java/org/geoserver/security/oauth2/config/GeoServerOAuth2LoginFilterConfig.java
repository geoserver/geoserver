/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.config;

import static java.util.Optional.ofNullable;
import static org.geoserver.security.impl.GeoServerUser.ADMIN_USERNAME;
import static org.geoserver.security.impl.GeoServerUser.ROOT_USERNAME;
import static org.geoserver.security.oauth2.login.GeoServerOAuth2LoginAuthenticationFilterBuilder.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI;

import jakarta.servlet.http.HttpServletRequest;
import java.io.Serial;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import org.geoserver.config.GeoServer;
import org.geoserver.ows.HTTPHeadersCollector;
import org.geoserver.ows.URLMangler.URLType;
import org.geoserver.ows.util.ResponseUtils;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.security.config.PreAuthenticatedUserNameFilterConfig;
import org.geoserver.security.config.SecurityAuthFilterConfig;
import org.geoserver.security.config.SecurityConfig;
import org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId;
import org.geoserver.security.oauth2.login.OAuth2Provider;
import org.geotools.util.logging.Logging;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Filter configuration for OAuth2 and OpenID Connect.
 *
 * @author awaterme
 */
public class GeoServerOAuth2LoginFilterConfig extends PreAuthenticatedUserNameFilterConfig
        implements SecurityAuthFilterConfig, OAuth2ClientRegistrationId {

    @Serial
    private static final long serialVersionUID = -8581346584859849804L;

    /**
     * Constant used to set up the proxy base in tests that are running without a GeoServer instance or an actual HTTP
     * request context. The value of the variable is set up in the pom.xml, as a system property for surefire, in order
     * to avoid hard-coding the value in the code.
     */
    public static final String OPENID_TEST_GS_PROXY_BASE = "OPENID_TEST_GS_PROXY_BASE";

    /** This is the GeoServer URL that the OIDC IDP should redirect to (with the oidc "code") */
    public static final String OIDC_INCOMING_CODE_ENDPOINT = "web/login/oauth2/code/";

    private static final Logger LOGGER = Logging.getLogger(GeoServerOAuth2LoginFilterConfig.class);

    /** The fields GeoServer works out from its public URL, whatever was saved in them */
    private static final Set<String> COMPUTED_FIELDS = Set.of(
            "baseRedirectUri",
            "googleRedirectUri",
            "gitHubRedirectUri",
            "msRedirectUri",
            "oidcRedirectUri",
            "postLogoutRedirectUri");

    /**
     * What {@link #isPublicUrl(String)} accepts: scheme, host (a name, an IPv4 address or an IPv6 address in brackets),
     * port and path. The path may hold the characters RFC 3986 allows in one, percent-encoded ones included.
     */
    private static final Pattern PUBLIC_URL = Pattern.compile(
            "https?://(?:[a-z0-9._~-]+|\\[[0-9a-f:.]+])(?::\\d{1,5})?(?:/(?:[a-z0-9._~!$&'()*+,;=:@/-]|%[0-9a-f]{2})*)?",
            Pattern.CASE_INSENSITIVE);

    // Common for all providers
    private String baseRedirectUri = resolveBaseRedirectUri();

    /**
     * Tracks whether {@link #setBaseRedirectUri(String)} was called in this session. When {@code false} (the default,
     * and after XStream deserialization since this is transient), {@link #getBaseRedirectUri()} resolves dynamically
     * from the current Proxy Base URL. When {@code true}, the explicitly set value is returned.
     *
     * <p>This allows the dynamic resolution to kick in after config reload (so changes to the global Proxy Base URL are
     * reflected), while still honoring explicit programmatic or UI-driven overrides within the same session.
     */
    private transient boolean baseRedirectUriExplicitlySet = false;

    /**
     * Track whether per-provider redirect URIs were explicitly set via their respective setters. Same pattern as
     * {@link #baseRedirectUriExplicitlySet}: transient so XStream deserialization always gets dynamic resolution, but
     * programmatic overrides are honored within the same session.
     */
    private transient boolean oidcRedirectUriExplicitlySet = false;

    private transient boolean googleRedirectUriExplicitlySet = false;
    private transient boolean gitHubRedirectUriExplicitlySet = false;
    private transient boolean msRedirectUriExplicitlySet = false;

    // Google
    private boolean googleEnabled;
    private String googleClientId;
    private String googleClientSecret;
    private String googleUserNameAttribute = "email";
    private String googleRedirectUri;

    // GitHub
    private boolean gitHubEnabled;
    private String gitHubClientId;
    private String gitHubClientSecret;
    private String gitHubUserNameAttribute = "id";
    private String gitHubRedirectUri;

    // Microsoft Azure
    private boolean msEnabled;
    private String msClientId;
    private String msClientSecret;
    private String msUserNameAttribute = "sub";
    private String msRedirectUri;
    private String msScopes = "openid profile email";
    /**
     * Microsoft Entra directory (tenant) ID. When empty, the Microsoft provider uses the multi-tenant {@code common}
     * endpoint for backwards compatibility.
     */
    private String msTenantId;

    // custom OpenID Connect
    private boolean oidcEnabled;
    private String oidcClientId;
    private String oidcClientSecret;
    private String oidcUserNameAttribute = "email";
    private String oidcRedirectUri;
    private String oidcScopes = "openid";

    private String oidcDiscoveryUri;
    private String oidcTokenUri;
    private String oidcAuthorizationUri;
    private String oidcUserInfoUri;
    private String oidcJwkSetUri;
    private String oidcLogoutUri;
    private String oidcResponseMode;
    /** currently no UI counterpart */
    private String oidcJwsAlgorithmName;

    private String oidcIntrospectionUrl;

    private boolean oidcForceAuthorizationUriHttps = true;
    private boolean oidcForceTokenUriHttps = true;
    private boolean oidcUsePKCE = false;
    private boolean oidcAuthenticationMethodPostSecret = false;
    private boolean disableSignatureValidation = false;
    /**
     * Add extra logging. NOTE: this might spill confidential information to the log - do not turn on in normal
     * operation!
     */
    private boolean oidcAllowUnSecureLogging = false;

    // further common attributes affecting all providers
    private String tokenRolesClaim;
    private String postLogoutRedirectUri;
    private boolean enableRedirectAuthenticationEntryPoint;

    /**
     * Whether the identity provider is allowed to assert the built-in {@code admin} account. When {@code false}, a
     * login or bearer token naming {@code admin} still authenticates, but is granted no roles, so it cannot act as the
     * local administrator.
     *
     * <p>Declared as a nullable {@link Boolean} on purpose. Filter configurations are deserialized through an
     * Unsafe-based reflection provider, which means field initializers never run: a primitive {@code boolean} would
     * silently read back as {@code false} for every data directory written before this option existed, turning a
     * default into a behaviour change on upgrade. {@code null} therefore means "never configured" and is resolved to
     * {@code true} by {@link #getAllowAdminLogin()}.
     *
     * <p>{@code root} is never assertable, whatever this is set to.
     */
    private Boolean allowAdminLogin;

    /**
     * Hybrid mode: accept machine-to-machine requests via Authorization: Bearer <JWT> and validate them using the same
     * provider configuration already stored in this filter.
     *
     * <p>Enabled by default.
     */
    private boolean enableResourceServerMode = true;

    // Resource Server (Bearer JWT) optional validations
    private boolean validateTokenAudience = false;
    private String validateTokenAudienceClaimName = "aud";
    private String validateTokenAudienceClaimValue;

    // MSGraph

    /** true -> get roles from MSGraph's memberOf endpoint (usually for groups) */
    private boolean msGraphMemberOf;

    /** true -> get roles from MSGraph's appRoleAssignments endpoint (for app roles associated with the user) */
    private boolean msGraphAppRoleAssignments;

    /** if msGraphAppRoleAssignments is true, then what is the Enterprise App's Object ID (NOT the Client Id). */
    private String msGraphAppRoleAssignmentsObjectId;

    // Keycloak Admin API (used when role source = KeycloakAPI). Server URL, realm AND admin-client credentials are
    // derived at resolution time from this filter's OIDC config:
    //   - server URL + realm: parsed from oidcDiscoveryUri / oidcTokenUri (Keycloak {server}/realms/{realm}/...)
    //   - admin client id + secret: reuse oidcClientId / oidcClientSecret
    // Prerequisite: the OIDC client must have service-accounts-enabled=true and the realm-management roles
    // (view-realm, view-users, view-clients) granted to its service-account user.

    /**
     * Optional comma-separated list of public Keycloak client IDs whose client-roles should also be pulled in alongside
     * realm roles. Leave blank for realm-roles-only.
     */
    private String keycloakAdminClientIdsOfRoleScopes;

    /**
     * When {@code true}, per-user role mappings include group-inherited / composite-flattened roles via the IdP's
     * transitive {@code /composite} endpoint variant. Default {@code true}.
     */
    private boolean keycloakUseCompositeRoles = true;

    // for role extraction
    private String roleConverterString;
    private boolean onlyExternalListedRoles;

    public GeoServerOAuth2LoginFilterConfig() {
        this.postLogoutRedirectUri = createPostLogoutRedirectUri();
        this.calculateRedirectUris();
    }

    public void calculateRedirectUris() {
        this.googleRedirectUri = redirectUri(REG_ID_GOOGLE);
        this.gitHubRedirectUri = redirectUri(REG_ID_GIT_HUB);
        this.msRedirectUri = redirectUri(REG_ID_MICROSOFT);
        this.oidcRedirectUri = redirectUri(REG_ID_OIDC);
    }

    /**
     * Builds the redirect URI for a given provider, scoped to this filter's name so that multiple filter instances of
     * the same provider type produce distinct callback URLs.
     *
     * <p>The URI uses the {@code <filterName>__<baseRegId>} scoped registration ID — matching the
     * {@link org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId#scopedRegId(String, String) scoped
     * registration ID} that the filter builder assigns to the corresponding Spring {@code ClientRegistration}. This
     * keeps each filter's Keycloak / IdP callback distinct at URL level, not just at session-state level, which is
     * essential when administrators register multiple filters of the same provider type (e.g. one OIDC filter per
     * identity provider — Keycloak + Auth0 + Entra-as-custom).
     *
     * <p>If the filter has no name yet (e.g. at construction time, before XStream deserialization populates the
     * {@code name} field), the URI degrades gracefully to the un-scoped {@code <baseRegId>} form. The provider that
     * loads the filter calls {@link #calculateRedirectUris()} once the name is set, which produces the correct scoped
     * URIs.
     */
    private String redirectUri(String pRegId) {
        String lBase = baseRedirectUriNormalized();
        String scopedId = OAuth2ClientRegistrationId.scopedRegId(getName(), pRegId);
        return lBase + OIDC_INCOMING_CODE_ENDPOINT + scopedId;
    }

    private String createPostLogoutRedirectUri() {
        String lBase = resolveBaseRedirectUri();
        if (lBase == null) {
            return null;
        }
        if (!lBase.endsWith("/web/")) {
            lBase += "web/";
        }
        return lBase;
    }

    /** @return a URI ending with "/" */
    private String baseRedirectUriNormalized() {
        return ofNullable(getBaseRedirectUri())
                .map(s -> s.endsWith("/") ? s : s + "/")
                .orElse("/");
    }

    public String getAuthenticationEntryPointRedirectUri() {
        List<String> lRegIds = new ArrayList<>();
        if (isGoogleEnabled()) {
            lRegIds.add(REG_ID_GOOGLE);
        }
        if (isGitHubEnabled()) {
            lRegIds.add(REG_ID_GIT_HUB);
        }
        if (isMsEnabled()) {
            lRegIds.add(REG_ID_MICROSOFT);
        }
        if (isOidcEnabled()) {
            lRegIds.add(REG_ID_OIDC);
        }
        if (lRegIds.size() != 1) {
            return null;
        }
        String lBase = baseRedirectUriNormalized();

        return lBase
                + DEFAULT_AUTHORIZATION_REQUEST_BASE_URI
                + "/"
                + OAuth2ClientRegistrationId.scopedRegId(getName(), lRegIds.get(0));
    }

    /**
     * Resolves the base redirect URI dynamically from the current environment. Appends "/" to ensure consistent
     * trailing slash. Resolution order:
     *
     * <ol>
     *   <li>{@code PROXY_BASE_URL} environment variable / system property (container deployments)
     *   <li>{@code proxyBaseUrl} from GeoServer settings ({@code global.xml} or per-workspace)
     *   <li>Current HTTP request (when available): its public URL, see {@link #publicBaseUrl(HttpServletRequest)}
     *   <li>{@link #OPENID_TEST_GS_PROXY_BASE} system property (test fallback)
     * </ol>
     *
     * <p>The Proxy Base URL of the first two steps goes through environment parametrization first, as it does for the
     * OGC services. A value that still holds a placeholder after that is a template to fill in from the request headers
     * (for example <code>${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver</code>): only the third step can resolve
     * it.
     *
     * @return the resolved base URI, or {@code null} if none of the above sources provides a value. The value never
     *     holds an unresolved placeholder.
     */
    private String resolveBaseRedirectUri() {
        // 1. PROXY_BASE_URL env var / system property (highest priority, used in container deployments where
        //    the env var overrides global.xml at runtime), then
        // 2. proxyBaseUrl from GeoServer settings (global.xml or per-workspace)
        String proxyBase = EnvironmentPlaceholders.resolve(configuredProxyBaseUrl());
        if (StringUtils.hasText(proxyBase) && !hasPlaceholder(proxyBase)) {
            return ensureTrailingSlash(proxyBase);
        }
        // 3. derive from current HTTP request context
        HttpServletRequest request = currentRequest();
        if (request != null) {
            return publicBaseUrl(request);
        }
        // 4. fallback to run tests without a full environment
        String testBase = GeoServerExtensions.getProperty(OPENID_TEST_GS_PROXY_BASE);
        return testBase != null ? ensureTrailingSlash(testBase) : null;
    }

    /** @return the Proxy Base URL as configured: the {@code PROXY_BASE_URL} property first, then the settings */
    private static String configuredProxyBaseUrl() {
        String envProxyBase = GeoServerExtensions.getProperty("PROXY_BASE_URL");
        if (StringUtils.hasText(envProxyBase)) {
            return envProxyBase;
        }
        // In GeoServer 3.x, getProxyBaseUrl() returns Optional<String> instead of String.
        // Calling Optional.toString() produces "Optional[url]", so we must unwrap it.
        GeoServer gs = GeoServerExtensions.bean(GeoServer.class);
        if (gs != null && gs.getSettings() != null) {
            return unwrapToString(gs.getSettings().getProxyBaseUrl());
        }
        return null;
    }

    private static boolean hasPlaceholder(String value) {
        return value.contains("${");
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest()
                : null;
    }

    /**
     * The public URL of GeoServer for the given request, ending with "/". It is built the way GeoServer builds every
     * other URL it hands out, so a Proxy Base URL made of request headers resolves here as it does for the OGC
     * services. Without a Proxy Base URL it is the URL of the request itself.
     */
    private static String publicBaseUrl(HttpServletRequest request) {
        String requestUrl = ResponseUtils.baseURL(request);
        // The security filters run before HTTPHeadersCollector does, so the URL manglers do not have the headers of
        // this request yet. Hand them over for the time of this call, then put back what was there before.
        Map<String, String> previousHeaders = HTTPHeadersCollector.HEADERS.get();
        try {
            new HTTPHeadersCollector().collectHeaders(request);
            String url = ResponseUtils.buildURL(requestUrl, "", null, URLType.SERVICE);
            int query = url.indexOf('?');
            if (query >= 0) {
                url = url.substring(0, query);
            }
            if (isPublicUrl(url)) {
                return ensureTrailingSlash(url);
            }
            // A template that could not be filled in (headers missing, or their use switched off), or that a header
            // turned into something else than a URL, is of no use to a browser: fall back to the URL of the request.
            LOGGER.fine("The Proxy Base URL gives no usable URL for this request, using the URL of the request");
            return ensureTrailingSlash(requestUrl);
        } finally {
            if (previousHeaders != null) {
                HTTPHeadersCollector.HEADERS.set(previousHeaders);
            } else {
                HTTPHeadersCollector.HEADERS.remove();
            }
        }
    }

    /**
     * Tells whether a URL built for a request can be given to the browser and to the identity provider. A Proxy Base
     * URL made of request headers copies in whatever the headers hold, and the result goes into a {@code Location}
     * header, into the {@code redirect_uri} of the authorization request and into the URI templates of Spring. So it
     * has to be an {@code http} or {@code https} URL with a host, an optional port and an optional path, and nothing
     * else: no user information, no query, no fragment, no placeholder left, no character a URL cannot hold.
     *
     * <p>Package-visible for unit testing.
     */
    static boolean isPublicUrl(String url) {
        return url != null && PUBLIC_URL.matcher(url).matches();
    }

    /** Appends "/" if not already present. */
    private static String ensureTrailingSlash(String url) {
        return url.endsWith("/") ? url : url + "/";
    }

    /**
     * Converts a value to a plain String, unwrapping {@link java.util.Optional} if the runtime type is Optional.
     *
     * <p>In GeoServer 3.x, {@code SettingsInfo.getProxyBaseUrl()} returns {@code Optional<String>}.
     * {@code Optional.toString()} produces the debug form {@code "Optional[url]"}, not the inner value. This helper
     * detects that case and extracts the wrapped string.
     *
     * <p>Package-visible for unit testing.
     */
    static String unwrapToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof java.util.Optional<?> opt) {
            return opt.map(Object::toString).orElse(null);
        }
        return value.toString();
    }

    public String getOidcUserNameAttribute() {
        return oidcUserNameAttribute;
    }

    @Override
    public boolean providesAuthenticationEntryPoint() {
        return false;
    }

    public int getActiveProviderCount() {
        int lActiveCount = isGoogleEnabled() ? 1 : 0;
        lActiveCount += isGitHubEnabled() ? 1 : 0;
        lActiveCount += isMsEnabled() ? 1 : 0;
        lActiveCount += isOidcEnabled() ? 1 : 0;
        return lActiveCount;
    }

    /** @return the cliendId */
    public String getOidcClientId() {
        return oidcClientId;
    }

    /** @param cliendId the cliendId to set */
    public void setOidcClientId(String cliendId) {
        this.oidcClientId = cliendId;
    }

    /** @return the clientSecret */
    public String getOidcClientSecret() {
        return oidcClientSecret;
    }

    /** @param clientSecret the clientSecret to set */
    public void setOidcClientSecret(String clientSecret) {
        this.oidcClientSecret = clientSecret;
    }

    /** @return the accessTokenUri */
    public String getOidcTokenUri() {
        return oidcTokenUri;
    }

    /** @param accessTokenUri the accessTokenUri to set */
    public void setOidcTokenUri(String accessTokenUri) {
        this.oidcTokenUri = accessTokenUri;
    }

    /** @return the userAuthorizationUri */
    public String getOidcAuthorizationUri() {
        return oidcAuthorizationUri;
    }

    /** @param userAuthorizationUri the userAuthorizationUri to set */
    public void setOidcAuthorizationUri(String userAuthorizationUri) {
        this.oidcAuthorizationUri = userAuthorizationUri;
    }

    /**
     * @param registrationId the id of a client registration, scoped by filter name or not
     * @return the redirect URI of that registration, as it resolves now, or {@code null} for an id of no known provider
     */
    public String getRedirectUri(String registrationId) {
        String redirectUri = null;
        if (OAuth2ClientRegistrationId.isRegIdOfType(registrationId, REG_ID_GOOGLE)) {
            redirectUri = getGoogleRedirectUri();
        } else if (OAuth2ClientRegistrationId.isRegIdOfType(registrationId, REG_ID_GIT_HUB)) {
            redirectUri = getGitHubRedirectUri();
        } else if (OAuth2ClientRegistrationId.isRegIdOfType(registrationId, REG_ID_MICROSOFT)) {
            redirectUri = getMsRedirectUri();
        } else if (OAuth2ClientRegistrationId.isRegIdOfType(registrationId, REG_ID_OIDC)) {
            redirectUri = getOidcRedirectUri();
        }
        String filterName = OAuth2ClientRegistrationId.filterNameOf(registrationId);
        if (redirectUri == null || filterName == null || filterName.equals(getName())) {
            return redirectUri;
        }
        // The login filters of a chain share their client registrations, so the request for a registration of
        // another filter can come through this one: same public URL, but with the id of that registration.
        return baseRedirectUriNormalized() + OIDC_INCOMING_CODE_ENDPOINT + registrationId;
    }

    /** @return the redirectUri, dynamically computed unless explicitly set via {@link #setOidcRedirectUri} */
    public String getOidcRedirectUri() {
        if (oidcRedirectUriExplicitlySet) {
            return oidcRedirectUri;
        }
        return redirectUri(REG_ID_OIDC);
    }

    /** @param redirectUri the redirectUri to set */
    public void setOidcRedirectUri(String redirectUri) {
        this.oidcRedirectUri = redirectUri;
        this.oidcRedirectUriExplicitlySet = true;
    }

    /** @return the checkTokenEndpointUrl */
    public String getOidcUserInfoUri() {
        return oidcUserInfoUri;
    }

    /** @param checkTokenEndpointUrl the checkTokenEndpointUrl to set */
    public void setOidcUserInfoUri(String checkTokenEndpointUrl) {
        this.oidcUserInfoUri = StringUtils.hasText(checkTokenEndpointUrl) ? checkTokenEndpointUrl : null;
    }

    /** @return the logoutUri */
    public String getOidcLogoutUri() {
        return oidcLogoutUri;
    }

    /** @param logoutUri the logoutUri to set */
    public void setOidcLogoutUri(String logoutUri) {
        this.oidcLogoutUri = StringUtils.hasText(logoutUri) ? logoutUri : null;
    }

    /** @return the scopes */
    public String getOidcScopes() {
        return oidcScopes;
    }

    /** @param scopes the scopes to set */
    public void setOidcScopes(String scopes) {
        this.oidcScopes = scopes;
    }

    /** @return the enableRedirectAuthenticationEntryPoint */
    public boolean getEnableRedirectAuthenticationEntryPoint() {
        return enableRedirectAuthenticationEntryPoint;
    }

    /** @param enableRedirectAuthenticationEntryPoint the enableRedirectAuthenticationEntryPoint to set */
    public void setEnableRedirectAuthenticationEntryPoint(boolean enableRedirectAuthenticationEntryPoint) {
        this.enableRedirectAuthenticationEntryPoint = enableRedirectAuthenticationEntryPoint;
    }

    /**
     * Whether the identity provider may assert the built-in {@code admin} account. Defaults to {@code true}, including
     * for configurations written before this option existed.
     *
     * @return never null
     */
    public Boolean getAllowAdminLogin() {
        return allowAdminLogin == null ? Boolean.TRUE : allowAdminLogin;
    }

    /** allowAdminLogin allow/deny identity-provider-asserted logins for the built-in {@code admin} account */
    public void setAllowAdminLogin(Boolean allowAdminLogin) {
        this.allowAdminLogin = allowAdminLogin;
    }

    /**
     * Tells whether a principal asserted by the identity provider must be refused GeoServer roles because it collides
     * with a built-in administrator account.
     *
     * <p>{@code root} is always refused: it is the emergency account backed by the master password and can never be
     * represented by an external identity. {@code admin} is refused only when {@link #getAllowAdminLogin()} is
     * {@code false}.
     *
     * @param principal the principal name asserted by the identity provider, may be null
     * @return true when no roles may be granted to this principal
     */
    public boolean isPrincipalBlocked(String principal) {
        if (principal == null) {
            return false;
        }
        if (ROOT_USERNAME.equalsIgnoreCase(principal)) {
            return true;
        }
        return ADMIN_USERNAME.equalsIgnoreCase(principal) && !getAllowAdminLogin();
    }

    /** whether hybrid resource-server mode is enabled (Authorization: Bearer <JWT>) */
    public boolean isEnableResourceServerMode() {
        return enableResourceServerMode;
    }

    /** whether hybrid resource-server mode is enabled (Authorization: Bearer <JWT>) */
    public boolean getEnableResourceServerMode() {
        return enableResourceServerMode;
    }

    /** enableResourceServerMode enable/disable hybrid resource-server mode */
    public void setEnableResourceServerMode(boolean enableResourceServerMode) {
        this.enableResourceServerMode = enableResourceServerMode;
    }

    public boolean getOidcForceTokenUriHttps() {
        return oidcForceTokenUriHttps;
    }

    public void setOidcForceTokenUriHttps(boolean forceAccessTokenUriHttps) {
        this.oidcForceTokenUriHttps = forceAccessTokenUriHttps;
    }

    public boolean getOidcForceAuthorizationUriHttps() {
        return oidcForceAuthorizationUriHttps;
    }

    public void setOidcForceAuthorizationUriHttps(boolean forceUserAuthorizationUriHttps) {
        this.oidcForceAuthorizationUriHttps = forceUserAuthorizationUriHttps;
    }

    public void setOidcUserNameAttribute(String principalKey) {
        this.oidcUserNameAttribute = principalKey;
    }

    public String getOidcJwkSetUri() {
        return oidcJwkSetUri;
    }

    public void setOidcJwkSetUri(String jwkURI) {
        this.oidcJwkSetUri = jwkURI;
    }

    public String getTokenRolesClaim() {
        return tokenRolesClaim;
    }

    public void setTokenRolesClaim(String tokenRolesClaim) {
        this.tokenRolesClaim = StringUtils.hasText(tokenRolesClaim) ? tokenRolesClaim : null;
    }

    public String getOidcResponseMode() {
        return oidcResponseMode;
    }

    public void setOidcResponseMode(String responseMode) {
        this.oidcResponseMode = StringUtils.hasText(responseMode) ? responseMode : null;
    }

    public boolean isOidcAuthenticationMethodPostSecret() {
        return oidcAuthenticationMethodPostSecret;
    }

    public void setOidcAuthenticationMethodPostSecret(boolean sendClientSecret) {
        this.oidcAuthenticationMethodPostSecret = sendClientSecret;
    }

    public boolean isDisableSignatureValidation() {
        return disableSignatureValidation;
    }

    public void setDisableSignatureValidation(boolean disableSignatureValidation) {
        this.disableSignatureValidation = disableSignatureValidation;
    }

    /**
     * Returns the post-logout redirect URI, dynamically computed from the current base redirect URI. This ensures
     * changes to PROXY_BASE_URL are reflected immediately without re-saving the filter.
     */
    public String getPostLogoutRedirectUri() {
        String dynamicUri = createPostLogoutRedirectUri();
        return dynamicUri != null ? dynamicUri : postLogoutRedirectUri;
    }

    public void setPostLogoutRedirectUri(String postLogoutRedirectUri) {
        this.postLogoutRedirectUri = StringUtils.hasText(postLogoutRedirectUri) ? postLogoutRedirectUri : null;
    }

    public boolean isOidcUsePKCE() {
        return oidcUsePKCE;
    }

    public void setOidcUsePKCE(boolean usePKCE) {
        this.oidcUsePKCE = usePKCE;
    }

    /** @return the googleEnabled */
    public boolean isGoogleEnabled() {
        return googleEnabled;
    }

    /** @param pGoogleEnabled the googleEnabled to set */
    public void setGoogleEnabled(boolean pGoogleEnabled) {
        googleEnabled = pGoogleEnabled;
    }

    /** @return the googleCliendId */
    public String getGoogleClientId() {
        return googleClientId;
    }

    /** @param pGoogleCliendId the googleCliendId to set */
    public void setGoogleClientId(String pGoogleCliendId) {
        googleClientId = pGoogleCliendId;
    }

    /** @return the googleClientSecret */
    public String getGoogleClientSecret() {
        return googleClientSecret;
    }

    /** @param pGoogleClientSecret the googleClientSecret to set */
    public void setGoogleClientSecret(String pGoogleClientSecret) {
        googleClientSecret = pGoogleClientSecret;
    }

    /** @return the googleUserNameAttribute */
    public String getGoogleUserNameAttribute() {
        return googleUserNameAttribute;
    }

    /** @param pGoogleUserNameAttribute the googleUserNameAttribute to set */
    public void setGoogleUserNameAttribute(String pGoogleUserNameAttribute) {
        googleUserNameAttribute = pGoogleUserNameAttribute;
    }

    /** @return the gitHubEnabled */
    public boolean isGitHubEnabled() {
        return gitHubEnabled;
    }

    /** @param pGitHubEnabled the gitHubEnabled to set */
    public void setGitHubEnabled(boolean pGitHubEnabled) {
        gitHubEnabled = pGitHubEnabled;
    }

    /** @return the gitHubClientId */
    public String getGitHubClientId() {
        return gitHubClientId;
    }

    /** @param pGitHubClientId the gitHubClientId to set */
    public void setGitHubClientId(String pGitHubClientId) {
        gitHubClientId = pGitHubClientId;
    }

    /** @return the gitHubClientSecret */
    public String getGitHubClientSecret() {
        return gitHubClientSecret;
    }

    /** @param pGitHubClientSecret the gitHubClientSecret to set */
    public void setGitHubClientSecret(String pGitHubClientSecret) {
        gitHubClientSecret = pGitHubClientSecret;
    }

    /** @return the gitHubUserNameAttribute */
    public String getGitHubUserNameAttribute() {
        return gitHubUserNameAttribute;
    }

    /** @param pGitHubUserNameAttribute the gitHubUserNameAttribute to set */
    public void setGitHubUserNameAttribute(String pGitHubUserNameAttribute) {
        gitHubUserNameAttribute = pGitHubUserNameAttribute;
    }

    /** @return the enabled */
    public boolean isOidcEnabled() {
        return oidcEnabled;
    }

    /** @param pEnabled the enabled to set */
    public void setOidcEnabled(boolean pEnabled) {
        oidcEnabled = pEnabled;
    }

    /** @return the msEnabled */
    public boolean isMsEnabled() {
        return msEnabled;
    }

    /** @param pMsEnabled the msEnabled to set */
    public void setMsEnabled(boolean pMsEnabled) {
        msEnabled = pMsEnabled;
    }

    /**
     * Returns the currently selected (active) provider key, derived from the individual enabled flags. Defaults to
     * {@link OAuth2Provider#OIDC} if no provider is explicitly enabled.
     *
     * @return the property prefix of the active {@link OAuth2Provider}
     */
    public String getSelectedProvider() {
        if (googleEnabled) return OAuth2Provider.GOOGLE.getPropertyPrefix();
        if (gitHubEnabled) return OAuth2Provider.GITHUB.getPropertyPrefix();
        if (msEnabled) return OAuth2Provider.MICROSOFT.getPropertyPrefix();
        // OIDC is the default
        return OAuth2Provider.OIDC.getPropertyPrefix();
    }

    /**
     * Selects the given provider by enabling it and disabling all others. This is the model property backing the
     * provider selection dropdown in the UI.
     *
     * @param provider the {@link OAuth2Provider#getPropertyPrefix() property prefix} of the provider to select
     */
    public void setSelectedProvider(String provider) {
        googleEnabled = OAuth2Provider.GOOGLE.getPropertyPrefix().equals(provider);
        gitHubEnabled = OAuth2Provider.GITHUB.getPropertyPrefix().equals(provider);
        msEnabled = OAuth2Provider.MICROSOFT.getPropertyPrefix().equals(provider);
        oidcEnabled = OAuth2Provider.OIDC.getPropertyPrefix().equals(provider);
    }

    /** @return the msClientId */
    public String getMsClientId() {
        return msClientId;
    }

    /** @param pMsClientId the msClientId to set */
    public void setMsClientId(String pMsClientId) {
        msClientId = pMsClientId;
    }

    /** @return the msClientSecret */
    public String getMsClientSecret() {
        return msClientSecret;
    }

    /** @param pMsClientSecret the msClientSecret to set */
    public void setMsClientSecret(String pMsClientSecret) {
        msClientSecret = pMsClientSecret;
    }

    /** @return the msNameAttribute */
    public String getMsUserNameAttribute() {
        return msUserNameAttribute;
    }

    /** @param pMsNameAttribute the msNameAttribute to set */
    public void setMsUserNameAttribute(String pMsNameAttribute) {
        msUserNameAttribute = pMsNameAttribute;
    }

    /**
     * Returns the base redirect URI, dynamically resolved from the current Proxy Base URL. This ensures that changes to
     * the global Proxy Base URL (or the {@code PROXY_BASE_URL} environment variable) are immediately reflected in the
     * OIDC redirect URIs without requiring a manual re-save of the filter configuration.
     *
     * <p>If {@link #setBaseRedirectUri(String)} was called in this session (e.g. via the admin UI or programmatically),
     * the explicitly set value is returned instead, honoring the override.
     *
     * <p>Falls back to the stored field value when dynamic resolution is not possible (e.g. during deserialization
     * before GeoServer is fully initialized). A stored value that holds a placeholder is a Proxy Base URL template
     * saved by an earlier version, and is not used.
     *
     * @return the base redirect URI
     */
    public String getBaseRedirectUri() {
        if (baseRedirectUriExplicitlySet) {
            return baseRedirectUri;
        }
        String resolved = resolveBaseRedirectUri();
        if (resolved != null) {
            return resolved;
        }
        return baseRedirectUri != null && hasPlaceholder(baseRedirectUri) ? null : baseRedirectUri;
    }

    /** @param pBaseRedirectUri the baseRedirectUri to set */
    public void setBaseRedirectUri(String pBaseRedirectUri) {
        baseRedirectUri = pBaseRedirectUri;
        baseRedirectUriExplicitlySet = true;
    }

    /** @return the googleRedirectUri, dynamically computed unless explicitly set */
    public String getGoogleRedirectUri() {
        if (googleRedirectUriExplicitlySet) {
            return googleRedirectUri;
        }
        return redirectUri(REG_ID_GOOGLE);
    }

    /** @param pGoogleRedirectUri the googleRedirectUri to set */
    public void setGoogleRedirectUri(String pGoogleRedirectUri) {
        googleRedirectUri = pGoogleRedirectUri;
        googleRedirectUriExplicitlySet = true;
    }

    /** @return the gitHubRedirectUri, dynamically computed unless explicitly set */
    public String getGitHubRedirectUri() {
        if (gitHubRedirectUriExplicitlySet) {
            return gitHubRedirectUri;
        }
        return redirectUri(REG_ID_GIT_HUB);
    }

    /** @param pGitHubRedirectUri the gitHubRedirectUri to set */
    public void setGitHubRedirectUri(String pGitHubRedirectUri) {
        gitHubRedirectUri = pGitHubRedirectUri;
        gitHubRedirectUriExplicitlySet = true;
    }

    /** @return the msRedirectUri, dynamically computed unless explicitly set */
    public String getMsRedirectUri() {
        if (msRedirectUriExplicitlySet) {
            return msRedirectUri;
        }
        return redirectUri(REG_ID_MICROSOFT);
    }

    /** @param pMsRedirectUri the msRedirectUri to set */
    public void setMsRedirectUri(String pMsRedirectUri) {
        msRedirectUri = pMsRedirectUri;
        msRedirectUriExplicitlySet = true;
    }

    /** @return the msScopes */
    public String getMsScopes() {
        return msScopes;
    }

    /** @param pMsScopes the msScopes to set */
    public void setMsScopes(String pMsScopes) {
        msScopes = pMsScopes;
    }

    /** @return the Microsoft Entra directory (tenant) ID, or {@code null} for the multi-tenant endpoint */
    public String getMsTenantId() {
        return msTenantId;
    }

    /** @param pMsTenantId the Microsoft Entra directory (tenant) ID to set */
    public void setMsTenantId(String pMsTenantId) {
        msTenantId = pMsTenantId;
    }

    /** @return the oidcDiscoveryURL */
    public String getOidcDiscoveryUri() {
        return oidcDiscoveryUri;
    }

    /** @param pOidcDiscoveryURL the oidcDiscoveryURL to set */
    public void setOidcDiscoveryUri(String pOidcDiscoveryURL) {
        oidcDiscoveryUri = StringUtils.hasText(pOidcDiscoveryURL) ? pOidcDiscoveryURL : null;
    }

    /** @return the allowUnSecureLogging */
    public boolean isOidcAllowUnSecureLogging() {
        return oidcAllowUnSecureLogging;
    }

    /** @param pAllowUnSecureLogging the allowUnSecureLogging to set */
    public void setOidcAllowUnSecureLogging(boolean pAllowUnSecureLogging) {
        oidcAllowUnSecureLogging = pAllowUnSecureLogging;
    }

    /** @return the jwsAlgorithmName */
    public String getOidcJwsAlgorithmName() {
        return oidcJwsAlgorithmName;
    }

    /** @param pJwsAlgorithmName the jwsAlgorithmName to set */
    public void setOidcJwsAlgorithmName(String pJwsAlgorithmName) {
        oidcJwsAlgorithmName = StringUtils.hasText(pJwsAlgorithmName) ? pJwsAlgorithmName : null;
    }

    public String getOidcIntrospectionUrl() {
        return oidcIntrospectionUrl;
    }

    public void setOidcIntrospectionUrl(String oidcIntrospectionUrl) {
        this.oidcIntrospectionUrl = StringUtils.hasText(oidcIntrospectionUrl) ? oidcIntrospectionUrl : null;
    }

    public String getRoleConverterString() {
        return roleConverterString;
    }

    public void setRoleConverterString(String roleConverterString) {
        this.roleConverterString = StringUtils.hasText(roleConverterString) ? roleConverterString : null;
    }

    public boolean isOnlyExternalListedRoles() {
        return onlyExternalListedRoles;
    }

    public void setOnlyExternalListedRoles(boolean onlyExternalListedRoles) {
        this.onlyExternalListedRoles = onlyExternalListedRoles;
    }

    public boolean isMsGraphMemberOf() {
        return msGraphMemberOf;
    }

    public void setMsGraphMemberOf(boolean msGraphMemberOf) {
        this.msGraphMemberOf = msGraphMemberOf;
    }

    public boolean isMsGraphAppRoleAssignments() {
        return msGraphAppRoleAssignments;
    }

    public void setMsGraphAppRoleAssignments(boolean msGraphAppRoleAssignments) {
        this.msGraphAppRoleAssignments = msGraphAppRoleAssignments;
    }

    public String getMsGraphAppRoleAssignmentsObjectId() {
        return msGraphAppRoleAssignmentsObjectId;
    }

    public void setMsGraphAppRoleAssignmentsObjectId(String msGraphAppRoleAssignmentsObjectId) {
        this.msGraphAppRoleAssignmentsObjectId =
                StringUtils.hasText(msGraphAppRoleAssignmentsObjectId) ? msGraphAppRoleAssignmentsObjectId : null;
    }

    public String getKeycloakAdminClientIdsOfRoleScopes() {
        return keycloakAdminClientIdsOfRoleScopes;
    }

    public void setKeycloakAdminClientIdsOfRoleScopes(String keycloakAdminClientIdsOfRoleScopes) {
        this.keycloakAdminClientIdsOfRoleScopes =
                StringUtils.hasText(keycloakAdminClientIdsOfRoleScopes) ? keycloakAdminClientIdsOfRoleScopes : null;
    }

    public boolean isKeycloakUseCompositeRoles() {
        return keycloakUseCompositeRoles;
    }

    public void setKeycloakUseCompositeRoles(boolean keycloakUseCompositeRoles) {
        this.keycloakUseCompositeRoles = keycloakUseCompositeRoles;
    }

    /**
     * When enabled, the resource server (Bearer JWT) validator will require the configured audience claim to match the
     * expected value.
     */
    public boolean isValidateTokenAudience() {
        return validateTokenAudience;
    }

    public void setValidateTokenAudience(boolean validateTokenAudience) {
        this.validateTokenAudience = validateTokenAudience;
    }

    public String getValidateTokenAudienceClaimName() {
        return validateTokenAudienceClaimName;
    }

    public void setValidateTokenAudienceClaimName(String validateTokenAudienceClaimName) {
        this.validateTokenAudienceClaimName = validateTokenAudienceClaimName;
    }

    public String getValidateTokenAudienceClaimValue() {
        return validateTokenAudienceClaimValue;
    }

    public void setValidateTokenAudienceClaimValue(String validateTokenAudienceClaimValue) {
        this.validateTokenAudienceClaimValue = validateTokenAudienceClaimValue;
    }

    /**
     * Copies this configuration. When asked to, and with environment parametrization active
     * ({@code -DALLOW_ENV_PARAMETRIZATION=true}), the <code>${...}</code> placeholders of every text field are resolved
     * in the copy, while this configuration keeps them. GeoServer builds the filter from such a copy, and shows and
     * saves the configuration as it was written.
     */
    @Override
    public SecurityConfig clone(boolean allowEnvParametrization) {
        GeoServerOAuth2LoginFilterConfig target =
                (GeoServerOAuth2LoginFilterConfig) super.clone(allowEnvParametrization);
        copyTransientFields(target);
        if (allowEnvParametrization) {
            target.resolvePlaceholders();
        }
        return target;
    }

    /**
     * The copy is made through serialization, which leaves the transient fields behind: the marks of the redirect URIs
     * set by hand. Going through the fields keeps a mark added later from being forgotten.
     */
    private void copyTransientFields(GeoServerOAuth2LoginFilterConfig target) {
        for (Field field : GeoServerOAuth2LoginFilterConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (!Modifier.isTransient(modifiers) || Modifier.isStatic(modifiers)) {
                continue;
            }
            try {
                field.set(target, field.get(this));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("Cannot copy " + field.getName(), e);
            }
        }
    }

    /**
     * Resolves the environment placeholders of every text field this class declares. Going through the fields, rather
     * than through a list of them, keeps a field added later from being forgotten, and leaves alone the setters that
     * record a redirect URI as set by hand.
     */
    private void resolvePlaceholders() {
        for (Field field : textFields()) {
            try {
                field.set(this, EnvironmentPlaceholders.resolve((String) field.get(this)));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("Cannot resolve the placeholders of " + field.getName(), e);
            }
        }
    }

    /**
     * The text fields that still hold a <code>${...}</code> placeholder. In the copy GeoServer builds the filter from,
     * these are the placeholders nothing gave a value to: the variable is not defined where GeoServer runs, or
     * environment parametrization is not active. The filter would use them as they are written.
     *
     * <p>The redirect URIs are left out. GeoServer works them out for every request, and what a data directory holds in
     * them is not used: an earlier version may have saved a Proxy Base URL made of request headers there, which is not
     * a placeholder for the administrator to define.
     *
     * @return the names of the fields, empty when there is none
     */
    public List<String> unresolvedPlaceholders() {
        List<String> names = new ArrayList<>();
        for (Field field : textFields()) {
            if (COMPUTED_FIELDS.contains(field.getName())) {
                continue;
            }
            try {
                String value = (String) field.get(this);
                if (value != null && value.contains("${")) {
                    names.add(field.getName());
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("Cannot read " + field.getName(), e);
            }
        }
        return names;
    }

    /** The fields of this class that hold text written by the administrator */
    private static List<Field> textFields() {
        List<Field> fields = new ArrayList<>();
        for (Field field : GeoServerOAuth2LoginFilterConfig.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (field.getType() == String.class && !Modifier.isStatic(modifiers) && !Modifier.isTransient(modifiers)) {
                fields.add(field);
            }
        }
        return fields;
    }
}
