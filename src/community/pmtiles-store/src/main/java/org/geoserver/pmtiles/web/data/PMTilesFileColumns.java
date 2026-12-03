/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pmtiles.web.data;

import io.tileverse.geoserver.web.storage.browser.ColumnSort;
import io.tileverse.geoserver.web.storage.browser.ColumnValue;
import io.tileverse.geoserver.web.storage.browser.FileColumn;
import io.tileverse.geoserver.web.storage.browser.FileColumns;
import io.tileverse.jackson.databind.pmtiles.v3.PMTilesMetadata;
import io.tileverse.jackson.databind.tilejson.v3.VectorLayer;
import io.tileverse.pmtiles.PMTilesHeader;
import io.tileverse.pmtiles.PMTilesReader;
import io.tileverse.storage.RangeReader;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The PMTiles columns of the storage browser: the tile format, the name, the number of vector layers and the zoom
 * levels of a {@code .pmtiles} archive, read from its header and its JSON metadata.
 *
 * <p>The columns reject no file. The browser keeps the values read from a file for each class of columns, and a raster
 * store can share these columns with the vector store: a rejection by one store would then show in the browser of the
 * other. The Tiles column tells the user what the archive holds instead. An archive that cannot be opened shows as
 * unavailable, because the store could not serve it either.
 */
public final class PMTilesFileColumns implements FileColumns {

    private static final long serialVersionUID = 1L;

    static final String TILES = "tiles";
    static final String NAME = "name";
    static final String LAYERS = "layers";
    static final String ZOOM = "zoom";

    private static final List<FileColumn> COLUMNS = List.of(
            new FileColumn(TILES, "PMTilesFileColumns.tiles", ColumnSort.TEXT),
            new FileColumn(NAME, "PMTilesFileColumns.name", ColumnSort.TEXT),
            new FileColumn(LAYERS, "PMTilesFileColumns.layers", ColumnSort.NUMBER),
            new FileColumn(ZOOM, "PMTilesFileColumns.zoom", ColumnSort.NUMBER));

    @Override
    public List<FileColumn> columns() {
        return COLUMNS;
    }

    @Override
    public boolean reads(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".pmtiles");
    }

    /**
     * Closing the reader closes {@code file}. The browser closes it again after the read. A second close is harmless.
     */
    @Override
    public Map<String, ColumnValue> read(RangeReader file) throws IOException {
        try (PMTilesReader reader = new PMTilesReader(file)) {
            return valuesOf(reader.getHeader(), reader.getMetadata());
        }
    }

    private static Map<String, ColumnValue> valuesOf(PMTilesHeader header, PMTilesMetadata metadata) {
        Map<String, ColumnValue> values = new LinkedHashMap<>();
        values.put(TILES, ColumnValue.text(tilesOf(header.tileType())));
        String name = metadata.name();
        if (name != null && !name.isBlank()) {
            values.put(NAME, ColumnValue.text(name));
        }
        List<VectorLayer> layers = metadata.vectorLayers();
        if (!layers.isEmpty()) {
            values.put(LAYERS, ColumnValue.count(layers.size()));
        }
        values.put(ZOOM, zoomOf(header));
        return values;
    }

    private static String tilesOf(byte tileType) {
        return switch (tileType) {
            case PMTilesHeader.TILETYPE_MVT -> "MVT";
            case PMTilesHeader.TILETYPE_MLT -> "MLT";
            case PMTilesHeader.TILETYPE_PNG -> "Raster (PNG)";
            case PMTilesHeader.TILETYPE_JPEG -> "Raster (JPEG)";
            case PMTilesHeader.TILETYPE_WEBP -> "Raster (WebP)";
            case PMTilesHeader.TILETYPE_AVIF -> "Raster (AVIF)";
            default -> "unknown";
        };
    }

    /** The zoom levels sort by the deepest one, as it tells how much detail the archive holds. */
    private static ColumnValue zoomOf(PMTilesHeader header) {
        int minZoom = header.minZoom();
        int maxZoom = header.maxZoom();
        if (minZoom == maxZoom) {
            return ColumnValue.formatted(maxZoom, "{0}", maxZoom);
        }
        return ColumnValue.formatted(maxZoom, "{0}-{1}", minZoom, maxZoom);
    }
}
