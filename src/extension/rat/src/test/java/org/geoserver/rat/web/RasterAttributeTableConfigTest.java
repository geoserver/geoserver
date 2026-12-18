/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rat.web;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import javax.xml.namespace.QName;
import org.apache.commons.io.IOUtils;
import org.apache.wicket.model.Model;
import org.apache.wicket.util.tester.FormTester;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.config.GeoServerDataDirectory;
import org.geoserver.data.test.MockTestData;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.platform.resource.Resource;
import org.geoserver.rat.RasterAttributeTableTest;
import org.geoserver.web.ComponentBuilder;
import org.geoserver.web.FormTestPage;
import org.geoserver.web.GeoServerWicketTestSupport;
import org.junit.Before;
import org.junit.Test;

public class RasterAttributeTableConfigTest extends GeoServerWicketTestSupport {

    QName RAT = new QName(MockTestData.CITE_URI, "rat", MockTestData.CITE_PREFIX);
    QName GEOMETRY_ONLY = new QName(MockTestData.CITE_URI, "geomonly", MockTestData.CITE_PREFIX);
    QName TOO_MANY_COLORS = new QName(MockTestData.CITE_URI, "toomanycolors", MockTestData.CITE_PREFIX);

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);

        testData.addRasterLayer(RAT, "rat.tiff", "tiff", null, getClass(), getCatalog());
        copySidecar("rat", "rat.tiff.aux.xml");
        testData.addRasterLayer(GEOMETRY_ONLY, "geomonly.tiff", "tiff", null, getClass(), getCatalog());
        copySidecar("geomonly", "geomonly.tiff.aux.xml");
        addTooManyColorsLayer(testData, TOO_MANY_COLORS, getCatalog(), getDataDirectory());
    }

    /** Adds a layer whose table carries one more color than a color map can have. */
    public static void addTooManyColorsLayer(
            SystemTestData testData, QName name, Catalog catalog, GeoServerDataDirectory dataDirectory)
            throws Exception {
        testData.addRasterLayer(name, "rat.tiff", "tiff", null, RasterAttributeTableConfigTest.class, catalog);
        String xml = RasterAttributeTableTest.valueTableXml(RasterAttributeTableTest.TOO_MANY_COLORS, true);
        try (OutputStream os =
                dataDirectory.get(name.getLocalPart(), "rat.tiff.aux.xml").out()) {
            os.write(xml.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Copies a sidecar next to the coverage, the readers pick it up from there. */
    private void copySidecar(String store, String name) throws Exception {
        Resource aux = getDataDirectory().get(store, name);
        try (InputStream is = getClass().getResourceAsStream(name);
                OutputStream os = aux.out()) {
            IOUtils.copy(is, os);
        }
    }

    @Before
    public void startComponent() {
        FormTestPage page = new FormTestPage((ComponentBuilder) id -> {
            LayerInfo layer = getCatalog().getLayerByName(getLayerId(RAT));
            return new RasterAttributeTableConfig(id, new Model<>(layer));
        });

        tester.startPage(page);
        tester.assertRenderedPage(FormTestPage.class);
        String id = FormTestPage.FORM + ":" + FormTestPage.PANEL;
        tester.assertComponent(id, RasterAttributeTableConfig.class);
        tester.assertVisible(id);
    }

    @Test
    public void testRatPanelRenders() throws Exception {
        // check table is rendered and first entry is correct
        String itemProperties = "form:panel:rat:listContainer:items:1:itemProperties";
        tester.assertModelValue(itemProperties + ":0:component", "1.000000023841858");
        tester.assertModelValue(itemProperties + ":1:component", "1.200000023841858");
        tester.assertModelValue(itemProperties + ":2:component", "green");
    }

    @Test
    public void testGenerateSLD() throws Exception {
        FormTester form = tester.newFormTester("form");
        String styleToolbar = "panel:styleToolbar";
        String styleToolbarFull = "form:" + styleToolbar;
        form.select(styleToolbar + ":bands", 0);
        tester.executeAjaxEvent(styleToolbarFull + ":bands", "change");
        form.select(styleToolbar + ":classifications", 0);
        tester.executeAjaxEvent(styleToolbarFull + ":classifications", "change");
        tester.assertNoErrorMessage();
        String styleName = "rat_b0_test";
        tester.assertModelValue(styleToolbarFull + ":styleName", styleName);
        form.submit(styleToolbar + ":createStyles");
        tester.assertInfoMessages("Created style cite:rat_b0_test");

        // actual style contents checked elsewhere
        StyleInfo style = getCatalog().getStyleByName(styleName);
        assertNotNull(style);
    }

    @Test
    public void testTooManyTableColors() {
        tester.startPage(new FormTestPage((ComponentBuilder) id -> {
            LayerInfo layer = getCatalog().getLayerByName(getLayerId(TOO_MANY_COLORS));
            return new RasterAttributeTableConfig(id, new Model<>(layer));
        }));
        FormTester form = tester.newFormTester("form");
        form.select("panel:styleToolbar:classifications", 0);
        tester.executeAjaxEvent("form:panel:styleToolbar:classifications", "change");
        form.submit("panel:styleToolbar:createStyles");

        tester.assertErrorMessages("Cannot use the colors of the raster attribute table for column name: it has 65535"
                + " distinct colors, more than the 65534 a color map can carry");
        assertNull(getCatalog().getStyleByName("toomanycolors_b0_name"));
    }

    @Test
    public void testGeometryOnlyTableHidesPanel() {
        // the only generic field is a geometry, so there is nothing to classify on and no toolbar
        FormTestPage page = new FormTestPage((ComponentBuilder) id -> {
            LayerInfo layer = getCatalog().getLayerByName(getLayerId(GEOMETRY_ONLY));
            return new RasterAttributeTableConfig(id, new Model<>(layer));
        });
        tester.startPage(page);
        tester.assertRenderedPage(FormTestPage.class);
        tester.assertInvisible(FormTestPage.FORM + ":" + FormTestPage.PANEL);
    }
}
