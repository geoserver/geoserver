# GeoServer Access Control List authorization

[GeoServer ACL](https://github.com/geoserver/geoserver-acl) is an advanced authorization system for GeoServer.

The plugin asks a GeoServer ACL service for the authorization of each request, and caches the decisions. The ACL
service, and the Java client used by the plugin, come from the [geoserver-acl](https://github.com/geoserver/geoserver-acl)
project. The integration tests of this community module run the
[geoservercloud/geoserver-acl](https://hub.docker.com/r/geoservercloud/geoserver-acl/tags) Docker image of the version
set in its `pom.xml`, with [Testcontainers](https://testcontainers.com/).

## Installation

The plugin `.zip` file is to be installed as usual, un-zipping it inside the GeoServer `WEB-INF/lib` folder.

For the plugin to work in GeoServer, you need a running GeoServer ACL service. The service is distributed as a Docker
image in dockerhub: [geoservercloud/geoserver-acl](https://hub.docker.com/r/geoservercloud/geoserver-acl/tags). The
[GeoServer ACL documentation](https://geoserver.org/geoserver-acl/) describes its installation and configuration.

Please check the accompanying [compose.yml](https://github.com/geoserver/geoserver/blob/main/src/community/acl/assembly/compose.yml) example docker composition for a complete set up.

### Behind a reverse proxy

ACL rules can limit access by source IP address range. Behind a reverse proxy on another host or container, list the proxy in `GEOSERVER_TRUSTED_PROXIES`, otherwise the rules match the proxy address instead of the client. See [Client address behind a reverse proxy](../../production/misc.md#client-address-behind-a-reverse-proxy) for more examples, including Docker and Kubernetes.

## Plugin Configuration

The plugin reads its settings from Java system properties or environment variables of GeoServer. An environment
variable sets the property of the same name in upper case, with underscores in place of dots and dashes. Durations are
ISO-8601, such as `PT30S`, and an empty value keeps the default.

### Connection to the ACL service

```shell
-Dgeoserver.acl.client.basePath=https://example.com/acl/api
-Dgeoserver.acl.client.username=geoserver
-Dgeoserver.acl.client.password=ch4ng3m3
```

In production, environment variables let the sensitive values come from Docker or Kubernetes secrets:

```shell
export GEOSERVER_ACL_CLIENT_BASEPATH=https://example.com/acl/api
export GEOSERVER_ACL_CLIENT_USERNAME=geoserver
export GEOSERVER_ACL_CLIENT_PASSWORD=ch4ng3m3
```

### Disabling the plugin

The plugin runs unless `geoserver.acl.enabled` is `false`:

```shell
-Dgeoserver.acl.enabled=false
```

### Startup check

At startup, the plugin checks that the ACL service answers before GeoServer comes up:

- `geoserver.acl.client.startupCheck`: whether to check the service at startup, `true` by default. Set it to
  `false` to let GeoServer start while the service is unreachable, for example when the service starts after
  GeoServer.
- `geoserver.acl.client.initTimeout`: seconds to wait for the service at startup, `5` by default. Raise it when
  the service starts slower than GeoServer.

```shell
export GEOSERVER_ACL_CLIENT_STARTUPCHECK=false
export GEOSERVER_ACL_CLIENT_INITTIMEOUT=60
```

### HTTP client

| Property | Default | Description |
| :--- | :--- | :--- |
| `geoserver.acl.client.format` | `smile` | Format of the responses: `smile`, for the [Smile](https://github.com/FasterXML/smile-format-specification) binary JSON format, or `json`. Smile responses are faster to parse: they hold areas as WKB instead of WKT. |
| `geoserver.acl.client.max-connections` | `50` | Connections to the ACL service. Calls beyond this number wait for a free connection. |
| `geoserver.acl.client.connect-timeout` | `PT5S` | Time to open a connection. |
| `geoserver.acl.client.pool-timeout` | `PT30S` | Time a call waits for a free connection. |
| `geoserver.acl.client.response-timeout` | `PT30S` | Time to wait for a response. |
| `geoserver.acl.client.idle-timeout` | `PT30S` | Time after which an unused connection closes. |
| `geoserver.acl.client.time-to-live` | `PT1M` | Time after which a connection closes once its call ends. New ACL instances receive calls as the connections are replaced. |
| `geoserver.acl.client.trust-all-certificates` | `false` | If `true`, the plugin accepts any certificate from an HTTPS ACL service, and skips the check of its host name. Keep `false` outside tests. To trust a private certificate authority, add it to the trust store of the JVM, set with `-Djavax.net.ssl.trustStore`. |

Requests that only read, authorization requests included, are retried once after a network failure, such as a
connection closed by the service, or after a 429 or 503 answer. Rule changes are never retried.

### Authorization cache

The plugin caches the authorization decisions of the ACL service.

| Property | Default | Description |
| :--- | :--- | :--- |
| `geoserver.acl.client.cache.ttl` | `PT30S` | Time after which a cached decision expires, or `none`. `PT0S` caches nothing. |
| `geoserver.acl.client.cache.idle-expiry` | `none` | Time after which an unused decision leaves the cache, or `none`. |
| `geoserver.acl.client.cache.heap-percent` | `10` | Share of the heap for the data access decisions and their areas, from 1 to 100. Equal areas are held once, and take at most three quarters of this share. |
| `geoserver.acl.client.cache.max-weight` | | Memory limit of the data access decisions and their areas, such as `512MB`. It overrides `heap-percent`. |
| `geoserver.acl.client.cache.max-entries` | `10000` | Entry limit of the workspace admin decisions, and of the access summaries. |
| `geoserver.acl.client.cache.executor` | `auto` | Threads computing the decisions missing from the cache: `auto` uses virtual threads on Java 24 and later, `virtual` always, `pool` never. |
| `geoserver.acl.client.cache.pool-size` | twice the processors, at least 16 | Threads of the `pool` executor. With a wait timeout, up to 1,000 loads wait for a free thread, and a request that needs another load fails at once. |
| `geoserver.acl.client.cache.wait-timeout` | `PT10S` | Longest time a request waits for its decision, as a duration above zero, or `none`. The limit applies to each wait: if the area of a cached decision left the cache, the request waits for the area again. When the time runs out, the request fails, as it does when the ACL service cannot be reached, and the decision enters the cache once it arrives. |

GeoServer logs each request failed on the wait timeout as a warning, under the
`org.geoserver.acl.authorization.cache` logger.

Duration examples:

```text
"PT20.345S" -- parses as "20.345 seconds"
"PT15M"     -- parses as "15 minutes" (where a minute is 60 seconds)
"PT10H"     -- parses as "10 hours" (where an hour is 3600 seconds)
"P2D"       -- parses as "2 days" (where a day is 24 hours or 86400 seconds)
"P2DT3H4M"  -- parses as "2 days, 3 hours and 4 minutes"
```

#### Rule changes made outside GeoServer

A cached decision serves the requests until it expires. A rule changed directly through the ACL REST API, outside
GeoServer, takes effect in GeoServer once the cached decisions expire, after `ttl`. If you manage rules through the
ACL service API, you might want a shorter `ttl`.

You can also clear the cache through the `/rest/reset` endpoint of the GeoServer REST API. For example:

```shell
curl -u admin:geoserver -X POST "http://localhost:8080/geoserver/rest/reset"
```

The web user interface clears the caches too, with the `Resource Cache -> Clear` button of the "Server Status" page.

In either case, the GeoServer logs show a message like the following, provided the logging configuration enables the
info level for the `org.geoserver.acl.authorization.cache` logger:

```text
INFO   [org.geoserver.acl.authorization.cache] - evicted 56 cached ACL authorizations
```

!!! note
    The cache time to live is not a problem when the plugin runs in [GeoServer Cloud](https://github.com/geoserver/geoserver-cloud), because the ACL Service integrates with the *GeoServer Cloud* event bus, and notifies all the running pods when a data access or admin access rule is changed, and the GeoServer microservices react immediately clearing out the authorization cache.

## Upgrading from 3.0

The [upgrade notes of GeoServer ACL](https://geoserver.org/geoserver-acl/admin_guide/upgrading/) list the changes of
3.1. For the plugin:

- The plugin checks the certificate of an HTTPS ACL service against the trust store of the JVM, and checks its host
  name. The 3.0 plugin accepted any certificate.
- A request waits at most 10 seconds for its authorization decision, then fails.
- The plugin asks for responses in [Smile](https://github.com/FasterXML/smile-format-specification), a binary JSON format, with JSON as a fallback. Set
  `geoserver.acl.client.format=json` for JSON responses.
- The rule tables of the web interface read one page of rules at a time from the ACL service, and the service answers
  the search box. The search looks for the keywords in the text criteria of a rule, such as the role or the workspace,
  and in its access. It does not search the priority or the IP address range, and a keyword in quotes is searched
  without its quotes. The data rules table cannot be sorted by priority.
- Against an ACL 3.0 service, the rule tables load all the rules each time they are displayed, as the 3.0 plugin did.
