# Publishing collections as layers

A collection can be published as one or more GeoServer raster layers, each an image mosaic whose granules are the items of the collection. The layers are served by WMS, WCS and WMTS as any other layer, with a time dimension built from the item dates. In particular, new items show up in the WMS and WCS responses as soon as they are added to PgSTAC, with no harvesting step, while cached tiles need a refresh (see [Tile caching](#tile-caching)).

Layers are configured with the [REST API](rest.md#collection-layers). The payload is the same as the OpenSearch for EO layer one, in case layers configured with that module are to be reused.

## How the items are read

Each item is a granule of the mosaic, read from a single file:

- the asset named in `assetKey`. When the layer names none, the asset with the `data` role of an item of the collection is taken when the layer is published, or its first asset when none has that role, and kept in the layer configuration, as a `GET` shows;
- the file is the `_geoserver.location` member of the asset when present, otherwise its `href`.

Items lacking that asset are left out of the layer.

`_geoserver.location` allows to read the granules from a path that differs from the published link, for example a local copy of a file the `href` points to over HTTP. Like the other `_geoserver` members, it is never returned to clients (see [GeoServer metadata](api.md#geoserver-metadata)).

It is to be noted that PgSTAC does not keep the order of the assets of an item: **with more than one `data` asset, name the one to read in `assetKey`**, for example `"assetKey": "visual"`.

When the bands are stored in separate files, one asset per band, the layer lists them in `bands`. Each band is read from the asset with the band name as key, or the key given in `bandAssetKeys`, and from its `_geoserver.locations.<band>` member when present, otherwise its `href`. Items lacking the asset of a band are left out of that band. **Within a collection, a band name reads the same asset in every layer**: a layer mapping it to another asset fails with a `409` error, so read the other asset under another band name.

For example, an item with these assets gives a layer with `"separateBands": true` and `"bands": ["B04", "B03", "B02"]`:

```json
"assets": {
  "B04": {"href": "https://example.com/S2A_20240101/B04.tif", "roles": ["data"]},
  "B03": {"href": "https://example.com/S2A_20240101/B03.tif", "roles": ["data"]},
  "B02": {"href": "https://example.com/S2A_20240101/B02.tif", "roles": ["data"],
          "_geoserver": {"locations": {"B02": "/data/s2/S2A_20240101/B02.tif"}}}
}
```

## Layer configuration

| Member | Description |
|---|---|
| `workspace` | The workspace the layer is published in, it must exist |
| `layer` | The layer name, unique within the collection and within the workspace stores |
| `defaultLayer` | Whether this is the default layer of the collection; a collection with layers always has one |
| `separateBands` | Whether each band is a file of its own |
| `bands` | The bands of the layer, in order; required with separate bands |
| `browseBands` | The bands shown by the default style, one (gray) or three (RGB), when not the layer bands; a browse band can pick one band of a multi-band file, as in `TCI[0]` for the first band of the `TCI` asset |
| `bandAssetKeys` | The asset key of each band, when not the band name, for example `{"B04": "red"}` |
| `assetKey` | The asset read without separate bands; by default the `data` one, see [How the items are read](#how-the-items-are-read) |
| `heterogeneousCRS` | Whether the granules come in different coordinate reference systems |
| `mosaicCRS` | The coordinate reference system the layer is published in, for example `EPSG:3857` |
| `timeRanges` | Whether the time dimension uses the start and end of the items, instead of their single date |
| `cog` | Whether the granules are Cloud Optimized GeoTIFFs read remotely; it needs the [COG community module](../cog/index.md) installed |
| `cogUser`, `cogPassword` | The credentials for reading the remote files, when needed |
| `cogRangeReader` | The class reading the remote byte ranges, when not the default HTTP one |

The coordinate reference system of the layer depends on the `heterogeneousCRS` and `mosaicCRS` members:

- with neither, the layer takes the coordinate reference system of the granules, which must then all share it, for example a collection in a single UTM zone;
- with `heterogeneousCRS`, the granules are mosaicked in `mosaicCRS`, WGS84 by default, each one read in its own coordinate reference system: **the items should carry it in `proj:code`, or `proj:epsg`**, from the projection extension. Items without it are still drawn, the coordinate reference system being read from the file, but they are left out of the coordinate reference systems the layer reports, and of the bounds computed for each of them;
- with a `mosaicCRS` other than WGS84, the granules are mosaicked as with `heterogeneousCRS`, directly in `mosaicCRS`, which is also the native coordinate reference system of the layer. In particular, each granule is read on its own grid, not on one derived from the WGS84 footprints, which would shift it by a fraction of a pixel.

The time dimension is enabled on the item `datetime`, or `start_datetime` for items with a time range, and defaults to the latest date. In particular, a map requested without `TIME` shows only the items of that date, often a small part of a collection whose items cover different areas at different dates: request a `TIME` range to see more of it.

It is to be noted that WMS and WCS handle dates with **millisecond precision**, while PgSTAC keeps microseconds. An item whose date has more digits, such as `2021-12-31T10:24:38.947291Z`, does not match the `TIME` of its own date, which GeoServer reads as `2021-12-31T10:24:38.947Z`, so it is missing from the maps at that date, the default one and the `wms:dimensions` links included. A `TIME` range around the date shows it. The STAC API searches are not affected.

## What gets created

Publishing a layer creates, in its workspace:

- a store named after the layer, holding the image mosaic configuration in the data directory under `data/<workspace>/<layer>`;
- the coverage and the layer;
- when `browseBands` differ from the layer bands, a style named after the layer selecting them.

The mosaics read the items through a store built into the module, which is not part of the GeoServer configuration: it cannot be renamed, deleted or published as a vector layer.

Publishing a layer that exists already replaces it. When only `defaultLayer` or `cogPassword` change, the GeoServer layer is left as it is, with its bounds updated to the extent of the items. Otherwise its store, coverage and layer are removed and created again: **the layer leaves the layer groups holding it, a group left empty is removed, and the changes made to the layer in GeoServer, such as title, abstract or extra styles, are lost.** Publish the layer before setting it up further in GeoServer.

A publish fails with a `409` error when the workspace has a store or a layer with that name not created for this layer, or, with `browseBands`, such a style or style file, and with `412` or `417` when the collection has no item to set the mosaic up from. The layers of the collection are then left as they were.

Removing a layer removes its store, coverage, layer, generated style and mosaic configuration. A store with the layer name that was not created for the layer, for example one added after the original store was deleted from GeoServer, is left in place with its files. **Deleting a collection with the STAC API removes its layers too.** It is to be noted that a collection deleted directly in the database, for example with the PgSTAC tools, leaves its layers behind: remove them with the REST API first.

The layers depend on what was created in GeoServer, which does not tell PgSTAC about changes made there. In particular, **renaming the workspace breaks its layers**: publish them again in the new workspace, which replaces them.

The map security of these layers does not follow the STAC API access rules, see [Map layers](security.md#map-layers).

## Layer extent

The layer bounds are the extent of the item footprints, computed in the database when the layer is published or GeoServer reloads its configuration. **Items added outside those bounds are clipped out of the maps until the layer is published again**, also with the same configuration. It is to be noted that the extent is computed over all the items of the collection, which takes longer as the collection grows.

## Tile caching

The layers get a tile layer as any other GeoServer layer, when GeoWebCache is set to create them for new layers. **Tiles already cached do not change when items are added to PgSTAC**, so WMTS and the other tile services keep returning the old images. In particular, tiles requested without `TIME` show the latest date at the time they were cached. To keep the tiles current:

- set **Expire server cache after n seconds** of the tile layer to how often items are added;
- or [truncate](../../geowebcache/rest/seed.md#truncating) the tile layer after each ingestion;
- in both cases, add a `TIME` [parameter filter](../../geowebcache/webadmin/layers.md#parameter-filters) to cache each date apart.

Publishing a layer again, other than for `defaultLayer` alone, removes its cached tiles.

## Links to the layers

Collections and items published as layers link to them, as in the STAC [web-map-links](https://github.com/stac-extensions/web-map-links) extension:

```json
{
  "rel": "wms",
  "type": "image/png",
  "href": "http://localhost:8080/geoserver/sentinel/wms",
  "title": "Sentinel-2 true color",
  "wms:layers": ["sentinel:s2-rgb"],
  "wms:dimensions": {"TIME": "2024-01-01T10:30:00Z"}
}
```

Items carry their own date, or their start and end as an interval, in `wms:dimensions`, so that the link shows the item alone in time. A client gets links only to the enabled and advertised layers it is allowed to see, and none while the WMS is disabled, in the workspace of the layer when it has its own WMS settings, otherwise globally.
