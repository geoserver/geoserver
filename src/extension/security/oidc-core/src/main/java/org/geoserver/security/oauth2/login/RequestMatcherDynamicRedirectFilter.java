/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security.oauth2.login;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.function.Supplier;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.util.Assert;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Redirects the requests selected by a {@link RequestMatcher} to a URL computed for each of them.
 *
 * <p>Spring's {@link org.springframework.security.web.RequestMatcherRedirectFilter} does the same for a URL fixed at
 * construction time. That does not fit a target that depends on the request, such as one below a Proxy Base URL built
 * from the forwarded headers.
 */
public class RequestMatcherDynamicRedirectFilter extends OncePerRequestFilter {

    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    private final RequestMatcher requestMatcher;

    private final Supplier<String> redirectUrl;

    /**
     * @param requestMatcher selects the requests to redirect
     * @param redirectUrl provides the target, and is asked for it during the request to redirect. A request it provides
     *     {@code null} for is not redirected.
     */
    public RequestMatcherDynamicRedirectFilter(RequestMatcher requestMatcher, Supplier<String> redirectUrl) {
        Assert.notNull(requestMatcher, "requestMatcher cannot be null");
        Assert.notNull(redirectUrl, "redirectUrl cannot be null");
        this.requestMatcher = requestMatcher;
        this.redirectUrl = redirectUrl;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String url = this.requestMatcher.matches(request) ? this.redirectUrl.get() : null;
        if (url != null) {
            this.redirectStrategy.sendRedirect(request, response, url);
        } else {
            filterChain.doFilter(request, response);
        }
    }
}
