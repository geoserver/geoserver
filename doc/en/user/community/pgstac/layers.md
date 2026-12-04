# Publishing collections as layers

A collection can be published as one or more GeoServer raster layers, each an image mosaic whose granules are the items of the collection. The layers are served by WMS, WCS and WMTS as any other layer, with a time dimension built from the item dates. In particular, new items show up in the WMS and WCS responses as soon as they are added to PgSTAC, with no harvesting step, while cached tiles need a refresh (see [Tile caching](#tile-caching)).

Layers are configured with the [REST API](rest.md#collection-layers). The payload is the same as the OpenSearch for EO layer one, in case layers configured with that module are to be reused.

## How the items are read

Each item is a granule of the mosaic, read from a single file:

- an asset with the `data` role, or any asset when none has that role;
- the file is the `_geoserver.location` member of the asset when present, otherwise its `href`.

`_geoserver.location` allows to read the granules from a path that differs from the published link, for example a local copy of a file the `href` points to over HTTP. Like the other `_geoserver` members, it is never returned to clients (see [GeoServer metadata](api.md#geoserver-metadata)).

It is to be noted that PgSTAC does not keep the order of the assets of an item: **with more than one `data` asset, the one read cannot be told from the item**. To read a given asset, publish it as a layer with separate bands naming that asset, as in `"separateBands": true, "bands": ["visual"]`, which reads all the bands of the `visual` file.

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

A band can also pick one band of a multi-band file, as in `TCI[0]` for the first band of the `TCI` asset.

## Layer configuration

| Member | Description |
|---|---|
| `workspace` | The workspace the layer is published in, it must exist |
| `layer` | The layer name, unique within the collection and within the workspace stores |
| `defaultLayer` | Whether this is the default layer of the collection; a collection with layers always has one |
| `separateBands` | Whether each band is a file of its own |
| `bands` | The bands of the layer, in order; required with separate bands |
| `browseBands` | The bands shown by the default style, one (gray) or three (RGB), when not the layer bands |
| `bandAssetKeys` | The asset key of each band, when not the band name, for example `{"B04": "red"}` |
| `heterogeneousCRS` | Whether the granules come in different coordinate reference systems |
| `mosaicCRS` | The coordinate reference system the layer is published in, for example `EPSG:3857` |
| `timeRanges` | Whether the time dimension uses the start and end of the items, instead of their single date |
| `cog` | Whether the granules are Cloud Optimized GeoTIFFs read remotely |
| `cogUser`, `cogPassword` | The credentials for reading the remote files, when needed |
| `cogRangeReader` | The class reading the remote byte ranges, when not the default HTTP one |

The coordinate reference system of the layer depends on the `heterogeneousCRS` and `mosaicCRS` members:

- with neither, the layer takes the coordinate reference system of the granules, which must then all share it, for example a collection in a single UTM zone;
- with `heterogeneousCRS`, the granules are mosaicked in `mosaicCRS`, WGS84 by default, each one read in its own coordinate reference system: **the items must then carry it in `proj:code`, or `proj:epsg`**, from the projection extension. Items without it are shown only when in `mosaicCRS`, the others are skipped, and the publish logs a warning when the item it is set up from has none;
- with a `mosaicCRS` other than WGS84, the granules are mosaicked as with `heterogeneousCRS`, directly in `mosaicCRS`, which is also the native coordinate reference system of the layer. In particular, each granule is read on its own grid, not on one derived from the WGS84 footprints, which would shift it by a fraction of a pixel.

The time dimension is enabled on the item `datetime`, or `start_datetime` for items with a time range, and defaults to the latest date. In particular, a map requested without `TIME` shows only the items of that date, often a small part of a collection whose items cover different areas at different dates: request a `TIME` range to see more of it.

## What gets created

Publishing a layer creates, in its workspace:

- a store named after the layer, holding the image mosaic configuration in the data directory under `data/<workspace>/<layer>`;
- the coverage and the layer;
- when `browseBands` differ from the layer bands, a style named after the layer selecting them;
- the first time, a `pgstac-granules` store reading the items, shared by all the layers of the workspace.

Publishing a layer that exists already replaces it. When only `defaultLayer` changes, the GeoServer layer is left as it is. Otherwise its store, coverage and layer are removed and created again: **the layer leaves the layer groups holding it, a group left empty is removed, and the changes made to the layer in GeoServer, such as title, abstract or extra styles, are lost.** Publish the layer before setting it up further in GeoServer.

A publish fails with a `409` error when the workspace has a store or a layer with that name not created for this layer, or, with `browseBands`, such a style or style file, or a `pgstac-granules` store of another kind, and with `412` or `417` when the collection has no item to set the mosaic up from. The layers of the collection are then left as they were.

Removing a layer removes its store, coverage, layer, generated style and mosaic configuration. A store with the layer name that was not created for the layer, for example one added after the original store was deleted from GeoServer, is left in place with its files. **Deleting a collection with the STAC API removes its layers too.** It is to be noted that a collection deleted directly in the database, for example with the PgSTAC tools, leaves its layers behind: remove them with the REST API first.

The layers depend on what was created in GeoServer, which does not tell PgSTAC about changes made there:

- renaming the workspace breaks its layers: publish them again in the new workspace, which replaces them;
- deleting the `pgstac-granules` store breaks all the layers of the workspace: publishing a layer creates the store again, the other layers work again once GeoServer reloads its configuration;
- the `pgstac-granules` store stays when the last layer of the workspace is removed, and can be deleted.

The map security of these layers does not follow the STAC API access rules, see [Map layers](security.md#map-layers).

## Layer extent

The layer bounds are the spatial extent stored with the collection, read when the layer is published or GeoServer reloads its configuration. **Items added outside those bounds are clipped out of the maps until the layer is published again**, after the collection extent has grown. PgSTAC keeps that extent current only when its `update_collection_extent` setting is enabled; otherwise update it first, for example with the [summaries recomputation](rest.md#collection-summaries).

A collection with no spatial extent gets the whole world as bounds, and one whose extent crosses the antimeridian gets all longitudes.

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
