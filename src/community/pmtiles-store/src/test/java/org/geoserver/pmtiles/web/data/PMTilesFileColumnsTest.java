/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pmtiles.web.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import io.tileverse.geoserver.web.storage.browser.ColumnSort;
import io.tileverse.geoserver.web.storage.browser.ColumnValue;
import io.tileverse.geoserver.web.storage.browser.FileColumn;
import io.tileverse.pmtiles.InvalidHeaderException;
import io.tileverse.pmtiles.PMTilesHeader;
import io.tileverse.storage.RangeReader;
import io.tileverse.storage.Storage;
import io.tileverse.storage.StorageFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PMTilesFileColumnsTest {

    private static final String ARCHIVE_NAME = "archive.pmtiles";

    private static final int HEADER_SIZE = 127;

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final PMTilesFileColumns columns = new PMTilesFileColumns();

    @Test
    public void readsPmtilesFilesOnly() {
        assertTrue(columns.reads("v4.pmtiles"));
        assertTrue(columns.reads("EUROPE.PMTILES"));
        assertFalse(columns.reads("v4.pmtiles.json"));
        assertFalse(columns.reads("tiles.mbtiles"));
    }

    @Test
    public void columnsInDisplayOrder() {
        List<FileColumn> expected = List.of(
                new FileColumn("tiles", "PMTilesFileColumns.tiles", ColumnSort.TEXT),
                new FileColumn("name", "PMTilesFileColumns.name", ColumnSort.TEXT),
                new FileColumn("layers", "PMTilesFileColumns.layers", ColumnSort.NUMBER),
                new FileColumn("zoom", "PMTilesFileColumns.zoom", ColumnSort.NUMBER));
        assertEquals(expected, columns.columns());
    }

    @Test
    public void vectorArchive() throws IOException {
        String metadata = "{\"name\":\"Shortbread\",\"vector_layers\":["
                + "{\"id\":\"water\",\"fields\":{}},{\"id\":\"roads\",\"fields\":{}}]}";
        Map<String, ColumnValue> values = read(header(PMTilesHeader.TILETYPE_MVT, 0, 14), metadata);

        assertEquals(ColumnValue.text("MVT"), values.get(PMTilesFileColumns.TILES));
        assertEquals(ColumnValue.text("Shortbread"), values.get(PMTilesFileColumns.NAME));
        assertEquals(ColumnValue.count(2), values.get(PMTilesFileColumns.LAYERS));
        assertEquals(ColumnValue.formatted(14, "{0}-{1}", 0, 14), values.get(PMTilesFileColumns.ZOOM));
    }

    @Test
    public void rasterArchive() throws IOException {
        Map<String, ColumnValue> values = read(header(PMTilesHeader.TILETYPE_WEBP, 0, 21), "{\"name\":\"flowers\"}");

        assertEquals(ColumnValue.text("Raster (WebP)"), values.get(PMTilesFileColumns.TILES));
        assertEquals(ColumnValue.text("flowers"), values.get(PMTilesFileColumns.NAME));
        assertFalse(values.containsKey(PMTilesFileColumns.LAYERS));
        assertEquals(ColumnValue.formatted(21, "{0}-{1}", 0, 21), values.get(PMTilesFileColumns.ZOOM));
    }

    @Test
    public void tileTypeNames() throws IOException {
        assertEquals("MLT", tilesOf(PMTilesHeader.TILETYPE_MLT));
        assertEquals("Raster (PNG)", tilesOf(PMTilesHeader.TILETYPE_PNG));
        assertEquals("Raster (JPEG)", tilesOf(PMTilesHeader.TILETYPE_JPEG));
        assertEquals("Raster (AVIF)", tilesOf(PMTilesHeader.TILETYPE_AVIF));
        assertEquals("unknown", tilesOf(PMTilesHeader.TILETYPE_UNKNOWN));
        assertEquals("unknown", tilesOf((byte) 7));
    }

    @Test
    public void archiveWithoutMetadata() throws IOException {
        Map<String, ColumnValue> values = read(header(PMTilesHeader.TILETYPE_MVT, 0, 14), null);

        assertEquals(Set.of(PMTilesFileColumns.TILES, PMTilesFileColumns.ZOOM), values.keySet());
    }

    @Test
    public void blankNameHasNoValue() throws IOException {
        Map<String, ColumnValue> values = read(header(PMTilesHeader.TILETYPE_MVT, 0, 14), "{\"name\":\"  \"}");

        assertFalse(values.containsKey(PMTilesFileColumns.NAME));
    }

    @Test
    public void singleZoomLevel() throws IOException {
        Map<String, ColumnValue> values = read(header(PMTilesHeader.TILETYPE_MVT, 12, 12), null);

        assertEquals(ColumnValue.formatted(12, "{0}", 12), values.get(PMTilesFileColumns.ZOOM));
    }

    // the browser shows the row as unavailable
    @Test
    public void notAnArchiveFails() throws IOException {
        Files.write(archivePath(), new byte[200]);

        assertThrows(InvalidHeaderException.class, this::readArchive);
    }

    // the store cannot open such an archive either; the browser shows the row as unavailable
    @Test
    public void brokenMetadataFails() {
        PMTilesHeader.Builder header = header(PMTilesHeader.TILETYPE_MVT, 0, 14);

        assertThrows(IOException.class, () -> read(header, "{not json"));
    }

    private String tilesOf(byte tileType) throws IOException {
        Map<String, ColumnValue> values = read(header(tileType, 0, 14), null);
        ColumnValue tiles = values.get(PMTilesFileColumns.TILES);
        return String.valueOf(tiles.arguments().get(0));
    }

    private static PMTilesHeader.Builder header(byte tileType, int minZoom, int maxZoom) {
        return PMTilesHeader.builder()
                .tileType(tileType)
                .minZoom((byte) minZoom)
                .maxZoom((byte) maxZoom);
    }

    /** An archive of a header and gzipped metadata, without tiles; null metadata leaves the metadata section empty. */
    private Map<String, ColumnValue> read(PMTilesHeader.Builder header, String metadataJson) throws IOException {
        byte[] metadata = metadataJson == null ? new byte[0] : gzip(metadataJson);
        header.internalCompression(PMTilesHeader.COMPRESSION_GZIP)
                .jsonMetadataOffset(HEADER_SIZE)
                .jsonMetadataBytes(metadata.length);
        ByteArrayOutputStream archive = new ByteArrayOutputStream();
        archive.write(header.build().serialize());
        archive.write(metadata);
        Files.write(archivePath(), archive.toByteArray());
        return readArchive();
    }

    private Map<String, ColumnValue> readArchive() throws IOException {
        try (Storage storage = StorageFactory.open(folder.getRoot().toURI());
                RangeReader reader = storage.openRangeReader(ARCHIVE_NAME)) {
            return columns.read(reader);
        }
    }

    private Path archivePath() {
        return folder.getRoot().toPath().resolve(ARCHIVE_NAME);
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(compressed)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return compressed.toByteArray();
    }
}
