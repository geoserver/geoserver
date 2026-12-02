/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.stac;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.config.ServiceInfo;
import org.geoserver.ogcapi.APIRequestInfo;
import org.geoserver.ows.URLMangler.URLType;
import org.geoserver.ows.util.ResponseUtils;
import org.geoserver.pgstac.CollectionLayerManager;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Links collections and items to the WMS layers publishing them, as in the STAC web-map-links extension; a user gets
 * links only to the layers they can see.
 *
 * @see <a href="https://github.com/stac-extensions/web-map-links">STAC web-map-links extension</a>
 */
@Component
public class WebMapLinks {

    static final String EXTENSION = "https://stac-extensions.github.io/web-map-links/v1.2.0/schema.json";

    private final Catalog catalog;

    private final GeoServer geoServer;

    /** Links to the layers of the secured {@code catalog}, while the WMS of {@code geoServer} is enabled. */
    public WebMapLinks(@Qualifier("catalog") Catalog catalog, GeoServer geoServer) {
        this.catalog = catalog;
        this.geoServer = geoServer;
    }

    /**
     * The enabled and advertised layers publishing each collection, among the ones the current user can see, left out
     * while the WMS of their workspace is disabled. Meant to be read once per response.
     */
    public Map<String, List<LayerInfo>> layers() {
        Map<String, List<LayerInfo>> layers = CollectionLayerManager.layersByCollection(catalog);
        layers.values().forEach(published -> published.removeIf(l -> !linked(l)));
        // a collection left without layers gets no links, nor the extension
        layers.values().removeIf(List::isEmpty);
        return layers;
    }

    private boolean linked(LayerInfo layer) {
        if (!layer.enabled() || !layer.isAdvertised()) return false;
        // the workspace settings override the global ones; getServices() would answer the request workspace only
        WorkspaceInfo workspace = layer.getResource().getStore().getWorkspace();
        ServiceInfo wms = wms(geoServer.getServices(workspace));
        if (wms == null) wms = wms(geoServer.getServices((WorkspaceInfo) null));
        return wms != null && wms.isEnabled();
    }

    private static ServiceInfo wms(Collection<? extends ServiceInfo> services) {
        // the type, as the name can be changed by the user
        return services.stream()
                .filter(s -> "WMS".equals(s.getType()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Adds a WMS link for each layer publishing the collection, or the collection of the item, the latter restricted to
     * the time of the item; the extension is declared when links are added.
     */
    public void addLinks(ObjectNode node, Map<String, List<LayerInfo>> layers) {
        boolean item = node.path("type").asString("").equals("Feature");
        List<LayerInfo> published =
                layers.get(node.path(item ? "collection" : "id").asString());
        if (published == null) return;
        String time = item ? time(node.path("properties")) : null;
        ArrayNode links = node.withArrayProperty("links");
        for (LayerInfo layer : published) {
            String workspace = layer.getResource().getStore().getWorkspace().getName();
            String href = ResponseUtils.buildURL(
                    APIRequestInfo.get().getBaseURL(), workspace + "/wms", null, URLType.SERVICE);
            ObjectNode link =
                    links.addObject().put("rel", "wms").put("type", "image/png").put("href", href);
            String title = layer.getResource().getTitle();
            link.put("title", title != null ? title : layer.getName());
            link.putArray("wms:layers").add(layer.prefixedName());
            if (time != null) link.putObject("wms:dimensions").put("TIME", time);
        }
        ArrayNode extensions = node.withArrayProperty("stac_extensions");
        if (extensions.valueStream().noneMatch(e -> EXTENSION.equals(e.asString("")))) extensions.add(EXTENSION);
    }

    /** The datetime of the item, else its start and end as an interval; null when the response left them out. */
    private static String time(JsonNode properties) {
        JsonNode datetime = properties.path("datetime");
        if (datetime.isString()) return time(datetime.asString(), datetime.asString());
        JsonNode start = properties.path("start_datetime");
        JsonNode end = properties.path("end_datetime");
        return start.isString() && end.isString() ? time(start.asString(), end.asString()) : null;
    }

    /**
     * The WMS time from {@code start} to {@code end}, widened to whole milliseconds: PgSTAC prints microseconds, which
     * a WMS time does not match, and an instant with sub-millisecond digits becomes a one millisecond interval.
     */
    private static String time(String start, String end) {
        Instant from = Instant.parse(start).truncatedTo(ChronoUnit.MILLIS);
        Instant parsed = Instant.parse(end);
        Instant to = parsed.truncatedTo(ChronoUnit.MILLIS);
        if (to.isBefore(parsed)) to = to.plusMillis(1);
        return from.equals(to) ? from.toString() : from + "/" + to;
    }
}
