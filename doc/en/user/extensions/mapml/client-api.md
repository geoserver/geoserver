# Client API

## WMS

### GetMap

MapML resources will be available for any published WMS layers by making a GetMap request with the WMS output format to `format=text/mapml`. See [Web Map Service (WMS)](../../services/wms/index.md) for further WMS details, [GetMap](../../services/wms/reference.md#wms_getmap) for GetMap details, and [WMS output formats](../../services/wms/outputformats.md) for output format reference information.

### Multiple layers

By default, each layer/style pair that is requested via the GetMap parameters is composed into a single `<map-extent>...<map-link tref="...">...</map-extent>` structure as exemplified above.

If the FORMAT_OPTIONS parameter of the WMS request is configured with `mapmlusemultiextents:true`, a request for multiple layers or layer groups in MapML format on the Browse Layers page will result in the serialization of a MapML document containing multiple `<map-extent>` elements. Each layer/style pair is represented by a `<map-extent>` element in the response. The `<map-extent>` elements are represented in the client viewer layer control settings as sub-layers, which turn on and off independently of each other, but which are controlled by the parent <map-layer> element's state (checked / unchecked, opacity etc) (right-click or Shift+F10 to obtain context menus):

![](images/mapml_wms_multi_extent.png)
