/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

public class RequestMatcherDynamicRedirectFilterTest {

    @Test
    public void testRedirectsToTheUrlOfEachRequest() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        RequestMatcherDynamicRedirectFilter filter =
                new RequestMatcherDynamicRedirectFilter(r -> true, () -> "https://gs/" + requests.incrementAndGet());

        assertEquals("https://gs/1", redirectOf(filter));
        assertEquals("https://gs/2", redirectOf(filter));
    }

    @Test
    public void testNoRedirectWithoutMatch() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        RequestMatcherDynamicRedirectFilter filter = new RequestMatcherDynamicRedirectFilter(r -> false, () -> {
            asked.incrementAndGet();
            return "https://gs/";
        });
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertNull(response.getRedirectedUrl());
        assertNotNull(chain.getRequest());
        assertEquals(0, asked.get());
    }

    @Test
    public void testNoRedirectWithoutUrl() throws Exception {
        RequestMatcherDynamicRedirectFilter filter = new RequestMatcherDynamicRedirectFilter(r -> true, () -> null);
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertNull(response.getRedirectedUrl());
        assertNotNull(chain.getRequest());
    }

    private static String redirectOf(RequestMatcherDynamicRedirectFilter filter) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());
        return response.getRedirectedUrl();
    }
}
