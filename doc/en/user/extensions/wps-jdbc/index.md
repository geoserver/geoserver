---
render_macros: true
---


# WPS JDBC

The WPS JDBC extension is a WPS status storage for asynchronous requests. Main advantages are:

- Asynchronous request status sharing among multiple GeoServer nodes
- Ability to retain the status of completed requests even after the GeoServer(s) have been restarted.

## Installing the WPS JDBC extension {: #wpsjdbc_install }

1.  Login, and navigate to **About & Status > About GeoServer** and check **Build Information** to determine the exact version of GeoServer you are running.

2.  Visit the [website download](https://geoserver.org/download) page, change the **Archive** tab, and locate your release.

    From the list of **OGC Services** extensions download **WPS Clustering (JDBC)**.

    - {{ release }} example: [wps-jdbc](https://sourceforge.net/projects/geoserver/files/GeoServer/{{ release }}/extensions/geoserver-{{ release }}-wps-jdbc-plugin.zip)
    - {{ snapshot }} example: [wps-jdbc]({{ nightly_extension }}wps-jdbc-plugin.zip)

    Verify that the version number in the filename corresponds to the version of GeoServer you are running (for example {{ release }} above).

3.  Extract the contents of the archive into the **`WEB-INF/lib`** directory in GeoServer. Make sure you do not create any sub-directories during the extraction process.

4.  Restart GeoServer.

## Configuring the WPS JDBC properties

1.  Create a file named `jdbcstatusstore.props` into the `GEOSERVER_DATA_DIR` root

2.  Update the sample content below accordingly to your connection parameters

    ``` 
    user=postgres
    port=5432
    password=******
    passwd=******
    host=localhost
    database=gsstore
    driver=org.postgresql.Driver
    dbtype=postgis
    ```

3.  Restart GeoServer

## Indexes on the status table

When GeoServer creates the `status` table on first start, it also indexes the `processId` and `lastUpdated` columns. Status lookups use the first index, and the cleanup of expired statuses uses the second.

A `status` table from an older GeoServer release lacks these indexes. Adding them by hand takes two statements, for example on PostgreSQL:

``` sql
CREATE INDEX "status_processId_idx" ON status ("processId");
CREATE INDEX "status_lastUpdated_idx" ON status ("lastUpdated");
```

## Share the WPS Execution Directory among the cluster nodes

Typically the WPS JDBC plugin is useful when setting up a GeoServer cluster.

The plugin allows sharing of the execution status among the nodes of the cluster.

Nevertheless, this won't be sufficient. You will need to share the Execution folder too, in order to allow the different instances to correctly retrieve the executions results.

1.  Create a shared folder that all the nodes can reach somehow, e.g. by using `nfs`
2.  From the GeoServer Admin dashboard, go to the `WPS` menu and edit the Resource Storage Directory accordingly

![](images/wps-resource-storage-directory.png)

*WPS JDBC shared Resource Storage Directory*
