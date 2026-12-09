/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.ows;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletConnection;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpUpgradeHandler;
import jakarta.servlet.http.Part;
import java.io.BufferedReader;
import java.security.Principal;
import java.util.Collection;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpHeaders;

/**
 * An HTTP request held in memory, usable after the request it was copied from has ended.
 *
 * <p>Methods that need the live request (body, session creation, authentication, dispatching, async processing) throw
 * {@link IllegalStateException}. The attribute map is a copy, but the attribute values are the same objects.
 */
public class DetachedHttpServletRequest implements HttpServletRequest {

    protected String method;
    protected String characterEncoding;
    protected String contentType;
    protected long contentLength = -1;
    protected final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    protected Cookie[] cookies;
    protected Map<String, String[]> parameters = Map.of();
    protected String scheme;
    protected String serverName;
    protected int serverPort;
    protected String contextPath;
    protected String servletPath;
    protected String pathInfo;
    protected String pathTranslated;
    protected String requestURI;
    protected String requestURL;
    protected String queryString;
    protected String protocol;
    protected String remoteAddr;
    protected String remoteHost;
    protected int remotePort;
    protected String localAddr;
    protected String localName;
    protected int localPort;
    protected boolean secure;
    protected List<Locale> locales = List.of(Locale.getDefault());
    protected String authType;
    protected String remoteUser;
    protected Principal userPrincipal;
    protected ServletContext servletContext;
    protected DispatcherType dispatcherType = DispatcherType.REQUEST;
    protected String requestId;
    protected String protocolRequestId;
    protected final Map<String, Object> attributes = new ConcurrentHashMap<>();

    /** Copies every value of {@code source} that can be read without the request body or the session. */
    public DetachedHttpServletRequest(HttpServletRequest source) {
        copyFrom(source);
    }

    /** Creates an empty request, for subclasses that set the fields themselves. */
    protected DetachedHttpServletRequest() {}

    /** Copies the values of {@code source} into the fields of a new request. */
    protected final void copyFrom(HttpServletRequest source) {
        // request line and body description
        method = source.getMethod();
        characterEncoding = source.getCharacterEncoding();
        contentType = source.getContentType();
        contentLength = source.getContentLengthLong();
        protocol = source.getProtocol();

        // headers, cookies and parameters
        for (String name : Collections.list(source.getHeaderNames())) {
            headers.put(name, Collections.list(source.getHeaders(name)));
        }
        cookies = source.getCookies();
        parameters = Map.copyOf(source.getParameterMap());

        // URL parts
        scheme = source.getScheme();
        serverName = source.getServerName();
        serverPort = source.getServerPort();
        contextPath = source.getContextPath();
        servletPath = source.getServletPath();
        pathInfo = source.getPathInfo();
        pathTranslated = source.getPathTranslated();
        requestURI = source.getRequestURI();
        requestURL = source.getRequestURL().toString();
        queryString = source.getQueryString();
        secure = source.isSecure();

        // connection
        remoteAddr = source.getRemoteAddr();
        remoteHost = source.getRemoteHost();
        remotePort = source.getRemotePort();
        localAddr = source.getLocalAddr();
        localName = source.getLocalName();
        localPort = source.getLocalPort();
        requestId = source.getRequestId();
        protocolRequestId = source.getProtocolRequestId();

        // user, locale and container
        locales = Collections.list(source.getLocales());
        authType = source.getAuthType();
        remoteUser = source.getRemoteUser();
        userPrincipal = source.getUserPrincipal();
        servletContext = source.getServletContext();
        dispatcherType = source.getDispatcherType();
        for (String name : Collections.list(source.getAttributeNames())) {
            Object value = source.getAttribute(name);
            if (value != null) attributes.put(name, value);
        }
    }

    private static IllegalStateException unavailable(String what) {
        return new IllegalStateException(what + " is unavailable in a detached request");
    }

    @Override
    public String getMethod() {
        return method;
    }

    @Override
    public String getCharacterEncoding() {
        return characterEncoding;
    }

    @Override
    public void setCharacterEncoding(String encoding) {
        this.characterEncoding = encoding;
    }

    @Override
    public String getContentType() {
        return contentType;
    }

    @Override
    public int getContentLength() {
        return contentLength > Integer.MAX_VALUE ? -1 : (int) contentLength;
    }

    @Override
    public long getContentLengthLong() {
        return contentLength;
    }

    @Override
    public String getProtocol() {
        return protocol;
    }

