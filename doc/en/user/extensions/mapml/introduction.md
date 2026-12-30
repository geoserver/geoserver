# Introduction
## The GeoServer MapML extension module 

With the MapML Extension module installed, the GeoServer Browse Layers page is modified to add a MapML link to the Browse Layers page, for each layer or layer group. The MapML link in the Browse Layers table is generated after each change to a Layer or Layer Group, and links to an HTML Web map page that is created based on the settings reflected to the link.  The page must be manually refreshed after settings changes in order for the link parameters to reflect the changes:

![](images/mapml_preview_ui.png)

To view the "raw" WMS GetMap or WMS GetFeatures request URL and response, select the MapML entry from the :

![](images/mapml_wms_format_dropdown.png)

If all goes well, you should see layers stacked on the map and in its layer control.

MapML visualization is implemented by the MapML.js project. The MapML viewer is built into the GeoServer layer and layer group preview facility. You can find out more about MapML.js at the project `website <https://maps4html.org/web-map-doc/>`. Here is a simple, self-contained example of an HTML page that uses the <mapml-viewer> and <map-layer> elements:

```html
<!DOCTYPE html>
<html lang="en">
  <head>
    <meta charset="utf-8" >
    <title>MapML Test Map</title>
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <script type="module" src="http://localhost:8080/geoserver/mapml/viewer/widget/mapml.js"></script>
    <style>
      html, body { height: 100%; }
      * { margin: 0; padding: 0; }
      mapml-viewer:defined { max-width: 100%; width: 100%; height: 100%; }
      mapml-viewer:not(:defined) > * { display: none; } map-layer { display: none; }
    </style>
  </head>
  <body>
    <mapml-viewer projection="osmtile" zoom="2" lat="61.209125" lon="-90.850837" controls>
      <map-layer label="US States" src="http://localhost:8080/geoserver/mapml/topp:states/osmtile?style=population" checked></map-layer>
    </mapml-viewer>
  </body>
</html>
```

To use the OpenLayers or MapLibre implementation instead, load `viewer/widget/mapml-openlayers/mapml.js` or `viewer/widget/mapml-maplibre/mapml.js` (see [MapML Viewer](configuration.md#mapml-viewer)). In the above example, the place-holders `topp:states`, `localhost:8080`, `osmtile`, and `population` would need to be replaced with the appropriate values, and/or the `style` parameter could be removed entirely from the URL if not needed. You may also like to "View Source" on the preview page to see what the markup looks like for any layer. This code can be copied and pasted without harm, and you should try it and see what works and what the limitations are. For further information about MapML, and the Maps for HTML Community Group, please visit <http://maps4html.org>.

In addition, the MapML viewer is also available as output of a WFS GetFeature request. Select the either the `MapML-HTML` (`FORMAT=text/html; subtype=mapml`) for a preview map or the raw WFS `MapML` data (`FORMAT=text/mapml`) link from the dropdown as shown below:

![](images/mapml_wfs_format_dropdown.png)

!!! warning
    Note that the MapML WFS output will automatically set a default max feature limit. Removing that limit can lead to browser memory issues.
