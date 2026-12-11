/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login;

import static org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig.OIDC_INCOMING_CODE_ENDPOINT;
import static org.geoserver.security.oauth2.login.GeoServerOAuth2LoginAuthenticationFilterBuilder.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI;
import static org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.pathPattern;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.geoserver.security.filter.GeoServerAuthenticationFilter;
import org.geoserver.security.filter.GeoServerCompositeFilter;
import org.geotools.util.logging.Logging;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher.MatchResult;
import org.springframework.util.StringUtils;

/**
 * {@link Filter} supports OpenID Connect and OAuth2 based logins by delegating to the nested Spring Security filter
 * implementations.
 *
 * <p>Interactive browser logins are handled via Spring Security's {@code oauth2Login()} configuration.
 *
 * <p>Machine-to-machine requests using {@code Authorization: Bearer <token>} are handled via Spring Security's
 * {@code oauth2ResourceServer()} configuration. In particular, opaque token introspection is performed by the resource
 * server chain (e.g. {@code BearerTokenAuthenticationFilter} + {@code OpaqueTokenAuthenticationProvider}). This filter
 * intentionally does not attempt to introspect or set authentication manually.
 *
 * <p>A chain may hold several of these filters, and they all get the login links, the login callbacks and the logouts
 * of each other. A filter acts on those of its own client registrations and leaves the others to the filter owning
 * them: a login is handled from start to end by one filter, with the settings of that filter.
 *
 * <p>Documentation: Diagrams exist in gs-sec-oidc/doc/diagrams, showing how to piece belong together.
 *
 * <p>Spring OAuth2 feature matrix: https://github.com/spring-projects/spring-security/wiki/OAuth-2.0-Features-Matrix
 *
 * @see GeoServerOAuth2LoginAuthenticationProvider containing the setup
 * @author awaterme
 */
public class GeoServerOAuth2LoginAuthenticationFilter extends GeoServerCompositeFilter
        implements GeoServerAuthenticationFilter, LogoutHandler {

    private static final Logger LOGGER = Logging.getLogger(GeoServerOAuth2LoginAuthenticationFilter.class);

    private static final String REGISTRATION_ID = "registrationId";

    /**
     * The login links and the login callbacks of the OIDC filters: {@code /web/oauth2/authorization/{registrationId}}
     * and {@code /web/login/oauth2/code/{registrationId}}.
     */
    private static final RequestMatcher LOGIN_REQUESTS = new OrRequestMatcher(
            pathPattern("/" + DEFAULT_AUTHORIZATION_REQUEST_BASE_URI + "/{" + REGISTRATION_ID + "}"),
            pathPattern("/" + OIDC_INCOMING_CODE_ENDPOINT + "{" + REGISTRATION_ID + "}"));

    private LogoutSuccessHandler logoutSuccessHandler;

    /** The client registrations of this filter. There are none until the builder sets them. */
    private ClientRegistrationRepository clientRegistrations = registrationId -> null;

    public GeoServerOAuth2LoginAuthenticationFilter() {
        super();
    }

    @Override
    public boolean applicableForHtml() {
        return true;
    }

    @Override
    public boolean applicableForServices() {
        return true;
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {

        // Minimal guard: if no nested filters are configured, behave like a no-op filter.
        // This can happen when no providers are enabled (or in unusual bootstrap/test situations).
        List<Filter> nested = getNestedFilters();
        if (nested == null || nested.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }

        // Left to the filter owning that registration, further down the chain
        if (isLoginOfAnotherFilter((HttpServletRequest) request)) {
            chain.doFilter(request, response);
            return;
        }

        // Delegation-only: interactive login and bearer token authentication are handled by the nested Spring filters.
        super.doFilter(request, response, chain);
    }

    private boolean isLoginOfAnotherFilter(HttpServletRequest request) {
        MatchResult loginRequest = LOGIN_REQUESTS.matcher(request);
        if (!loginRequest.isMatch()) {
            return false;
        }
        String registrationId = loginRequest.getVariables().get(REGISTRATION_ID);
        return !isOwnRegistration(registrationId);
    }

    private boolean isOwnRegistration(String registrationId) {
        // Spring's repository throws on a blank ID
        return StringUtils.hasText(registrationId) && clientRegistrations.findByRegistrationId(registrationId) != null;
    }

    @Override
    public void logout(HttpServletRequest pRequest, HttpServletResponse pResponse, Authentication pAuthentication) {

        // Note: The spring handler for logout is by design a logout *success* handler rather than
        // a logout handler. Here it is treated as one of potentially many GS logoutHandlers.
        // Reason: GeoServers logout handler determination is not so flexible yet. However, GS
        // OIDC logout both work, so this seems acceptable for now. The actual GS
        // logoutSuccessHandler tolerates that something else might have committed the response
        // already.
        if (logoutSuccessHandler == null) {
            return;
        }
        if (!(pAuthentication instanceof OAuth2AuthenticationToken lLogin)) {
            return; // don't do anything - user isn't signed on as oidc
        }
        if (!isOwnRegistration(lLogin.getAuthorizedClientRegistrationId())) {
            // Signed on through another OIDC filter, and GeoServer calls the logout of all of them. The handler of
            // this filter would overwrite the logout address set by the filter of the login with its default target.
            return;
        }
        try {
            logoutSuccessHandler.onLogoutSuccess(pRequest, pResponse, pAuthentication);
        } catch (IOException | ServletException e) {
            LOGGER.log(Level.SEVERE, "Logout from OAuth2/OIDC provider failed.", e);
        }
    }

    /** @param pLogoutSuccessHandler the logoutSuccessHandler to set */
    public void setLogoutSuccessHandler(LogoutSuccessHandler pLogoutSuccessHandler) {
        logoutSuccessHandler = pLogoutSuccessHandler;
    }

    /** @return the logoutSuccessHandler */
    public LogoutSuccessHandler getLogoutSuccessHandler() {
        return logoutSuccessHandler;
    }

    /**
     * @param pClientRegistrations the client registrations of this filter, to tell its login requests and its logouts
     *     from those of the other OIDC filters
     */
    public void setClientRegistrations(ClientRegistrationRepository pClientRegistrations) {
        clientRegistrations = pClientRegistrations;
    }
}
