# Vector Mosaic Datastore configuration

When the extension has been installed, `Vector Mosaic Data Store` will be an option in the `Vector Data Sources` list when creating a new data store.

![](images/vector-mosaic-vector-create.png)

*Vector Mosaic Data Store in the list of vector data sources*

![](images/vector-mosaic-vector-configure.png)

*Configuring an Vector Mosaic data source*

| **Option** | **Description** |
|----|----|
| `Workspace` | Name of the workspace to contain the Vector Mosaic store. |
| `Data Source Name` | Name of the Vector Mosaic Store as it will be known to GeoServer. |
| `Description` | A full free-form description of the Vector Mosaic store. |
| `Enabled` | If checked, it enables the store. If unchecked (disabled), no data in the Vector Mosaic Store will be served from GeoServer. |
| `delegateStoreName` | The data source name of the data store previously created that holds the index information about the constituent vector granules. See [here](delegate.md) for more details about delegate store requirements. |
| `connectionParameterKey` | The delegate store has a mandatory field called "params". Params can either be a URI pointing at the granule resource location or it can be a configuration string in .properties format. (See [Java Properties file](https://en.wikipedia.org/wiki/.properties) for more details about the format) In the latter case this optional parameter specifies which key points at the location of the granule. Accepted values are "file" and "url". |
| `preferredDataStoreSPI` | This optional parameter can serve as an optimization to speed up the lookup of granule data stores. Instead of attempting to use the mandatory delegate params field (See [delegate requirements](delegate.md) for more details about delegate store requirements.) to look up supported data store types, the Vector Mosaic data store will use the data store SPI specified in this field to identify the correct type. |
| `commonParameters` | This optional parameter can serve to specify common parameters required by the Vector Mosaic store to handle the underlying vector granules, like property collector configuration and shared delegate parameters store configurations, see also the vectorMosaic REST API. |
| `rejectFullScanSort` | This optional parameter, off by default, makes the store reject the sorts that read every granule. See [Sorting and paging](#sorting-and-paging). |

## Sorting and paging

The Vector Mosaic store sorts the index first, then opens the granules in that order. For most sorts it stops once the page is full. Each kind of sort opens a different number of granules:

| **Sort** | **Granules opened** |
|----|----|
| No sort, or paging without a sort | Just enough to fill a page. |
| Index attributes only | Just enough to fill a page: the index store sorts the granules. |
| Index attributes, then granule attributes | Every granule that shares the index values of the features on the page, plus one more to find where those granules end. |
| A granule attribute first | Every granule in the mosaic. Large pages are sorted on the local disk. |

A sort that starts with a granule attribute reads every granule, and on a large mosaic that can take hours. When `rejectFullScanSort` is checked, the store answers such a request with an error instead. This breaks WFS compliance, since WFS lets a client sort on any attribute, but keeps the server stable.

The option checks only the first sort attribute. An index attribute with few distinct values passes the check. Many granules share each of its values, so a sort on it still reads most of the mosaic.

For example, with a `satellite` index attribute that has three values, `sortBy=satellite,time` reads about a third of the granules to return the first page. A sort on an attribute with the same value on every granule reads them all.

Consistent paging needs the index store to return the granules in the same order on every request. When the index is a database table, give it a primary key: the store then adds the key to the index sort, and granules with the same index values keep their order from one request to the next.

Without a primary key, the database can return the rows in another order, for example after an update or a PostgreSQL `VACUUM FULL`, and a page can repeat or skip features.

## Common Parameters

The commonParameters field provides a mechanism for passing shared configuration values that apply to the granule ingestion process regardless of the specific source dataset. These parameters are especially important when ingesting DGGS-based data or formats that require additional context (e.g., GeoParquet).

commonParameters are encoded as a flat property-file string, following the same conventions as Java Properties: Key-value pairs separated by newline (\\n) Keys and values are simple strings: key=value

This parameters block acts as: - A shared configuration set provided to the ingestion pipeline. - A bridge between VectorMosaic ingestion and external modules (e.g., OGC API-DGGS). - A way to inject datastore-level or specific metadata without changing the request body structure.

## Property Collectors

VectorMosaic REST API supports an extensible mechanism of PropertyCollectors, providing functionality analogous to the ImageMosaic property collectors used for raster granules. Property collectors extract and compute metadata values during ingestion, making these values available in the VectorMosaic index.

A PropertyCollector inspects an incoming vector granule (Shapefile, GeoParquet, etc.) and extracts one or more metadata properties. These metadata values are stored as attributes in the VectorMosaic index record for the granule.

Typical uses include:

:   - Extracting timestamps from the file path
    - Computing custom attributes from file metadata

In the same way as ImageMosaic, the commonParameters PropertyCollectors property accepts multiple collector definitions, separated by commas.

Compared to ImageMosaic, which stores specific collector definitions in dedicated sidecar configuration files, VectorMosaic PropertyCollectors configuration embeds the specific collector definition inline within square brackets.

ImageMosaic example: the `indexer.properties` contains a line:

```properties
PropertyCollectors=TimestampFileNameExtractorSPI[timeregex](time)
```

Referring a `timeregex.properties` sidecar file containing:

```properties
regex=(\\d{4})/(\\d{2})/(\\d{2}),format=yyyyMMdd,fullPath=true
```

VectorMosaic: the commonParameters contains the specific collector configuration with inline definition within square brackets:

```properties
PropertyCollectors=TimestampFileNameExtractorSPI[regex=(\\d{4})/(\\d{2})/(\\d{2}),format=yyyyMMdd,fullPath=true](time)
```

See ImageMosaic's [Propertycollectors](../../data/raster/imagemosaic/configuration.md#imagemosaic_property_collectors) for further details on the available property collectors.

### Example usage: DGGS GeoParquet Ingestion

When ingesting GeoParquet files that contain DGGS cell geometries or DGGS zone identifiers, the ingestor requires additional context to interpret:

- Which DGGS instance is being used (e.g., H3)
- Which attribute contains the DGGS zone ID
- Optional DGGS resolution if not specified in the dataset
- Delegate datastore parameters (a DGGS Datastore is built on top of an underlying delegate alphanumeric datastore, in this case a GeoParquetDatastore. Any parameter whose name starts with `delegate.` is automatically forwarded by the DGGSDatastore to the underlying delegate datastore. During this process, the `delegate.` prefix is stripped before the parameter is supplied.)

An example of commonParameters section for a VectorMosaic of DGGS GeoParquets looks like:

![](images/vector-mosaic-common-params.png)

With the following properties:

```properties
dggs_id=H3
zoneIdColumnName=h3indexstr
resolution=10
PropertyCollectors=TimestampFileNameExtractorSPI[regex=.*?(\\d{4})/(\\d{2})/(\\d{2}).*,format=yyyyMMdd,fullPath=true](time)
delegate.dbtype=geoparquet
```

See [Vector Mosaic Datastore REST ingestion](restingestion.md) for an example of ingesting DGGS Parquet into a VectorMosaic.