    @Override
    public String getHeader(String name) {
        List<String> values = headers.get(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }

    @Override
    public Enumeration<String> getHeaders(String name) {
        return Collections.enumeration(headers.getOrDefault(name, List.of()));
    }

    @Override
    public Enumeration<String> getHeaderNames() {
        return Collections.enumeration(headers.keySet());
    }

    @Override
    public long getDateHeader(String name) {
        // HttpHeaders reads the three HTTP-date forms, see RFC 9110 section 5.6.7
        HttpHeaders parsed = new HttpHeaders();
        parsed.put(name, headers.getOrDefault(name, List.of()));
        return parsed.getFirstDate(name);
    }

    @Override
    public int getIntHeader(String name) {
        String value = getHeader(name);
        return value == null ? -1 : Integer.parseInt(value);
    }

    @Override
    public Cookie[] getCookies() {
        return cookies;
    }

    @Override
    public String getParameter(String name) {
        String[] values = parameters.get(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    @Override
    public Map<String, String[]> getParameterMap() {
        return parameters;
    }

    @Override
    public Enumeration<String> getParameterNames() {
        return Collections.enumeration(parameters.keySet());
    }

    @Override
    public String[] getParameterValues(String name) {
        return parameters.get(name);
    }

    @Override
    public String getScheme() {
        return scheme;
    }

    @Override
    public String getServerName() {
        return serverName;
    }

    @Override
    public int getServerPort() {
        return serverPort;
    }

    @Override
    public String getContextPath() {
        return contextPath;
    }

    @Override
    public String getServletPath() {
        return servletPath;
    }

    @Override
    public String getPathInfo() {
        return pathInfo;
    }

    @Override
    public String getPathTranslated() {
        return pathTranslated;
    }

    @Override
    public String getRequestURI() {
        return requestURI;
    }

    @Override
    public StringBuffer getRequestURL() {
        return new StringBuffer(requestURL);
    }

    @Override
    public String getQueryString() {
        return queryString;
    }

    @Override
    public boolean isSecure() {
        return secure;
    }

    @Override
    public String getRemoteAddr() {
        return remoteAddr;
    }

    @Override
    public String getRemoteHost() {
        return remoteHost;
    }

    @Override
    public int getRemotePort() {
        return remotePort;
    }

    @Override
    public String getLocalAddr() {
        return localAddr;
    }

    @Override
    public String getLocalName() {
        return localName;
    }

    @Override
    public int getLocalPort() {
        return localPort;
    }

    @Override
    public String getRequestId() {
        return requestId;
    }

    @Override
    public String getProtocolRequestId() {
        return protocolRequestId;
    }

    @Override
    public ServletConnection getServletConnection() {
        throw unavailable("The connection");
    }

    @Override
    public Locale getLocale() {
        return locales.get(0);
    }

    @Override
    public Enumeration<Locale> getLocales() {
        return Collections.enumeration(locales);
    }

    @Override
    public String getAuthType() {
        return authType;
    }

    @Override
    public String getRemoteUser() {
        return remoteUser;
    }

    @Override
    public Principal getUserPrincipal() {
        return userPrincipal;
    }

    @Override
    public boolean isUserInRole(String role) {
        throw unavailable("The container role check");
    }

    @Override
    public boolean authenticate(HttpServletResponse response) {
        throw unavailable("Authentication");
    }

    @Override
    public void login(String username, String password) {
        throw unavailable("Login");
    }

    @Override
    public void logout() {
        throw unavailable("Logout");
    }

    @Override
    public ServletContext getServletContext() {
        return servletContext;
    }

    @Override
    public DispatcherType getDispatcherType() {
        return dispatcherType;
    }

    @Override
    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    @Override
    public Enumeration<String> getAttributeNames() {
        return Collections.enumeration(attributes.keySet());
    }

    @Override
    public void setAttribute(String name, Object value) {
        // a null value removes the attribute, see the setAttribute contract
        if (value == null) attributes.remove(name);
        else attributes.put(name, value);
    }

    @Override
    public void removeAttribute(String name) {
        attributes.remove(name);
    }

    /** Returns null when {@code create} is false and throws otherwise: a detached request has no session. */
    @Override
    public HttpSession getSession(boolean create) {
        if (create) throw unavailable("The session");
        return null;
    }

    @Override
    public HttpSession getSession() {
        return getSession(true);
    }

    @Override
    public String changeSessionId() {
        throw unavailable("The session");
    }

    @Override
    public String getRequestedSessionId() {
        return null;
    }

    @Override
    public boolean isRequestedSessionIdValid() {
        return false;
    }

    @Override
    public boolean isRequestedSessionIdFromCookie() {
        return false;
    }

    @Override
    public boolean isRequestedSessionIdFromURL() {
        return false;
    }

    @Override
    public ServletInputStream getInputStream() {
        throw unavailable("The request body");
    }

    @Override
    public BufferedReader getReader() {
        throw unavailable("The request body");
    }

    @Override
    public Collection<Part> getParts() {
        throw unavailable("The request body");
    }

    @Override
    public Part getPart(String name) {
        throw unavailable("The request body");
    }

    @Override
    public RequestDispatcher getRequestDispatcher(String path) {
        throw unavailable("Dispatching");
    }

    @Override
    public <T extends HttpUpgradeHandler> T upgrade(Class<T> handlerClass) {
        throw unavailable("Protocol upgrade");
    }

    @Override
    public AsyncContext startAsync() {
        throw unavailable("Async processing");
    }

    @Override
    public AsyncContext startAsync(ServletRequest request, ServletResponse response) {
        throw unavailable("Async processing");
    }

    @Override
    public boolean isAsyncStarted() {
        return false;
    }

    @Override
    public boolean isAsyncSupported() {
        return false;
    }

    @Override
    public AsyncContext getAsyncContext() {
        throw unavailable("Async processing");
    }
}
