/* (c) 2015 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.jdbc;

import java.io.IOException;
import java.util.Map;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.DataStoreFinder;

public class GeoPkgJDBCStatusStoreTest extends AbstractJDBCStatusStoreTest {

    @Override
    protected DataStore createDataStore() throws IOException {
        return DataStoreFinder.getDataStore(
                Map.of("database", "target/wps-store", "dbtype", "geopkg", "read_only", "false"));
    }
}
