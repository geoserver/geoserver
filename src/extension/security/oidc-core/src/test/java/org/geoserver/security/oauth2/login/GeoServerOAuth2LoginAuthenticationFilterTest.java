/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

/** Tests {@link GeoServerOAuth2LoginAuthenticationFilter}, set up as the filter named {@code first} of a chain. */
public class GeoServerOAuth2LoginAuthenticationFilterTest {

    private final List<ServletRequest> seenByNestedFilters = new ArrayList<>();
    private final List<Authentication> loggedOut = new ArrayList<>();

    private final GeoServerOAuth2LoginAuthenticationFilter filter = new GeoServerOAuth2LoginAuthenticationFilter();

    @Before
    public void setUpFilterNamedFirst() {
        Filter nestedFilter = (request, response, chain) -> {
            seenByNestedFilters.add(request);
            chain.doFilter(request, response);
        };
        LogoutSuccessHandler logoutHandler = (request, response, authentication) -> loggedOut.add(authentication);

        filter.setClientRegistrations(new InMemoryClientRegistrationRepository(registration("first__oidc")));
        filter.setNestedFilters(List.of(nestedFilter));
        filter.setLogoutSuccessHandler(logoutHandler);
    }

    @Test
    public void handlesOwnLoginLink() throws Exception {
        assertTrue(reachesNestedFilters("/web/oauth2/authorization/first__oidc"));
    }

    @Test
    public void handlesOwnCallback() throws Exception {
        assertTrue(reachesNestedFilters("/web/login/oauth2/code/first__oidc"));
    }

    // the OIDC filters of a chain all get the login links and the callbacks of each other
    @Test
    public void passesLoginLinkOfOtherFilter() throws Exception {
        assertFalse(reachesNestedFilters("/web/oauth2/authorization/second__oidc"));
    }

    @Test
    public void passesCallbackOfOtherFilter() throws Exception {
        assertFalse(reachesNestedFilters("/web/login/oauth2/code/second__oidc"));
    }

    // Spring's repository throws on a blank ID
    @Test
    public void passesBlankRegistrationId() throws Exception {
        assertFalse(reachesNestedFilters("/web/login/oauth2/code/%20"));
    }

    @Test
    public void handlesOtherRequests() throws Exception {
        assertTrue(reachesNestedFilters("/web/"));
        assertTrue(reachesNestedFilters("/wms"));
    }

    @Test
    public void logsOutOwnLogin() {
        Authentication login = loginThrough("first__oidc");

        filter.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), login);

        assertEquals(List.of(login), loggedOut);
    }

    // GeoServer calls the logout of all the OIDC filters, not only of the filter of the login
    @Test
    public void ignoresLogoutOfOtherFilter() {
        Authentication login = loginThrough("second__oidc");

        filter.logout(new MockHttpServletRequest(), new MockHttpServletResponse(), login);

        assertEquals(List.of(), loggedOut);
    }

    /**
     * Sends a request through the filter. The request goes on down the chain in both cases: the nested filters of the
     * test pass on what they get.
     *
     * @return whether the nested filters got the request
     */
    private boolean reachesNestedFilters(String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/geoserver" + path);
        request.setContextPath("/geoserver");
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, new MockHttpServletResponse(), chain);

        assertSame(request, chain.getRequest());
        return seenByNestedFilters.contains(request);
    }

    private static Authentication loginThrough(String registrationId) {
        OAuth2User user = new DefaultOAuth2User(AuthorityUtils.NO_AUTHORITIES, Map.of("sub", "someone"), "sub");
        return new OAuth2AuthenticationToken(user, user.getAuthorities(), registrationId);
    }

    private static ClientRegistration registration(String registrationId) {
        return ClientRegistration.withRegistrationId(registrationId)
                .clientId("client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://gs.example.org/geoserver/web/login/oauth2/code/" + registrationId)
                .authorizationUri("https://idp.example.org/authorize")
                .tokenUri("https://idp.example.org/token")
                .build();
    }
}
