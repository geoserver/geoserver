/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.threadlocals;

import java.util.Map;
import org.geoserver.ows.Dispatcher;
import org.geoserver.ows.Request;

/** Transfers {@link Dispatcher#REQUEST}, as a {@link Request#detach() detached copy} for work that outlives it. */
public class DispatcherRequestThreadLocalTransfer implements ThreadLocalTransfer {

    private static final String KEY = Dispatcher.class.getName() + "#REQUEST";

    @Override
    public void collect(Map<String, Object> storage) {
        storage.put(KEY, Dispatcher.REQUEST.get());
    }

    @Override
    public void collectDetached(Map<String, Object> storage) {
        Request request = Dispatcher.REQUEST.get();
        storage.put(KEY, request == null ? null : request.detach());
    }

    @Override
    public void apply(Map<String, Object> storage) {
        Dispatcher.REQUEST.set((Request) storage.get(KEY));
    }

    @Override
    public void cleanup() {
        Dispatcher.REQUEST.remove();
    }
}
