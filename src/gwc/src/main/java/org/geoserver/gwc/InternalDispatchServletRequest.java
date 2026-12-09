/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.gwc;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.Cookie;
import java.util.Map;
import java.util.stream.Collectors;
import org.geoserver.ows.DetachedHttpServletRequest;
import org.geoserver.ows.Dispatcher;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * A WMS GET request used internally by {@link GWC} to dispatch requests to the GeoServer OWS {@link Dispatcher} without
 * an actual HTTP request, for example to render tiles for seeding or on a cache miss.
 *
 * <p>Host, ports, headers and the user come from the HTTP request in progress, if any, so that security checks see the
 * original caller. The method, paths, parameters and cookies describe the internal WMS request.
 *
 * @see InternalDispatchServletResponse
 * @see GWC#dispatchOwsRequest(Map, Cookie[])
 */
class InternalDispatchServletRequest extends DetachedHttpServletRequest {

    public InternalDispatchServletRequest(Map<String, String> parameterMap, Cookie[] cookies) {
        this(parameterMap, cookies, null);
    }

    @SuppressWarnings("PMD.AvoidUsingHardCodedIP") // the loopback address stands in for a missing caller
    public InternalDispatchServletRequest(Map<String, String> parameterMap, Cookie[] cookies, String workspace) {
        // values used when no HTTP request is in progress, for example on seeding threads
        scheme = "http";
        serverName = "localhost";
        serverPort = 8080;
        remoteAddr = "127.0.0.1";
        remoteHost = "localhost";
        requestId = "mock-request-id";
        protocolRequestId = "mock-protocol-request-id";

        ServletRequestAttributes original = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (original != null) {
            copyFrom(original.getRequest());
            // the attributes belong to the original request, not to the internal one
            attributes.clear();
        }

        // the internal WMS request
        method = "GET";
        dispatcherType = DispatcherType.REQUEST;
        characterEncoding = "UTF-8";
        contentType = null;
        contentLength = 0;
        contextPath = "/geoserver";
        servletPath = "/wms";
        pathInfo = null;
        pathTranslated = null;
        queryString = null;
        requestURI = workspace == null || workspace.isEmpty() ? "/geoserver/wms" : "/geoserver/" + workspace + "/wms";
        requestURL = scheme + "://" + serverName + ":" + serverPort + requestURI;
        parameters = parameterMap.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> new String[] {e.getValue()}));
        this.cookies = cookies;
    }
}
