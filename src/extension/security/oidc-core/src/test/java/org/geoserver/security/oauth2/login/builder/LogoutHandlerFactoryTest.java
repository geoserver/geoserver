/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login.builder;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.startsWith;
import static org.hamcrest.MatcherAssert.assertThat;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.geoserver.security.filter.GeoServerLogoutFilter;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;

public class LogoutHandlerFactoryTest {

    private static final String REGISTRATION_ID = "myFilter__oidc";
    private static final String IDP = "https://idp.example.org";

    private final ClientRegistrationRepository repository =
            new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId(REGISTRATION_ID)
                    .clientId("client")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("https://gs.example.org/geoserver/web/login/oauth2/code/" + REGISTRATION_ID)
                    .authorizationUri(IDP + "/authorize")
                    .tokenUri(IDP + "/token")
                    .providerConfigurationMetadata(Map.of("end_session_endpoint", IDP + "/logout"))
                    .build());

    @Test
    public void testPostLogoutRedirectUriOfEachLogout() throws Exception {
        AtomicInteger logouts = new AtomicInteger();
        LogoutSuccessHandler handler = new LogoutHandlerFactory()
                .create(repository, () -> "https://gs" + logouts.incrementAndGet() + ".example.org/geoserver/web/");

        assertThat(
                logoutRedirect(handler),
                containsString("post_logout_redirect_uri=https://gs1.example.org/geoserver/web/"));
        assertThat(
                logoutRedirect(handler),
                containsString("post_logout_redirect_uri=https://gs2.example.org/geoserver/web/"));
    }

    @Test
    public void testFixedPostLogoutRedirectUri() throws Exception {
        LogoutSuccessHandler handler =
                new LogoutHandlerFactory().create(repository, "https://gs.example.org/geoserver/web/");

        assertThat(
                logoutRedirect(handler),
                containsString("post_logout_redirect_uri=https://gs.example.org/geoserver/web/"));
    }

    /** With no URI to come back to, the handler must still be built and the logout must still reach the provider. */
    @Test
    public void testNoPostLogoutRedirectUri() throws Exception {
        LogoutSuccessHandler handler = new LogoutHandlerFactory().create(repository, () -> null);

        String redirect = logoutRedirect(handler);
        assertThat(redirect, startsWith(IDP + "/logout?id_token_hint=id-token"));
        assertThat(redirect, not(containsString("post_logout_redirect_uri")));
    }

    /** @return where the handler tells GeoServer's logout filter to send the browser */
    private static String logoutRedirect(LogoutSuccessHandler handler) throws Exception {
        Instant now = Instant.now();
        OidcUser user = new DefaultOidcUser(
                AuthorityUtils.NO_AUTHORITIES,
                new OidcIdToken("id-token", now, now.plusSeconds(60), Map.of("sub", "someone")));
        MockHttpServletRequest request = new MockHttpServletRequest();

        handler.onLogoutSuccess(
                request,
                new MockHttpServletResponse(),
                new OAuth2AuthenticationToken(user, user.getAuthorities(), REGISTRATION_ID));

        return (String) request.getAttribute(GeoServerLogoutFilter.LOGOUT_REDIRECT_ATTR);
    }
}
