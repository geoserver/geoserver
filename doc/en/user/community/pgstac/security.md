# STAC API security

The STAC API serves every collection and item to every user, unless told otherwise. Three mechanisms allow to restrict that:

- **Access rules** hide collections and items from the users lacking the required roles.
- **Workspaces** limit the collections listed under a workspace specific URL.
- **Service security** allows or denies the whole service, or its operations, to roles.

Administrators always see everything, and are the only users allowed to change the catalog through the transaction requests.

## Access rules

An access rule associates an ECQL filter with one or more roles: the filter selects collections or items, and only users having at least one of the roles can see them. To everybody else they do not exist: they are missing from the lists and searches, and requesting them directly returns a `404` error, as for a collection or item that is not there.

The queryables follow the same rules: the queryables of a hidden collection return a `404` error, and the global `/queryables` list leaves out the properties registered only for hidden collections.

It is to be noted that a collection is returned as stored: its `extent` and `summaries`, computed by PgSTAC over all its items, can reveal the area, time span and value ranges of the items hidden by item rules.

There are two kinds of rules:

- **Collection rules** apply to collections. Hiding a collection also hides all its items.
- **Item rules** apply to the items of one collection only, chosen when the rule is created.

The rules apply all together, so their order does not matter: a user sees a collection or item only when every rule matching it grants one of the user's roles. For example, these two item rules on collection `SENTINEL2` hide the cloudy items from everybody but `ROLE_FULL`, and the Sentinel-2A items from everybody but `ROLE_S2A`, so only users having both roles see the cloudy Sentinel-2A items:

| Collection | Filter | Roles |
|---|---|---|
| `SENTINEL2` | `"eo:cloud_cover" >= 20` | `ROLE_FULL` |
| `SENTINEL2` | `platform = 'sentinel-2a'` | `ROLE_S2A` |

### Writing the filters

Item filters use the STAC item properties, for example `"eo:cloud_cover"`, `platform` or `datetime`. Collection filters use the top level fields of the collection, for example `"id" = 'SENTINEL2'` or `license = 'proprietary'`.

It is to be noted that:

