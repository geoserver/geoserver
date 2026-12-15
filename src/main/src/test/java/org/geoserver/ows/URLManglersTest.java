/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.ows;

import static org.geoserver.ows.util.ResponseUtils.buildURL;
import static org.junit.Assert.assertEquals;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.io.FileUtils;
import org.geoserver.config.GeoServerInfo;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.ows.URLMangler.URLType;
import org.geoserver.ows.util.CaseInsensitiveMap;
import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geoserver.test.SystemTest;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

@Category(SystemTest.class)
public class URLManglersTest extends GeoServerSystemTestSupport {

    private static final String BASEURL = "http://localhost:8080/geoserver";

    @BeforeClass
    public static void init() {
        System.setProperty("ALLOW_ENV_PARAMETRIZATION", "true");
        GeoServerEnvironment.reloadAllowEnvParametrization();
    }

    @AfterClass
    public static void finalizing() {
        System.setProperty("ALLOW_ENV_PARAMETRIZATION", "false");
        GeoServerEnvironment.reloadAllowEnvParametrization();
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        FileUtils.copyFileToDirectory(
                new File("./src/test/resources/geoserver-environment.properties"), testData.getDataDirectoryRoot());
    }

    @Before
    public void setup() {
        Dispatcher.REQUEST.remove();
        GeoServerInfo gi = getGeoServer().getGlobal();
        gi.getSettings().setProxyBaseUrl(null);
        getGeoServer().save(gi);
    }

    @Test
    public void testBasic() {
        String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
        assertEquals("http://localhost:8080/geoserver/test", url);
    }

    @Test
    public void testKVP() {
        String url = buildURL(BASEURL, "test", Collections.singletonMap("param", "value()"), URLType.SERVICE);
        assertEquals("http://localhost:8080/geoserver/test?param=value%28%29", url);
    }

    @Test
    public void testUpdateRawKVP() {
        Request wrappedRequest = new Request();
        wrappedRequest.setRawKvp(Collections.singletonMap(LanguageURLMangler.LANGUAGE, "value"));
        Dispatcher.REQUEST.set(wrappedRequest);
        String url = buildURL(BASEURL, "test", new HashMap<>(), URLType.SERVICE);
        assertEquals("http://localhost:8080/geoserver/test?Language=value", url);
    }

    @Test
    public void testProxyBase() {
        GeoServerInfo gi = getGeoServer().getGlobal();
        gi.getSettings().setProxyBaseUrl("http://geoserver.org/");
        getGeoServer().save(gi);

        String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
        assertEquals("http://geoserver.org/test", url);
    }

    @Test
    public void testProxyBaseParametrized() {
        GeoServerInfo gi = getGeoServer().getGlobal();
        gi.getSettings().setProxyBaseUrl("${proxy.custom}");
        getGeoServer().save(gi);
        String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
        assertEquals("http://custom.host/test", url);

        // check not-matched placeholders remain intact, like the headers placeholders
        gi.getSettings().setProxyBaseUrl("${X-Forwarded-Proto}://${X-Forwarded-Host}/${proxy.custom}");
        getGeoServer().save(gi);
        url = buildURL(BASEURL, "test", null, URLType.SERVICE);
        assertEquals("${X-Forwarded-Proto}://${X-Forwarded-Host}/http://custom.host/test", url);
    }

    @Test
    public void testProxyBaseUrlSystemProperty() {
        System.setProperty("PROXY_BASE_URL", "${X-Forwarded-Proto}://${X-Forwarded-Host}/${proxy.custom}");
        System.setProperty("PROXY_BASE_URL_HEADERS", "true");
        try {
            GeoServerEnvironment.reloadAllowEnvParametrization();
            Map<String, String> headers = new CaseInsensitiveMap<>(new HashMap<>());
            headers.put("X-Forwarded-Proto", "https");
            headers.put("X-Forwarded-Host", "www.altavista.com");
            HTTPHeadersCollector.HEADERS.set(headers);
            String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
            assertEquals("https://www.altavista.com/http://custom.host/test", url);
        } finally {
            System.clearProperty("PROXY_BASE_URL");
            System.clearProperty("PROXY_BASE_URL_HEADERS");
            GeoServerEnvironment.reloadAllowEnvParametrization();
        }
    }

