/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs.xml;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.eclipse.emf.common.util.URI;
import org.geoserver.wfs.WFSTestSupport;
import org.junit.Test;

/**
 * Tests the schemas returned by {@link WFSURIHandler} for the DescribeFeatureType URLs of this server.
 *
 * <p>{@link WFSURIHandlerTest} mocks GeoServer, and building a schema needs a catalog.
 */
public class WFSURIHandlerSchemaTest extends WFSTestSupport {

    @Test
    public void testVersionDefault() throws Exception {
        String schema = resolve("version=1.1.0");
        assertThat(schema, containsString("schemas/gml/3.1.1/base/gml.xsd"));
    }

    @Test
    public void testGML2OutputFormat() throws Exception {
        String schema = resolve("version=1.1.0&outputFormat=XMLSCHEMA");
        assertThat(schema, containsString("schemas/gml/2.1.2/feature.xsd"));
    }

    @Test
    public void testGML3OutputFormat() throws Exception {
        String schema = resolve("version=2.0.0&outputFormat=text%2Fxml%3B%20subtype%3Dgml%2F3.1.1");
        assertThat(schema, containsString("schemas/gml/3.1.1/base/gml.xsd"));
    }

    @Test
    public void testGML32OutputFormat() throws Exception {
        String schema = resolve("version=1.1.0&outputFormat=application%2Fgml%2Bxml%3B%20version%3D3.2");
        assertThat(schema, containsString("schemas/gml/3.2.1/gml.xsd"));
    }

    /** The schema returned for a DescribeFeatureType URL of this server with the given version and output format. */
    private String resolve(String versionAndOutputFormat) throws IOException {
        URI describeFeatureType = URI.createURI("http://localhost:8080/geoserver/wfs?service=WFS&"
                + versionAndOutputFormat
                + "&request=DescribeFeatureType&typeName=cdf%3AFifteen");
        WFSURIHandler handler = new WFSURIHandler(getGeoServer());
        try (InputStream schema = handler.createInputStream(describeFeatureType, Collections.emptyMap())) {
            return new String(schema.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
