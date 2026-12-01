/* (c) 2015 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.jdbc;

import java.io.IOException;
import org.geoserver.test.PostGISTestResource;
import org.geotools.api.data.DataStore;
import org.junit.ClassRule;

public class PostgisJDBCStatusStoreTest extends AbstractJDBCStatusStoreTest {

    @ClassRule
    public static final PostGISTestResource postgis = new PostGISTestResource();

    @Override
    protected DataStore createDataStore() throws IOException {
        return postgis.createDataStore();
    }
}
