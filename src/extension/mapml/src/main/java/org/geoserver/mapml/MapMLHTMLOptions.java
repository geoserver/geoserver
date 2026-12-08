/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import static org.geoserver.mapml.MapMLConstants.MAPML_CONTENT;
import static org.geoserver.mapml.MapMLConstants.MAPML_CONTENT_FO;
import static org.geoserver.mapml.MapMLConstants.MAPML_CREATE_FEATURE_LINKS;
import static org.geoserver.mapml.MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_FEATURES;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_MULTIEXTENTS;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES_REP;
import static org.geoserver.mapml.MapMLConstants.MAPML_VIEWER;
import static org.geoserver.mapml.MapMLConstants.MAPML_VIEWER_FO;

import java.io.Serializable;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.MetadataMap;
import org.geoserver.config.GeoServer;
import org.geoserver.config.GeoServerInfo;
import org.geotools.util.logging.Logging;

/**
 * The FORMAT_OPTIONS of the MapML HTML document (text/html; subtype=mapml). Each option is taken from the request, else
 * from the MapML settings of the (single) requested layer or layer group, else from the global MapML settings, else
 * from its built-in default.
 */
public class MapMLHTMLOptions implements Serializable {

    private static final long serialVersionUID = 1L;

    static final Logger LOGGER = Logging.getLogger(MapMLHTMLOptions.class);

    /** The MapML viewer implementations, with their scripts relative to the viewer widget folder */
    public enum Viewer {
        LEAFLET("mapml.js"),
        OPENLAYERS("mapml-openlayers/mapml.js"),
        MAPLIBRE("mapml-maplibre/mapml.js");

        private final String script;

        Viewer(String script) {
            this.script = script;
        }

        /** @return the format option value, e.g. "leaflet" */
        public String getValue() {
            return name().toLowerCase(Locale.ROOT);
        }

        /** @return the path of the viewer's script, relative to the viewer widget folder */
        public String getScript() {
            return script;
        }

        static Optional<Viewer> parse(String value) {
            return Arrays.stream(values())
                    .filter(v -> v.getValue().equalsIgnoreCase(value.trim()))
                    .findFirst();
        }
    }

    /** Whether the map-layer refers to its MapML content (src), or contains it */
    public enum Content {
        REMOTE,
        INLINE;

        /** @return the format option value, e.g. "remote" */
        public String getValue() {
            return name().toLowerCase(Locale.ROOT);
        }

        static Optional<Content> parse(String value) {
            return Arrays.stream(values())
                    .filter(v -> v.getValue().equalsIgnoreCase(value.trim()))
                    .findFirst();
        }
    }

    /** The format options keys handled here */
    public static final Set<String> FORMAT_OPTIONS = Set.of(
            MAPML_MULTILAYER_AS_MULTIEXTENT,
            MAPML_CREATE_FEATURE_LINKS,
            MAPML_USE_TILES_REP,
            MAPML_VIEWER_FO,
            MAPML_CONTENT_FO);

    private final Viewer viewer;
    private final Content content;
    private final boolean useTiles;
    private final boolean useFeatures;
    private final boolean useMultiExtents;

    MapMLHTMLOptions(Viewer viewer, Content content, boolean useTiles, boolean useFeatures, boolean useMultiExtents) {
        this.viewer = viewer;
        this.content = content;
        this.useTiles = useTiles;
        this.useFeatures = useFeatures;
        this.useMultiExtents = useMultiExtents;
    }

    /**
     * Resolve the options of a request.
     *
     * @param formatOptions the request FORMAT_OPTIONS (keys in any case), may be null
     * @param layerMetadata the MapML settings of the requested layer or layer group, null for multi-layer requests
     * @param globalMetadata the global MapML settings, may be null
     */
    public static MapMLHTMLOptions resolve(
            Map<String, ?> formatOptions, MetadataMap layerMetadata, MetadataMap globalMetadata) {
        Map<String, ?> fo = formatOptions == null ? Collections.emptyMap() : formatOptions;
        List<MetadataMap> settings = Arrays.asList(layerMetadata, globalMetadata);
        return new MapMLHTMLOptions(
                option(fo, MAPML_VIEWER_FO, settings, MAPML_VIEWER, Viewer::parse, Viewer.LEAFLET),
                option(fo, MAPML_CONTENT_FO, settings, MAPML_CONTENT, Content::parse, Content.REMOTE),
                option(fo, MAPML_USE_TILES_REP, settings, MAPML_USE_TILES, MapMLHTMLOptions::parseBoolean, false),
                option(
                        fo,
                        MAPML_CREATE_FEATURE_LINKS,
                        settings,
                        MAPML_USE_FEATURES,
                        MapMLHTMLOptions::parseBoolean,
                        false),
                option(
                        fo,
                        MAPML_MULTILAYER_AS_MULTIEXTENT,
                        settings,
                        MAPML_USE_MULTIEXTENTS,
                        MapMLHTMLOptions::parseBoolean,
                        false));
    }

