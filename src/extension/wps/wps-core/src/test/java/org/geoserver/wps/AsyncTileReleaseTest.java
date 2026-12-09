/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps;

import static java.awt.image.BufferedImage.TYPE_BYTE_GRAY;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.custommonkey.xmlunit.XMLAssert.assertXpathEvaluatesTo;
import static org.custommonkey.xmlunit.XMLAssert.assertXpathExists;
import static org.hamcrest.Matchers.equalTo;

import java.awt.image.BufferedImage;
import java.awt.image.RenderedImage;
import java.util.concurrent.CountDownLatch;
import org.geoserver.jai.GeoServerTileCache;
import org.geoserver.platform.GeoServerExtensions;
import org.geotools.image.ImageWorker;
import org.geotools.process.ProcessFactory;
import org.geotools.process.Processors;
import org.geotools.process.factory.AnnotatedBeanProcessFactory;
import org.geotools.process.factory.DescribeProcess;
import org.geotools.process.factory.DescribeResult;
import org.geotools.util.SimpleInternationalString;
import org.junit.AfterClass;
import org.junit.Test;
import org.w3c.dom.Document;

public class AsyncTileReleaseTest extends WPSTestSupport {

    private static final ProcessFactory FACTORY =
            new AnnotatedBeanProcessFactory(new SimpleInternationalString("Tile process"), "gs", TileProcess.class);

    /** Runs the tile process asynchronously. */
    private static final String EXECUTE =
            """
            <wps:Execute service="WPS" version="1.0.0" xmlns:wps="http://www.opengis.net/wps/1.0.0"
                xmlns:ows="http://www.opengis.net/ows/1.1">
              <ows:Identifier>gs:Tile</ows:Identifier>
              <wps:DataInputs/>
              <wps:ResponseForm>
                <wps:ResponseDocument storeExecuteResponse="true" status="true"/>
              </wps:ResponseForm>
            </wps:Execute>
            """;

    /** Holds the process until the Execute request has ended. */
    private static final CountDownLatch EXECUTE_ENDED = new CountDownLatch(1);

    static {
        Processors.addProcessFactory(FACTORY);
    }

    @AfterClass
    public static void removeProcess() {
        Processors.removeProcessFactory(FACTORY);
    }

    /** Computes one tile of an image, and returns the number of tiles in the tile cache. */
    @DescribeProcess(title = "Tile", description = "Computes one tile of an image")
    public static class TileProcess {

        @DescribeResult(name = "result", description = "Number of tiles in the tile cache")
        public Long execute() throws InterruptedException {
            EXECUTE_ENDED.await(60, SECONDS);
            RenderedImage image = new ImageWorker(new BufferedImage(16, 16, TYPE_BYTE_GRAY))
                    .invert()
                    .getRenderedImage();
            image.getTile(0, 0);
            return GeoServerExtensions.bean(GeoServerTileCache.class).getCacheTileCount();
        }
    }

    /** The tiles computed by an asynchronous execution leave the tile cache once the execution ends. */
    @Test
    public void testAsyncReleasesTiles() throws Exception {
        GeoServerTileCache tileCache = GeoServerExtensions.bean(GeoServerTileCache.class);
        tileCache.flush();

        Document dom;
        try {
            dom = postAsDOM("wps", EXECUTE);
        } finally {
            EXECUTE_ENDED.countDown();
        }
        assertXpathExists("//wps:ProcessAccepted", dom);
        String statusLocation = xp.evaluate("//wps:ExecuteResponse/@statusLocation", dom);
        dom = waitForProcessEnd(statusLocation.substring(statusLocation.indexOf('?') - 3), 60);
        assertXpathEvaluatesTo("1", "//wps:Output/wps:Data/wps:LiteralData", dom);

        // the execution releases its tiles after it reports success
        await().atMost(10, SECONDS).until(tileCache::getCacheTileCount, equalTo(0L));
    }
}
