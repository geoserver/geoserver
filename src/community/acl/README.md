# GeoServer ACL (Access Control List) plugin

[GeoServer ACL](https://github.com/geoserver/geoserver-acl) is an advanced authorization system for GeoServer.

The plugin asks a GeoServer ACL service for the authorization of each request, and caches the decisions. The ACL
service, and the Java client used by the plugin, come from the [geoserver-acl](https://github.com/geoserver/geoserver-acl)
project. The integration tests of this community module run the
[geoservercloud/geoserver-acl](https://hub.docker.com/r/geoservercloud/geoserver-acl/tags) Docker image of the version
set in its `pom.xml`, with [Testcontainers](https://testcontainers.com/).

The [user manual page](../../../doc/en/user/community/acl/index.md) describes the installation and the configuration of the plugin.

## Build

From the GeoServer git clone root:

```
cd src
mvn clean install -Pacl
```

or

```
cd src/community/acl
mvn clean install
```

During the `integration-tests` maven phase, if there's a Docker environment available, the integration tests
will run, otherwise they'll be skipped.

Use `mvn verify` to run the tests without installing the jar file to the local maven repo.

## Differences with GeoFence 3.6.0

### Default authorization execution

GeoFence runs the authorization in-place, the ACL plugin uses the ACL OpenAPI REST interface to fetch
the authorization `AccessInfo` from the remote server.

### Cache

GeoFence uses a local cache for rules, admin rules, and `AccessInfo` grants, which gets
stale whenever a rule is configured, and needs manual intervention to invalidate the cache,
either through the WEB UI or the REST API.

The ACL plugin caches the decisions of the ACL service, not its rules, for `geoserver.acl.client.cache.ttl`: 30
seconds by default. See the authorization cache section of the [user manual page](../../../doc/en/user/community/acl/index.md).

### Role names

Role names don't need to exist in any of the GeoServer configured Role Services

### Role filtering

Role names are used by default to request access grants, contrary to GeoFence
