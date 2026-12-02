/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A page of the PgSTAC {@code search} or {@code collection_search} functions, as a view over its JSON: changes to the
 * results it returns change the page.
 */
public class SearchPage {

    private static final String TOKEN = "token=";

    private final ObjectNode json;

    /** A view over {@code json}. */
    public SearchPage(ObjectNode json) {
        this.json = json;
    }

    /** The page, with the changes made since PgSTAC returned it. */
    public ObjectNode json() {
        return json;
    }

    /** The items of an item search page, empty for a collection search one. */
    public ArrayNode features() {
        return array("features");
    }

    /** The collections of a collection search page, empty for an item search one. */
    public ArrayNode collections() {
        return array("collections");
    }

    private ArrayNode array(String name) {
        return json.get(name) instanceof ArrayNode array ? array : json.arrayNode();
    }

    /** The number of matches, -1 when PgSTAC did not count them. */
    public int numberMatched() {
        JsonNode matched = json.get("numberMatched");
        return matched != null && matched.isNumber() ? matched.asInt() : -1;
    }

    /** The token of the {@code next} or {@code prev} item search page, null when there is no such page. */
    public String token(String rel) {
        JsonNode link = link(rel);
        if (link == null) return null;
        String href = link.path("href").asString();
        return href.substring(href.indexOf(TOKEN) + TOKEN.length());
    }

    /** The offset of the {@code next} or {@code prev} collection search page, -1 when there is no such page. */
    public int offset(String rel) {
        JsonNode link = link(rel);
        return link == null ? -1 : link.at("/body/offset").asInt();
    }

    private JsonNode link(String rel) {
        Stream<JsonNode> links = json.path("links").valueStream();
        return links.filter(link -> rel.equals(link.path("rel").asString("")))
                .findFirst()
                .orElse(null);
    }
}
