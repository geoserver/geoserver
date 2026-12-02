# Migrating from OpenSearch for EO

The [OpenSearch for EO](../opensearch-eo/index.md) module also publishes a STAC API, at the same `/geoserver/ogc/stac/v1` path, on top of its own database. This page describes how to move to the PgSTAC module without changing the URLs clients use.

The migration has two phases:

1. **Coexistence**: both modules run in the same GeoServer, the PgSTAC one at a temporary name and path, while the catalog is loaded and checked.
2. **Cutover**: the OpenSearch for EO module is removed, and the PgSTAC one takes over the standard name and path.

The catalog content itself is not converted by GeoServer: the collections and items have to be loaded into PgSTAC as STAC JSON, for example with `pypgstac load`, or copied from the OpenSearch for EO STAC API itself (see [Loading the catalog](#loading-the-catalog)).

## Coexistence

The two modules cannot share the same service name nor the same path: without the overrides below, GeoServer does not start. Install the PgSTAC module next to the OpenSearch for EO one, and start GeoServer with **both** overrides, as Java system properties or environment variables (see [Service name and path](configuration.md#service-name-and-path)):

```
-Dpgstac.service.name=PgSTAC -Dpgstac.service.path=ogc/pgstac/v1
```

The OpenSearch for EO STAC API keeps answering at `/geoserver/ogc/stac/v1`, and the new one answers at `/geoserver/ogc/pgstac/v1`. The two are configured separately, from **Services > PgSTAC** for the new one.

It is to be noted that, while the name is `PgSTAC`:

- [service security](../../security/service.md) rules for the new API use that name, for example `PgSTAC.*=ROLE_STAC`;
- HTML template overrides for the new API go under `templates/ogc/pgstac/v1` in the data directory.

### Loading the catalog

The OpenSearch for EO STAC API can serve as the migration source: its collections and items can be read and posted to the new API, with [transactions](api.md#transactions) enabled. The items come out the same, apart from the links, which the new API builds itself. The steps are:

1. read the collections from the old `/collections` list, and post each one to the new `/collections`;
2. page through the old `/collections/{collectionId}/items`, and post each item to the new `/collections/{collectionId}/items`;
3. compare the number of items of each collection in the two APIs.

The following script is an example of such a copy, to adapt to the catalog at hand. For each collection, it prints the creation status, the items that could not be copied, and the item counts in the source and destination APIs:

```bash
#!/bin/bash
# Example: copies the collections and items of the OpenSearch for EO STAC API into the PgSTAC one,
# then compares the item counts. Requires curl, jq and transactions enabled on the PgSTAC service.
SOURCE=${SOURCE:-http://localhost:8080/geoserver/ogc/stac/v1}
DEST=${DEST:-http://localhost:8080/geoserver/ogc/pgstac/v1}
CREDENTIALS=${CREDENTIALS:-admin:geoserver}

fetch() { # url
  curl -sf -u "$CREDENTIALS" -H 'Accept: application/geo+json, application/json' "$1"
}

store() { # url json, prints the HTTP status
  curl -s -u "$CREDENTIALS" -o /dev/null -w '%{http_code}' \
    -H 'Content-Type: application/json' --data-binary @- "$1" <<< "$2"
}

# follows the "next" links, printing each member of the given array without its links
each() { # url array
  local url=$1 page
  while [ -n "$url" ]; do
    page=$(fetch "$url") || { echo "cannot read $url" >&2; return 1; }
    jq -c ".$2[]? | del(.links)" <<< "$page"
    url=$(jq -r 'first(.links[]? | select(.rel == "next") | .href) // empty' <<< "$page")
  done
}

each "$SOURCE/collections" collections | while IFS= read -r collection; do
  id=$(jq -r .id <<< "$collection")
  echo "$id: collection $(store "$DEST/collections" "$collection")"
  each "$SOURCE/collections/$id/items?limit=100" features | while IFS= read -r item; do
    status=$(store "$DEST/collections/$id/items" "$item")
    [ "$status" = 201 ] || echo "$id: item $(jq -r .id <<< "$item") $status"
  done
  in_source=$(fetch "$SOURCE/collections/$id/items?limit=1" | jq .numberMatched)
  in_dest=$(fetch "$DEST/collections/$id/items?limit=1" | jq .numberMatched)
  echo "$id: $in_source items in the source, $in_dest in the destination"
done
```

It is to be noted that the script:

- drops all the links of collections and items, also the ones the new API does not build again, such as license, documentation or custom links: add them back to the JSON when they matter;
- copies only what the source API shows to the user running it: collections and items hidden from that user are skipped without notice;
- has no retry and no resume: run again, it gets a `409` for each item already copied, and reports it as not copied;
- posts one item per request, so a large catalog is better loaded with `pypgstac load`;
- prints counts that can lag behind on the new API, when a collection was already searched before the copy, see [Paging](configuration.md#paging);
- does not handle a collection whose `name` differs from its `eoIdentifier`: the OpenSearch for EO API lists the collection under the name, while its items carry the identifier as `collection`. Such a collection has to be created in PgSTAC under the identifier, and its items read with `/search?collections=<identifier>`.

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
- Filters using functions, arithmetic or the distance operators `DWITHIN` and `BEYOND` must be rewritten without them, as PgSTAC cannot run them. A distance filter can often be replaced by an `INTERSECTS` with a polygon covering the area.

The rules are entered from **Security > PgSTAC security**, or with the [REST API](rest.md#service-settings).

## Not migrated

Some OpenSearch for EO features have no counterpart in the PgSTAC module:

- the OpenSearch description and search endpoints: only the STAC API is published;
- the ZIP ingestion of products, replaced by the STAC transaction requests and the PgSTAC loading tools;
- virtual collections, defined by a filter on the products of other collections;
- the thumbnail and metadata downloads served by GeoServer: the STAC assets link to the files directly;
- functions, arithmetic and the distance operators `DWITHIN` and `BEYOND` in filters: they work in the OpenSearch for EO API through ECQL, while CQL2 and PgSTAC have no distance operator.

## Layers

The collection layers use the same configuration as in OpenSearch for EO, so it can be copied with the REST API: read each layer from `/geoserver/rest/oseo/collections/{collection}/layers/{layer}` and send it with a `POST` to `/geoserver/rest/services/stac/collections/{collection}/layers` (see [Collection layers](rest.md#collection-layers)). The OpenSearch for EO response does not carry the `timeRanges` and `cog` settings of the layer, it reports them as off, so a layer using them needs them set by hand before the `POST`.

A PgSTAC layer cannot take the name of an OpenSearch for EO layer in the same workspace, as each layer comes with a store of that name. While both modules run, publish the PgSTAC layers in another workspace, or remove the OpenSearch for EO layer first.

It is to be noted that the granules are read from the item assets, not from the OpenSearch for EO granules table: each item needs an asset with the file to read, one per band for separate bands (see [How the items are read](layers.md#how-the-items-are-read)).
