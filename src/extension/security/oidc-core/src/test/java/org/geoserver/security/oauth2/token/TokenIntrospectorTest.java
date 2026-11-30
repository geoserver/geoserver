/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.token;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.fail;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;

/** Tests for {@link TokenIntrospector}. */
public class TokenIntrospectorTest {

    private WireMockServer wireMockServer;
    private String introspectionUrl;

    @Before
    public void setUp() {
        wireMockServer = new WireMockServer(wireMockConfig().dynamicPort());
        wireMockServer.start();
        introspectionUrl = "http://localhost:" + wireMockServer.port() + "/introspect";
    }

    @After
    public void tearDown() {
        if (wireMockServer != null) {
            wireMockServer.stop();
        }
    }

    @Test
    public void testConstructorWithThreeParams() {
        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client-id", "client-secret");

        assertNotNull(introspector);
    }

    @Test
    public void testConstructorWithFourParams() {
        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client-id", "client-secret", true);

        assertNotNull(introspector);
    }

    @Test
    public void testIntrospectTokenWithNullUrl() {
        TokenIntrospector introspector = new TokenIntrospector(null, "client-id", "client-secret");

        try {
            introspector.introspectToken("some-token");
            fail("Expected RuntimeException for null URL");
        } catch (RuntimeException e) {
            assertEquals("Cannot introspect token: the introspection endpoint URL is not set", e.getMessage());
        }
    }

    @Test
    public void testIntrospectTokenWithClientSecretBasic() {
        // Setup WireMock to respond to introspection request
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true, \"sub\": \"user123\", \"scope\": \"openid profile\"}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "my-client", "my-secret", false);

        Map<String, Object> result = introspector.introspectToken("test-access-token");

        assertNotNull(result);
        assertEquals(true, result.get("active"));
        assertEquals("user123", result.get("sub"));
        assertEquals("openid profile", result.get("scope"));

        // Verify the request had Authorization header (Basic auth)
        wireMockServer.verify(
                postRequestedFor(urlEqualTo("/introspect")).withHeader("Authorization", containing("Basic ")));
    }

