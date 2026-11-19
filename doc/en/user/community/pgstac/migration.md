# Migrating from OpenSearch for EO

The [OpenSearch for EO](../opensearch-eo/index.md) module also publishes a STAC API, at the same `/geoserver/ogc/stac/v1` path, on top of its own database. This page describes how to move to the PgSTAC module without changing the URLs clients use.

The migration has two phases:

1. **Coexistence**: both modules run in the same GeoServer, the PgSTAC one at a temporary name and path, while the catalog is loaded and checked.
2. **Cutover**: the OpenSearch for EO module is removed, and the PgSTAC one takes over the standard name and path.

The catalog content itself is not converted by GeoServer: the collections and items have to be loaded into PgSTAC as STAC JSON, for example with `pypgstac load`.

## Coexistence

The two modules cannot share the same service name nor the same path: without the overrides below, GeoServer does not start. Install the PgSTAC module next to the OpenSearch for EO one, and start GeoServer with **both** overrides, as Java system properties or environment variables (see [Service name and path](configuration.md#service-name-and-path)):

```
-Dpgstac.service.name=PgSTAC -Dpgstac.service.path=ogc/pgstac/v1
```

The OpenSearch for EO STAC API keeps answering at `/geoserver/ogc/stac/v1`, and the new one answers at `/geoserver/ogc/pgstac/v1`. The two are configured separately, from **Services > PgSTAC** for the new one.

It is to be noted that, while the name is `PgSTAC`:

- [service security](../../security/service.md) rules for the new API use that name, for example `PgSTAC.*=ROLE_STAC`;
- HTML template overrides for the new API go under `templates/ogc/pgstac/v1` in the data directory.

## Cutover

1. Remove the two overrides, or set them back to `STAC` and `ogc/stac/v1`.
2. Remove the OpenSearch for EO module from `WEB-INF/lib`.
3. Rename the `PgSTAC.*` service security rules to `STAC.*`, replacing the ones of the old module.
4. Review the HTML template overrides in `templates/ogc/stac/v1`: the ones left by the old module are picked up by the new one when their file names match, and are most likely not compatible. Move the overrides made for the new API from `templates/ogc/pgstac/v1`.
5. Restart GeoServer.

The new API then answers at `/geoserver/ogc/stac/v1`, and clients see no URL change.

## Access rules

The PgSTAC [access rules](security.md#access-rules) have the same structure as the OpenSearch for EO collection and product limits: a filter, a set of roles and, for items, a collection. However, they cannot be copied as they are:

- The filters must use the STAC names of the properties, not the OpenSearch for EO attribute names. For example, `"opt:cloudCover" < 20` becomes `"eo:cloud_cover" < 20`, and `"eo:platform" = 'Sentinel-2A'` becomes `platform = 'sentinel-2a'`, depending on how the values are stored in the STAC items.
- Filters using functions or arithmetic must be rewritten without them, as PgSTAC cannot run them.

The rules are entered from **Security > PgSTAC security**, or with the [REST API](rest.md#service-settings).

## Not migrated

Some OpenSearch for EO features have no counterpart in the PgSTAC module:

- the OpenSearch description and search endpoints: only the STAC API is published;
- the ZIP ingestion of products, replaced by the STAC transaction requests and the PgSTAC loading tools;
- virtual collections, defined by a filter on the products of other collections;
- the thumbnail and metadata downloads served by GeoServer: the STAC assets link to the files directly;
- CQL2 functions and arithmetic in filters.

Publishing collections as layers is not available yet.
