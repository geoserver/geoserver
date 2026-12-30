/* (c) 2024 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import static org.apache.commons.text.StringEscapeUtils.escapeHtml4;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.geoserver.mapml.tcrs.Bounds;
import org.geoserver.mapml.tcrs.MapMLProjection;
import org.geoserver.mapml.tcrs.Point;
import org.geoserver.mapml.tcrs.TiledCRS;
import org.geoserver.mapml.tcrs.TiledCRSParams;
import org.geoserver.ows.URLMangler;
import org.geoserver.ows.util.ResponseUtils;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.referencing.CRS;
import org.geotools.referencing.proj.PROJFormattable;
import org.geotools.referencing.proj.PROJFormatter;

/** Class delegated to build an HTML Document embedding a MapML Viewer. */
public class MapMLHTMLOutput {

    private String layerLabel;
    private HttpServletRequest request;
    private MapMLProjection projType;
    private String sourceUrL;
    private int zoom = 0;
    private Double latitude = 0.0;
    private Double longitude = 0.0;
    private ReferencedEnvelope projectedBbox;
    private String templateHeader;
    private MapMLHTMLOptions.Viewer viewer;
    private String inlineLayer;
    private String lang;
    private List<AlternateLayer> alternateLayers;

    /**
     * A remote layer in another language than the document's layer
     *
     * @param label the layer label
     * @param src the URL of its MapML document
     * @param srclang its BCP 47 language tag
     */
    public record AlternateLayer(String label, String src, String srclang) {}

    private MapMLHTMLOutput(HTMLOutputBuilder builder) {
        this.latitude = builder.latitude;
        this.longitude = builder.longitude;
        this.zoom = builder.zoom;
        this.layerLabel = builder.layerLabel;
        this.request = builder.request;
        this.projType = builder.projType;
        this.sourceUrL = builder.sourceUrL;
        this.projectedBbox = builder.projectedBbox;
        this.templateHeader = builder.templateHeader;
        this.viewer = builder.viewer;
        this.inlineLayer = builder.inlineLayer;
        this.lang = builder.lang;
        this.alternateLayers = builder.alternateLayers;
    }

    /** @return the attributes of the HTML document's map-layer */
    public static Map<String, String> layerAttributes(String layerLabel) {
        return layerAttributes(layerLabel, null);
    }

    /**
     * @param lang the BCP 47 language tag of the layer's content, if it has alternates in other languages, else null
     * @return the attributes of the HTML document's inline map-layer
     */
    public static Map<String, String> layerAttributes(String layerLabel, String lang) {
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("label", layerLabel);
        if (lang != null) attributes.put("lang", lang);
        attributes.put("checked", "");
        return attributes;
    }

    public static class HTMLOutputBuilder {
        private String layerLabel;
        private HttpServletRequest request;
        private MapMLProjection projType;
        private String sourceUrL;
        private ReferencedEnvelope projectedBbox;
        private int zoom = 0;
        private Double latitude = 0.0;
        private Double longitude = 0.0;
        private String templateHeader = "";
        private MapMLHTMLOptions.Viewer viewer = MapMLHTMLOptions.Viewer.LEAFLET;
        private String inlineLayer;
        private String lang;
        private List<AlternateLayer> alternateLayers = new ArrayList<>();

        public HTMLOutputBuilder setViewer(MapMLHTMLOptions.Viewer viewer) {
            this.viewer = viewer;
            return this;
        }

        /**
         * @param inlineLayer the map-layer element markup, containing its MapML content, used instead of a map-layer
         *     referring to the source URL
         */
        public HTMLOutputBuilder setInlineLayer(String inlineLayer) {
            this.inlineLayer = inlineLayer;
            return this;
        }

        /**
         * @param lang the BCP 47 language tag of the layer, given when it has alternates in other languages, as its
         *     srclang, or the inline layer's lang
         */
        public HTMLOutputBuilder setLang(String lang) {
            this.lang = lang;
            return this;
        }

        /** Adds a remote layer that is an alternate of the layer in another language */
        public HTMLOutputBuilder addAlternateLayer(AlternateLayer alternateLayer) {
            this.alternateLayers.add(alternateLayer);
            return this;
        }

