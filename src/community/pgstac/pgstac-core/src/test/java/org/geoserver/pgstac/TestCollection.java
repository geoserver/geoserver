/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServerDataDirectory;
import org.geoserver.data.test.SystemTestData;
import org.geotools.gce.geotiff.GeoTiffReader;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Collections of two monthly items over the {@code tazbm.tiff} test image, and a workspace to publish them in. */
public class TestCollection {

    /** A collection with the given id and bbox, and only the members PgSTAC requires. */
    public static final String COLLECTION =
            """
            {"type": "Collection", "id": "%s", "stac_version": "1.0.0", "description": "test", "license": "proprietary",
             "links": [],
             "extent": {"spatial": {"bbox": [[%s, %s, %s, %s]]},
                        "temporal": {"interval": [["2024-01-01T00:00:00Z", null]]}}}
            """;

    // the whole item read from its _geoserver location, the href being unreachable; each band from the file at its
    // href, the second band under an asset of another name
    private static final String ITEM =
            """
            {"type": "Feature", "stac_version": "1.0.0", "id": "%1$s", "collection": "%8$s", "links": [],
             "geometry": {"type": "Polygon",
                          "coordinates": [[[%3$s, %4$s], [%5$s, %4$s], [%5$s, %6$s], [%3$s, %6$s], [%3$s, %4$s]]]},
             "bbox": [%3$s, %4$s, %5$s, %6$s],
             "properties": {"datetime": "%2$s"},
             "assets": {"data": {"href": "https://example.com/taz.tif", "roles": ["data"],
                                 "_geoserver": {"location": "%7$s"}},
                        "B1": {"href": "%7$s"},
                        "band2": {"href": "%7$s"}}}
            """;

    private static final JsonMapper MAPPER = new JsonMapper();

    /** Creates the collection and its items, the image copied in the data directory by the first call. */
    public static void create(String id, GeoServerDataDirectory dataDirectory, PgStacFacade facade) throws IOException {
        File tiff = dataDirectory.get("granules/tazbm.tiff").file();
        // copied once, the published mosaics may hold it open; file() leaves it empty until then
        if (tiff.length() == 0) {
            try (InputStream in = SystemTestData.class.getResourceAsStream("tazbm.tiff")) {
                Files.copy(in, tiff.toPath(), REPLACE_EXISTING);
            }
        }
        double[] bbox = bbox(tiff);
        facade.createCollection(json(COLLECTION.formatted(id, bbox[0], bbox[1], bbox[2], bbox[3])));
        String path = tiff.getAbsolutePath().replace('\\', '/');
        for (String datetime : new String[] {"2024-01-01T00:00:00Z", "2024-02-01T00:00:00Z"}) {
            String itemId = id + "-" + datetime.substring(0, 7);
            facade.createItem(json(ITEM.formatted(itemId, datetime, bbox[0], bbox[1], bbox[2], bbox[3], path, id)));
        }
    }

    /** Adds a workspace with its namespace, which the published coverages take. */
    public static WorkspaceInfo addWorkspace(Catalog catalog, String name) {
        WorkspaceInfo workspace = catalog.getFactory().createWorkspace();
        workspace.setName(name);
        catalog.add(workspace);
        NamespaceInfo namespace = catalog.getFactory().createNamespace();
        namespace.setPrefix(name);
        namespace.setURI("http://www.example.com/" + name);
        catalog.add(namespace);
        return catalog.getWorkspaceByName(name);
    }

    private static double[] bbox(File tiff) throws IOException {
        GeoTiffReader reader = new GeoTiffReader(tiff);
        try {
            double[] lower = reader.getOriginalEnvelope().getLowerCorner().getCoordinate();
            double[] upper = reader.getOriginalEnvelope().getUpperCorner().getCoordinate();
            return new double[] {lower[0], lower[1], upper[0], upper[1]};
        } finally {
            reader.dispose();
        }
    }

    /** Parses a JSON object. */
    public static ObjectNode json(String text) {
        return (ObjectNode) MAPPER.readTree(text);
    }
}
