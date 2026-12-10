/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.Collection;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The argument of the PgSTAC {@code search} and {@code collection_search} functions, as a view changing its JSON in
 * place: the members it does not name pass through as the client sent them.
 */
public class SearchRequest {

    private static final String COLLECTIONS = "collections";

    private static final String FILTER = "filter";

    private static final String FILTER_LANG = "filter-lang";

    private static final String CQL2_JSON = "cql2-json";

    private final ObjectNode json;

    /** An empty request, matching everything. */
    public SearchRequest() {
        this(JsonNodeFactory.instance.objectNode());
    }

    /** Every result at once, with its id only. */
    public static SearchRequest allIds() {
        // PgSTAC returns 10 results unless told otherwise, and rejects the largest int, as it reads one row past it
        return new SearchRequest().limit(Integer.MAX_VALUE - 1).include(List.of("id"));
    }

    /** A view over {@code json}, which the setters change. */
    public SearchRequest(ObjectNode json) {
        this.json = json;
    }

    /** The request as sent to PgSTAC. */
    public ObjectNode json() {
        return json;
    }

    /** A copy changing a JSON of its own. */
    public SearchRequest copy() {
        return new SearchRequest(json.deepCopy());
    }

    /** The collection ids the search is limited to, null when it searches all collections; empty matches none. */
    public List<String> collections() {
        JsonNode collections = json.get(COLLECTIONS);
        return collections == null
                ? null
                : collections.valueStream().map(JsonNode::asString).toList();
    }

    /** Restricts the search to the collections; none at all makes PgSTAC return an empty page. */
    public SearchRequest collections(Collection<String> ids) {
        ArrayNode collections = json.putArray(COLLECTIONS);
        ids.forEach(collections::add);
        return this;
    }

    /** Restricts the search to the items, or in a collection search the collections, with these ids. */
    public SearchRequest ids(String... ids) {
        ArrayNode array = json.putArray("ids");
        for (String id : ids) array.add(id);
        return this;
    }

    /** The paging token, null on the first page. */
    public String token() {
        JsonNode token = json.get("token");
        return token == null ? null : token.asString();
    }

    /** Asks for the page the token points to. */
    public SearchRequest token(String token) {
        json.put("token", token);
        return this;
    }

    /** The page size, 0 when the request leaves it to PgSTAC. */
    public int limit() {
        return json.path("limit").asInt();
    }

    /** The page size; PgSTAC applies no cap of its own. */
    public SearchRequest limit(int limit) {
        json.put("limit", limit);
        return this;
    }

    /** The first result of the page, for the collection search, which pages by offset. */
    public SearchRequest offset(int offset) {
        json.put("offset", offset);
        return this;
    }

    /** Sets how PgSTAC reports {@code numberMatched}: {@code off}, {@code on}, or {@code counted} from its cache. */
    public SearchRequest context(String context) {
        json.withObjectProperty("conf").put("context", context);
        return this;
    }

    /** Asks PgSTAC for the items as stored, without the base item of their collection merged back. */
    public SearchRequest noHydrate() {
        json.withObjectProperty("conf").put("nohydrate", true);
        return this;
    }

    /** The {@code fields} member, null when the request has none. */
    public JsonNode fields() {
        return json.get("fields");
    }

    /** Returns only these members of each result. */
    public SearchRequest include(Collection<String> fields) {
        ArrayNode include = json.putObject("fields").putArray("include");
        fields.forEach(include::add);
        return this;
    }

    /** Sorts on {@code field}, after the sorts already requested. */
    public SearchRequest sortBy(String field, boolean ascending) {
        ObjectNode sort = json.withArrayProperty("sortby").addObject();
        sort.put("field", field).put("direction", ascending ? "asc" : "desc");
        return this;
    }

    /** Sets the filter, replacing any other. */
    public SearchRequest filter(JsonNode cql2Json) {
        json.set(FILTER, cql2Json);
        json.put(FILTER_LANG, CQL2_JSON);
        return this;
    }

    /**
     * ANDs a CQL2 JSON filter into the request; a {@code null} filter leaves it unchanged.
     *
     * @throws PgStacException with status 400 if the request filters with the Query extension or a non CQL2 JSON
     *     language
     */
    public SearchRequest and(ObjectNode filter) throws PgStacException {
        if (filter == null) return this;
        // PgSTAC refuses "query" next to "filter", and an "and" around a CQL1 filter would change its meaning
        JsonNode lang = json.get(FILTER_LANG);
        if (json.has("query") || (lang != null && !CQL2_JSON.equals(lang.asString()))) {
            throw new PgStacException(400, "Only cql2-json filters are supported, request uses " + lang);
        }
        JsonNode existing = json.get(FILTER);
        if (existing == null) return filter(filter);
        ObjectNode and = JsonNodeFactory.instance.objectNode().put("op", "and");
        and.putArray("args").add(existing).add(filter);
        return filter(and);
    }
}
