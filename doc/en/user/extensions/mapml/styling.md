# Styling

## Styles

Like any WMS layer or layer group available from GeoServer, a comma-separated list of styles may be supplied in the WMS GetMap `styles` parameter. If no style name is requested, the default style will be used for that layer. For single-layer or single-layer group requests, the set of alternate styles is presented as an option list in the layer preview map's layer control, with the currently requested style indicated.

![](images/mapml_preview_multiple_styles_menu.png)

Note that in order to ensure that the default layer style is properly available to the preview map's option list, make sure that the style is moved to the `Available Styles` list in the `Publishing` tab of the Layer Configuration page. If the style is set to `Default` but not explicitly made `Available`, the style will not be available to MapML. Similarly but a with a slight variation in requirement, for Layer Groups, the 'default' layer group style must be copied and given a name matching `default-style-` plus the layer group name.

## Feature Styling

Basic styling of vector features is supported by the MapML extension. The style is defined in the WMS GetMap request, and the MapML extension will convert the rules and style attributes defined in the SLD into CSS classes and apply those classes to the appropriate features. Note that this conversion is currently limited to basic styling and does not include transformation functions, external graphics, or styling dependent on individual feature attributes (non-static style values). See below for a more detailed compatibility table:

| Symbolizer               | Style Attribute    | Supported |
| ------------------------ | ------------------ | --------- |
| PointSymbolizer          | Opacity            | yes       |
|                          | Default Radius     | yes       |
|                          | Radius             | yes       |
|                          | Rotation           | no        |
|                          | Displacement       | no        |
|                          | Anchor Point       | no        |
|                          | Gap                | no        |
|                          | Initial Gap        | no        |
|                          | Well Known Name    | yes       |
|                          | External Mark      | no        |
|                          | Graphic Fill       | no        |
|                          | Fill Color         | yes       |
|                          | Fill Opacity       | yes       |
|                          | Stroke Color       | yes       |
|                          | Stroke Opacity     | yes       |
|                          | Stroke Width       | yes       |
|                          | Stroke Linecap     | yes       |
|                          | Stroke Dash Array  | yes       |
|                          | Stroke Dash Offset | yes       |
|                          | Stroke Line Join   | no        |
| LineSymbolizer           | Stroke Linecap     | yes       |
|                          | Stroke Dash Array  | yes       |
|                          | Stroke Dash Offset | yes       |
|                          | Stroke Line Join   | no        |
| PolygonSymbolizer        | Displacement       | no        |
|                          | Perpendicular Offs | no        |
|                          | Graphic Fill       | no        |
|                          | Fill Color         | yes       |
|                          | Fill Opacity       | yes       |
|                          | Stroke Color       | yes       |
|                          | Stroke Opacity     | yes       |
|                          | Stroke Width       | yes       |
|                          | Stroke Linecap     | yes       |
|                          | Stroke Dash Array  | yes       |
|                          | Stroke Dash Offset | yes       |
|                          | Stroke Line Join   | no        |
| TextSymbolizer           | ALL                | no        |
| RasterSymbolizer         | ALL                | no        |
| Transformation Functions | ALL                | no        |
| Zoom Denominators        | ALL                | yes       |
