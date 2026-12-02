---
render_macros: true
---

# REST API

The module adds these resources to the GeoServer [REST API](../../rest/index.md): the service settings, the PgSTAC queryables, the layers of the collections and the recomputation of the collection summaries. All require administrator rights. The full reference is also available in the [REST API documentation]({{ api_url }}?urls.primaryName=PgSTAC%20Community%20Module).

## Service settings

`/geoserver/rest/services/stac/settings` holds the whole service configuration, the one edited in the [service page](configuration.md) and the [security page](security.md#configuring-the-rules).

| Method | Description |
|---|---|
| `GET` | Returns the settings, in XML, JSON or HTML (`settings.xml`, `settings.json`, `settings.html`) |
| `PUT` | Updates the settings, from an XML or JSON body |

The settings are global: the service has no workspace specific settings.

A `PUT` changes only the members present in the body, the others keep their value. For example, this enables the transactions and nothing else:

```
curl -u admin:geoserver -X PUT -H "Content-Type: application/xml" \
  -d "<pgstac><serviceLevel>TRANSACTIONAL</serviceLevel></pgstac>" \
  http://localhost:8080/geoserver/rest/services/stac/settings
```

The main members are:

| Member | Description |
|---|---|
| `enabled`, `title`, `abstrct` | The common service settings |
| `maxFeatures`, `defaultPageSize`, `skipNumberMatched` | Paging, see [Paging](configuration.md#paging) |
| `useApiHydrate` | Hydration in GeoServer, see [Behaviour](configuration.md#behaviour) |
| `statementTimeout` | Query timeout in seconds, 0 for none, see [Behaviour](configuration.md#behaviour) |
| `serviceLevel` | `DISABLED` or `TRANSACTIONAL` |
| `connectionParameters` | The database connection, as `entry` elements with a `key` attribute: the PostGIS store parameters, or `dbtype` and `jndiReferenceName` for a [JNDI connection](configuration.md#jndi-connection) |
| `collectionAccessRules`, `itemAccessRules` | The access rules, see [Access rules](security.md#access-rules) |

A `PUT` is refused with a `400` error, leaving the settings unchanged, when an access rule filter cannot be applied, when `maxFeatures` or `defaultPageSize` are below 1, or when `statementTimeout` is negative.

The database password, the `passwd` connection parameter, is returned encrypted. It can be sent back as it is, or in plain text, and is stored encrypted either way. In particular, the result of a `GET` can be edited and sent back with a `PUT` without knowing the password.

## Queryables

The queryables are the item properties PgSTAC knows about: each one has a JSON schema definition, published by the `/queryables` resources of the STAC API, and optionally a database index speeding up filters and sorting on it. They are stored in the PgSTAC database, and `/geoserver/rest/services/stac/queryables` allows to manage them without database access.

| Method | Path | Description |
|---|---|---|
| `GET` | `/queryables` | Lists all the queryables |
| `GET` | `/queryables/{name}` | Lists the entries of one property, `404` when it has none |
| `PUT` | `/queryables/{name}` | Creates or replaces the entry of a property for a set of collections |
| `DELETE` | `/queryables/{name}` | Removes the entry of a property for a set of collections |

The entries use the PgSTAC column names:

| Member | Description |
|---|---|
| `name` | The property name, for example `eo:cloud_cover` |
| `collection_ids` | The collections the entry applies to, missing or `null` for all of them |
| `definition` | The JSON schema of the property, for example `{"type": "number"}` |
| `property_wrapper` | The PgSTAC function converting the stored value, for example `to_float` or `to_int`; text when missing |
| `property_index_type` | The index to create on the property, for example `BTREE`; no index when missing |
| `property_path` | The keys under which the value is read in the item, when not those of the name |

A property can have several entries, one per set of collections. For example, this registers `eo:cloud_cover` as an indexed number for all the collections:

```
curl -u admin:geoserver -X PUT -H "Content-Type: application/json" \
  -d '{"definition": {"type": "number"}, "property_wrapper": "to_float", "property_index_type": "BTREE"}' \
  http://localhost:8080/geoserver/rest/services/stac/queryables/eo:cloud_cover
```

The name comes from the path, a `name` in the body is ignored. A `PUT` replaces the entry with the same collections, if any.

A `DELETE` removes the entry for exactly the collections given with the `collections` parameter, for example `?collections=sentinel-2-l2a,landsat-c2-l2`, or the one for all collections when the parameter is missing. It returns `404` when no such entry exists.

It is to be noted that PgSTAC creates and drops the indexes itself when the queryables change, which can take a while on large catalogs, and requires the database user to have the `pgstac_ingest` role (see [Installing](installation.md#requirements)).

## Collection layers

`/geoserver/rest/services/stac/collections/{collection}` allows to publish the collections as layers, see [Publishing collections as layers](layers.md) for what a layer is and its members. In case layers were already configured with the OpenSearch for EO module, the payload is the same, so those configurations can be reused as they are (see [Migrating the layers](migration.md#layers)).

| Method | Path | Description |
|---|---|---|
| `GET` | `/layers` | Lists the layers of the collection, with their names and links |
| `POST` | `/layers` | Publishes a new layer, `409` when the collection has a layer with that name |
| `GET` | `/layers/{layer}` | Returns a layer |
| `PUT` | `/layers/{layer}` | Publishes a layer, replacing the one with that name |
| `DELETE` | `/layers/{layer}` | Removes a layer |
| `GET` | `/layer` | Returns the default layer |
| `PUT`, `POST` | `/layer` | Publishes the default layer, replacing the previous default whatever its name |
| `DELETE` | `/layer` | Removes the default layer |

A new layer is answered with `201` and its link in the `Location` header, a replaced one with `200`. A missing collection, layer or default layer gives `404`. For example, this publishes the red, green and blue bands of a collection as its default layer:

```
curl -u admin:geoserver -X PUT -H "Content-Type: application/json" \
  -d '{"workspace": "sentinel", "layer": "s2-rgb", "separateBands": true, "bands": ["B04", "B03", "B02"],
       "heterogeneousCRS": true, "mosaicCRS": "EPSG:3857", "timeRanges": false}' \
  http://localhost:8080/geoserver/rest/services/stac/collections/sentinel-2-l2a/layer
```

In `/layers/{layer}`, the name comes from the path: a body naming another layer is refused with a `400` error. In `/layer`, the body is always published as the default layer.

The first layer of a collection becomes its default one. When the default layer is removed, another layer of the collection takes its place.

The `cogPassword` member is **never returned, nor stored in the database**: GeoServer keeps it only with the layer files, in its data directory. A layer sent without it keeps the password it had, so the result of a `GET` can be edited and sent back with a `PUT`. A layer sent with only a new password gets the password changed, without being created again. The password can be sent in plain text, or encrypted as GeoServer returned it in earlier versions.

## Collection summaries

The `summaries` and `extent` of a collection are stored as they were loaded: PgSTAC updates neither when items are added, unless its `update_collection_extent` setting is enabled for the extent. Keeping them current is the job of the loading process, which can send the updated collection with the items. For collections loaded without them, or gone stale, a `POST` to `/geoserver/rest/services/stac/collections/{collection}/summaries/recompute` computes them again from the items:

- each queryable of the collection with a `number` or `integer` type gets a range summary, `{"minimum": ..., "maximum": ...}`, from the items having the property;
- the spatial and temporal extent are set to those of the items, unless the collection has no items;
- the other summaries, for example lists of values of text properties, are kept as stored.

```
curl -u admin:geoserver -X POST \
  http://localhost:8080/geoserver/rest/services/stac/collections/sentinel-2-l2a/summaries/recompute
```

The response holds the stored `summaries` and `extent`. A missing collection gives `404`. Transactions do not need to be enabled.

It is to be noted that the ranges are read by sorting the items on each property, which is fast with a property index and can be slow on large collections without one. The queryables need a numeric `property_wrapper`, such as `to_float` or `to_int`: without it, PgSTAC sorts the values as text, and the range is wrong, `9` coming after `50`.