    /** The options of a request without FORMAT_OPTIONS */
    public static MapMLHTMLOptions defaults(MetadataMap layerMetadata, MetadataMap globalMetadata) {
        return resolve(null, layerMetadata, globalMetadata);
    }

    /** @return the global MapML settings, or null if there are none */
    public static MetadataMap getGlobalMetadata(GeoServer geoServer) {
        GeoServerInfo global = geoServer == null ? null : geoServer.getGlobal();
        if (global == null || global.getSettings() == null) return null;
        return global.getSettings().getMetadata();
    }

    /**
     * @param layers a LAYERS / TYPENAME parameter value
     * @return the MapML settings of the layer or layer group, or null if there are several or it isn't found
     */
    public static MetadataMap getLayerMetadata(Catalog catalog, String layers) {
        if (layers == null || layers.isBlank() || layers.contains(",")) return null;
        String name = layers.trim();
        LayerInfo layer = catalog.getLayerByName(name);
        if (layer != null) return layer.getResource().getMetadata();
        LayerGroupInfo group = catalog.getLayerGroupByName(name);
        return group != null ? group.getMetadata() : null;
    }

    /**
     * Store, in a layer's or layer group's metadata, the global value of each option it has none for, so that the
     * global value becomes the layer's when it's saved.
     */
    public static void seedFromGlobal(MetadataMap metadata, MetadataMap globalMetadata) {
        if (metadata == null) return;
        MapMLHTMLOptions global = defaults(null, globalMetadata);
        metadata.putIfAbsent(MAPML_VIEWER, global.viewer.getValue());
        metadata.putIfAbsent(MAPML_CONTENT, global.content.getValue());
        metadata.putIfAbsent(MAPML_USE_TILES, global.useTiles);
        metadata.putIfAbsent(MAPML_USE_FEATURES, global.useFeatures);
        metadata.putIfAbsent(MAPML_USE_MULTIEXTENTS, global.useMultiExtents);
    }

    /** @return true if all the keys are MapML format options */
    public static boolean areMapMLFormatOptions(Set<String> keys) {
        Set<String> mapml = new HashSet<>(FORMAT_OPTIONS);
        mapml.add(MapMLConstants.MAPML_WMS_MIME_TYPE_OPTION);
        return keys.stream().allMatch(k -> mapml.contains(k.toLowerCase(Locale.ROOT)));
    }

    private static <T> T option(
            Map<String, ?> formatOptions,
            String key,
            List<MetadataMap> settings,
            String metadataKey,
            Function<String, Optional<T>> parser,
            T fallback) {
        Object requested = formatOptions.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(key))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
        if (requested != null) {
            Optional<T> value = parser.apply(requested.toString());
            if (value.isPresent()) return value.get();
            LOGGER.info("Ignoring invalid FORMAT_OPTIONS value " + key + ":" + requested);
        }
        for (MetadataMap metadata : settings) {
            Serializable stored = metadata == null ? null : metadata.get(metadataKey);
            if (stored != null) {
                Optional<T> value = parser.apply(stored.toString());
                if (value.isPresent()) return value.get();
            }
        }
        return fallback;
    }

    private static Optional<Boolean> parseBoolean(String value) {
        String v = value.trim();
        if ("true".equalsIgnoreCase(v)) return Optional.of(true);
        if ("false".equalsIgnoreCase(v)) return Optional.of(false);
        return Optional.empty();
    }

    /** @return the options as a FORMAT_OPTIONS value */
    public String toFormatOptions() {
        return MAPML_MULTILAYER_AS_MULTIEXTENT + ":" + useMultiExtents + ";" + MAPML_CREATE_FEATURE_LINKS + ":"
                + useFeatures + ";" + MAPML_USE_TILES_REP + ":" + useTiles + ";" + MAPML_VIEWER_FO + ":"
                + viewer.getValue() + ";" + MAPML_CONTENT_FO + ":" + content.getValue();
    }

    public Viewer getViewer() {
        return viewer;
    }

    public Content getContent() {
        return content;
    }

    public boolean isInline() {
        return content == Content.INLINE;
    }

    public boolean isUseTiles() {
        return useTiles;
    }

    public boolean isUseFeatures() {
        return useFeatures;
    }

    public boolean isUseMultiExtents() {
        return useMultiExtents;
    }
}
