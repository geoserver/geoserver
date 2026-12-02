/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Recomputes the summaries and the extent of a collection from its items: a minimum and maximum for each numeric
 * queryable of the collection; summaries of other properties are kept as stored. Needs an administrator.
 */
@Component
public class CollectionSummaries {

    private static final Set<String> NUMERIC = Set.of("number", "integer");

    private final PgStacFacade facade;

    /** Summaries read and written through {@code facade}, which decides who can change them. */
    public CollectionSummaries(PgStacFacade facade) {
        this.facade = facade;
    }

    /**
     * Stores the recomputed summaries and extent, and returns the collection as stored; fails with a 404 if there is no
     * such collection.
     */
    public ObjectNode recompute(String collectionId) throws IOException {
        // the queryables are null, not a 404, for a missing or hidden collection
        if (facade.getCollection(collectionId) == null) {
            throw new PgStacException(404, "Collection not found: " + collectionId);
        }
        ObjectNode summaries = JsonNodeFactory.instance.objectNode();
        JsonNode queryables = facade.getQueryables(collectionId).path("properties");
        for (Map.Entry<String, JsonNode> queryable : queryables.properties()) {
            String name = queryable.getKey();
            if (!NUMERIC.contains(queryable.getValue().path("type").asString(""))) continue;
            JsonNode minimum = extreme(collectionId, name, true);
            // no item has the property
            if (minimum == null) continue;
            ObjectNode range = summaries.putObject(name);
            range.set("minimum", minimum);
            range.set("maximum", extreme(collectionId, name, false));
        }
        facade.refreshCollection(collectionId, summaries);
        return facade.getCollection(collectionId);
    }

    /** The smallest or largest value of the property among the items having it, null when none has it. */
    private JsonNode extreme(String collectionId, String name, boolean smallest) throws IOException {
        String field = "properties." + name;
        // items without the property are left out, a descending sort would return them first
        ObjectNode isNull = JsonNodeFactory.instance.objectNode().put("op", "isNull");
        isNull.putArray("args").addObject().put("property", name);
        ObjectNode present = JsonNodeFactory.instance.objectNode().put("op", "not");
        present.putArray("args").add(isNull);
        SearchRequest request = new SearchRequest()
                .collections(List.of(collectionId))
                .filter(present)
                .sortBy(field, smallest)
                .include(List.of(field))
                .limit(1)
                .context("off");
        JsonNode first = facade.search(request).features().path(0);
        return first.isMissingNode() ? null : first.path("properties").get(name);
    }
}
