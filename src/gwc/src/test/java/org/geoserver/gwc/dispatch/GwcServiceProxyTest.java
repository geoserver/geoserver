/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.gwc.dispatch;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.geoserver.config.GeoServer;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.platform.Service;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geowebcache.GeoWebCacheExtensions;
import org.junit.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;

public class GwcServiceProxyTest extends GeoServerSystemTestSupport {

    @Override
    protected void setUpSpring(List<String> springContextLocations) {
        // the static context left by a previous test in the same JVM would hide the issue
        new GeoWebCacheExtensions().setApplicationContext(null);
        // must be first, bean creation follows the order of the context files
        springContextLocations.add("classpath:/gwc-early-service-lookup.xml");
        super.setUpSpring(springContextLocations);
    }

    @Test
    public void testEarlyServiceLookup() throws Exception {
        String root = getAsDOM("gwc/service/wmts?request=GetCapabilities")
                .getDocumentElement()
                .getLocalName();
        assertEquals("Capabilities", root);
    }

    /** Looks up all the services while the context is starting, like DownloadMapProcess in wps-download. */
    static class EarlyServiceLookup implements ApplicationContextAware {

        EarlyServiceLookup(GeoServer geoServer) {}

        @Override
        public void setApplicationContext(ApplicationContext context) {
            GeoServerExtensions.extensions(Service.class, context);
        }
    }
}
