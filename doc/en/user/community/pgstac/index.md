# PgSTAC STAC API

This module publishes a [STAC API](https://github.com/radiantearth/stac-api-spec) 1.0 on top of a [PgSTAC](https://stac-utils.github.io/pgstac/) database. Collections and items are stored as STAC JSON in PostgreSQL, and GeoServer serves them as they are, adding paging links, HTML pages and access control.

PgSTAC is the database schema used by several open source STAC servers. It stores collections and items in their STAC form, and provides the search, filtering and paging functions the API relies on. In particular, the catalog can be loaded and maintained with the PgSTAC tools, such as `pypgstac`, or with the transaction requests of the API itself.

The API supports:

- the core, collections, features and item search conformance classes;
- CQL2 filtering, sorting, field selection and queryables;
- the transaction extension, for collections and items, restricted to administrators;
- HTML pages for the landing page, collections, items and searches, customizable with templates;
- access rules hiding collections and items from users lacking given roles;
- publishing collections as time enabled image mosaic layers, linked from the collections and items, configured with the REST API;
- a REST API for the service settings, the PgSTAC queryables and the collection layers.

!!! warning
    This is a community module: its configuration and behavior may change in future versions.

<div class="grid cards" markdown>

- [Installing the PgSTAC module](installation.md)
- [Configuring the STAC API](configuration.md)
- [STAC API security](security.md)
- [Using the STAC API](api.md)
- [Publishing collections as layers](layers.md)
- [REST API](rest.md)
- [Migrating from OpenSearch for EO](migration.md)

</div>
