/*
 * (c) 2024 Open Source Geospatial Foundation - all rights reserved This code is licensed under the
 * GPL 2.0 license, available at the root application directory.
 */
package org.geoserver.security.oauth2.spring;

import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_GOOGLE;
import static org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId.REG_ID_OIDC;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames.REGISTRATION_ID;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.geoserver.security.oauth2.login.OAuth2ClientRegistrationId;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Mockito;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest.Builder;
import org.springframework.security.oauth2.core.endpoint.PkceParameterNames;

/**
 * Tests for {@link GeoServerAuthorizationRequestCustomizer}.
 *
 * @author awaterme
 */
@SuppressWarnings("unchecked")
public class GeoServerAuthorizationRequestCustomizerTest {

    private Builder mockBuilder = Mockito.mock(Builder.class);

    private GeoServerOAuth2LoginFilterConfig config;
    private Map<String, Object> attributes = new HashMap<>();
    private Map<String, Object> additionalParams = new HashMap<>();

    private GeoServerAuthorizationRequestCustomizer sut;

    @Before
    public void setUpConfig() {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");
        config = new GeoServerOAuth2LoginFilterConfig();
        sut = new GeoServerAuthorizationRequestCustomizer(config);
    }

    @Before
    public void setUpMocks() {
        // when GeoServerAuthorizationRequestCustomizer calls attributes(pCustomizer)
        when(mockBuilder.attributes(any(Consumer.class)))
                .then(
                        // then call the customizer with our "attributes"
                        stub -> {
                            Consumer<Map<String, Object>> l = stub.getArgument(0, Consumer.class);
                            l.accept(attributes);
                            return mockBuilder;
                        });
        // when GeoServerAuthorizationRequestCustomizer calls additionalParameters(pCustomizer)
        when(mockBuilder.additionalParameters(any(Consumer.class)))
                .then(
                        // then call the customizer with our "additionalParameters"
                        stub -> {
                            Consumer<Map<String, Object>> l = stub.getArgument(0, Consumer.class);
                            l.accept(additionalParams);
                            return mockBuilder;
                        });
    }

    /** verifies no PKCE parameters are present when not enabled */
    @Test
    public void testNoPkceWithOidc() {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, REG_ID_OIDC);

        // when: customizer is invoker, without PKCE enabled
        sut.accept(mockBuilder);