- `id` is an ECQL keyword, so it has to be quoted: `"id" = 'SENTINEL2'`. Quoting is also needed for names with a colon, such as `"eo:cloud_cover"`.
- The filters run in PgSTAC, which supports only part of ECQL: in particular, functions, arithmetic and the distance operators `DWITHIN` and `BEYOND` are not available. A filter that cannot be passed to PgSTAC is refused when the rule is saved, from the page or the [REST API](rest.md).
- A rule also hides the resources lacking the properties its filter uses, as the filter cannot tell whether they match. For example, the `"eo:cloud_cover" >= 20` rule above hides the `SENTINEL2` items without a cloud cover from everybody but `ROLE_FULL`. **Use properties every protected resource has.**
- A filter accepted when saved can still fail when PgSTAC runs it, for example comparing `datetime` with a text that is not a date, or using a property that is not a queryable when the database restricts filtering to its registered queryables (`additional_properties` set to `false`). Then the requests of the users the rule applies to fail with a `500` error, and the GeoServer log tells which rule and why: the error returned to the users never shows the rule. The [REST API](rest.md) allows to register the missing queryables.
- Collection rules, like the workspace URLs, make every search first list the collections the user can see, then pass all of them to PgSTAC: with many thousands of collections this adds to the time of each search. Item rules become part of the search itself, so the properties they use are worth indexing, see [Queryables](rest.md#queryables).

### Configuring the rules

The rules are managed from **Security > PgSTAC security**:

![](images/pgstac-security-menu.png)

![](images/pgstac-security.png)

The page has a table for the collection rules and one for the item rules. **Add rule** opens a dialog for a new rule, the pencil icon edits a rule and the bin icon removes it. The dialog has a text area for the filter, the role selector, and, for item rules, a dropdown with the collections of the PgSTAC database.

![](images/pgstac-collection-rule.png)

![](images/pgstac-item-rule.png)

The changes reach the service only when the page is saved with **Save** or **Apply**.

The rules are also part of the service settings in the [REST API](rest.md), for example:

```xml
<pgstac>
  ...
  <collectionAccessRules>
    <pgstacAccessRule>
      <cqlFilter>"id" = 'SENTINEL2'</cqlFilter>
      <roles>
        <string>ROLE_S2</string>
      </roles>
    </pgstacAccessRule>
  </collectionAccessRules>
  <itemAccessRules>
    <pgstacAccessRule>
      <collection>SENTINEL2</collection>
      <cqlFilter>"eo:cloud_cover" &gt;= 20</cqlFilter>
      <roles>
        <string>ROLE_FULL</string>
      </roles>
    </pgstacAccessRule>
  </itemAccessRules>
</pgstac>
```

## Workspaces

The API also answers under each workspace, for example `/geoserver/sf/ogc/stac/v1`. There, it lists only the collections assigned to the workspace, plus those assigned to none. A collection is assigned by listing the workspace names in its `_geoserver.workspaces` field:

```json
{
  "type": "Collection",
  "id": "SENTINEL2",
  "_geoserver": {
    "workspaces": ["sf", "cite"]
  },
  ...
}
```

The `_geoserver` field is never returned to clients. At the global URL, `/geoserver/ogc/stac/v1`, all the collections are listed. In other words, workspaces organize the catalog but do not protect it: the access rules do.

The service settings, access rules included, are the same under every workspace: the service has no workspace specific settings.

## Map layers

The access rules and the workspaces protect the STAC API only. A layer publishing a collection as an image mosaic shows every item of the collection to every user allowed to see the layer: an item hidden by a rule in the STAC API still appears in the WMS, WCS and WMTS responses of the layer. This is the same behavior as OpenSearch for EO.

Access to these layers is controlled as for any other GeoServer layer, with the [data security](../../security/layer.md) rules. To keep some items away from the maps of some users, publish them in a separate layer and secure that layer.

It is to be noted that this keeps the tile cache correct: GeoWebCache [keeps separate tiles](../../geowebcache/config.md#gwc_data_security) for users with different data security limits, but knows nothing about the access rules. **Maps that varied with the access rules would be cached once and served to every user.**

The layers read the files the items point to, at their `href` or `_geoserver` locations, as local files or remote URLs, with the permissions of GeoServer. **Whoever can write items can make a layer show any raster file GeoServer can read, or make GeoServer fetch any URL it can reach**, internal ones included. The STAC API allows writing items to administrators only (see [Transactions](#transactions)), while tools writing to the PgSTAC database directly, such as pypgstac, are not checked by GeoServer: give write access to the database to trusted ingestion processes only. This is the same model as OpenSearch for EO.

## Service security

The [service security](../../security/service.md) rules apply to the STAC API as to any other service, using its name, `STAC` by default. For example, `STAC.*=ROLE_STAC` allows the whole API only to users having `ROLE_STAC`.

It is to be noted that the rules follow the service name: when the name is changed, for example to `PgSTAC` while migrating from OpenSearch for EO, the rules must use it (`PgSTAC.*`), and be renamed back when the name is restored.

## Transactions

Creating, replacing and deleting collections and items requires both:

- transactions enabled in the [service configuration](configuration.md#behaviour);
- an administrator.

When transactions are disabled, these requests fail with a `403` error stating it, for every user.

The requests on an existing collection, or on its items, first check the collection is visible: for a collection hidden by a rule, or not listed in the workspace of the URL, they answer `404`, as reading it does. In particular, under `/geoserver/sf/ogc/stac/v1` an administrator cannot replace or delete the collections of another workspace. Creating a collection is not tied to the URL: the new collection belongs to the workspaces listed in its own `_geoserver.workspaces`, to none when missing.