        public HTMLOutputBuilder setLayerLabel(String layerLabel) {
            this.layerLabel = layerLabel;
            return this;
        }

        public HTMLOutputBuilder setRequest(HttpServletRequest request) {
            this.request = request;
            return this;
        }

        public HTMLOutputBuilder setProjType(MapMLProjection projType) {
            this.projType = projType;
            return this;
        }

        public HTMLOutputBuilder setSourceUrL(String sourceUrL) {
            this.sourceUrL = sourceUrL;
            return this;
        }

        public HTMLOutputBuilder setTemplateHeader(String templateHeader) {
            this.templateHeader = templateHeader;
            return this;
        }

        public HTMLOutputBuilder setProjectedBbox(ReferencedEnvelope projectedBbox) {
            this.projectedBbox = projectedBbox;
            return this;
        }

        public HTMLOutputBuilder setLatitude(Double latitude) {
            this.latitude = latitude;
            return this;
        }

        public HTMLOutputBuilder setLongitude(Double longitude) {
            this.longitude = longitude;
            return this;
        }

        public MapMLHTMLOutput build() {
            return new MapMLHTMLOutput(this);
        }
    }

    public String toHTML() {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html>\n")
                .append("<html>\n")
                .append("<head>\n")
                .append("<title>")
                .append(escapeHtml4(layerLabel))
                .append("</title>\n")
                .append("<meta charset='utf-8'>\n")
                .append("<script type=\"module\"  src=\"")
                .append(buildViewerPath(request, "viewer/widget/" + viewer.getScript()))
                .append("\"></script>\n")
                .append("<style>\n")
                .append("html, body { height: 100%; }\n")
                .append("* { margin: 0; padding: 0; }\n")
                .append(
                        "mapml-viewer:defined { max-width: 100%; width: 100%; height: 100%; border: none; vertical-align: middle }\n")
                .append("mapml-viewer:not(:defined) > * { display: none; }\n")
                .append("map-layer { display: none; }\n")
                .append("</style>\n");
        appendProjectionScript(projType, sb);
        zoom = computeZoom(projType, projectedBbox);
        sb.append("<noscript>\n")
                .append("<style>\n")
                .append("mapml-viewer:not(:defined) > :not(map-layer) { display: initial; }\n")
                .append("</style>\n")
                .append("</noscript>\n")
                .append(templateHeader)
                .append("</head>\n")
                .append("<body>\n")
                .append("<mapml-viewer projection=\"")
                .append(projType.getTiledCRS().getParams().getName())
                .append("\" ")
                .append("zoom=\"")
                .append(zoom)
                .append("\" lat=\"")
                .append(latitude)
                .append("\" ")
                .append("lon=\"")
                .append(longitude)
                .append("\" controls controlslist=\"geolocation\">\n");
        if (inlineLayer != null) {
            sb.append(inlineLayer.strip()).append("\n");
        } else {
            appendRemoteLayer(sb, layerLabel, sourceUrL, lang);
        }
        for (AlternateLayer alternate : alternateLayers) {
            appendRemoteLayer(sb, alternate.label(), alternate.src(), alternate.srclang());
        }
        sb.append("</mapml-viewer>\n");
        appendProjectionText(projType, sb);
        sb.append("</body>\n").append("</html>");
        return sb.toString();
    }

    private static void appendRemoteLayer(StringBuilder sb, String label, String src, String srclang) {
        sb.append("<map-layer label=\"")
                .append(escapeHtml4(label))
                .append("\" ")
                .append("src=\"")
                .append(src)
                .append("\" ");
        if (srclang != null) {
            sb.append("srclang=\"").append(escapeHtml4(srclang)).append("\" ");
        }
        sb.append("checked></map-layer>\n");
    }

    private void appendProjectionScript(MapMLProjection projType, StringBuilder sb) {
        if (!projType.isBuiltIn()) {
            sb.append("<script type=\"module\" src=\"")
                    .append(buildViewerPath(request, "js/custom-projection.js"))
                    .append("\"></script>\n");
        }
    }

