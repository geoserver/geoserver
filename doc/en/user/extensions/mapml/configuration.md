# Configuration

## Global settings

### Server > Global Settings

![](images/mapml_global_menu.png)

The Global settings menu (above) contains a Service Response Settings section (below) which contains the Verbose XML output (pretty print) checkbox. The MapML extension respects or uses this setting when serializing text/mapml (media type) responses. Be aware that caching on both the client and server may prevent this setting from becoming immediately obvious in devtools responses. Refreshing the browser cache can request a new version of the response, but if the response is cached on the server, for example as a vector tile, it may not be possible to obtain a pretty printed version of the data, short of deleting the tile cache, which may be undesirable.

![](images/mapml_global_verbose_output.png)

### Server > MapML Settings

![](images/mapml_settings_menu.png)

#### TiledCRS

MapML supports four built-in TiledCRS:

- MapML:WGS84   (based on CRS:84)
- MapML:OSMTILE (based on EPSG:3857)
- MapML:CBMTILE (based on EPSG:3978)
- MapML:APSTILE (based on EPSG:5936)

In addition, it is possible to create custom TiledCRS based on the available WMTS GridSets. The MapML Settings menu, available in the GeoServer UI in the Server > MapML Settings section (see [MapML Settings](#server-mapml-settings)), provides a selector containing available Gridsets.  The administrator can select Gridsets from the left list that will be converted to TiledCRSs with the "MapML:" prefix when pushed into the right list. The TiledCRS on the right should be available for selection under "`MapML:<Gridset-name>`" when defining a layer or layer group's default CRS, or may be used in WMS and WFS GetMap or GetFeature requests.

![](images/mapml_tcrs_selector.png)

Notes:

- Gridsets containing ":" character in the name won't be listed
- Gridsets with non-numeric levels or without a common prefix won't be listed

### Tile Cache > Tile Cache Settings

![](images/mapml_tile_cache_settings_item.png)

The Tile Cache Settings menu item allows you to set global cachine defaults, including what formats will be cached by default when the "Enable Tile Caching" checkbox is set for an individual layer or layer group.

![](images/mapml_tile_cache_global_settings.png)

The MapML extension enables you to create and cache tiles, including image and text/mapml vector tiles, in a MapML TiledCRS. The following MapML-defined TiledCRS are implemented by the MapML module, and can be used to cache responses for any layer or layer group, making it available via WMTS requests:

![](images/mapml_predefined_gridsets.png)

You can also use a custom TiledCRS to create a tile cache:

- `MapML:<Gridset-name>`

### Tile Cache > Gridsets

![](images/mapml_tile_cache_menu_gridset_item.png)

![](images/mapml_utm_gridset.png)

The UTM14WGS84Quad Gridset shown above has the following definition, which only contains numeric level names, allowing it to be used in the Server > MapML Settings > Gridsets selection to TCRS selector shown below:

![](images/mapml_tcrs_selector.png)

#### MapML FORMAT_OPTIONS keys' global defaults

The Server > MapML Settings page contains controls to set the default values of the MapML HTML preview format's (`text/html; subtype=mapml`) `FORMAT_OPTIONS` keys:

![](images/mapml_settings_format_options_defaults1.png)
FORMAT_OPTIONS, continued:
![](images/mapml_settings_format_options_defaults.png)

| Setting | `FORMAT_OPTIONS` parameter | Values (default first) |
| --- | --- | --- |
| MapML Viewer Default | `mapmlviewer` | `leaflet`, `openlayers`, `maplibre` |
| Content | `mapmlcontent` | `remote`, `inline` |
| Use Tiles | `mapmlusetiles` | `false`, `true` |
| Use Features | `mapmlusefeatures` | `false`, `true` |
| Show `<map-extent>` in layer control | `mapmlusemultiextents` | `false`, `true` |

The global defaults are used:

- as the initial values of the MapML settings of new layers and layer groups (and of existing ones that have none yet), which are stored with the layer or layer group when it is saved;
- by MapML HTML preview requests for more than one layer or layer group (more than one name in `LAYERS`), whose values the request doesn't give;
- by MapML HTML preview requests for a single layer or layer group which has no stored value.

When a MapML HTML preview request (`format=text/html; subtype=mapml`) doesn't give a value for one of the above parameters, or gives an invalid one, the value used is that of the requested layer or layer group, else the global default, else the built-in default.

## Layer / Layer Group Configuration

### Data tab: Coordinate Reference Systems

![](images/mapml_data_crs_panel.png)

Note that the WMS SRS or CRS must be one of the built-in projections supported by MapML or one of the TCRS configured as described above for Tile Caching and Gridsets. The built-in MapML CRS are:

- MapML:WGS84 (or CRS:84)
- MapML:OSMTILE (or EPSG:3857)
- MapML:CBMTILE (or EPSG:3978)
- MapML:APSTILE (or EPSG:5936)

The equivalent EPSG codes are provided for reference, but the MapML names are recommended, as they imply not only a coordinate reference system, but also a tile grid and a set of zoom levels (Tiled CRS), that the MapML client will use when operating in tiled mode. When using tiles, it's also recommended to set up tile caching for the same-named gridsets.

If the native SRS of a layer is not a match for the MapML ones, remember to configure the projection policy to "reproject native to declared". You might have to save and reload the layer configuration in order to re-compute the native bounds correctly.

If the SRS or CRS is not one of the above, the GetMap request will fail with an `InvalidParameterValue` exception. The main "MapML" link in the preview page generates a HTML client able to consume MapML resources. The link is generated so that it always works, if the CRS configured for the layer is not supported, it will automatically fall back on MapML:WGS84.

### Publishing tab: MapML panel

Configuration can be done using the GeoServer administrator GUI. The MapML configuration is accessible in the *MapML Settings* section under the *Publishing* tab of the Layer or Layer Group Configuration page for the layer or layer group being configured. Here is the MapML Settings section, with some example values filled in:

![](images/mapml_config_ui.png)

Next to each setting that corresponds to a `FORMAT_OPTIONS` parameter of the MapML HTML preview (`format=text/html; subtype=mapml`), the panel shows that parameter with the currently selected value, e.g. `mapmlviewer:leaflet`, updated as you change the setting, so that you can use it in your own requests. The values of a new layer or layer group (and those of an existing one that has none yet) start as the defaults set in the global [MapML Settings](#server-mapml-settings), and are stored with the layer or layer group when it is saved.

#### MapML Viewer

The MapML HTML preview page uses one of the [MapML.js](https://github.com/Maps4HTML/MapML.js) implementations of the `<mapml-viewer>` element, which GeoServer serves from `/geoserver/mapml/viewer/widget/`:

| `FORMAT_OPTIONS` value | Implementation | Script |
| --- | --- | --- |
| `mapmlviewer:leaflet` (default) | MapML.js, rendered with Leaflet | `viewer/widget/mapml.js` |
| `mapmlviewer:openlayers` | MapML-OpenLayers, rendered with OpenLayers | `viewer/widget/mapml-openlayers/mapml.js` |
| `mapmlviewer:maplibre` | MapML-MapLibre, rendered with MapLibre GL JS | `viewer/widget/mapml-maplibre/mapml.js` |

The radio button selects the value used by the layer or layer group preview link on the Layer Preview page, and by MapML HTML preview requests for the layer or layer group which don't give it. For example:

    http://localhost:8080/geoserver/topp/wms?service=WMS&version=1.1.0&request=GetMap&layers=topp:states&bbox=-124.73142200000001,24.955967,-66.969849,49.371735&width=768&height=330&srs=MapML:WGS84&styles=&format=text/html;%20subtype=mapml&format_options=mapmlviewer:openlayers

#### Content

The `<map-layer>` element of the MapML HTML preview page can either refer to the layer's MapML (`text/mapml`) document, which the viewer then fetches (`mapmlcontent:remote`, the default), or contain that MapML content itself (`mapmlcontent:inline`):

```html
<!-- mapmlcontent:remote -->
<map-layer label="USA Population" src="http://localhost:8080/geoserver/wms?...&amp;FORMAT=text%2Fmapml&amp;..." checked></map-layer>

<!-- mapmlcontent:inline -->
<map-layer label="USA Population" checked>
  <map-title>USA Population</map-title>
  <map-link rel="self style" title="population" href="..."></map-link>
  <map-extent units="OSMTILE" label="USA Population" checked="checked">
    <map-input name="z" type="zoom" min="0" max="21"></map-input>
    ...
  </map-extent>
</map-layer>
```

The inline content is the same as that of the `text/mapml` document, written for the HTML parser: every element has an end tag, and the document's `<map-base>` and `charset` / `http-equiv` `<map-meta>` elements, which don't apply to a `<map-layer>`, are left out. Selecting another style or projection in the viewer loads the `text/mapml` document it refers to. Inline content is also available for WFS GetFeature requests with `outputFormat=text/html; subtype=mapml`, whose features are then part of the HTML page.

#### License Info

Together these two attributes allow the administrator to define the contents of the `<link rel=license>` element in the MapML header. Here is an example of the resulting XML:

```xml
<link href="https://creativecommons.org/licenses/by/4.0/" rel="license" title="Attribution 4.0 International (CC BY 4.0)"/>
```

The License Title will be included as the value of `title` attribute of the `<link rel=license>` element in the MapML header.

The License Link will be included as the value of `href` attribute of the `<link rel=license>` element in the MapML header, and should be a valid URL referencing the license document.

#### Tile Settings

Using tiles to access the layer can increase the performance of your web map. This is especially true if there is a tile cache mechanism in use between GeoServer and the browser client.

If you check the "Use Tiles" checkbox and save it, the MapML format on the Browse Layers page will use tile-based references to the WMS server. Checking this checkbox sets the `FORMAT_OPTIONS=mapmlusetiles:true` parameter value in the Browse Layers URL, but you can set and use this value in WMS requests for the text/mapml format independently. The `mapmlusetiles`, `mapmlusefeatures` and `mapmlusemultiextents` `FORMAT_OPTIONS` keys can be used together to control the type of requests and responses used in your web map client. For example, if your layer or layer group has a cached tile layer configured, GeoServer will generate tile references (e.g., `<map-link rel="tile" tref="...request=GetTile...">`) instead of WMS GetMap URLs (e.g., `<map-link rel="image" tref="...request=GetMap...">`); if in addition to having a cached tile layer for a layer or layer group you have also enabled caching of the `text/mapml` format, you can use `FORMAT_OPTIONS=mapmlusetiles:true;mapmlusefeatures:true` to obtain and use tiles in MapML format.

#### Client Requests

When configuring a cascaded WMS or WMTS remote layers, a new "Client Requests" setting is available.

![](images/mapml_client_requests.png)

If the "Remote" checkbox is checked, the link templates embedded in MapML will refer to the remote WMS/WMTS. The MapML viewer will directly contact the remote server if certain criteria are met:

- No restricting DataAccessLimit security is associated to the layer (e.g. with GeoFence integration) that will do filtering, clipping or similar operations. In that case, the MapML will point to the local GeoServer so that the param is honored.
- No vendor parameters are used in the incoming request. If vendor parameters are used (e.g., request clipping with geometric mask) the MapML is pointing to the local GeoServer so that the vendor parameter is honored
- The remote Server is supporting the requested CoordinateReferenceSystem for that layer.
- GetTile requests will be sent to the remote server if there is a compatible gridset for that layer (same origin, same CRS, same tile sizes, same levels and same resolutions)

There is currently no `FORMAT_OPTIONS` key to change the Client Requests setting.

#### Vector Settings

MapML supports the serving of vector feature representations of the data. This results in a smoother user navigation experience, smaller bandwidth requirements, and more options for dynamic styling on the client-side.

##### Use Features

If the "Use Features" checkbox is checked, the output MapML on the Browse Layers page will define a feature-based reference to the WMS server. When making WMS request add `mapmlusefeatures:true` to the `FORMAT_OPTIONS` parameter. Otherwise, an image-based reference will be used. Note that when applied to raster data map-tile elements will be generated for the requested coverage area. MapML `<map-extent>` element with a feature link:

```html
<map-extent units="WGS84" label="Manhattan (NY) points of interest" checked="checked">
  <map-input name="z" type="zoom" min="0" max="21"/>
  <map-input name="xmin" type="location" rel="map" position="top-left" axis="longitude" units="gcrs" min="-74.0118315772888" max="-74.00153046439813"/>
  <map-input name="ymin" type="location" rel="map" position="bottom-left" axis="latitude" units="gcrs" min="40.70754683896324" max="40.719885123828675"/>
  <map-input name="xmax" type="location" rel="map" position="top-right" axis="longitude" units="gcrs" min="-74.0118315772888" max="-74.00153046439813"/>
  <map-input name="ymax" type="location" rel="map" position="top-left" axis="latitude" units="gcrs" min="40.70754683896324" max="40.719885123828675"/>
  <map-input name="w" type="width" min="1" max="10000"/>
  <map-input name="h" type="height" min="1" max="10000"/>
  <map-link tref="http://localhost:8080/geoserver/tiger/wms?format_options=mapmlfeatures:true&amp;request=GetMap&amp;crs=MapML:WGS84&amp;bbox={xmin},{ymin},{xmax},{ymax}&amp;format=text/mapml&amp;language=en&amp;version=1.3.0&amp;transparent=true&amp;service=WMS&amp;layers=poi&amp;width={w}&amp;styles=&amp;height={h}" rel="features"/>
</map-extent>
```

When both "Use Tiles" and "Use Features" are set in the `FORMAT_OPTIONS` parameter (`mapmlusefeatures:true;mapmlusetiles:true`), the MapML extension will request tiled maps in `text/mapml` format. The contents of the tiles will be clipped to the requested area, and feature attributes will be skipped, as the MapML client cannot leverage them for the moment.

##### Attributes to `<map-featurecaption>` mapping

**List of attributes** The list allows you to read the names of the layer attributes. Double clicking on one entry of the List of Attributes, will append an *${attribute}* placeholder at the end of the Feature Caption Template String text area.

To cause an attribute to be serialized in MapML vector content as the <featurecaption> element value, you must enter its name as a `${placeholder}` in the text box immediately below the attributes list. You can also add (a small amount of) plain text that will be copied verbatim into the `<featurecaption>` content. `<featurecaption>` is used as the accessible name of features by screen reader software, which will often read out this value without the user having to expand a popup; in other words, it will be used as a visual and audible tooltip when the feature is focused.

For example, for the States layer, you can define a template showing the state name and the number of persons, by following these steps:

1.  Write "State Name:" on the text area
2.  Double click on the *STATE_NAME* attribute from the list of attributes, which will result in appending the *${STATE_NAME}* placeholder to the previous text.
3.  Continue writing ", Persons:" on the text area
4.  Double click on the *PERSONS* attribute from the list of attributes, which will result in appending the *${PERSONS}* placeholder to the previous text.

See the following gif showing the result.

![](images/mapml_feature_caption.gif)

After having saved the configuration, the WFS output will look like this, where on mouseover, you can see the feature caption being set up on top of the defined template:

![](images/mapml_feature_captions_wfs.png)

#### Sub-layer Settings

![](images/mapml_sub_layer_settings.png)

*The sub-layer settings checkbox is shown*

If the `Show <map-extent> in layer control` checkbox is checked (and the configuration is saved), the `mapmlusemultiextents:true` `FORMAT_OPTIONS` key value will be used in the Browse Layers URL, and an individually accessible `<map-extent>` element will be generated for each requested layer. When composing a WMS request independently, include the `mapmlusemultiextents:true` parameter within FORMAT_OPTIONS if desired. The default value (false) is to represent the all layers in the LAYERS list as a single (hidden) `<map-extent>`.

![](images/mapml_wms_multi_extent.png)

*This map uses `FORMAT_OPTIONS=mapmlusefeatures:true;mapmlusemultiextents:true;mapmlusetiles:true`*

#### Dimensions

The selected dimension (if any) is advertised in the mapml as an input with the appropriate value options or ranges, as configured in the *Dimension* tab of the Layer Configuration page. Only dimensions enabled in the *Dimension* tab are available as options.

#### MapML Output Format

The image format that the MapML document embeds in the `format` parameter of its image and tile templated links, can be specified using the `FORMAT_OPTIONS` parameter with a key called `mapml-wms-format`. The default value of this parameter used by the MapML HTML preview can be set using the MapML Output Format in the Layer or Layer Group's MapML Publishing panel, shown below. The value must be a valid WMS (or, for tiles, cached tile layer) format, such as `image/png` or `image/jpeg`. It is not checked when the MapML document is generated, so an invalid value only causes the image requests to fail. The `FORMAT_OPTIONS` key must have a value: a bare `mapml-wms-format` is read as `mapml-wms-format:true`, and an empty `mapml-wms-format:` as an empty format.

![](images/mapml_wms-image-format.png)

Example:

    http://localhost:8080/geoserver/tiger/wms?service=WMS&version=1.1.0&request=GetMap&layers=tiger:giant_polygon&bbox=-180.0,-90.0,180.0,90.0&width=768&height=384&srs=EPSG:4326&styles=&format=text/mapml&format_options=mapml-wms-format:image/jpeg

When given, `mapml-wms-format` applies to every layer in the `LAYERS` list. When it isn't given, the format is taken from the "Default Mime Type" setting of the layer or layer group's MapML settings, which offers the PNG and JPEG formats allowed by the WMS (or, with "Use Tiles" checked, those of the cached tile layer):

- for a single layer or layer group, its own default mime type is used;
- for more than one layer or layer group with `mapmlusemultiextents:true`, the default mime type of the *first* layer or layer group in `LAYERS` is used for every `<map-extent>`;
- for more than one layer or layer group with `mapmlusemultiextents:false`, `image/png` is used;
- if no default mime type is stored, `image/png` is used.

The format used is written as `mapml-wms-format` in the document's self, style and alternate links, so it is kept when the style or projection is changed in the viewer.

Note that `image/jpeg` has no transparency. With `mapmlusemultiextents:true`, each `<map-extent>` is drawn as a separate image, so if the first layer's default mime type is `image/jpeg`, the images of later layers cover those of earlier ones. Use `mapml-wms-format:image/png` in such requests.

### Tile Caching tab

In the Tile Caching tab panel of the Edit Layer or Edit Layer Group page, at the bottom of the page you will see the table of GridSets that are assigned to the layer or layer group.

The values `WGS84` and `OSMTILE` are equivalent to the EPSG:4326 and EPSG:900913 built in GeoWebCache GridSets. However, for the MapML module to recognize these GridSets, you must select and use the MapML names. For new layers or layer groups, or newly created grid subsets for a layer or layer group, the MapML values are selected by default. For existing layers that you wish to enable the use of cached tile references by the MapML service, you will have to select and add those values you wish to support from the dropdown of available GridSets. The set of recognized values for MapML is `WGS84` (equivalent to EPSG:4326), `OSMTILE` (equivalent to EPSG:900913), `CBMTILE` (Canada Base Map) and `APSTILE` (Alaska Polar Stereographic).

The MapML client will normally request image tiles against WMTS, but if configured to use feature output, it will try to use tiles in `text/mapml` format, which should be configured as a cacheable format in order to enable WMTS requests.

![](images/mapml_tile_caching_panel_ui.png)

In order to properly pass the proper multi-extent, tiling, and feature parameters to the tiling WMS requests used to populate the cache, a `FORMAT_OPTIONS` parameter filter (see [Tile Layers](../../geowebcache/webadmin/layers.md)) must be created with appropriate default values and a regular expression that matches the MapML requests.

The Default Value entry should look like this:

    mapmlusemultiextents:true;mapmlusefeatures:false;mapmlusetiles:true

Here is an example regular expression that matches the MapML `FORMAT_OPTIONS` keys in any order:

    (?i)\\b(mapmlusemultiextents|mapmlusefeatures|mapmlusetiles):\\s*(true|false)\\b(?:\\s*;\\s*(?i)\\b(mapmlusemultiextents|mapmlusefeatures|mapmlusetiles):\\s*(true|false)\\b)*(?:\\s*;\\s*(?i)\\b(mapmlusemultiextents|mapmlusefeatures|mapmlusetiles):\\s*(true|false)\\b)*

![](images/mapml_tile_filter.png)

Starting with version 2.26.x of GeoServer, sharding support and related configuration has been removed

### Internationalization (i18n)

GeoServer allows some layer and layer group metadata to be edited and stored in multiple languages, so that a single layer or layer group may serve different end user communities.  Refer to [the standard GeoServer Internationalization documentation](../../configuration/internationalization/index.md) for further information on that subject.

#### MapML Language Alternates

The MapML.js viewers support a type of client-driven content negotiation allowing automatic selection of alternate web resources based on the client's environment. One such supported environment is the language of the user's browser: the client will automatically select from among provided alternate map layers based on the language of the user's browser.

A layer or layer group whose name ends in a hyphen and a BCP 47 language tag, `language[-Script][-REGION]` (e.g. `roads-fr`, `roads-fr-CA`, `roads-zh-Hant`, `roads-es-419`), has as its alternates the layers and layer groups of the same workspace (global layer groups for a global layer group) that are named the same but for their language tag. When the WMS MapML HTML preview is requested for such a layer, by itself, and it has alternates that are enabled and advertised, the page gives its `<map-layer>` that language, and adds a `<map-layer>` for each alternate, with that alternate's language:

```html
<map-layer label="Routes" src="http://localhost:8080/geoserver/wms?LAYERS=roads-fr&amp;..." srclang="fr" checked></map-layer>
<map-layer label="Roads" src="http://localhost:8080/geoserver/wms?LAYERS=topp%3Aroads-en&amp;..." srclang="en" checked></map-layer>
<map-layer label="Routes (Canada)" src="http://localhost:8080/geoserver/wms?LAYERS=topp%3Aroads-fr-CA&amp;..." srclang="fr-CA" checked></map-layer>
```

The viewer then shows only the layer in the language that best suits the browser's. The alternates' `<map-layer>` elements always refer to their `text/mapml` documents, whatever the `mapmlcontent` option; an inline layer gives its language with `lang`. The alternates are requested with their own default style, and with the request's `CQL_FILTER` and `FORMAT_OPTIONS`, so their attributes should have the same names as the layer's if the request filters its features.

A layer without a language tag, e.g. `roads`, is no alternate and has none. A name that ends in something that only looks like a language tag (e.g. `roads-big`, as `big` is an ISO 639-3 language code) is taken to be in that language, when the workspace has other layers so named. Of the ways a name can split into a base name and a language tag, the shortest base name with alternates is used: `roads-fr-CA` is `roads` in `fr-CA` if there is `roads-en`.
