/*
 * (c) 2024 Open Source Geospatial Foundation - all rights reserved This code is licensed under the
 * GPL 2.0 license, available at the root application directory.
 */
package org.geoserver.security.oauth2.login;

import static java.util.Collections.singleton;
import static org.apache.commons.lang3.reflect.FieldUtils.readField;
import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_GIT_HUB;
import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_GOOGLE;
import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_MICROSOFT;
import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_OIDC;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.oauth2.core.ClientAuthenticationMethod.CLIENT_SECRET_POST;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.geoserver.security.oauth2.login.builder.HttpSecurityConfigurer;
import org.geoserver.security.oauth2.spring.GeoServerAuthorizationRequestCustomizer;
import org.geoserver.security.oauth2.spring.GeoServerOidcIdTokenDecoderFactory;
import org.geoserver.security.oauth2.token.GeoServerOAuth2OpaqueTokenIntrospector;
import org.geoserver.security.oauth2.token.TokenIntrospector;
import org.geoserver.security.oauth2.util.ConfidentialLogger;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.stubbing.Answer;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer.AuthorizationEndpointConfig;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer.TokenEndpointConfig;
import org.springframework.security.config.annotation.web.configurers.oauth2.client.OAuth2LoginConfigurer.UserInfoEndpointConfig;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2LoginAuthenticationFilter;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.DefaultSecurityFilterChain;
import org.springframework.security.web.savedrequest.RequestCacheAwareFilter;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Tests {@link GeoServerOAuth2LoginAuthenticationFilterBuilder}
 *
 * @author awaterme
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class GeoServerOAuth2LoginAuthenticationFilterBuilderTest {

    private GeoServerOAuth2LoginFilterConfig configuration;

    private GeoServerSecurityManager mockSecurityManager;
    private HttpSecurity mockHttp;
    private ApplicationEventPublisher mockEventPublisher;
    private GeoServerOidcIdTokenDecoderFactory mockTokenDecoderFactory;
    private OAuth2LoginConfigurer mockOAuth2LoginConfigurer;

    private final UserInfoEndpointConfig mockUserInfoConfig = mock(UserInfoEndpointConfig.class);
    private final AuthorizationEndpointConfig mockAuthorizationConfig = mock(AuthorizationEndpointConfig.class);
    private final TokenEndpointConfig mockTokenConfig = mock(TokenEndpointConfig.class);

    private final GeoServerOAuth2LoginAuthenticationFilterBuilder sut =
            new GeoServerOAuth2LoginAuthenticationFilterBuilder();

    @Before
    public void setupDependencies() throws Exception {

        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");

        configuration = new GeoServerOAuth2LoginFilterConfig();
        mockSecurityManager = mock(GeoServerSecurityManager.class);
        mockHttp = mock(HttpSecurity.class);
        mockEventPublisher = mock(ApplicationEventPublisher.class);
        mockTokenDecoderFactory = mock(GeoServerOidcIdTokenDecoderFactory.class);
        mockOAuth2LoginConfigurer = mock(OAuth2LoginConfigurer.class);

        // Support chaining on the top-level configurer methods that the builder uses
        when(mockOAuth2LoginConfigurer.clientRegistrationRepository(any())).thenReturn(mockOAuth2LoginConfigurer);
        when(mockOAuth2LoginConfigurer.authorizedClientRepository(any())).thenReturn(mockOAuth2LoginConfigurer);
        when(mockOAuth2LoginConfigurer.authorizedClientService(any())).thenReturn(mockOAuth2LoginConfigurer);
        when(mockOAuth2LoginConfigurer.loginProcessingUrl(any())).thenReturn(mockOAuth2LoginConfigurer);

        // For the lambda-based (non-deprecated) endpoint customizers, apply the customizer to our mocks
        when(mockOAuth2LoginConfigurer.userInfoEndpoint(any(Customizer.class)))
                .thenAnswer((Answer<OAuth2LoginConfigurer>) inv -> {
                    Customizer<UserInfoEndpointConfig> c = inv.getArgument(0);
                    c.customize(mockUserInfoConfig);
                    return mockOAuth2LoginConfigurer;
                });

        when(mockOAuth2LoginConfigurer.authorizationEndpoint(any(Customizer.class)))
                .thenAnswer((Answer<OAuth2LoginConfigurer>) inv -> {
                    Customizer<AuthorizationEndpointConfig> c = inv.getArgument(0);
                    c.customize(mockAuthorizationConfig);
                    return mockOAuth2LoginConfigurer;
                });

        when(mockOAuth2LoginConfigurer.tokenEndpoint(any(Customizer.class)))
                .thenAnswer((Answer<OAuth2LoginConfigurer>) inv -> {
                    Customizer<TokenEndpointConfig> c = inv.getArgument(0);
                    c.customize(mockTokenConfig);
                    return mockOAuth2LoginConfigurer;
                });

        // When oauth2Login(customizer) is invoked, we run the customizer against our mock configurer
        when(mockHttp.oauth2Login(any())).thenAnswer(stub -> {
            Customizer<OAuth2LoginConfigurer<HttpSecurity>> callback = stub.getArgument(0, Customizer.class);
            callback.customize(mockOAuth2LoginConfigurer);
            return mockHttp;
        });

        // Resource server (Bearer) configurer is enabled in hybrid mode; stub for builder chaining
        when(mockHttp.oauth2ResourceServer(any())).thenReturn(mockHttp);
        when(mockHttp.securityContext(any())).thenReturn(mockHttp);
    }

    private void assignDependencies() {
        sut.setConfiguration(configuration);
        sut.setSecurityManager(mockSecurityManager);
        sut.setHttp(mockHttp);
        sut.setEventPublisher(mockEventPublisher);
        sut.setTokenDecoderFactory(mockTokenDecoderFactory);
    }

    /** when called with incomplete required dependencies: fail */
    @Test(expected = IllegalArgumentException.class)
    public void testCheckMissingDeps() {
        sut.build();
    }

    /** when called with dependencies, without active provider: no exceptions */
    @Test
    public void testNoProviderActive() throws Exception {
        // given:
        assignDependencies();

        // when: called without provider active
        GeoServerOAuth2LoginAuthenticationFilter lFilter = sut.build();

        // then: no exception, no filters
        assertNotNull(lFilter);
        assertEquals(0, lFilter.getNestedFilters().size());
        assertNull(lFilter.getLogoutSuccessHandler());

        // further build is not permitted
        try {
            sut.build();
            fail("Exception IllegalArgumentException.");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    @Test
    public void testFilterConstructionWithGoogle() throws Exception {
        // given
        assignDependencies();

        ClientRegistrationRepository lRepo = mock(ClientRegistrationRepository.class);
        OAuth2AuthorizedClientService lService = mock(OAuth2AuthorizedClientService.class);
        Filter f0 = mock(Filter.class);
        Filter f1 = new OAuth2AuthorizationRequestRedirectFilter(lRepo);
        Filter f2 = new OAuth2LoginAuthenticationFilter(lRepo, lService);
        Filter fBearer = createBearerFilter();
        Filter f3 = new RequestCacheAwareFilter();
        Filter f4 = mock(Filter.class);
        List<Filter> lFilters = Arrays.asList(f0, f1, f2, fBearer, f3, f4);

        when(mockHttp.build()).thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), lFilters));

        configuration.setGoogleEnabled(true);
        configuration.setGoogleClientId("myClientId");
        configuration.setGoogleClientSecret("myClientSecret");

        configuration.setEnableRedirectAuthenticationEntryPoint(true);

        configuration.setOidcAllowUnSecureLogging(true);
        ConfidentialLogger.setEnabled(false);

        // when
        GeoServerOAuth2LoginAuthenticationFilter lFilter = sut.build();

        // then
        assertNotNull(lFilter.getLogoutSuccessHandler());

        assertEquals(5, lFilter.getNestedFilters().size());
        assertNotNull(sut.getRedirectToProviderFilter());
        Assert.assertSame(f1, lFilter.getNestedFilters().get(0));
        Assert.assertSame(f2, lFilter.getNestedFilters().get(1));
        assertTrue(lFilter.getNestedFilters().get(2) instanceof ChainedBearerTokenFilter);
        Assert.assertSame(f3, lFilter.getNestedFilters().get(3));
        Assert.assertSame(
                sut.getRedirectToProviderFilter(), lFilter.getNestedFilters().get(4));

        verify(mockTokenDecoderFactory, times(1)).setGeoServerOAuth2LoginFilterConfig(isNotNull());
        verify(mockHttp, times(1)).build();
        verify(mockHttp, times(1)).oauth2ResourceServer(any());
        verify(mockHttp, times(1)).securityContext(any());
        verify(mockOAuth2LoginConfigurer, times(1)).clientRegistrationRepository(isNotNull());
        verify(mockOAuth2LoginConfigurer, times(1)).authorizedClientRepository(isNotNull());
        verify(mockOAuth2LoginConfigurer, times(1)).authorizedClientService(isNotNull());
        verify(mockUserInfoConfig, times(1)).userService(isNotNull());
        verify(mockUserInfoConfig, times(1)).oidcUserService(isNotNull());
        verify(mockAuthorizationConfig, times(1)).authorizationRequestResolver(isNotNull());
        verify(mockTokenConfig, times(1)).accessTokenResponseClient(isNotNull());

        verify(mockEventPublisher, times(4)).publishEvent(any(OAuth2LoginButtonEnablementEvent.class));

        ClientRegistrationRepository lClientRepo = sut.getClientRegistrationRepository();
        assertNotNull(lClientRepo);
        ClientRegistration lGoogleReg = lClientRepo.findByRegistrationId(REG_ID_GOOGLE);
        assertNotNull(lGoogleReg);
        assertEquals("myClientId", lGoogleReg.getClientId());
        assertEquals("myClientSecret", lGoogleReg.getClientSecret());

        assertTrue(ConfidentialLogger.isEnabled());
    }

    @Test
    public void testFilterConstructionWithGoogleResourceServerDisabled() throws Exception {
        // given
        assignDependencies();

        ClientRegistrationRepository lRepo = mock(ClientRegistrationRepository.class);
        OAuth2AuthorizedClientService lService = mock(OAuth2AuthorizedClientService.class);
        Filter f0 = mock(Filter.class);
        Filter f1 = new OAuth2AuthorizationRequestRedirectFilter(lRepo);
        Filter f2 = new OAuth2LoginAuthenticationFilter(lRepo, lService);
        Filter f3 = new RequestCacheAwareFilter();
        Filter f4 = mock(Filter.class);
        List<Filter> lFilters = Arrays.asList(f0, f1, f2, f3, f4);

        when(mockHttp.build()).thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), lFilters));

        configuration.setGoogleEnabled(true);
        configuration.setGoogleClientId("myClientId");
        configuration.setGoogleClientSecret("myClientSecret");
        configuration.setEnableRedirectAuthenticationEntryPoint(true);
        configuration.setEnableResourceServerMode(false);

        // when
        GeoServerOAuth2LoginAuthenticationFilter lFilter = sut.build();

        // then
        assertNotNull(lFilter);
        assertEquals(4, lFilter.getNestedFilters().size());
        Assert.assertSame(f1, lFilter.getNestedFilters().get(0));
        Assert.assertSame(f2, lFilter.getNestedFilters().get(1));
        Assert.assertSame(f3, lFilter.getNestedFilters().get(2));
        Assert.assertSame(
                sut.getRedirectToProviderFilter(), lFilter.getNestedFilters().get(3));

        verify(mockHttp, times(0)).oauth2ResourceServer(any());
        verify(mockHttp, times(0)).securityContext(any());
    }

    @Test
    public void testOidcConstruction() throws Exception {
        // given
        assignDependencies();

        configuration.setOidcEnabled(true);

        configuration.setOidcClientId("myId");
        configuration.setOidcClientSecret("mySecret");
        configuration.setOidcUserNameAttribute("myAttr");
        configuration.setOidcRedirectUri("myRedirectUri");
        configuration.setOidcScopes("myScopes");

        configuration.setOidcDiscoveryUri("myDiscoveryUrik");
        configuration.setOidcTokenUri("myTokenUri");
        configuration.setOidcAuthorizationUri("myAuthorizationUri");
        configuration.setOidcUserInfoUri("myUserInfoUri");
        configuration.setOidcJwkSetUri("https://myJwkSetUri");
        configuration.setOidcLogoutUri("myLogoutUri");
        configuration.setOidcIntrospectionUrl("myIntrospectionUrl");

        configuration.setOidcUsePKCE(true);
        configuration.setOidcResponseMode("query");
        configuration.setOidcAuthenticationMethodPostSecret(true);
        configuration.setOidcAllowUnSecureLogging(false);

        when(mockHttp.build())
                .thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), new ArrayList<>()));

        sut.setTokenDecoderFactory(new GeoServerOidcIdTokenDecoderFactory());

        ConfidentialLogger.setEnabled(true);

        // when
        GeoServerOAuth2LoginAuthenticationFilter lFilter = sut.build();

        // then
        assertNotNull(lFilter);

        ClientRegistrationRepository lClientRepo = sut.getClientRegistrationRepository();
        assertNotNull(lClientRepo);

        ClientRegistration lReg = lClientRepo.findByRegistrationId(REG_ID_OIDC);
        assertNotNull(lReg);

        assertEquals("myId", lReg.getClientId());
        assertEquals("mySecret", lReg.getClientSecret());
        assertEquals("myAttr", lReg.getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName());
        assertEquals("myRedirectUri", lReg.getRedirectUri());
        assertEquals(singleton("myScopes"), lReg.getScopes());
        assertEquals("myTokenUri", lReg.getProviderDetails().getTokenUri());
        assertEquals("myAuthorizationUri", lReg.getProviderDetails().getAuthorizationUri());
        assertEquals(
                "myUserInfoUri", lReg.getProviderDetails().getUserInfoEndpoint().getUri());
        assertEquals("https://myJwkSetUri", lReg.getProviderDetails().getJwkSetUri());
        assertEquals(
                "myLogoutUri",
                lReg.getProviderDetails().getConfigurationMetadata().get("end_session_endpoint"));

        GeoServerOidcIdTokenDecoderFactory lTokenDecoderFactory = sut.getTokenDecoderFactory();
        assertNotNull(lTokenDecoderFactory);

        JwtDecoder lDecoder = lTokenDecoderFactory.createDecoder(lReg);
        Object lValidatorObject = readField(lDecoder, "jwtValidator", true);
        assertNotNull(lValidatorObject);

        // NEW ASSERTION: introspection URL is now wired into the resource-server OpaqueTokenIntrospector,
        // not stored in the GS filter.
        OpaqueTokenIntrospector opaque = invokeOpaqueIntrospectorFactory(sut);
        assertNotNull(opaque);
        Assert.assertEquals(GeoServerOAuth2OpaqueTokenIntrospector.class, opaque.getClass());

        TokenIntrospector delegate = (TokenIntrospector) readField(opaque, "delegate", true);
        assertNotNull(delegate);

        Object introspectionUrl = readField(delegate, "introspectionEndpointUrl", true);
        assertEquals("myIntrospectionUrl", introspectionUrl);

        // Optional (if you added client_secret_post support in TokenIntrospector)
        Object clientSecretPost = readField(delegate, "clientSecretPost", true);
        assertEquals(true, clientSecretPost);

        DefaultOAuth2AuthorizationRequestResolver lResolver = sut.getAuthorizationRequestResolver();
        assertNotNull(lResolver);
        Object lCustomizerObject = readField(lResolver, "authorizationRequestCustomizer", true);
        assertNotNull(lCustomizerObject);
        assertEquals(GeoServerAuthorizationRequestCustomizer.class, lCustomizerObject.getClass());

        assertEquals(CLIENT_SECRET_POST, lReg.getClientAuthenticationMethod());

        assertFalse(ConfidentialLogger.isEnabled());
    }

    @Test
    public void testFilterConstructionWithFurtherProviders() throws Exception {
        // given
        assignDependencies();

        ClientRegistrationRepository lRepo = mock(ClientRegistrationRepository.class);
        OAuth2AuthorizedClientService lService = mock(OAuth2AuthorizedClientService.class);
        Filter f0 = mock(Filter.class);
        Filter f1 = new OAuth2AuthorizationRequestRedirectFilter(lRepo);
        Filter f2 = new OAuth2LoginAuthenticationFilter(lRepo, lService);
        Filter fBearer = createBearerFilter();
        Filter f3 = new RequestCacheAwareFilter();
        Filter f4 = mock(Filter.class);
        List<Filter> lFilters = Arrays.asList(f0, f1, f2, fBearer, f3, f4);

        when(mockHttp.build()).thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), lFilters));

        configuration.setGitHubEnabled(true);
        configuration.setGitHubClientId("ghClientId");
        configuration.setGitHubClientSecret("ghClientSecret");

        configuration.setMsEnabled(true);
        configuration.setMsClientId("msClientId");
        configuration.setMsClientSecret("msClientSecret");

        sut.build();

        ClientRegistrationRepository lClientRepo = sut.getClientRegistrationRepository();
        assertNotNull(lClientRepo);
        ClientRegistration lClientReg = lClientRepo.findByRegistrationId(REG_ID_GIT_HUB);
        assertNotNull(lClientReg);
        assertEquals("ghClientId", lClientReg.getClientId());
        assertEquals("ghClientSecret", lClientReg.getClientSecret());

        lClientReg = lClientRepo.findByRegistrationId(REG_ID_MICROSOFT);
        assertNotNull(lClientReg);
        assertEquals("msClientId", lClientReg.getClientId());
        assertEquals("msClientSecret", lClientReg.getClientSecret());
        assertEquals(
                "https://login.microsoftonline.com/common/oauth2/v2.0/authorize",
                lClientReg.getProviderDetails().getAuthorizationUri());
    }

    @Test
    public void testMicrosoftClientRegistrationUsesConfiguredTenant() throws Exception {
        assignDependencies();
        when(mockHttp.build()).thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), List.of()));

        configuration.setMsEnabled(true);
        configuration.setMsClientId("msClientId");
        configuration.setMsClientSecret("msClientSecret");
        configuration.setMsTenantId("12345678-1234-1234-1234-123456789abc");

        sut.build();

        ClientRegistration registration = sut.getClientRegistrationRepository().findByRegistrationId(REG_ID_MICROSOFT);
        assertEquals(
                "https://login.microsoftonline.com/12345678-1234-1234-1234-123456789abc/oauth2/v2.0/authorize",
                registration.getProviderDetails().getAuthorizationUri());
        assertEquals(
                "https://login.microsoftonline.com/12345678-1234-1234-1234-123456789abc/oauth2/v2.0/token",
                registration.getProviderDetails().getTokenUri());
        assertEquals(
                "https://login.microsoftonline.com/12345678-1234-1234-1234-123456789abc/discovery/v2.0/keys",
                registration.getProviderDetails().getJwkSetUri());
        assertEquals(
                "https://login.microsoftonline.com/12345678-1234-1234-1234-123456789abc/oauth2/v2.0/logout",
                registration.getProviderDetails().getConfigurationMetadata().get("end_session_endpoint"));
    }

    @Test
    public void testScopedRegistrationIdsWithNamedConfig() throws Exception {
        // given: a named configuration
        assignDependencies();
        configuration.setName("my-oidc-filter");

        configuration.setGoogleEnabled(true);
        configuration.setGoogleClientId("gClientId");
        configuration.setGoogleClientSecret("gClientSecret");

        configuration.setOidcEnabled(true);
        configuration.setOidcClientId("oidcId");
        configuration.setOidcClientSecret("oidcSecret");
        configuration.setOidcUserNameAttribute("email");
        configuration.setOidcScopes("openid");
        configuration.setOidcTokenUri("https://token");
        configuration.setOidcAuthorizationUri("https://auth");
        configuration.setOidcJwkSetUri("https://jwks");

        when(mockHttp.build())
                .thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), new ArrayList<>()));
        sut.setTokenDecoderFactory(new GeoServerOidcIdTokenDecoderFactory());

        // when
        sut.build();

        // then: registrations use scoped IDs
        ClientRegistrationRepository lClientRepo = sut.getClientRegistrationRepository();
        assertNotNull(lClientRepo);

        String lScopedGoogle = OAuth2ClientRegistrationId.scopedRegId("my-oidc-filter", REG_ID_GOOGLE);
        String lScopedOidc = OAuth2ClientRegistrationId.scopedRegId("my-oidc-filter", REG_ID_OIDC);

        assertNotNull("Scoped Google registration expected", lClientRepo.findByRegistrationId(lScopedGoogle));
        assertNotNull("Scoped OIDC registration expected", lClientRepo.findByRegistrationId(lScopedOidc));
        assertNull("Bare Google ID should not exist", lClientRepo.findByRegistrationId(REG_ID_GOOGLE));
        assertNull("Bare OIDC ID should not exist", lClientRepo.findByRegistrationId(REG_ID_OIDC));

        // and: button events carry scoped registration IDs
        ArgumentCaptor<OAuth2LoginButtonEnablementEvent> lCaptor =
                ArgumentCaptor.forClass(OAuth2LoginButtonEnablementEvent.class);
        verify(mockEventPublisher, times(4)).publishEvent(lCaptor.capture());

        List<OAuth2LoginButtonEnablementEvent> lEvents = lCaptor.getAllValues();
        // Google enabled
        OAuth2LoginButtonEnablementEvent lGoogleEvent = lEvents.stream()
                .filter(e -> REG_ID_GOOGLE.equals(e.getRegistrationId()))
                .findFirst()
                .orElse(null);
        assertNotNull(lGoogleEvent);
        assertTrue(lGoogleEvent.isEnable());
        assertEquals(lScopedGoogle, lGoogleEvent.getScopedRegistrationId());

        // OIDC enabled
        OAuth2LoginButtonEnablementEvent lOidcEvent = lEvents.stream()
                .filter(e -> REG_ID_OIDC.equals(e.getRegistrationId()))
                .findFirst()
                .orElse(null);
        assertNotNull(lOidcEvent);
        assertTrue(lOidcEvent.isEnable());
        assertEquals(lScopedOidc, lOidcEvent.getScopedRegistrationId());
    }

    // Spring's login filter matches the callbacks of all registrations, also those of the other OIDC filters
    @Test
    public void testCompletesOwnLoginsOnly() throws Exception {
        assignDependencies();
        ClientRegistrationRepository lRepo = mock(ClientRegistrationRepository.class);
        OAuth2AuthorizedClientService lService = mock(OAuth2AuthorizedClientService.class);
        Filter lLoginFilter = new OAuth2LoginAuthenticationFilter(lRepo, lService, "/web/login/oauth2/code/*");
        List<Filter> lFilters = List.of(lLoginFilter);
        when(mockHttp.build()).thenReturn(new DefaultSecurityFilterChain(mock(RequestMatcher.class), lFilters));
        configuration.setName("first");
        configuration.setGoogleEnabled(true);
        configuration.setGoogleClientId("myClientId");
        configuration.setGoogleClientSecret("myClientSecret");

        GeoServerOAuth2LoginAuthenticationFilter lFilter = sut.build();

        assertFalse(continuesTheChain(lFilter, "/web/login/oauth2/code/first__google"));
        assertTrue(continuesTheChain(lFilter, "/web/login/oauth2/code/second__google"));
    }

    private static boolean continuesTheChain(Filter pFilter, String pPath) throws Exception {
        MockHttpServletRequest lRequest = new MockHttpServletRequest("GET", "/geoserver" + pPath);
        lRequest.setContextPath("/geoserver");
        MockFilterChain lChain = new MockFilterChain();
        pFilter.doFilter(lRequest, new MockHttpServletResponse(), lChain);
        return lChain.getRequest() != null;
    }

    private static Filter createBearerFilter() {
        try {
            AuthenticationManagerResolver<HttpServletRequest> resolver = request -> authentication -> authentication;
            try {
                return BearerTokenAuthenticationFilter.class
                        .getConstructor(AuthenticationManagerResolver.class)
                        .newInstance(resolver);
            } catch (NoSuchMethodException e) {
                AuthenticationManager manager = authentication -> authentication;
                return BearerTokenAuthenticationFilter.class
                        .getConstructor(AuthenticationManager.class)
                        .newInstance(manager);
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static OpaqueTokenIntrospector invokeOpaqueIntrospectorFactory(
            GeoServerOAuth2LoginAuthenticationFilterBuilder builder) throws Exception {
        // Opaque-introspector construction was moved to HttpSecurityConfigurer as part of refactor #2.
        // The helper only consults the filter config + security manager, so we can construct a minimal
        // configurer (other constructor args left null) and invoke its package-private factory method.
        GeoServerOAuth2LoginFilterConfig config =
                (GeoServerOAuth2LoginFilterConfig) readField(builder, "configuration", true);
        GeoServerSecurityManager sm = (GeoServerSecurityManager) readField(builder, "securityManager", true);
        HttpSecurityConfigurer cfg = new HttpSecurityConfigurer(null, config, sm, null, null, null);
        Method m = HttpSecurityConfigurer.class.getDeclaredMethod("buildOpaqueIntrospectorIfApplicable");
        m.setAccessible(true);
        return (OpaqueTokenIntrospector) m.invoke(cfg);
    }
}
