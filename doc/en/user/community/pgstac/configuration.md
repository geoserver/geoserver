# Configuring the STAC API

The STAC API is configured from the PgSTAC service page, reachable from **Services > PgSTAC** in the web administration interface. The settings are stored in `pgstac.xml`, in the data directory, and can also be managed with the [REST API](rest.md).

The page has two tabs. The **Service** tab is the one every GeoServer service has, while the **PgSTAC** tab holds the settings of this module.

## Service tab

![](images/pgstac-service-config.png)

Of the common service settings, the STAC API uses only:

- **Enable**: when unchecked, the API answers no request.
- **Title** and **Description**: the title and description of the landing page.

## Database connection

Collections and items are read from a PgSTAC database, through the functions PgSTAC provides. The connection takes the same parameters as a PostGIS store: host, port, database, user, password, and the connection pool settings.

![](images/pgstac-db-config.png)

**Test connection** checks the parameters shown on the page, before they are saved: the database must be reachable and run a supported PgSTAC version, 0.10.x. On success the message reports the version found, on failure the reason, for example a wrong password.

The connection pool is opened at the first request, and opened again whenever the connection parameters change: the requests running at that time complete on the old pool.

When the pool cannot be opened, (i.e. DB down), requests fail with a "database not available" error for the next 10 seconds without trying again, so that they do not pile up waiting on the DB. Saving the settings tries again at once, for example after the problem was fixed on the database side. The PgSTAC version is checked each time the pool is opened: after upgrading the PgSTAC schema of the same database, restart GeoServer.

The parameters can use environment placeholders, such as `${PGSTAC_PASSWORD}`, when GeoServer allows them (see [Parameterize catalog settings](../../datadirectory/configtemplate.md)).

## Paging

- **Maximum items per page**: the largest page the API returns, 1000 by default. A request asking for a larger `limit` gets this many items, and the OpenAPI document declares it as the maximum.
- **Default items per page**: the page size when the request has no `limit`, 10 by default.
- **Skip the numberMatched count**: when checked, search responses do not report `numberMatched`, the total number of items matching the request. Counting them can take longer than fetching the page itself on large catalogs, in particular with filters on many collections.

## Behaviour

![](images/pgstac-hydrate-transactions.png)

- **Hydrate items in GeoServer instead of in the database**: PgSTAC stores the properties shared by all the items of a collection only once, and adds them back to each item when returning it. By default the database does this; checking the option moves the work to GeoServer, lowering the load on the DB at the cost of some GeoServer CPU. The responses are the same either way.
- **Query timeout, in seconds**: 60 by default, 0 for no limit. A database call running longer is cancelled and the client gets a `503` error asking for a more selective request. In particular, this keeps a few slow searches, (i.e. filtering on non indexed properties of a large catalog), from holding all the DB connections while the other requests wait. The administration pages and the REST API are subject to the same limit.
- **Transactions**: **Disabled** by default, the API is read only. When **Enabled**, administrators can create, replace and delete collections and items with the STAC transaction requests (`POST`, `PUT`, `DELETE`); other users get a `403` error. 

## Service name and path

The service is named `STAC` and answers at `/geoserver/ogc/stac/v1`. Both can be changed with two properties, given as Java system properties or as environment variables:

| Property | Environment variable | Default |
|---|---|---|
| `pgstac.service.name` | `PGSTAC_SERVICE_NAME` | `STAC` |
| `pgstac.service.path` | `PGSTAC_SERVICE_PATH` | `ogc/stac/v1` |

For example, to run the module next to the OpenSearch for EO STAC API while migrating (see [Migrating from OpenSearch for EO](migration.md)):

```
-Dpgstac.service.name=PgSTAC -Dpgstac.service.path=ogc/pgstac/v1
```

The path must start with `ogc/`, and a change takes effect at the next restart. When the name or the path is already used by another OGC API service, (for example, the OSEO STAC API with both modules installed and no properties set), or the path does not start with `ogc/`, GeoServer does not start up and proper logging will be reported. The name is the one shown in the welcome page capabilities list, and the one [service security](../../security/service.md) rules refer to, for example `PgSTAC.*`.
