/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.Map;
import org.geoserver.platform.GeoServerExtensions;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.DataStoreFactorySpi;

/**
 * Creates granule stores over the PgSTAC database of the service settings, so they take no connection parameters; the
 * granules ignore the access rules and the workspaces of the collections, the layer security of GeoServer applies.
 */
public class PgStacGranuleDataStoreFactory implements DataStoreFactorySpi {

    /** Value of the {@link #DBTYPE} parameter. */
    public static final String TYPE = "pgstac-granules";

    /** The only parameter, telling this store apart from the others. */
    public static final Param DBTYPE = new Param("dbtype", String.class, "Type", true, TYPE);

    @Override
    public DataStore createDataStore(Map<String, ?> params) {
        // the same granules for every user, so that the tile caches and the cached mosaic state hold for all
        return new PgStacGranuleDataStore(GeoServerExtensions.bean(DefaultPgStacFacade.class));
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
        return "The items of the PgSTAC collections as image mosaic granules";
    }

    @Override
    public Param[] getParametersInfo() {
        return new Param[] {DBTYPE};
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