        // then: no PKCE parameters
        assertTrue(additionalParams.isEmpty());
    }

    /** verifies the redirect URI of the request is the one the configuration resolves now */
    @Test
    public void testRedirectUriResolvedForTheRequest() {
        // given: request is for the OIDC provider of a named filter
        config.setName("myFilter");
        attributes.put(REGISTRATION_ID, "myFilter__" + REG_ID_OIDC);

        // when: the Proxy Base URL changes after the customizer has been set up
        System.setProperty("PROXY_BASE_URL", "https://proxy.example.com/geoserver");
        try {
            sut.accept(mockBuilder);
        } finally {
            System.clearProperty("PROXY_BASE_URL");
        }

        // then: the redirect URI follows it
        Mockito.verify(mockBuilder)
                .redirectUri("https://proxy.example.com/geoserver/web/login/oauth2/code/myFilter__oidc");
    }

    /** verifies PKCE parameters are present when enabled for OIDC */
    @Test
    public void testPkceWithOidc() {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, REG_ID_OIDC);

        // when: customizer is invoker, with PKCE enabled
        config.setOidcUsePKCE(true);
        sut.accept(mockBuilder);

        // then: PKCE parameters
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE));
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE_METHOD));
    }

    /** verifiesPKCE parameters are present for Google */
    @Test
    public void testPkceWithGoogle() {
        testPkceForRegistrationId(REG_ID_GOOGLE);
    }

    /** verifiesPKCE parameters are present for GitHub */
    @Test
    public void testPkceWithGitHub() {
        testPkceForRegistrationId(OAuth2ClientRegistrationId.REG_ID_GIT_HUB);
    }

    /** verifiesPKCE parameters are present for Microsoft */
    @Test
    public void testPkceWithMs() {
        testPkceForRegistrationId(OAuth2ClientRegistrationId.REG_ID_MICROSOFT);
    }

    private void testPkceForRegistrationId(String pRegistrationId) {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, pRegistrationId);

        // when: customizer is invoker, with PKCE enabled
        config.setOidcUsePKCE(false);
        sut.accept(mockBuilder);

        // then: PKCE parameters
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE));
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE_METHOD));
    }

    /** verifies response_mode is passed as extra parameter if activated */
    @Test
    public void testResponseModeQueryOIDC() {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, REG_ID_OIDC);

        // when: customizer is invoker, with responseMode=query
        config.setOidcResponseMode("query");
        sut.accept(mockBuilder);

        // then:
        assertEquals("query", additionalParams.get("response_mode"));
    }

    /** verifies no response_mode extra parameter if not activated */
    @Test
    public void testNoResponseModeOIDC() {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, REG_ID_OIDC);

        // when: customizer is invoker, with responseMode=query
        config.setOidcResponseMode(null);
        sut.accept(mockBuilder);

        // then:
        assertNull(additionalParams.get("response_mode"));
    }

    /** verifies no response_mode extra parameter for Google */
    @Test
    public void testNoResponseModeGoogle() {
        // given: request is for OIDC provider
        attributes.put(REGISTRATION_ID, REG_ID_GOOGLE);

        // when: customizer is invoker, with responseMode=query
        config.setOidcResponseMode("query");
        sut.accept(mockBuilder);

        // then:
        assertNull(additionalParams.get("response_mode"));
    }

    /**
     * Registration IDs are scoped by filter name (e.g. "my-filter__oidc"). With PKCE disabled the scoped OIDC id must
     * still be recognized as OIDC, hence NOT force PKCE on. This guards the regression where an exact equals on the
     * bare "oidc" id misclassified the scoped id as a common provider and wrongly applied PKCE.
     */
    @Test
    public void testNoPkceWithScopedOidc() {
        // given: request is for a filter-scoped OIDC provider, PKCE disabled
        attributes.put(REGISTRATION_ID, OAuth2ClientRegistrationId.scopedRegId("my-filter", REG_ID_OIDC));
        config.setOidcUsePKCE(false);

        // when:
        sut.accept(mockBuilder);

        // then: no PKCE parameters (OIDC honours configuration, unlike common providers)
        assertNull(additionalParams.get(PkceParameterNames.CODE_CHALLENGE));
        assertNull(additionalParams.get(PkceParameterNames.CODE_CHALLENGE_METHOD));
    }

    /** verifies PKCE parameters are present for a filter-scoped OIDC id when explicitly enabled */
    @Test
    public void testPkceWithScopedOidc() {
        // given: request is for a filter-scoped OIDC provider, PKCE enabled
        attributes.put(REGISTRATION_ID, OAuth2ClientRegistrationId.scopedRegId("my-filter", REG_ID_OIDC));
        config.setOidcUsePKCE(true);

        // when:
        sut.accept(mockBuilder);

        // then: PKCE parameters present
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE));
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE_METHOD));
    }

    /**
     * The configured OIDC response_mode must be applied for a filter-scoped OIDC id too. This guards the regression
     * where the scoped id was misclassified as a common provider and the response_mode was silently dropped from the
     * authorization request.
     */
    @Test
    public void testResponseModeQueryScopedOidc() {
        // given: request is for a filter-scoped OIDC provider
        attributes.put(REGISTRATION_ID, OAuth2ClientRegistrationId.scopedRegId("my-filter", REG_ID_OIDC));

        // when: responseMode=query
        config.setOidcResponseMode("query");
        sut.accept(mockBuilder);

        // then:
        assertEquals("query", additionalParams.get("response_mode"));
    }

    /**
     * A filter-scoped NON-OIDC id (e.g. "my-filter__google") must remain treated as a common provider: PKCE is forced
     * on regardless of the OIDC PKCE flag, and the OIDC response_mode is never applied.
     */
    @Test
    public void testScopedNonOidcUnaffected() {
        // given: request is for a filter-scoped Google provider, OIDC PKCE disabled, response_mode set
        attributes.put(REGISTRATION_ID, OAuth2ClientRegistrationId.scopedRegId("my-filter", REG_ID_GOOGLE));
        config.setOidcUsePKCE(false);
        config.setOidcResponseMode("query");

        // when:
        sut.accept(mockBuilder);

        // then: PKCE forced on for common providers, response_mode not applied
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE));
        assertTrue(additionalParams.containsKey(PkceParameterNames.CODE_CHALLENGE_METHOD));
        assertNull(additionalParams.get("response_mode"));
    }
}
