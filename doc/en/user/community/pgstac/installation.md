---
render_macros: true
---

# Installing the PgSTAC module

## Requirements

- A PostgreSQL database with PgSTAC **0.10.x** installed. The module does not create nor upgrade the PgSTAC schema: use the PgSTAC tools for that, for example `pypgstac migrate` (see the [PgSTAC documentation](https://stac-utils.github.io/pgstac/)).
- A database user for GeoServer. PgSTAC comes with three roles, and the user needs:
    - `pgstac_read` for a read only catalog;
    - `pgstac_ingest` when transactions are enabled, or when the queryables are managed through the [REST API](rest.md).

    The `pgstac_admin` role, owning the schema, is not needed.

## Installing the module

The PgSTAC module is listed among the other community modules on the GeoServer download page. The installation process is similar to other GeoServer community modules:

1.  Login, and navigate to **About & Status > About GeoServer** and check **Build Information** to determine the exact version of GeoServer you are running.

2.  Visit the [website download](https://geoserver.org/download) page, change the **Development** tab, and locate the nightly release that corresponds to the GeoServer you are running.

    Follow the **Community Modules** link and download the `pgstac` zip archive.

    - {{ snapshot }} example: [pgstac]({{ nightly_community }}pgstac-plugin.zip)

    The website lists active nightly builds to provide feedback to developers, you may also [browse](https://build.geoserver.org/geoserver/) for earlier branches.

3.  Extract the contents of the archive into the **`WEB-INF/lib`** directory in GeoServer.

    !!! warning
        Verify that the version number in the filename corresponds to the version of GeoServer you are running (for example geoserver-{{ snapshot }}-pgstac-plugin.zip above).

    It is to be noted that the archive contains the OGC API core library, shared with the other OGC API modules. When one of them is already installed, keeping either copy of the library is fine, as long as both have the same version.

4.  Restart GeoServer.

## Checking the installation

After the restart, **Services > PgSTAC** appears in the web administration interface, and **Security > PgSTAC security** in the security menu.

The API is not usable until it is connected to the database:

1.  Open **Services > PgSTAC**, and switch to the **PgSTAC** tab.
2.  Fill the database connection parameters, and click **Test connection**: the message reports the PgSTAC version found.
3.  Click **Save**.

The landing page is then available at `/geoserver/ogc/stac/v1`, and the welcome page lists the service in its capabilities. See [Configuring the STAC API](configuration.md) for the other settings.
