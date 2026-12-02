/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.stac;

import static org.geoserver.pgstac.stac.WebMapLinks.EXTENSION;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;

import com.jayway.jsonpath.DocumentContext;
import java.util.List;
import javax.xml.namespace.QName;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CoverageInfo;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.config.ServiceInfo;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.pgstac.CollectionLayerManager;
import org.geoserver.pgstac.PgStacFacade;
import org.junit.Test;

/** Checks the collections and items link the WMS layers publishing them. */
public class WebMapLinksTest extends PgStacApiTestSupport {

    private static final QName WATTEMP = new QName(SystemTestData.SF_URI, "watertemp", SystemTestData.SF_PREFIX);

    private static final String ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "%s", "collection": "a", "links": [], "assets": {},
             "geometry": {"type": "Point", "coordinates": [10, 20]}, "bbox": [10, 20, 10, 20],
             "properties": %s}
            """;

    private static final String WMS_LINKS = "links[?(@.rel == 'wms')]";

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);
        // an image mosaic standing for the layer of collection a
        Catalog catalog = getCatalog();
        testData.addRasterLayer(WATTEMP, "watertemp.zip", null, null, SystemTestData.class, catalog);
        CoverageInfo coverage = catalog.getCoverageByName(WATTEMP.getPrefix(), WATTEMP.getLocalPart());
        coverage.getMetadata().put(CollectionLayerManager.COLLECTION_KEY, "a");
        catalog.save(coverage);
    }

    @Override
    protected void loadData(PgStacFacade facade) throws Exception {
        facade.createCollection(json(COLLECTION, "a"));
        facade.createCollection(json(COLLECTION, "b"));
        facade.createItem(json(ITEM, "instant", "{\"datetime\": \"2024-01-01T00:00:00Z\"}"));
        facade.createItem(json(ITEM, "millis", "{\"datetime\": \"2024-01-02T10:46:58.993Z\"}"));
        facade.createItem(json(ITEM, "micros", "{\"datetime\": \"2024-01-03T10:24:38.947291Z\"}"));
        String range =
                """
                {"datetime": null, "start_datetime": "2024-02-01T00:00:00Z", "end_datetime": "2024-02-10T00:00:00Z"}
                """;
        facade.createItem(json(ITEM, "range", range));
    }

    @Test
    public void testCollectionLinks() throws Exception {
        DocumentContext a = getAsJSONPath("ogc/stac/v1/collections/a", 200);
        assertThat(a.read(WMS_LINKS + ".href"), contains(ROOT + "sf/wms"));
        assertThat(a.read(WMS_LINKS + "['wms:layers']"), contains(List.of("sf:watertemp")));
        assertThat(a.read("stac_extensions"), hasItem(EXTENSION));

        DocumentContext b = getAsJSONPath("ogc/stac/v1/collections/b", 200);
        assertThat(b.read(WMS_LINKS), empty());
        // a deep scan, as b may have no extensions at all
        assertThat(b.read("$..stac_extensions[*]"), not(hasItem(EXTENSION)));

        DocumentContext page = getAsJSONPath("ogc/stac/v1/collections", 200);
        assertThat(page.read("collections[?(@.id == 'a')]." + WMS_LINKS + ".href"), contains(ROOT + "sf/wms"));
    }

    @Test
    public void testItemLinksCarryTheirTime() throws Exception {
        DocumentContext instant = getAsJSONPath("ogc/stac/v1/collections/a/items/instant", 200);
        assertThat(instant.read(WMS_LINKS + "['wms:dimensions'].TIME"), contains("2024-01-01T00:00:00Z"));

        DocumentContext page = getAsJSONPath("ogc/stac/v1/search?ids=range", 200);
        String time = "2024-02-01T00:00:00Z/2024-02-10T00:00:00Z";
        assertThat(page.read("features[0]." + WMS_LINKS + "['wms:dimensions'].TIME"), contains(time));

        // PgSTAC prints microseconds, a WMS time has milliseconds at most
        DocumentContext millis = getAsJSONPath("ogc/stac/v1/collections/a/items/millis", 200);
        assertThat(millis.read(WMS_LINKS + "['wms:dimensions'].TIME"), contains("2024-01-02T10:46:58.993Z"));
        DocumentContext micros = getAsJSONPath("ogc/stac/v1/collections/a/items/micros", 200);
        String around = "2024-01-03T10:24:38.947Z/2024-01-03T10:24:38.948Z";
        assertThat(micros.read(WMS_LINKS + "['wms:dimensions'].TIME"), contains(around));
    }

    @Test
    public void testNoLinksToHiddenLayers() throws Exception {
        LayerInfo layer = getCatalog().getLayerByName(WATTEMP.getPrefix() + ":" + WATTEMP.getLocalPart());
        layer.setAdvertised(false);
        getCatalog().save(layer);
        try {
            assertThat(getAsJSONPath("ogc/stac/v1/collections/a", 200).read(WMS_LINKS), empty());
        } finally {
            layer.setAdvertised(true);
            getCatalog().save(layer);
        }

        GeoServer gs = getGeoServer();
        ServiceInfo wms = gs.getServiceByName("WMS", ServiceInfo.class);
        wms.setEnabled(false);
        gs.save(wms);
        try {
            assertThat(getAsJSONPath("ogc/stac/v1/collections/a", 200).read(WMS_LINKS), empty());
        } finally {
            wms.setEnabled(true);
            gs.save(wms);
        }
    }
}
