/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** A STAC item as stored in PgSTAC, as a view over its JSON. */
public class StacItem extends StacDocument {

    /** A view over {@code json}. */
    public StacItem(ObjectNode json) {
        super(json);
    }

    /**
     * The key of the asset GeoServer reads the item from: the first asset with the data role, else the first asset;
     * null without assets.
     */
    public String dataAssetKey() {
        String first = null;
        for (Map.Entry<String, JsonNode> asset : json.path("assets").properties()) {
            if (asset.getValue().path("roles").valueStream().anyMatch(r -> r.asString("")
                    .equals("data"))) {
                return asset.getKey();
            }
            if (first == null) first = asset.getKey();
        }
        return first;
    }
}
