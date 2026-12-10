/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.geoserver.platform.GeoServerExtensions;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.DataStoreFactorySpi;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Hands the granules of a collection, over the PgSTAC database of the service settings, to the mosaic naming this
 * factory; the granules ignore the access rules and the workspaces of the collections, the layer security of GeoServer
 * applies.
 */
public class PgStacGranuleDataStoreFactory implements DataStoreFactorySpi {

    /** Value of the {@link #DBTYPE} parameter. */
    public static final String TYPE = "pgstac-granules";

    /** Tells this store apart from the others. */
    public static final Param DBTYPE = new Param("dbtype", String.class, "Type", true, TYPE);

    /** The collection the mosaic reads. */
    public static final Param COLLECTION = new Param("collection", String.class, "Collection", true);

    /** The asset a single-file layer reads. */
    public static final Param ASSET_KEY = new Param("assetKey", String.class, "Asset key", false);

    /** The asset key of each band of a separate-band layer, as a JSON object. */
    public static final Param BAND_ASSET_KEYS =
            new Param("bandAssetKeys", String.class, "Asset key of each band", false);

    private static final JsonMapper MAPPER = new JsonMapper();

    // in the order of the layer bands
    private static final TypeReference<LinkedHashMap<String, String>> BANDS = new TypeReference<>() {};

    @Override
    public DataStore createDataStore(Map<String, ?> params) throws IOException {
        String bands = (String) BAND_ASSET_KEYS.lookUp(params);
        Map<String, String> bandAssetKeys;
        try {
            bandAssetKeys = bands == null ? Map.of() : MAPPER.readValue(bands, BANDS);
        } catch (JacksonException e) {
            throw new IOException("Invalid band asset keys " + bands, e);
        }
        PgStacConnectionManager connections = GeoServerExtensions.bean(PgStacConnectionManager.class);
        String collection = (String) COLLECTION.lookUp(params);
        return new PgStacGranuleDataStore(connections, collection, (String) ASSET_KEY.lookUp(params), bandAssetKeys);
    }

    /** The JSON of {@link #BAND_ASSET_KEYS}. */
    public static String toJson(Map<String, String> bandAssetKeys) {
        return MAPPER.writeValueAsString(bandAssetKeys);
    }

    @Override
    public DataStore createNewDataStore(Map<String, ?> params) {
        throw new UnsupportedOperationException("PgSTAC granule stores only read the existing collections");
    }

    @Override
    public String getDisplayName() {
        return "PgSTAC granules";
    }

    @Override
    public String getDescription() {
        return "The items of a PgSTAC collection as image mosaic granules";
    }

    @Override
    public Param[] getParametersInfo() {
        return new Param[] {DBTYPE, COLLECTION, ASSET_KEY, BAND_ASSET_KEYS};
    }

    @Override
    public boolean canProcess(Map<String, ?> params) {
        return TYPE.equals(params.get(DBTYPE.key));
    }

    @Override
    public boolean isAvailable() {
        return true;
    }
}
