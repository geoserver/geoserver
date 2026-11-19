/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.stream.Collectors.toSet;
import static org.geoserver.pgstac.PgStacFilters.and;
import static org.geoserver.pgstac.PgStacFilters.toCQL2Json;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.ows.LocalWorkspace;
import org.geoserver.pgstac.PgStacServiceInfo.ServiceLevel;
import org.geoserver.security.GeoServerSecurityManager;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.filter.text.cql2.CQLException;
import org.geotools.filter.text.ecql.ECQL;
import org.geotools.util.logging.Logging;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@link PgStacFacade} hiding what the {@link AccessRule}s deny to the current user (administrators see everything) and
 * the collections outside the current workspace, and allowing writes to administrators only.
 */
@Primary
@Component
public class SecurePgStacFacade implements PgStacFacade {

    private static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final Logger LOGGER = Logging.getLogger(SecurePgStacFacade.class);

    private final DefaultPgStacFacade delegate;
    private final GeoServer geoServer;
    private final GeoServerSecurityManager securityManager;

    public SecurePgStacFacade(
            DefaultPgStacFacade delegate, GeoServer geoServer, GeoServerSecurityManager securityManager) {
        this.delegate = delegate;
        this.geoServer = geoServer;
        this.securityManager = securityManager;
    }

    @Override
    public ObjectNode search(ObjectNode request) throws IOException {
        Set<String> visible = visibleCollections();
        // PgSTAC finds the token item ignoring every filter, so a hidden one must fail as a missing one does
        JsonNode token = request.get("token");
        if (token != null && !isTokenVisible(token.asString(), visible)) {
            throw new PgStacException(400, "Could not find item using token: " + token.asString());
        }
        // an empty collections array makes PgSTAC return an empty page
        if (visible != null) request.set("collections", visibleRequested(request, visible));
        ObjectNode rules = denied(service().getItemAccessRules(), true);
        ObjectNode unruled = rules == null ? null : request.deepCopy();
        and(request, rules);
        try {
            return delegate.search(request);
        } catch (PgStacException e) {
            if (unruled == null || e.getHttpStatus() != 400) throw e;
            throw clientOrRuleFailure(e, unruled);
        }
    }

    /**
     * Reruns a search that failed with the item rules without them: returns the client error it raises, free of rule
     * text, or a rule failure when it succeeds.
     */
    private PgStacException clientOrRuleFailure(PgStacException failure, ObjectNode unruled) throws IOException {
        // the outcome is all that matters, so the cheapest page
        unruled.put("limit", 1).withObjectProperty("conf").put("context", "off");
        try {
            delegate.search(unruled);
        } catch (PgStacException e) {
            return e;
        }
        return ruleFailure(failure);
    }

    /**
     * Checks the item of a {@code <direction>:<hex collection>:<hex id>} paging token; malformed tokens pass, PgSTAC
     * rejects them.
     */
    private boolean isTokenVisible(String token, Set<String> visible) throws IOException {
        String[] parts = token.split(":");
        if (parts.length != 3) return true;
        String collection;
        String id;
        try {
            collection = new String(HexFormat.of().parseHex(parts[1]), UTF_8);
            id = new String(HexFormat.of().parseHex(parts[2]), UTF_8);
        } catch (IllegalArgumentException e) {
            return true;
        }
        if (visible != null && !visible.contains(collection)) return false;
        return isItemAllowed(collection, id);
    }

    /** Returns the ids of the collections the current user can see, or {@code null} when nothing is hidden. */
    private Set<String> visibleCollections() throws IOException {
        // collection_search returns 10 collections unless told otherwise; PgSTAC rejects the largest int as limit,
        // since search() reads one row past it
        ObjectNode request = MAPPER.createObjectNode().put("limit", Integer.MAX_VALUE - 1);
        request.putObject("fields").putArray("include").add("id");
        if (!restrictCollections(request)) return null;

        Set<String> ids = new HashSet<>();
        for (JsonNode collection :
                underRules(() -> delegate.collectionSearch(request)).path("collections")) {
            ids.add(collection.path("id").asString());
        }
        return ids;
    }

