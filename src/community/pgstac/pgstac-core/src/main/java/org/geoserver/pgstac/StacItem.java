/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** A STAC item as stored in PgSTAC, as a view over its JSON. */
public class StacItem extends StacDocument {

    /** A view over {@code json}. */
    public StacItem(ObjectNode json) {
        super(json);
    }

    /**
     * Where GeoServer reads the raster of the item: the {@code location} GeoServer entry of the first data asset, else
     * its href, the first asset standing in when none has the data role; null without assets.
     */
    public String location() {
        JsonNode asset = dataAsset(json.path("assets"));
        return asset == null ? null : location(asset, asset.path(GEOSERVER).path("location"));
    }

    /**
     * Where GeoServer reads the raster of a band: the {@code locations.<band>} GeoServer entry of the band asset, else
     * its href; null when the item has no such asset.
     */
    public String location(String assetKey, String band) {
        JsonNode asset = json.path("assets").get(assetKey);
        return asset == null
                ? null
                : location(asset, asset.path(GEOSERVER).path("locations").path(band));
    }

    private static String location(JsonNode asset, JsonNode override) {
        return override.isString() ? override.asString() : asset.path("href").asString();
    }

    private static JsonNode dataAsset(JsonNode assets) {
        JsonNode chosen = null;
        for (JsonNode asset : assets) {
            if (asset.path("roles").valueStream().anyMatch(r -> r.asString("").equals("data"))) return asset;
            if (chosen == null) chosen = asset;
        }
        return chosen;
    }
}
