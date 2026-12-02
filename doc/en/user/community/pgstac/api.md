# Using the STAC API

The API follows the [STAC API](https://github.com/radiantearth/stac-api-spec) 1.0 specification. Every resource is available in JSON, and most of them also in HTML, for browsing the catalog with a web browser.

The API answers at a base URL made of the GeoServer URL and the service path, `ogc/stac/v1` unless changed in the [configuration](configuration.md#service-name-and-path):

| Case | Base URL |
|---|---|
| Default | `http://localhost:8080/geoserver/ogc/stac/v1` |
| Path changed, for example while [migrating](migration.md) | `http://localhost:8080/geoserver/ogc/pgstac/v1` |
| Within a [workspace](security.md#workspaces) | `http://localhost:8080/geoserver/<workspace>/ogc/stac/v1` |

The paths in this page are relative to the base URL. Clients do not need to know it beyond the landing page: every response links to the related resources with absolute URLs built on the base URL the request used, so a client following the links keeps working when the path changes, for example at the end of a migration.

## Resources

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Landing page, the root STAC catalog |
| `GET` | `/conformance` | Conformance classes |
| `GET` | `/openapi` | OpenAPI document, in JSON, YAML or HTML |
| `GET` | `/collections` | Collections, paged with `limit` and `offset` |
| `GET` | `/collections/{collectionId}` | One collection |
| `GET` | `/collections/{collectionId}/items` | Items of a collection, with the same parameters as the GET search |
| `GET` | `/collections/{collectionId}/items/{itemId}` | One item |
| `GET`, `POST` | `/search` | Item search across collections |
| `GET` | `/queryables`, `/collections/{collectionId}/queryables` | Properties usable in filters |
| `GET` | `/sortables`, `/collections/{collectionId}/sortables` | Properties advertised for sorting |

The landing page and `/conformance` list the supported conformance classes: STAC core, collections, features and item search, with filtering, sorting and field selection, plus the OGC API Features core, GeoJSON, OpenAPI and HTML classes.

## Searching items

The search accepts the usual STAC parameters, both as `GET` query parameters and in a `POST` JSON body:

- `collections`, `ids`, `bbox`, `intersects`, `datetime` and `limit`;
- `filter`, `filter-lang` and `filter-crs`, for CQL2 filtering;
- `sortby`, for example `sortby=-properties.datetime`;
- `fields`, to include or exclude members of the returned items, for example `fields=-assets` to leave out the assets, or `fields=id,properties.datetime` to return only these members.

For example:

```
/search?collections=sentinel-2-l2a&bbox=10,45,12,46&datetime=2024-06-01T00:00:00Z/..&filter=eo:cloud_cover<10
```

The results are returned a page at a time, following the `next` and `prev` links. The page size is the requested `limit`, capped by the configured maximum, or the default page size when no `limit` is given (see [Paging](configuration.md#paging)). Each page reports `numberMatched`, the total number of matching items, unless counting is disabled in the configuration.

A `bbox` crossing the antimeridian, with the west longitude larger than the east one, is supported.

### Filtering

Filters can be written in CQL2 text (`filter-lang=cql2-text`, the default for `GET`) or CQL2 JSON (`filter-lang=cql2-json`, the default for `POST`). The filters run in PgSTAC, so the supported language is the one PgSTAC supports: comparisons, `LIKE`, `IN`, `BETWEEN`, `IS NULL`, spatial, temporal and array operators, combined with `AND`, `OR` and `NOT`.

It is to be noted that:

- Functions, arithmetic and the distance operators `DWITHIN` and `BEYOND` are not supported, and are refused with a `400` error. CQL2 has no distance operator, so with `filter-lang=cql2-text` the error reports an unknown function, while with `filter-lang=ecql-text` it names the operator.
- The only `filter-crs` supported is CRS84, longitude first.
- The STAC Query extension (the `query` member) is not supported, `filter` is to be used instead.
- When PgSTAC restricts filtering to the registered queryables, a filter on any other property fails with a `400` error. The queryables are listed at `/queryables`, and can be managed with the [REST API](rest.md#queryables).

### Sorting

The `/sortables` resources list the queryables that can be sorted efficiently. Other properties are accepted in `sortby` as well, but PgSTAC sorts them as text and without an index, which can be slow on large collections.

## Transactions

When transactions are enabled in the [configuration](configuration.md#behaviour), administrators can change the catalog with the STAC transaction requests:

| Method | Path | Description |
|---|---|---|
| `POST` | `/collections` | Creates a collection, `409` when the id is already used |
| `PUT` | `/collections/{collectionId}` | Replaces a collection |
| `DELETE` | `/collections/{collectionId}` | Deletes a collection, with all its items |
| `POST` | `/collections/{collectionId}/items` | Creates an item, `409` when the id is already used |
| `PUT` | `/collections/{collectionId}/items/{itemId}` | Replaces an item |
| `DELETE` | `/collections/{collectionId}/items/{itemId}` | Deletes an item |

Under a workspace URL, the requests on an existing collection or its items answer `404` for a collection not listed in that workspace, see [Transactions](security.md#transactions).

The creation requests answer with `201` and the location of the new resource, and `/conformance` lists the transaction conformance classes for collections and items while transactions are enabled. It is to be noted that the API implements only part of the extension, which also describes the requests below without making them mandatory:

- `PATCH` is not supported: a change requires sending the whole collection or item.
- Items are created one at a time, a `FeatureCollection` body is refused. For bulk loads, use the PgSTAC tools, such as `pypgstac load`.
- The id in the body, and the collection of an item, must match the request path, otherwise the request fails with a `400` error. When missing, they are taken from the path.

Large loads are better done directly in the database, with the PgSTAC tools such as `pypgstac load`.

## GeoServer metadata

Collections and items can carry GeoServer specific information in a `_geoserver` member. GeoServer reads it, but never returns it to clients:

- on a collection, `_geoserver.workspaces` lists the workspaces the collection belongs to (see [Workspaces](security.md#workspaces));
- on an item asset, `_geoserver.location`, and `_geoserver.locations` for separate bands, give the file GeoServer reads when the collection is published as a layer, instead of the `href` (see [Publishing collections as layers](layers.md#how-the-items-are-read)).

When a collection or item is replaced, its stored `_geoserver` members are kept, unless the new content provides its own. In particular, a client reading a collection and sending it back does not lose the workspace assignments it cannot see.

## HTML pages

The landing page, the collections, the items, the searches with `GET`, the queryables and the sortables are also available as HTML. The browser gets them by default, other clients with `f=html` or an `Accept: text/html` header. The item pages show the footprints on a small map, which needs no outside connection.

The pages are generated with FreeMarker templates, which can be overridden by placing a template with the same name in the `templates` folder of the data directory, under the service path: `templates/ogc/stac/v1` by default.

| Template | Page |
|---|---|
| `landingPage.ftl` | Landing page |
| `conformance.ftl` | Conformance classes |
| `collections.ftl` | Collection list |
| `collection.ftl` | One collection |
| `items.ftl` | Items of a collection and `GET` searches |
| `item.ftl` | One item |
| `schema.ftl` | Queryables and sortables |
| `pgstac-header.ftl`, `pgstac-common.ftl`, `footprints.ftl` | Header, shared macros and footprint map, included by the others |

The templates get the same document as the JSON response.

It is to be noted that the folder follows the service path: when the path is changed, for example to `ogc/pgstac/v1` while migrating, the overrides are read from `templates/ogc/pgstac/v1`, and have to be moved when the path changes again (see [Cutover](migration.md#cutover)).
