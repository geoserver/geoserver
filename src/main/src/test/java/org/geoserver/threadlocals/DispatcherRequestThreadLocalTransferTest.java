/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.threadlocals;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.geoserver.ows.Dispatcher;
import org.geoserver.ows.Request;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

public class DispatcherRequestThreadLocalTransferTest {

    private final DispatcherRequestThreadLocalTransfer transfer = new DispatcherRequestThreadLocalTransfer();

    private final Map<String, Object> storage = new HashMap<>();

    private MockHttpServletRequest httpRequest;

    private Request request;

    @Before
    public void setupRequest() {
        httpRequest = new MockHttpServletRequest("GET", "/geoserver/wps");
        httpRequest.addHeader("X-Test", "value");
        request = new Request();
        request.setHttpRequest(httpRequest);
        request.setHttpResponse(new MockHttpServletResponse());
        request.setRequest("Execute");
        Dispatcher.REQUEST.set(request);
    }

    @After
    public void clearRequest() {
        Dispatcher.REQUEST.remove();
    }

    /** Applies the collected values on another thread and returns the request that thread sees. */
    private Request applyInOtherThread() throws Exception {
        return CompletableFuture.supplyAsync(() -> {
                    transfer.apply(storage);
                    try {
                        return Dispatcher.REQUEST.get();
                    } finally {
                        transfer.cleanup();
                    }
                })
                .get();
    }

    /** The other thread gets the same request object. */
    @Test
    public void testCollect() throws Exception {
        transfer.collect(storage);

        assertSame(request, applyInOtherThread());
    }

    /** The other thread sees the request as it was when collected, without its HTTP response. */
    @Test
    public void testCollectDetached() throws Exception {
        transfer.collectDetached(storage);

        // the HTTP request changes after the collect, for example when the container reuses it
        httpRequest.removeHeader("X-Test");
        httpRequest.addHeader("X-Test", "another call");

        Request detached = applyInOtherThread();
        assertEquals("Execute", detached.getRequest());
        assertEquals("value", detached.getHttpRequest().getHeader("X-Test"));
        assertNull(detached.getHttpResponse());
    }

    @Test
    public void testCollectDetachedNoRequest() throws Exception {
        Dispatcher.REQUEST.remove();
        transfer.collectDetached(storage);

        assertNull(applyInOtherThread());
    }
}
