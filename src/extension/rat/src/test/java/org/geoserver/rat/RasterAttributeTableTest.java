/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rat;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.lessThanOrEqualTo;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import it.geosolutions.imageio.pam.PAMDataset;
import it.geosolutions.imageio.pam.PAMDataset.PAMRasterBand.FieldType;
import it.geosolutions.imageio.pam.PAMDataset.PAMRasterBand.FieldUsage;
import it.geosolutions.imageio.pam.PAMParser;
import java.awt.Color;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.xml.transform.TransformerException;
import org.geoserver.test.GeoServerBaseTestSupport;
import org.geotools.api.style.ChannelSelection;
import org.geotools.api.style.ColorMap;
import org.geotools.api.style.ColorMapEntry;
import org.geotools.api.style.FeatureTypeStyle;
import org.geotools.api.style.RasterSymbolizer;
import org.geotools.api.style.Rule;
import org.geotools.api.style.SelectedChannelType;
import org.geotools.api.style.Style;
import org.geotools.util.Converters;
import org.geotools.util.logging.Logging;
import org.geotools.xml.styling.SLDTransformer;
import org.hamcrest.CoreMatchers;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RasterAttributeTableTest {

    static final Logger LOGGER = Logging.getLogger(RasterAttributeTableTest.class);

    private static final double EPS = 1e-6;

    /** One more distinct color than a color map can have. */
    public static final int TOO_MANY_COLORS = RasterAttributeTable.MAX_EXTENDED_COLORS + 1;

    PAMParser pamParser = new PAMParser();

    @org.junit.Rule
    public TemporaryFolder temp = new TemporaryFolder();

    PAMDataset getDataset(String name) throws IOException {
        File file = new File("./src/test/resources/org/geoserver/rat/" + name);
        return pamParser.parsePAM(file);
    }

    private ColorMap getRangeColors(int bandIdx, String classification) throws IOException {
        PAMDataset dataset = getDataset("rangeColors.xml");
        assertEquals(1, dataset.getPAMRasterBand().size());
        RasterAttributeTable rat = new CoverageRATs(dataset).getRasterAttributeTable(bandIdx);
        // case with min and max values
        assertThat(rat, CoreMatchers.instanceOf(RasterAttributeTable.Categorize.class));
        // both classifications and generic fields are set
        assertThat(rat.getClassifications(), contains("Class", "Class2", "Class3"));

        ColorMap cm = getColorMap(rat, classification, bandIdx);
        return cm;
    }

    private ColorMap getRangeNoColor(int bandIdx, String classification) throws IOException {
        PAMDataset dataset = getDataset("rangeNoColor.xml");
        assertEquals(1, dataset.getPAMRasterBand().size());
        RasterAttributeTable rat = new CoverageRATs(dataset).getRasterAttributeTable(bandIdx);
        // case with min and max values
        assertThat(rat, CoreMatchers.instanceOf(RasterAttributeTable.Categorize.class));
        // both classifications and generic fields are set
        assertThat(rat.getClassifications(), contains("test"));

        ColorMap cm = getColorMap(rat, classification, bandIdx);
        return cm;
    }

    /** This dataset has two bands, single values, three classifications and colors */
    private ColorMap getValueColors(int bandIdx, String classification) throws IOException {
        PAMDataset dataset = getDataset("valueColors.xml");
        assertEquals(2, dataset.getPAMRasterBand().size());
        RasterAttributeTable rat = new CoverageRATs(dataset).getRasterAttributeTable(bandIdx);
        // case with single values
        assertThat(rat, CoreMatchers.instanceOf(RasterAttributeTable.Recode.class));
        // both classifications and generic fields are set
        assertThat(rat.getClassifications(), contains("Class", "Class2", "Class3"));

        ColorMap cm = getColorMap(rat, classification, bandIdx);
        return cm;
    }

    /** This dataset has three bands, single values, many generic fields in the third band */
    private ColorMap getValueNoColors(String classification) throws IOException {
        PAMDataset dataset = getDataset("valueNoColors.xml");
        assertEquals(3, dataset.getPAMRasterBand().size());
        RasterAttributeTable rat = new CoverageRATs(dataset).getRasterAttributeTable(2);
        // case with single values
        assertThat(rat, CoreMatchers.instanceOf(RasterAttributeTable.Recode.class));
        // many generic fields, a lot, only check a few
        assertThat(
                rat.getClassifications(),
                hasItems(
                        "data_assessment",
                        "feature_least_depth",
                        "significant_features",
                        "feature_size",
                        "bathy_coverage"));

        ColorMap cm = getColorMap(rat, classification, 2);
        return cm;
    }

    public static void assertColorMapEntry(
            ColorMapEntry first, String label, double quantity, String hexColor, int opacity) {
        assertEquals(label, first.getLabel());
        assertEquals(quantity, first.getQuantity().evaluate(null, Double.class), EPS);
        assertEquals(opacity, first.getOpacity().evaluate(null, Double.class), EPS);
        assertColor(first, hexColor);
    }

    private static void assertColor(ColorMapEntry entry, String hexColor) {
        assertEquals(color(hexColor), entry.getColor().evaluate(null, Color.class));
    }

    private static Color color(String hexColor) {
        return Converters.convert(hexColor, Color.class);
    }

    private static ColorMap getColorMap(RasterAttributeTable rat, String fieldName, int bandIdx) {
        Style style = rat.classify(fieldName);
        assertEquals(fieldName, style.getName());
        List<FeatureTypeStyle> featureTypeStyles = style.featureTypeStyles();
        assertEquals(1, featureTypeStyles.size());
        List<Rule> rules = featureTypeStyles.get(0).rules();
        assertEquals(1, rules.size());
        Rule rule = rules.get(0);
        assertEquals(fieldName, rule.getName());
        assertEquals(1, rule.symbolizers().size());
        assertThat(rule.symbolizers().get(0), CoreMatchers.instanceOf(RasterSymbolizer.class));
        RasterSymbolizer rs = (RasterSymbolizer) rule.symbolizers().get(0);
        ChannelSelection cs = rs.getChannelSelection();
        if (bandIdx == 0) {
            assertNull(cs);
        } else {
            SelectedChannelType grayChannel = cs.getGrayChannel();
            assertNotNull(grayChannel);
            assertEquals(
                    bandIdx + 1,
                    grayChannel.getChannelName().evaluate(null, Integer.class).intValue());
        }
        ColorMap cm = rs.getColorMap();
        return cm;
    }

    @Test
    public void testRangeColorsClass() throws Exception {
        ColorMap cm = getRangeColors(0, "Class");

        assertEquals(ColorMap.TYPE_INTERVALS, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(4, entries.length);
        assertColorMapEntry(entries[0], "zero", -1e+25, "#000a64", 1);
        assertColorMapEntry(entries[1], "one", 3e+12, "#641400", 1);
        assertColorMapEntry(entries[2], "two", 1e+20, "#c81e32", 1);
        assertColorMapEntry(entries[3], null, 5e+25, "#ffffff", 0);
    }

    @Test
    public void testRangeColorsClass2() throws Exception {
        ColorMap cm = getRangeColors(0, "Class2");

        assertEquals(ColorMap.TYPE_INTERVALS, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(4, entries.length);
        assertColorMapEntry(entries[0], "zero2", -1e+25, "#000a64", 1);
        assertColorMapEntry(entries[1], "one2", 3e+12, "#641400", 1);
        assertColorMapEntry(entries[2], "zero2", 1e+20, "#c81e32", 1);
        assertColorMapEntry(entries[3], null, 5e+25, "#ffffff", 0);
    }

    @Test
    public void testRangeColorsClass3() throws Exception {
        ColorMap cm = getRangeColors(0, "Class3"); // generic field, not a name field

        assertEquals(ColorMap.TYPE_INTERVALS, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(4, entries.length);
        assertColorMapEntry(entries[0], "zero3", -1e+25, "#000a64", 1);
        assertColorMapEntry(entries[1], "one3", 3e+12, "#641400", 1);
        assertColorMapEntry(entries[2], "two3", 1e+20, "#c81e32", 1);
        assertColorMapEntry(entries[3], null, 5e+25, "#ffffff", 0);
    }

    @Test
    public void testRangeNoColor() throws Exception {
        // this one has ranges, with empty bits in the middle between one class and the next
        ColorMap cm = getRangeNoColor(0, "test");
        printStyle(cm);

        // to handle the holes, classes that are transparent and have no label are added
        // the fact the classe are color names makes the test expectations look odd
        // the "random" colors are stable, always using the same seed
        assertEquals(ColorMap.TYPE_INTERVALS, cm.getType());
        assertRangesNoColor(cm);
        // and so on, not testing them all
    }

    public static void assertRangesNoColor(ColorMap cm) {
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(16, entries.length);
        assertColorMapEntry(entries[0], "green", 1, "#CDAD4E", 1);
        assertColorMapEntry(entries[1], null, 1.2, "#FFFFFF", 0);
        assertColorMapEntry(entries[2], "white", 1.4, "#FD02BE", 1);
        assertColorMapEntry(entries[3], null, 1.6, "#FFFFFF", 0);
        assertColorMapEntry(entries[4], "gold", 2.4, "#2EE3E3", 1);
        assertColorMapEntry(entries[5], null, 2.6, "#FFFFFF", 0);
    }

    @Test
    public void testValueColors0Class() throws Exception {
        // two bands, three classification each
        ColorMap cm = getValueColors(0, "Class");

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(3, entries.length);
        assertColorMapEntry(entries[0], "zero", 0, "#000a64", 1);
        assertColorMapEntry(entries[1], "one", 2, "#641400", 1);
        assertColorMapEntry(entries[2], "two", 4, "#c81e32", 1);
    }

    @Test
    public void testValueColors1Class2() throws Exception {
        // two bands, three classification each
        ColorMap cm = getValueColors(1, "Class2");

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(3, entries.length);
        assertColorMapEntry(entries[0], "one2", 1, "#64140a", 1);
        assertColorMapEntry(entries[1], "three2", 3, "#c80a14", 1);
        assertColorMapEntry(entries[2], "five2", 5, "#3228fa", 1);
    }

    @Test
    public void testValueNoColors() throws Exception {
        // two bands, three classification each
        ColorMap cm = getValueNoColors("data_assessment");
        printStyle(cm);

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(2, entries.length);
        assertColorMapEntry(entries[0], "3", 0, "#4ECDCD", 1);
        assertColorMapEntry(entries[1], "1", 1544412, "#EA1F1F", 1);
    }

    private static void printStyle(ColorMap cm) throws TransformerException {
        if (!GeoServerBaseTestSupport.isQuietTests() && LOGGER.isLoggable(Level.INFO)) {
            SLDTransformer tx = new SLDTransformer();
            tx.setIndentation(2);
            LOGGER.info(tx.transform(cm));
        }
    }

    @Test
    public void testNoRasterAttributeTable() throws Exception {
        PAMDataset dataset = getDataset("norat.xml");
        assertEquals(1, dataset.getPAMRasterBand().size());
        RasterAttributeTable rat = new CoverageRATs(dataset).getRasterAttributeTable(0);
        assertNull(rat);
    }

    @Test
    public void testGdal312Classifications() throws Exception {
        RasterAttributeTable rat = new CoverageRATs(getDataset("gdal312.xml")).getRasterAttributeTable(0);
        assertThat(rat, CoreMatchers.instanceOf(RasterAttributeTable.Recode.class));
        // every generic field but the geometry one
        assertThat(
                rat.getClassifications(),
                containsInAnyOrder(
                        "dataAssessment",
                        "fullSeafloorCoverageAchieved",
                        "surveyDateRange.dateStart",
                        "surveyDateRange.dateEnd",
                        "surveyAuthority",
                        "depthRange.minimumDepth"));
        assertThrows(IllegalArgumentException.class, () -> rat.classify("footprint"));
    }

    @Test
    public void testGdal312GeometryOnlyTable() throws Exception {
        // the only generic field is a geometry, so there is nothing to classify on
        assertNull(new CoverageRATs(getDataset("web/geomonly.tiff.aux.xml")).getRasterAttributeTable(0));
    }

    @Test
    public void testGdal312DateTimeClassification() throws Exception {
        RasterAttributeTable rat = new CoverageRATs(getDataset("gdal312.xml")).getRasterAttributeTable(0);
        ColorMap cm = getColorMap(rat, "surveyDateRange.dateStart", 0);
        printStyle(cm);

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(4, entries.length);
        // quantities are the survey ids, the pixel values, labels are the dates as GDAL wrote them
        assertColorMapEntry(entries[0], "2024-03-01T00:00:00.000+00:00", 54602, "#57208E", 1);
        assertColorMapEntry(entries[1], "2024-02-29T23:00:00.000-05:00", 54603, "#EA1F1F", 1);
        assertColorMapEntry(entries[2], "2025-01-02T23:59:59.000+01:15", 61001, "#1EA7A7", 1);
        // the row where only the survey id is set: GDAL writes the date as an empty element
        assertColorMapEntry(entries[3], "", 61004, "#8DCD4E", 1);
    }

    @Test
    public void testGdal312BooleanClassification() throws Exception {
        RasterAttributeTable rat = new CoverageRATs(getDataset("gdal312.xml")).getRasterAttributeTable(0);
        ColorMap cm = getColorMap(rat, "fullSeafloorCoverageAchieved", 0);
        printStyle(cm);

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(4, entries.length);
        // two values only, so the two false rows share a color
        assertColorMapEntry(entries[0], "true", 54602, "#4ECDCD", 1);
        assertColorMapEntry(entries[1], "false", 54603, "#EA1F1F", 1);
        assertColorMapEntry(entries[2], "true", 61001, "#4ECDCD", 1);
        assertColorMapEntry(entries[3], "false", 61004, "#EA1F1F", 1);
    }

    private RasterAttributeTable valueTable(int rowCount, boolean withColors) throws IOException {
        File file = temp.newFile();
        Files.writeString(file.toPath(), valueTableXml(rowCount, withColors));
        return new CoverageRATs(pamParser.parsePAM(file)).getRasterAttributeTable(0);
    }

    /**
     * Builds a PAM dataset with one row per pixel value i, from 0 to rowCount - 1. The "name" column holds "c" + i, so
     * each row is a class of its own. With colors, the red, green and blue columns hold the three bytes of i, so each
     * row also has a color of its own.
     */
    public static String valueTableXml(int rowCount, boolean withColors) {
        StringBuilder xml = new StringBuilder("<PAMDataset><PAMRasterBand band=\"1\"><GDALRasterAttributeTable>");
        xml.append(field(0, "value", FieldType.Integer, FieldUsage.MinMax));
        xml.append(field(1, "name", FieldType.String, FieldUsage.Name));
        if (withColors) {
            xml.append(field(2, "red", FieldType.Integer, FieldUsage.Red));
            xml.append(field(3, "green", FieldType.Integer, FieldUsage.Green));
            xml.append(field(4, "blue", FieldType.Integer, FieldUsage.Blue));
        }
        for (int i = 0; i < rowCount; i++) {
            String colors =
                    withColors ? "<F>%d</F><F>%d</F><F>%d</F>".formatted(i >> 16 & 0xFF, i >> 8 & 0xFF, i & 0xFF) : "";
            xml.append("<Row index=\"%d\"><F>%d</F><F>c%d</F>%s</Row>".formatted(i, i, i, colors));
        }
        xml.append("</GDALRasterAttributeTable></PAMRasterBand></PAMDataset>");
        return xml.toString();
    }

    /** A field definition. The PAM file stores type and usage as GDAL codes, which the enum order follows. */
    private static String field(int index, String name, FieldType type, FieldUsage usage) {
        return "<FieldDefn index=\"%d\"><Name>%s</Name><Type>%d</Type><Usage>%d</Usage></FieldDefn>"
                .formatted(index, name, type.ordinal(), usage.ordinal());
    }

    @Test
    public void testReuseColorsAboveLimit() throws Exception {
        int classCount = RasterAttributeTable.MAX_EXTENDED_COLORS + 1;
        RasterAttributeTable rat = valueTable(classCount, false);
        ColorMap cm = getColorMap(rat, "name", 0);

        assertEquals(ColorMap.TYPE_VALUES, cm.getType());
        assertTrue(cm.getExtendedColors());
        ColorMapEntry[] entries = cm.getColorMapEntries();
        assertEquals(classCount, entries.length);
        for (int i = 0; i < classCount; i++) {
            assertEquals("c" + i, entries[i].getLabel());
        }
        Color[] colors = colors(cm);
        assertThat(Arrays.stream(colors).distinct().count(), lessThanOrEqualTo((long)
                RasterAttributeTable.MAX_EXTENDED_COLORS));
        // colors go to the classes in label order, the class past the limit takes the first color again
        List<String> labels =
                Arrays.stream(entries).map(e -> e.getLabel()).sorted().toList();
        int firstIdx = Integer.parseInt(labels.get(0).substring(1));
        int reusedIdx = Integer.parseInt(
                labels.get(RasterAttributeTable.MAX_EXTENDED_COLORS).substring(1));
        assertEquals(colors[firstIdx], colors[reusedIdx]);
        // same table, same style
        assertArrayEquals(colors, colors(getColorMap(rat, "name", 0)));
    }

    @Test
    public void testTableColorsAboveLimit() throws Exception {
        RasterAttributeTable rat = valueTable(TOO_MANY_COLORS, true);

        TooManyColorsException e = assertThrows(TooManyColorsException.class, () -> rat.classify("name"));
        assertEquals(
                "Cannot use the colors of the raster attribute table for column name: it has 65535 distinct colors,"
                        + " more than the 65534 a color map can carry",
                e.getMessage());
    }

    private static Color[] colors(ColorMap cm) {
        return Arrays.stream(cm.getColorMapEntries())
                .map(e -> e.getColor().evaluate(null, Color.class))
                .toArray(Color[]::new);
    }
}
