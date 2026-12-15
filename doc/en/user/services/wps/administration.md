# WPS Service page

The Web Processing Service (WPS) page supports the basic metadata for the service, as well as service specific settings

## Service Metadata

The service metadata section is common among all services. See the section on [Service Metadata](../../configuration/service-metadata/index.md).

![](images/metadata.png)

## Execution and resource management options

![](images/execution.png)

Execution settings:

- *Connection timeout*: the number of seconds the WPS will wait before giving up on a remote HTTP connection used to retrieve complex inputs
- *Maximum synchronous executions run parallel*: the maximum number of synchronous processes that will run in parallel at a given time. The others will be queued.
- *Maximum execution time for synchronous requests*: the maximum time a synchronous process is allowed executing. Processes running in synchronous mode will have to complete execution within the set time limit, or they will be dismissed automatically. These requests have the client waiting for a response on a HTTP connection, so choose a relatively short time (e.g., 60 seconds)
- *Maximum queue and execution time for synchronous requests*: the maximum time a process is allowed in the queue and executing. Processes running in synchronous mode will have to complete within the set time limit, or they will be dismissed automatically. These requests have the client waiting for a response on a HTTP connection, so choose a relatively short time (e.g., 60 seconds)
- *Maximum asynchronous executions run parallel*: the maximum number of asynchronous processes that will run in parallel at a given time. The others will be queued
- *Maximum execution time for asynchronous requests*: the maximum time an asynchronous process is allowed executing. Processes running in asynchronous mode will have to complete within the set time limit, or they will be dismissed automatically
- *Maximum queue and execution time for asynchronous requests*: the maximum time an asynchronous process is allowed in the queue and executing. Processes running in asynchronous mode will have to complete within the set time limit, or they will be dismissed automatically

Resource settings:

- *Resource expiration timeout*: number of seconds the result of a asynchronous execution will be kept available on disk for user to retrieve. Once this time is expired these resources will be eligible for clearing (which happens at regular intervals). The same timeout applies to an execution that stops without completing, for example because its GeoServer node shut down. GeoServer removes its status and resources once the timeout has passed since its last update. In a cluster, stop all the nodes before starting any of them on the new version: an older node refreshes a running execution only when the process reports progress, so a newer node can remove the status of a long execution that reports none.
- *Resource storage directory*: where on disk the input, temporary and output resources associated to a certain process will be kept. By default it will be the `temp/wps` directory inside the GeoServer data directory
- *External output directory*: Some processes allow execution outputs to be stored in an external output directory (not subject to `Resource expiration timeout`). To enable this functionality provide a path to external storage with the understanding that you are responsible for managing the contents of this folder. Leave empty to disable writing outside of the resource storage.

### Clearing of expired resources

GeoServer checks the resource storage directory for expired resources 10 seconds after startup, and then every 60 seconds. The check reads the attributes of every file in the directory, so on a network file system holding many executions it adds a constant load on the file server.

Two system properties change these times, both in seconds:

- `org.geoserver.wps.storageCleanerDelay` sets the wait between startup and the first check.
- `org.geoserver.wps.storageCleanerPeriod` sets the time between one check and the next, for example `-Dorg.geoserver.wps.storageCleanerPeriod=600`. An expired resource then stays on disk for up to one period after its timeout. With a value of 0 or less the check runs at most once, after startup, so the period should be positive.

In a cluster whose nodes share the resource storage directory, one node per period performs the check. The node that checks writes the `.last-cleanup` file in the directory. The other nodes see that the file changed and skip their own check. When the node stops, another one takes over within two periods. A node that starts and finds the file skips its first check, so a node that runs alone performs its first check one period later after a restart.

A check that takes longer than the period overlaps with the next one: the node that is checking writes the file again only at its next run, so another node finds the file unchanged and starts its own check. Set `org.geoserver.wps.storageCleanerPeriod` to a value longer than the time a full check takes, so that one check runs at a time.

The nodes take no lock on the file, and their clocks can differ. If the file cannot be read or written, every node performs the check at every period.

## Process status page

The process status page, available in the "About & Status" section, reports about running, and recently completed, processes:

![](images/statuspage.png)

The table contains several information bits:

- *S/A*: synchronous or asynchronous execution
- *Node*: the name of the machine running the process (important in a clustered environment)
- *User*: user that started the execution
- *Process name*: the main process being run (chained processes will not appear in this table)
- *Created*: when the process got created
- *Phase*: the current phase in the process lifecycle
- *Progress*: current progress
- *Task*: what the process is actually doing at the moment

In GeoServer there are the following execution phases:

- *QUEUED*: the process is waiting to be executed
- *RUNNING*: the process is either retrieving and parsing the inputs, computing the results, or writing them out
- *FAILED*: the process execution terminated with a failure
- *SUCCESS*: the process execution terminated with a success
- *DISMISSING*: the process execution is being dismissed, depending on the process nature this might take some time, or be instantaneous

All executions listed in the table can be selected, and then dismissed using the "Dismiss selected processes" link at the top of the table. Unlike the "Dismiss" vendor operation this UI allows to also dismiss synchronous processes. Once the process dismissal is complete, the process execution will disappear from the table (in accordance with the WPS specification).

Completed processes can also be dismissed, this will cause all on disk resources associated to the process to be removed immediately, instead of waiting for the regular time based expiration.
