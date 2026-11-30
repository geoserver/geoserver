/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rest.catalog;

import org.geoserver.data.test.SystemTestData;

/**
 * Runs the access checks of {@link SecuredControllerAccessTest} on an empty data directory. The parent class starts
 * from the security directory of the test data, unpacked from {@code security.zip}. Here GeoServer creates the security
 * configuration from scratch.
 */
public class SecuredControllerEmptyDataDirAccessTest extends SecuredControllerAccessTest {

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        // skip the security directory of the test data: GeoServer creates the default access rules at startup
    }
}