    private static ArrayNode visibleRequested(ObjectNode request, Set<String> visible) {
        ArrayNode result = MAPPER.createArrayNode();
        JsonNode requested = request.get("collections");
        if (requested == null) {
            visible.forEach(result::add);
            return result;
        }
        for (JsonNode id : requested) {
            if (visible.contains(id.asString())) result.add(id);
        }
        return result;
    }

    /** ANDs the denied collection rules and the workspace filter into the request, false if neither applies. */
    private boolean restrictCollections(ObjectNode request) throws IOException {
        ObjectNode rules = denied(service().getCollectionAccessRules(), false);
        ObjectNode workspace = workspaceFilter();
        and(request, rules);
        and(request, workspace);
        return rules != null || workspace != null;
    }

    /**
     * Returns the CQL2 JSON excluding what the rules not granted to the current user match, or {@code null} when every
     * rule is granted; item rules are {@code perCollection}, applying to their collection only.
     */
    private ObjectNode denied(List<AccessRule> rules, boolean perCollection) throws PgStacException {
        if (securityManager.checkAuthenticationForAdminRole()) return null;
        Set<String> roles = userRoles();
        List<Filter> denials = new ArrayList<>();
        for (AccessRule rule : rules) {
            if (!Collections.disjoint(rule.getRoles(), roles)) continue;
            Filter filter = parse(rule);
            if (perCollection) {
                Filter inCollection = FF.equals(FF.property("collection"), FF.literal(rule.getCollection()));
                filter = FF.and(inCollection, filter);
            }
            denials.add(FF.not(filter));
        }
        if (denials.isEmpty()) return null;
        try {
            return toCQL2Json(denials.size() == 1 ? denials.get(0) : FF.and(denials));
        } catch (PgStacException e) {
            throw ruleFailure(e);
        }
    }