    @Test
    public void testIntrospectTokenWithClientSecretPost() {
        // Setup WireMock to respond to introspection request
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true, \"client_id\": \"my-client\"}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "my-client", "my-secret", true);

        Map<String, Object> result = introspector.introspectToken("test-access-token");

        assertNotNull(result);
        assertEquals(true, result.get("active"));

        // Verify the request had client_id and client_secret in the body (no Basic auth header)
        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect"))
                .withRequestBody(containing("client_id=my-client"))
                .withRequestBody(containing("client_secret=my-secret")));
    }

    @Test
    public void testIntrospectTokenWithNullToken() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": false}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        Map<String, Object> result = introspector.introspectToken(null);

        assertNotNull(result);
        assertEquals(false, result.get("active"));

        // Verify empty token was sent
        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect")).withRequestBody(containing("token=")));
    }

    @Test
    public void testIntrospectTokenWithNullClientCredentials() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true}")));

        // Test with null client credentials - should still work (converts to empty strings)
        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, null, null, true);

        Map<String, Object> result = introspector.introspectToken("token");

        assertNotNull(result);

        // Verify empty client_id and client_secret were sent
        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect"))
                .withRequestBody(containing("client_id="))
                .withRequestBody(containing("client_secret=")));
    }

    @Test
    public void testIntrospectTokenContentType() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        introspector.introspectToken("token");

        // Verify Content-Type is application/x-www-form-urlencoded
        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect"))
                .withHeader("Content-Type", containing("application/x-www-form-urlencoded")));
    }

    @Test
    public void testIntrospectTokenIncludesTokenTypeHint() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        introspector.introspectToken("my-token");

        // Verify token_type_hint is included
        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect"))
                .withRequestBody(containing("token_type_hint=access_token")));
    }

    @Test
    public void testIntrospectTokenEncodesFormData() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": true}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        introspector.introspectToken("token+with&symbols");

        wireMockServer.verify(postRequestedFor(urlEqualTo("/introspect"))
                .withRequestBody(containing("token=token%2Bwith%26symbols")));
    }

    @Test
    public void testIntrospectTokenPropagatesHttpError() {
        wireMockServer.stubFor(
                post(urlEqualTo("/introspect")).willReturn(aResponse().withStatus(401)));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        try {
            introspector.introspectToken("invalid-token");
            fail("Expected HttpClientErrorException for an HTTP error response");
        } catch (HttpClientErrorException e) {
            assertEquals(HttpStatus.UNAUTHORIZED, e.getStatusCode());
        }
    }

    @Test
    public void testIntrospectTokenInactiveToken() {
        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody("{\"active\": false}")));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        Map<String, Object> result = introspector.introspectToken("expired-token");

        assertNotNull(result);
        assertEquals(false, result.get("active"));
    }

    @Test
    public void testIntrospectTokenWithFullResponse() {
        // Test with a full RFC 7662 compliant response
        String fullResponse =
                """
            {
                "active": true,
                "sub": "Z5O3upPC88QrAjx00dis",
                "client_id": "l238j323ds-23ij4",
                "username": "jdoe",
                "token_type": "bearer",
                "exp": 1419356238,
                "iat": 1419350238,
                "nbf": 1419350238,
                "aud": "https://protected.example.net/resource",
                "iss": "https://server.example.com/",
                "scope": "read write dolphin"
            }
            """;

        wireMockServer.stubFor(post(urlEqualTo("/introspect"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .withBody(fullResponse)));

        TokenIntrospector introspector = new TokenIntrospector(introspectionUrl, "client", "secret");

        Map<String, Object> result = introspector.introspectToken("valid-token");

        assertNotNull(result);
        assertEquals(true, result.get("active"));
        assertEquals("Z5O3upPC88QrAjx00dis", result.get("sub"));
        assertEquals("jdoe", result.get("username"));
        assertEquals("bearer", result.get("token_type"));
        assertEquals("read write dolphin", result.get("scope"));
        assertEquals("https://server.example.com/", result.get("iss"));
    }

    // Requests with opaque bearer tokens call the introspection endpoint concurrently and must not wait for one another
    @Test
    public void testConcurrentIntrospection() throws Exception {
        // The default HttpComponentsClientHttpRequestFactory builds a client with a pool of 5 connections per host and
        // waits for 3 minutes. Since GeoServer builds one TokenIntrospector per filter configuration, and does not
        // cache introspection results, in resource server mode with opaque tokens, the identity provider will be called
        // at most by 5 concurrent requests. This validates that we are not using the default Apache HttpClient 5
        // connection pool that would block the 6th request until one of the first 5 completes. The test uses a custom
        // introspection endpoint that holds each request until the expected number of requests is open at the same
        // time, and records the maximum number of concurrent requests.
        int concurrentCalls = 10;
        HoldingIntrospectionServer server = new HoldingIntrospectionServer(concurrentCalls);
        try {
            TokenIntrospector introspector = new TokenIntrospector(server.url(), "client", "secret");
            introspectConcurrently(introspector, concurrentCalls);
        } finally {
            server.stop();
        }

        assertEquals("introspection calls open at the same time", concurrentCalls, server.maxOpenRequests());
    }

    private static void introspectConcurrently(TokenIntrospector introspector, int callCount) throws Exception {
        Callable<Map<String, Object>> call = () -> introspector.introspectToken("token");
        List<Callable<Map<String, Object>>> calls = Collections.nCopies(callCount, call);
        ExecutorService clients = Executors.newFixedThreadPool(callCount);
        try {
            List<Future<Map<String, Object>>> responses = clients.invokeAll(calls, 30, TimeUnit.SECONDS);
            for (Future<Map<String, Object>> response : responses) {
                Map<String, Object> introspection = response.get();
                assertEquals(true, introspection.get("active"));
            }
        } finally {
            clients.shutdownNow();
        }
    }

    /**
     * Introspection endpoint that holds each request until the expected number of requests is open at the same time. If
     * the client never opens that many, the server releases the held requests after a timeout. The server records the
     * highest number of requests open at once.
     */
    private static class HoldingIntrospectionServer {

        private static final long HOLD_SECONDS = 5;

        private final CountDownLatch expectedRequestsOpen;
        private final AtomicInteger openRequests = new AtomicInteger();
        private final AtomicInteger maxOpenRequests = new AtomicInteger();
        private final ExecutorService handlers = Executors.newCachedThreadPool();
        private final HttpServer server;

        HoldingIntrospectionServer(int expectedRequests) throws IOException {
            expectedRequestsOpen = new CountDownLatch(expectedRequests);
            server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/introspect", this::handle);
            server.setExecutor(handlers);
            server.start();
        }

        String url() {
            int port = server.getAddress().getPort();
            return "http://localhost:" + port + "/introspect";
        }

        int maxOpenRequests() {
            return maxOpenRequests.get();
        }

        void stop() {
            server.stop(0);
            handlers.shutdownNow();
        }

        private void handle(HttpExchange exchange) throws IOException {
            discardRequestBody(exchange);
            holdUntilExpectedRequestsAreOpen();
            respondActive(exchange);
        }

        private static void discardRequestBody(HttpExchange exchange) throws IOException {
            try (InputStream body = exchange.getRequestBody()) {
                body.transferTo(OutputStream.nullOutputStream());
            }
        }

        // The count drops before the response is sent: the client cannot reuse the connection while it is counted
        private void holdUntilExpectedRequestsAreOpen() {
            int open = openRequests.incrementAndGet();
            maxOpenRequests.accumulateAndGet(open, Math::max);
            expectedRequestsOpen.countDown();
            try {
                expectedRequestsOpen.await(HOLD_SECONDS, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                openRequests.decrementAndGet();
            }
        }

        private static void respondActive(HttpExchange exchange) throws IOException {
            byte[] body = "{\"active\": true}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