    /** A header value may hold anything, the placeholder it is written in place of included. */
    @Test(timeout = 30000)
    public void testProxyBaseUrlHeaderHoldingItsOwnPlaceholder() {
        System.setProperty("PROXY_BASE_URL", "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver");
        System.setProperty("PROXY_BASE_URL_HEADERS", "true");
        try {
            GeoServerEnvironment.reloadAllowEnvParametrization();
            Map<String, String> headers = new CaseInsensitiveMap<>(new HashMap<>());
            headers.put("X-Forwarded-Proto", "https");
            headers.put("X-Forwarded-Host", "${x-forwarded-host}a");
            HTTPHeadersCollector.HEADERS.set(headers);
            String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
            // what comes out still holds a placeholder, so it is not used as the base
            assertEquals(BASEURL + "/test", url);
        } finally {
            HTTPHeadersCollector.HEADERS.remove();
            System.clearProperty("PROXY_BASE_URL");
            System.clearProperty("PROXY_BASE_URL_HEADERS");
            GeoServerEnvironment.reloadAllowEnvParametrization();
        }
    }

    /** A header value holding the placeholder of another header is not used, so its header counts as missing. */
    @Test
    public void testProxyBaseUrlHeaderHoldingThePlaceholderOfAnotherHeader() {
        String template = "${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver";
        // the headers are written in the template one after the other, so both ways are checked
        assertEquals(
                BASEURL + "/test",
                buildUrlFromHeaders(
                        template, Map.of("X-Forwarded-Proto", "https", "X-Forwarded-Host", "${x-forwarded-proto}")));
        assertEquals(
                BASEURL + "/test",
                buildUrlFromHeaders(
                        template,
                        Map.of("X-Forwarded-Proto", "${x-forwarded-host}", "X-Forwarded-Host", "gs.example.org")));
    }

    /** The same goes for each component of the Forwarded header, and the other components are still used. */
    @Test
    public void testProxyBaseUrlForwardedComponentHoldingAPlaceholder() {
        String template = "${Forwarded.proto}://${Forwarded.host}/geoserver";
        assertEquals(
                BASEURL + "/test",
                buildUrlFromHeaders(template, Map.of("Forwarded", "proto=https;host=${forwarded.proto}")));
        assertEquals(
                BASEURL + "/test",
                buildUrlFromHeaders(template, Map.of("Forwarded", "proto=${forwarded.host};host=gs.example.org")));
        assertEquals(
                "https://gs.example.org/geoserver/test",
                buildUrlFromHeaders(
                        template, Map.of("Forwarded", "for=${forwarded.host};proto=https;host=gs.example.org")));
    }

    @Test
    public void testProxyBaseUrlSystemPropertyDisabled() {
        System.setProperty("PROXY_BASE_URL", "${X-Forwarded-Proto}://${X-Forwarded-Host}/${proxy.custom}");
        System.setProperty("PROXY_BASE_URL_HEADERS", "false");
        try {
            GeoServerEnvironment.reloadAllowEnvParametrization();
            Map<String, String> headers = new CaseInsensitiveMap<>(new HashMap<>());
            headers.put("X-Forwarded-Proto", "https");
            headers.put("X-Forwarded-Host", "www.altavista.com");
            HTTPHeadersCollector.HEADERS.set(headers);
            String url = buildURL(BASEURL, "test", null, URLType.SERVICE);
            assertEquals("${X-Forwarded-Proto}://${X-Forwarded-Host}/http://custom.host/test", url);
        } finally {
            System.clearProperty("PROXY_BASE_URL");
            System.clearProperty("PROXY_BASE_URL_HEADERS");
            GeoServerEnvironment.reloadAllowEnvParametrization();
        }
    }

    /** Builds a URL with the Proxy Base URL template given, for a request that has these headers. */
    private String buildUrlFromHeaders(String proxyBaseUrl, Map<String, String> requestHeaders) {
        System.setProperty("PROXY_BASE_URL", proxyBaseUrl);
        System.setProperty("PROXY_BASE_URL_HEADERS", "true");
        try {
            GeoServerEnvironment.reloadAllowEnvParametrization();
            Map<String, String> headers = new CaseInsensitiveMap<>(new HashMap<>());
            requestHeaders.forEach(headers::put);
            HTTPHeadersCollector.HEADERS.set(headers);
            return buildURL(BASEURL, "test", null, URLType.SERVICE);
        } finally {
            HTTPHeadersCollector.HEADERS.remove();
            System.clearProperty("PROXY_BASE_URL");
            System.clearProperty("PROXY_BASE_URL_HEADERS");
            GeoServerEnvironment.reloadAllowEnvParametrization();
        }
    }
}
