/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A STAC item or collection as stored in PgSTAC, as a view over its JSON. GeoServer keeps entries of its own in it,
 * named {@value #GEOSERVER}, top-level and inside the assets; they never reach the STAC API clients.
 */
public class StacDocument {

    /** The name of the entries GeoServer keeps in the stored JSON. */
    public static final String GEOSERVER = "_geoserver";

    /** The workspaces publishing a collection, as a CQL2 property of a collection search; none for all of them. */
    public static final String WORKSPACES = GEOSERVER + ".workspaces";

    protected final ObjectNode json;

    /** A view over {@code json}. */
    public StacDocument(ObjectNode json) {
        this.json = json;
    }

    /** The document, with the changes made through the view. */
    public ObjectNode json() {
        return json;
    }

    /** Removes the GeoServer entries, in place. */
    public void strip() {
        json.remove(GEOSERVER);
        for (JsonNode asset : json.path("assets")) {
            if (asset instanceof ObjectNode o) o.remove(GEOSERVER);
        }
    }

    /**
     * Copies the GeoServer entries of the {@code stored} version wherever this one has none at the same place,
     * top-level or same asset key; assets missing here are not re-added, a null {@code stored} changes nothing.
     */
    public void graft(ObjectNode stored) {
        if (stored == null) return;
        copyIfMissing(stored, json);
        JsonNode assets = json.path("assets");
        for (Map.Entry<String, JsonNode> entry : stored.path("assets").properties()) {
            if (entry.getValue() instanceof ObjectNode from && assets.get(entry.getKey()) instanceof ObjectNode to) {
                copyIfMissing(from, to);
            }
        }
    }

    private static void copyIfMissing(ObjectNode from, ObjectNode to) {
        if (from.has(GEOSERVER) && !to.has(GEOSERVER)) to.set(GEOSERVER, from.get(GEOSERVER));
    }
}
