/* (c) 2019 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.geoserver.mapml.tcrs.Bounds;
import org.geoserver.mapml.tcrs.Point;
import org.springframework.http.MediaType;

/**
 * @author Chris Hodgson
 * @author prushforth
 */
public final class MapMLConstants {

    /** format mime type */
    public static final String MAPML_MIME_TYPE = "text/mapml";

    /** HTML format mime type */
    public static final String MAPML_HTML_MIME_TYPE = "text/html; subtype=mapml";

    /** WMS format_options parameter */
    public static final String MAPML_WMS_MIME_TYPE_OPTION = "mapml-wms-format";

    /** format MediaType */
    public static final MediaType MAPML_MEDIA_TYPE = new MediaType("text", "mapml", StandardCharsets.UTF_8);

    /** Multilayer represented as multi-extent */
    public static final String MAPML_MULTILAYER_AS_MULTIEXTENT = "mapmlusemultiextents";

    /** default value for mapmlusemultiextents if omitted from FORMAT_OPTIONS */
    public static final Boolean MAPML_MULTILAYER_AS_MULTIEXTENT_DEFAULT = Boolean.FALSE;

    public static final String MAPML_CREATE_FEATURE_LINKS = "mapmlusefeatures";

    public static final Boolean MAPML_CREATE_FEATURE_LINKS_DEFAULT = Boolean.FALSE;

    public static final String MAPML_USE_TILES_REP = "mapmlusetiles";

    public static final Boolean MAPML_USE_TILES_REP_DEFAULT = Boolean.FALSE;

    /** format name */
    public static final String FORMAT_NAME = "MAPML";

    /** format name needed to have a parseable format in WFS 1.0.0 capabilities */
    public static final String HTML_FORMAT_NAME = "MAPML-HTML";

    /** MapML format option enabling features */
    public static final String MAPML_FEATURE_FO = "mapmlfeatures";

    /** MapML format option enabling attribute skipping */
    public static final String MAPML_SKIP_ATTRIBUTES_FO = "mapmlskipattributes";

    public static final String MAPML_SKIP_STYLES_FO = "mapmlskipheadstyles";

    /** MapML layer metadata use features */
    public static final String MAPML_USE_FEATURES = "mapml.useFeatures";

    /** MapML layer metadata use tiles */
    public static final String MAPML_USE_TILES = "mapml.useTiles";

    /** MapML layer metadata for use multiextent. only affects the preview link */
    public static final String MAPML_USE_MULTIEXTENTS = "mapml.useMultiExtents";

    /** MapML layer metadata remote client request */
    public static final String MAPML_USE_REMOTE = "mapml.useRemote";

    /** HTML preview format_options key selecting the MapML viewer implementation */
    public static final String MAPML_VIEWER_FO = "mapmlviewer";

    /** HTML preview format_options key selecting remote (src) or inline map-layer content */
    public static final String MAPML_CONTENT_FO = "mapmlcontent";

    /** MapML layer / global metadata for the HTML preview viewer implementation */
    public static final String MAPML_VIEWER = "mapml.viewer";

    /** MapML layer / global metadata for the HTML preview map-layer content mode */
    public static final String MAPML_CONTENT = "mapml.content";

    /** MapML layer resource metadata */
    public static final String RESOURCE_METADATA = "resource.metadata";

    /** LIST FAILED */
    public static final String LIST_FAILED = "Grabbing the attribute list failed";

    /** ATTRIBUTE_LIST_FAILED */
    public static final String ATTRIBUTE_LIST_FAILED = "attributeListingFailed";

    /** FEATURE_CAPTION_TEMPLATE */
    public static final String FEATURE_CAPTION_TEMPLATE = "featureCaptionTemplate";

    /** FEATURE_CAPTION */
    public static final String FEATURE_CAPTION = "mapml.featureCaption";

    /** FEATURE_CAPTION_ATTRIBUTES */
    public static final String FEATURE_CAPTION_ATTRIBUTES = "featurecaptionattributes";

    /** MAPML_PREFIX */
    public static final String MAPML_PREFIX = "mapml.";

    /** DIMENSION */
    public static final String DIMENSION = "dimension";

    /** DEFAULT MIME TYPE */
    public static final String MIME = "mime";

    /** MAPML_DIMENSION */
    public static final String MAPML_DIMENSION = MAPML_PREFIX + DIMENSION;

    /** MAPML_DIMENSION */
    public static final String MAPML_MIME = MAPML_PREFIX + MIME;

    /** USE_TILES */
    public static final String USE_TILES = "useTiles";

    /** REMOTE */
    public static final String USE_REMOTE = "useRemote";

    /** LICENSE_LINK */
    public static final String LICENSE = "licenseLink";

    /** LICENSE_TITLE2 */
    public static final String LICENSE_TITLE2 = "licenseTitle";

    /** USE_FEATURES */
    public static final String USE_FEATURES = "useFeatures";

    /** VIEWER component id */
    public static final String VIEWER = "viewer";

    /** CONTENT component id */
    public static final String CONTENT = "content";

    /** USE_MULTIEXTENTS */
    public static final String USE_MULTIEXTENTS = "useMultiExtents";

    /** LICENSE_TITLE */
    public static final String LICENSE_TITLE = "mapml.licenseTitle";

    /** LICENSE_LINK */
    public static final String LICENSE_LINK = "mapml.licenseLink";

    public static final String DATE_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'";

    public static final String REL_ZOOMIN = "zoomin";
    public static final String REL_ZOOMOUT = "zoomout";
    public static final String REL_NEXT = "next";
    public static final String REL_LICENSE = "license";
    public static final String REL_IMAGE = "image";
    public static final String REL_TILE = "tile";

    public static final List<String> ZOOM_RELS = Arrays.asList(REL_ZOOMIN, REL_ZOOMOUT);
    public static final Bounds DISPLAY_BOUNDS_DESKTOP_LANDSCAPE = new Bounds(new Point(0, 0), new Point(768, 1024));

    public static int PAGESIZE = 100;
}
