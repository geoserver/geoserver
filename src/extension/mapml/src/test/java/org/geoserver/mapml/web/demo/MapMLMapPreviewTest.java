/* (c) 2025 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml.web.demo;

import static org.geoserver.mapml.MapMLConstants.MAPML_CONTENT;
import static org.geoserver.mapml.MapMLConstants.MAPML_CONTENT_FO;
import static org.geoserver.mapml.MapMLConstants.MAPML_CREATE_FEATURE_LINKS;
import static org.geoserver.mapml.MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_FEATURES;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_MULTIEXTENTS;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES_REP;
import static org.geoserver.mapml.MapMLConstants.MAPML_VIEWER;
import static org.geoserver.mapml.MapMLConstants.MAPML_VIEWER_FO;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import org.apache.wicket.Component;
import org.apache.wicket.MarkupContainer;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.repeater.data.DataView;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.config.GeoServerInfo;
import org.geoserver.config.ServiceInfo;
import org.geoserver.data.test.MockData;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.web.GeoServerWicketTestSupport;
import org.geoserver.web.demo.MapPreviewPage;
import org.geoserver.wms.WMSInfo;
import org.junit.After;
import org.junit.Test;

public class MapMLMapPreviewTest extends GeoServerWicketTestSupport {

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
    }

    @After
    public void tearDown() throws IOException {
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.LINES.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, false);
        li.getResource().getMetadata().put(MAPML_USE_MULTIEXTENTS, false);
        cat.save(li);

        li.getResource().getMetadata().remove(MAPML_VIEWER);
        cat.save(li);
        GeoServerInfo global = getGeoServer().getGlobal();
        global.getSettings().getMetadata().remove(MAPML_VIEWER);
        global.getSettings().getMetadata().remove(MAPML_CONTENT);
        getGeoServer().save(global);

        ServiceInfo serviceInfo = getGeoServer().getService(WMSInfo.class);
        serviceInfo.getMetadata().put(MAPML_MULTILAYER_AS_MULTIEXTENT, false);
        getGeoServer().save(serviceInfo);
    }

    @Test
    public void testUrlFormatDefault() throws Exception {
        assertLink("http://localhost/context/cgf/wms?service=WMS&version=1.1.0&request=GetMap&layers=cgf%3ALines&"
                + "bbox=-97.4903565027649%2C-8.117456282619509E-4%2C-97.4871312635105%2C8.117456282619509E-4&"
                + "width=768&height=384&srs=MapML%3AWGS84&styles=&format=text%2Fhtml%3B%20subtype%3Dmapml&"
                + "format_options="
                + MAPML_MULTILAYER_AS_MULTIEXTENT + "%3Afalse%3B" + MAPML_CREATE_FEATURE_LINKS + "%3Afalse%3B"
                + MAPML_USE_TILES_REP + "%3Afalse%3B" + MAPML_VIEWER_FO + "%3Aleaflet%3B"
                + MAPML_CONTENT_FO + "%3Aremote");
    }

    @Test
    public void testUrlFormatFeature() throws Exception {
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.LINES.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_FEATURES, true);
        cat.save(li);
        assertLink("http://localhost/context/cgf/wms?service=WMS&version=1.1.0&request=GetMap&layers=cgf%3ALines&"
                + "bbox=-97.4903565027649%2C-8.117456282619509E-4%2C-97.4871312635105%2C8.117456282619509E-4&"
                + "width=768&height=384&srs=MapML%3AWGS84&styles=&format=text%2Fhtml%3B%20subtype%3Dmapml&"
                + "format_options="
                + MAPML_MULTILAYER_AS_MULTIEXTENT + "%3Afalse%3B" + MAPML_CREATE_FEATURE_LINKS + "%3Atrue%3B"
                + MAPML_USE_TILES_REP + "%3Afalse%3B" + MAPML_VIEWER_FO + "%3Aleaflet%3B"
                + MAPML_CONTENT_FO + "%3Aremote");
    }

    @Test
    public void testURLFormatMulti() throws Exception {
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.LINES.getLocalPart());
        li.getResource().getMetadata().put(MAPML_USE_MULTIEXTENTS, true);
        cat.save(li);
        assertLink("http://localhost/context/cgf/wms?service=WMS&version=1.1.0&request=GetMap&layers=cgf%3ALines&"
                + "bbox=-97.4903565027649%2C-8.117456282619509E-4%2C-97.4871312635105%2C8.117456282619509E-4&"
                + "width=768&height=384&srs=MapML%3AWGS84&styles=&format=text%2Fhtml%3B%20subtype%3Dmapml&"
                + "format_options="
                + MAPML_MULTILAYER_AS_MULTIEXTENT + "%3Atrue%3B" + MAPML_CREATE_FEATURE_LINKS + "%3Afalse%3B"
                + MAPML_USE_TILES_REP + "%3Afalse%3B" + MAPML_VIEWER_FO + "%3Aleaflet%3B"
                + MAPML_CONTENT_FO + "%3Aremote");
    }

    @Test
    public void testUrlFormatGlobalDefaults() throws Exception {
        GeoServerInfo global = getGeoServer().getGlobal();
        global.getSettings().getMetadata().put(MAPML_VIEWER, "maplibre");
        global.getSettings().getMetadata().put(MAPML_CONTENT, "inline");
        getGeoServer().save(global);
        Catalog cat = getCatalog();
        LayerInfo li = cat.getLayerByName(MockData.LINES.getLocalPart());
        li.getResource().getMetadata().put(MAPML_VIEWER, "openlayers");
        cat.save(li);
        // the layer's viewer, the global content
        assertLink("http://localhost/context/cgf/wms?service=WMS&version=1.1.0&request=GetMap&layers=cgf%3ALines&"
                + "bbox=-97.4903565027649%2C-8.117456282619509E-4%2C-97.4871312635105%2C8.117456282619509E-4&"
                + "width=768&height=384&srs=MapML%3AWGS84&styles=&format=text%2Fhtml%3B%20subtype%3Dmapml&"
                + "format_options="
                + MAPML_MULTILAYER_AS_MULTIEXTENT + "%3Afalse%3B" + MAPML_CREATE_FEATURE_LINKS + "%3Afalse%3B"
                + MAPML_USE_TILES_REP + "%3Afalse%3B" + MAPML_VIEWER_FO + "%3Aopenlayers%3B"
                + MAPML_CONTENT_FO + "%3Ainline");
    }

    private static void assertLink(String link) {
        tester.startPage(MapPreviewPage.class);
        tester.assertRenderedPage(MapPreviewPage.class);

        @SuppressWarnings("unchecked")
        DataView<Component> data = (DataView) tester.getComponentFromLastRenderedPage("table:listContainer:items");
        boolean found = false;
        for (Component datum : data) {
            MarkupContainer c = (MarkupContainer) datum;
            Label l = (Label) c.get("itemProperties:2:component");
            String model = l.getDefaultModelObjectAsString();
            if ("cgf:Lines".equals(model)) {
                Component mapmlLink = c.get("itemProperties:3:component:commonFormat:3:theLink");
                assertEquals(link, mapmlLink.getDefaultModelObject().toString());
                found = true;
            }
        }
        assertTrue("cgf:Lines must be in the preview table", found);
    }
}