    private static Set<String> userRoles() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return Set.of();
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(toSet());
    }

    private static Filter parse(AccessRule rule) throws PgStacException {
        try {
            return ECQL.toFilter(rule.getCqlFilter());
        } catch (CQLException e) {
            throw ruleFailure(e);
        }
    }

    /** Logs why the rules cannot be applied; the client gets no rule text, which can name hidden collections. */
    private static PgStacException ruleFailure(Exception e) {
        LOGGER.log(Level.SEVERE, "PgSTAC access rules cannot be applied: " + e.getMessage(), e);
        return new PgStacException(500, "The access rules cannot be applied, see the server log");
    }

    /** Runs a PgSTAC call on a request the client added no filter to, so that a 400 can only come from the rules. */
    private static ObjectNode underRules(PgStacCall call) throws IOException {
        try {
            return call.run();
        } catch (PgStacException e) {
            if (e.getHttpStatus() == 400) throw ruleFailure(e);
            throw e;
        }
    }

    private interface PgStacCall {
        ObjectNode run() throws IOException;
    }

    /** Matches collections listing the current workspace, or listing none (global), {@code null} outside workspaces. */
    private static ObjectNode workspaceFilter() {
        WorkspaceInfo workspace = LocalWorkspace.get();
        if (workspace == null) return null;
        // collection_search sees the collection JSON as item properties, so the property resolves to the top-level
        // _geoserver entry; a_contains needs an array literal
        String filter =
                """
                {"op": "or", "args": [
                  {"op": "a_contains", "args": [{"property": "_geoserver.workspaces"}, [%s]]},
                  {"op": "isNull", "args": [{"property": "_geoserver.workspaces"}]}]}
                """;
        return (ObjectNode) MAPPER.readTree(filter.formatted(MAPPER.writeValueAsString(workspace.getName())));
    }

    @Override
    public ObjectNode getCollection(String id) throws IOException {
        return isVisible(id) ? delegate.getCollection(id) : null;
    }

    private boolean isVisible(String collectionId) throws IOException {
        ObjectNode request = MAPPER.createObjectNode();
        request.putArray("ids").add(collectionId);
        if (!restrictCollections(request)) return true;
        return !underRules(() -> delegate.collectionSearch(request))
                .path("collections")
                .isEmpty();
    }

    /** {@inheritDoc} The request carries paging only, no client filter. */
    @Override
    public ObjectNode collectionSearch(ObjectNode request) throws IOException {
        if (!restrictCollections(request)) return delegate.collectionSearch(request);
        return underRules(() -> delegate.collectionSearch(request));
    }

    @Override
    public ObjectNode getItem(String collectionId, String itemId) throws IOException {
        if (!isVisible(collectionId) || !isItemAllowed(collectionId, itemId)) return null;
        return delegate.getItem(collectionId, itemId);
    }

    /** False when the item rules hide the item, or it does not exist and some item rule applies. */
    private boolean isItemAllowed(String collectionId, String itemId) throws IOException {
        ObjectNode rules = denied(service().getItemAccessRules(), true);
        if (rules == null) return true;
        ObjectNode request = MAPPER.createObjectNode().put("limit", 1);
        request.putArray("collections").add(collectionId);
        request.putArray("ids").add(itemId);
        and(request, rules);
        return !underRules(() -> delegate.search(request)).path("features").isEmpty();
    }

    @Override
    public ObjectNode getQueryables(String collectionId) throws IOException {
        if (collectionId != null) return isVisible(collectionId) ? delegate.getQueryables(collectionId) : null;
        // the global queryables include the rows scoped to hidden collections, with their enum and range values
        Set<String> visible = visibleCollections();
        if (visible == null) return delegate.getQueryables(null);
        // PgSTAC reads an empty array as every collection
        return visible.isEmpty() ? null : delegate.getQueryablesOf(visible);
    }

    @Override
    public ObjectNode getQueryableRows(String name) throws IOException {
        // the rows name collections the caller may not see
        checkAdmin();
        return delegate.getQueryableRows(name);
    }

    @Override
    public void upsertQueryable(String name, ObjectNode queryable) throws IOException {
        checkAdmin();
        delegate.upsertQueryable(name, queryable);
    }

    @Override
    public void deleteQueryable(String name, List<String> collectionIds) throws IOException {
        checkAdmin();
        delegate.deleteQueryable(name, collectionIds);
    }

    @Override
    public String getVersion() throws IOException {
        return delegate.getVersion();
    }

    /** {@inheritDoc} Not filtered: the operator metadata drives the published layers, whoever requests them. */
    @Override
    public ObjectNode getCollectionPrivate(String id) throws IOException {
        return delegate.getCollectionPrivate(id);
    }

    @Override
    public void setCollectionPrivate(String id, ObjectNode metadata) throws IOException {
        checkAdmin();
        delegate.setCollectionPrivate(id, metadata);
    }

    @Override
    public void createCollection(ObjectNode collection) throws IOException {
        checkTransactional();
        delegate.createCollection(collection);
    }

    @Override
    public void updateCollection(ObjectNode collection) throws IOException {
        checkTransactional();
        delegate.updateCollection(collection);
    }

    @Override
    public void deleteCollection(String id) throws IOException {
        checkTransactional();
        delegate.deleteCollection(id);
    }

    @Override
    public void createItem(ObjectNode item) throws IOException {
        checkTransactional();
        delegate.createItem(item);
    }

    @Override
    public void updateItem(ObjectNode item) throws IOException {
        checkTransactional();
        delegate.updateItem(item);
    }

    @Override
    public void deleteItem(String collectionId, String itemId) throws IOException {
        checkTransactional();
        delegate.deleteItem(collectionId, itemId);
    }

    private void checkTransactional() throws PgStacException {
        if (service().getServiceLevel() != ServiceLevel.TRANSACTIONAL) {
            throw new PgStacException(403, "STAC transactions are disabled");
        }
        checkAdmin();
    }

    private void checkAdmin() throws PgStacException {
        if (!securityManager.checkAuthenticationForAdminRole()) {
            throw new PgStacException(403, "Administrator rights required");
        }
    }

    private PgStacServiceInfo service() {
        // global only: a workspace copy would keep serving rules the security page no longer has
        return geoServer.getFacade().getService(PgStacServiceInfo.class);
    }
}
