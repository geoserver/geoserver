/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.gwc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import jakarta.servlet.http.Cookie;
import java.util.HashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@SuppressWarnings("PMD.AvoidUsingHardCodedIP")
public class InternalDispatchServletRequestTest {

    private static final Cookie[] COOKIES = {new Cookie("session", "abc")};

    @After
    public void resetRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    private static Map<String, String> wmsGetMapParameters() {
        Map<String, String> parameters = new HashMap<>();
        parameters.put("service", "WMS");
        parameters.put("request", "GetMap");
        return parameters;
    }

    /** With no HTTP request in progress, as on a seeding thread, the request uses fixed host values. */
    @Test
    public void testNoRequestInProgress() {
        InternalDispatchServletRequest request =
                new InternalDispatchServletRequest(wmsGetMapParameters(), COOKIES, "topp");

        assertEquals("GET", request.getMethod());
        assertEquals("/geoserver/topp/wms", request.getRequestURI());
        assertEquals(
                "http://localhost:8080/geoserver/topp/wms",
                request.getRequestURL().toString());
        assertEquals("127.0.0.1", request.getRemoteAddr());
        assertArrayEquals(new String[] {"GetMap"}, request.getParameterValues("request"));
        assertArrayEquals(COOKIES, request.getCookies());
        assertNull(request.getHeader("User-Agent"));
    }

    /** Host and headers come from the request in progress, the rest describes the internal WMS request. */
    @Test
    public void testRequestInProgress() {
        MockHttpServletRequest original = new MockHttpServletRequest("POST", "/geoserver/gwc/service/wmts");
        original.setScheme("https");
        original.setServerName("example.com");
        original.setServerPort(8443);
        original.setRemoteAddr("10.0.0.5");
        original.setQueryString("layer=topp:states");
        original.addParameter("layer", "topp:states");
        original.addHeader("User-Agent", "test-agent");
        original.setAttribute("gs.test", "value");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(original));

        InternalDispatchServletRequest request = new InternalDispatchServletRequest(wmsGetMapParameters(), COOKIES);

        assertEquals("GET", request.getMethod());
        assertEquals("/geoserver/wms", request.getRequestURI());
        assertEquals(
                "https://example.com:8443/geoserver/wms",
                request.getRequestURL().toString());
        assertNull(request.getQueryString());
        assertEquals("10.0.0.5", request.getRemoteAddr());
        assertEquals("test-agent", request.getHeader("User-Agent"));
        assertNull(request.getParameter("layer"));
        assertArrayEquals(new String[] {"GetMap"}, request.getParameterValues("request"));
        assertNull(request.getAttribute("gs.test"));
    }
}
