/* (c) 2020 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.ows;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import org.geoserver.filters.GeoServerFilter;
import org.geoserver.ows.util.CaseInsensitiveMap;

/**
 * Collects headers on behalf of {@link ProxifyingURLMangler}, so that they can be used also for asynchronoous
 * executions happening outside of request threads. A header that comes on more than one line is collected as one list
 * of values separated by commas, the same as if it came on a single line.
 */
public class HTTPHeadersCollector implements GeoServerFilter {

    public static final ThreadLocal<Map<String, String>> HEADERS = new ThreadLocal<>();

    /**
     * Returns the value for the specified header, if the {@link #HEADERS} thread local is loaded, and contains one,
     * null otherwise.
     */
    public static String getHeader(String header) {
        Map<String, String> headers = HEADERS.get();
        if (headers == null) return null;
        return headers.get(header);
    }

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {}

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        try {
            collectHeaders((HttpServletRequest) request);

            chain.doFilter(request, response);
        } finally {
            HEADERS.remove();
        }
    }

    public void collectHeaders(HttpServletRequest request) {
        Enumeration<String> names = request.getHeaderNames();
        Map<String, String> headers = new CaseInsensitiveMap<>(new HashMap<>());
        while (names.hasMoreElements()) {
            String header = names.nextElement();
            headers.put(header, String.join(", ", Collections.list(request.getHeaders(header))));
        }
        HEADERS.set(headers);
    }

    @Override
    public void destroy() {}
}