    private void appendProjectionText(MapMLProjection projType, StringBuilder sb) {
        if (!projType.isBuiltIn()) {
            sb.append("<textarea id=\"customProjection\" style=\"display: none;\">\n")
                    .append(escapeHtml4(buildDefinition(projType.getTiledCRS(), 10)))
                    .append("</textarea>");
        }
    }

    private String buildDefinition(TiledCRS tiledCRS, int indentChars) {
        TiledCRSParams params = tiledCRS.getParams();
        int tileSize = params.getTILE_SIZE();
        String name = params.getName();
        Point origin = params.getOrigin();
        String indent = " ".repeat(indentChars);
        String originString = String.format(Locale.ENGLISH, "[%.8f, %.8f]", origin.getX(), origin.getY());

        double[] resolutions = params.getResolutions();
        StringBuilder resolutionsString = new StringBuilder("[");
        for (int i = 0; i < resolutions.length; i++) {
            resolutionsString.append(resolutions[i]);
            if (i != resolutions.length - 1) {
                resolutionsString.append(", ");
            }
        }
        resolutionsString.append("]");

        Bounds bounds = params.getBounds();
        String boundsString = String.format(
                Locale.ENGLISH,
                "[[%.8f, %.8f], [%.8f, %.8f]]",
                bounds.getMin().getX(),
                bounds.getMin().getY(),
                bounds.getMax().getX(),
                bounds.getMax().getY());

        CoordinateReferenceSystem crs = tiledCRS.getCRS();
        PROJFormatter formatter = new PROJFormatter();
        String projString = formatter.toPROJ((PROJFormattable) crs);
        StringBuilder sb = new StringBuilder("{\n")
                .append("\"projection\": \"")
                .append(name)
                .append("\",\n")
                .append(indent)
                .append("\"origin\": ")
                .append(originString)
                .append(",\n")
                .append(indent)
                .append("\"resolutions\": ")
                .append(resolutionsString)
                .append(",\n")
                .append(indent)
                .append("\"bounds\": ")
                .append(boundsString)
                .append(",\n")
                .append(indent)
                .append("\"tilesize\": ")
                .append(tileSize)
                .append(",\n")
                .append(indent)
                .append("\"proj4string\" : \"")
                .append(projString)
                .append("\"\n")
                .append("}\n");
        return sb.toString();
    }

    private String buildViewerPath(HttpServletRequest request, String path) {
        String base = ResponseUtils.baseURL(request);
        return ResponseUtils.buildURL(base, "/mapml/" + path, null, URLMangler.URLType.RESOURCE);
    }

    public static int computeZoom(
            MapMLProjection projType, ReferencedEnvelope projectedBbox, double pixelWidth, double pixelHeight) {
        TiledCRS tcrs = projType.getTiledCRS();
        boolean flipAxis =
                CRS.getAxisOrder(projectedBbox.getCoordinateReferenceSystem()).equals(CRS.AxisOrder.NORTH_EAST);
        double minX = flipAxis ? projectedBbox.getMinY() : projectedBbox.getMinX();
        double maxX = flipAxis ? projectedBbox.getMaxY() : projectedBbox.getMaxX();
        double minY = flipAxis ? projectedBbox.getMinX() : projectedBbox.getMinY();
        double maxY = flipAxis ? projectedBbox.getMaxX() : projectedBbox.getMaxY();
        final Bounds pb = new Bounds(new Point(minX, minY), new Point(maxX, maxY));
        // allowing for the data to be displayed at a certain size (WxH) in pixels,
        // figure out the zoom level at which the projected bounds fits into that,
        // in both dimensions
        Bounds displayBounds = new Bounds(new Point(0, 0), new Point(pixelWidth, pixelHeight));
        return tcrs.fitProjectedBoundsToDisplay(pb, displayBounds);
    }

    public static int computeZoom(MapMLProjection projType, ReferencedEnvelope projectedBbox) {
        double width = MapMLConstants.DISPLAY_BOUNDS_DESKTOP_LANDSCAPE.getMax().getX();
        double height = MapMLConstants.DISPLAY_BOUNDS_DESKTOP_LANDSCAPE.getMax().getY();
        return computeZoom(projType, projectedBbox, width, height);
    }
}
