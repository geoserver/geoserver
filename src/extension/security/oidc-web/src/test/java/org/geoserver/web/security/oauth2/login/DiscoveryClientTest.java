/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.web.security.oauth2.login;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import org.apache.commons.io.IOUtils;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

public class DiscoveryClientTest {

    private static final String DISCOVERY_URL = "https://server.example.com/.well-known/openid-configuration";

    private RestClient restClient;
    private MockRestServiceServer mockServer;
    private String discovery;

    @Before
    public void setupDiscovery() throws IOException {
        System.setProperty(GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "http://localhost/geoserver");
        discovery = IOUtils.toString(getClass().getResourceAsStream("discovery.json"), "UTF-8");
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).build();
        restClient = builder.build();
    }

    @Test
    public void testServerURL() throws Exception {
        testDiscoveryClient("https://server.example.com");
    }

    @Test
    public void testFullURL() throws Exception {
        testDiscoveryClient("https://server.example.com/.well-known/openid-configuration");
    }

    private void testDiscoveryClient(String location) {
        DiscoveryClient client = new DiscoveryClient(location, restClient);
        mockServer
                .expect(requestTo(DISCOVERY_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(discovery, MediaType.APPLICATION_JSON));
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        client.autofill(config);

        assertEquals("https://server.example.com/connect/userinfo", config.getOidcUserInfoUri());
        assertEquals("https://server.example.com/jwks.json", config.getOidcJwkSetUri());
        assertEquals("https://server.example.com/connect/authorize", config.getOidcAuthorizationUri());
        assertEquals("https://server.example.com/connect/token", config.getOidcTokenUri());
        assertEquals("openid profile email address phone offline_access", config.getOidcScopes());
        mockServer.verify();
    }

    @Test
    public void testServerError() {
        mockServer.expect(requestTo(DISCOVERY_URL)).andRespond(withServerError());
        DiscoveryClient client = new DiscoveryClient(DISCOVERY_URL, restClient);
        assertThrows(RestClientException.class, () -> client.autofill(new GeoServerOAuth2LoginFilterConfig()));
        mockServer.verify();
    }
}
