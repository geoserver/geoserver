/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.ows;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;

public class DetachedHttpServletRequestTest {

    private MockHttpServletRequest source;

    @Before
    public void createSource() {
        source = new MockHttpServletRequest("GET", "/geoserver/wps");
        source.setScheme("https");
        source.setServerName("example.com");
        source.setServerPort(8443);
        source.setContextPath("/geoserver");
        source.setQueryString("service=WPS&request=Execute");
        source.setCharacterEncoding("UTF-8");
        source.addParameter("service", "WPS");
        source.addHeader("Accept", "text/xml");
        source.addHeader("Accept", "application/json");
        source.addHeader("If-Modified-Since", "Wed, 09 Dec 2026 10:15:30 GMT");
        source.addHeader("Max-Forwards", "5");
        source.addHeader("If-Unmodified-Since", "Wednesday, 09-Dec-26 10:15:30 GMT");
        source.setAttribute("gs.test", "value");
    }

    @Test
    public void testCopy() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        assertEquals("GET", copy.getMethod());
        assertEquals("UTF-8", copy.getCharacterEncoding());
        assertEquals(
                "https://example.com:8443/geoserver/wps", copy.getRequestURL().toString());
        assertEquals("/geoserver/wps", copy.getRequestURI());
        assertEquals("/geoserver", copy.getContextPath());
        assertEquals("service=WPS&request=Execute", copy.getQueryString());
        assertArrayEquals(new String[] {"WPS"}, copy.getParameterValues("service"));
    }

    /** The copy starts with the attributes of the source, then each side changes its own. */
    @Test
    public void testAttributes() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);
        assertEquals("value", copy.getAttribute("gs.test"));

        source.setAttribute("gs.source", "value");
        copy.setAttribute("gs.copy", "value");
        assertNull(copy.getAttribute("gs.source"));
        assertNull(source.getAttribute("gs.copy"));

        copy.setAttribute("gs.test", null);
        assertNull(copy.getAttribute("gs.test"));
        assertEquals("value", source.getAttribute("gs.test"));
    }

    /** The copy keeps the values the source had when it was copied. */
    @Test
    public void testSourceChanges() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        source.removeHeader("Accept");
        source.addHeader("Accept", "image/png");
        source.addParameter("service", "WMS");
        source.setServerName("other.com");

        assertThat(Collections.list(copy.getHeaders("Accept")), contains("text/xml", "application/json"));
        assertArrayEquals(new String[] {"WPS"}, copy.getParameterValues("service"));
        assertEquals("example.com", copy.getServerName());
    }

    @Test
    public void testHeaderCase() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        assertEquals("text/xml", copy.getHeader("accept"));
        assertNull(copy.getHeader("Authorization"));
    }

    /** Date headers are read in the RFC 1123 and RFC 850 forms. */
    @Test
    public void testDateHeader() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        assertEquals(1796811330000L, copy.getDateHeader("If-Modified-Since"));
        assertEquals(1796811330000L, copy.getDateHeader("If-Unmodified-Since"));
        assertEquals(-1, copy.getDateHeader("Expires"));
    }

    @Test
    public void testIntHeader() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        assertEquals(5, copy.getIntHeader("Max-Forwards"));
        assertEquals(-1, copy.getIntHeader("Content-Length"));
    }

    @Test
    public void testBodyUnavailable() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        IllegalStateException e = assertThrows(IllegalStateException.class, copy::getInputStream);
        assertEquals("The request body is unavailable in a detached request", e.getMessage());
        assertThrows(IllegalStateException.class, copy::getReader);
    }

    /** A detached request has no session, and cannot create one. */
    @Test
    public void testSession() {
        DetachedHttpServletRequest copy = new DetachedHttpServletRequest(source);

        assertNull(copy.getSession(false));
        IllegalStateException e = assertThrows(IllegalStateException.class, copy::getSession);
        assertEquals("The session is unavailable in a detached request", e.getMessage());
    }
}
