# Global Settings

The Global Setting page configures messaging, logging, character, and proxy settings for the entire server.

## OGC Services

Global Settings are used to configure how OGC Web Services function.

![](img/global_settings_service.png)

*Global Settings Service Configuration*

### Service Settings

#### Proxy Base URL {: #proxy_base }

GeoServer can have the capabilities documents report a proxy properly. "The Proxy Base URL" field is the base URL seen beyond a reverse proxy.

This setting is available in the Administration Console and REST API by GeoServer Administrator. This setting may also be managed using the `PROXY_BASE_URL` [application property](properties/index.md) defined by a System Administrator.

```bash
-DPROXY_BASE_URL=https://example.net/geoserver
```

The Proxy Base URL field support environment parametrization (see [Parameterize catalog settings](../datadirectory/configtemplate.md) ) by activating the JVM parameter:

```bash
-DALLOW_ENV_PARAMETRIZATION=true
```

Once activated the environment parametrization Proxy Base URL can be parameters placeholders like:

    ${proxy.base.url}

#### Use headers for Proxy URL {: #config_globalsettings_proxy_headers }

Checking this box allows a by-request modification of the proxy URL using templates (templates based on HTTP proxy headers). This setting may also be managed using the `PROXY_BASE_URL_HEADERS` boolean system property or environment variable defined by a System Administrator: setting it to true will enable the headers variables usage for proxy base URL on all workspaces, overriding any GeoServer datadir configuration.

```bash
-DPROXY_BASE_URL_HEADERS=true
```

The supported proxy headers are:

1.  **X-Forwarded-Proto** The protocol used by the request
2.  **X-Forwarded-Host** The hostname and port of the proxy URL
3.  **X-Forwarded-For** The client IP address
4.  **X-Forwarded-Path** The path of the proxy URL (this is not an official HTTP header, although it is supported by some web-servers)
5.  **Forwarded** Header that supersedes the "X-Forwarded-*" headers above. It has these components: "by", "for", "host", "proto", "path" (this component is not official, but added for consistency with `X-Forwarded-Path`)
6.  **Host** Same as `X-Forwarded`

For instance, to allow different protocols (`http` and `https`) and different hostnames, the proxy base URL field may be changed to: `${X-Forwarded-Proto}://${X-Forwarded-Host}/geoserver` The use of the `Forwarded` header is a tad more complex, as its components have to be referenced in templates with the dot-notation, as in: `{Forwarded.proto}://${Forwarded.host}/geoserver`.

Multiple templates can be put into the "Proxy Base URL". These templates provide fall-backs, since only the first one that is fully matched is used. For instance, a Proxy Base URL of `http://${X-Forwarded-Host}/geoserver http://www.foo.org/geoserver` (note: templates are space-separated) can result in either: `http://www.example.com/geoserver` (if `X-Forwarded-Host` is set to `www.example.com`) or `http://www.foo.org/geoserver` (if `X-Forwarded-Host` is not set.)

Both header names and the appended path (e.g. `/geoserver`) in templates are case-insensitive.

A request that went through more than one proxy can carry a list of values in these headers, for example `X-Forwarded-Host: www.foo.org, internal-proxy:8080`. A header with a list is treated as missing, so the next template applies. The reverse proxy should set each of these headers to a single value, replacing any value already in the request, and the proxies behind it should pass the headers on unchanged.

When environment parametrization is activated with headers support for Proxy URL, the order of evaluation is:

1.  Environment parametrization placeholders replacement (if placeholder is not found on environment variables, it remains untouched).
2.  Headers placeholders replacements.

#### Enable Global Services {: #config_globalsettings_global }

When enabled, allows access to both global services and [virtual services](virtual-services.md). When disabled, clients will only be able to access virtual services. Disabling is useful if GeoServer is hosting a large number of layers and you want to ensure that client always request limited layer lists. Disabling is also useful for security reasons.

#### Allow Per-Workspace Stored Queries {: #config_globalsettings_stored_queries }

When enabled, allows to persist Stored queries per workspace, making queries created inside a workspace available in the workspace virtual service only.

### Service Response Settings

#### Character Set {: #config_globalsettings_charset }

Specifies the global character encoding that will be used in XML responses. Default is **UTF-8**, which is recommended for most users. A full list of supported character sets is available on the [IANA Charset Registry](http://www.iana.org/assignments/character-sets).

#### Number of Decimals {: #config_globalsettings_decimals }

Configure rounding for text formats (such as GML, GeoJSON and CSV) by setting number of digits after the decimal point. Configuring an appropriate value for your dataset output is also useful in optimizing bandwidth.

- **Default**: number of decimals used when no override applies. Overrides are checked first (layer, then workspace or global settings), followed by the layer default and then this default.
  
  Default is `8`.

- **Override**: number of decimals for coordinates, by CRS code or unit of measure of the output CRS, one per line:
    
    A CRS code takes precedence over an authority, which takes precedence over a unit of measure:

    - CRS code: an EPSG number such as `28992`, `CRS84`, or `AUTHORITY:CODE` such as `IAU:49900`.
    - Authority: `EPSG` matches any CRS code from that authority.
    - Unit of measure: `m`, `km`, `degree`, `ft`, `Foot_US`.

    This allows a single service to return degree output (such as `CRS84`) with `8` decimals (about 1 mm), and `m` output (such as `EPSG:28992` ) with `2` decimals (1 cm).
    
    ```
    degree=8
    m=2
    28992=2
    EPSG=8
    CRS84=8
    IAU:49900=6
    ```


#### Verbose XML output {: #config_globalsettings_verbose_xml }

Verbose Messages, when enabled, will cause GeoServer to return XML with newlines and indents.

Because such XML responses contain a larger amount of data, and in turn requires a larger amount of bandwidth, it is recommended to use this option only for testing purposes.

### Service Error Settings

#### How to handle data and configuration problems {: #config_globalsettings_service_problems }

This setting determines how GeoServer will respond when a layer becomes inaccessible for some reason.

By default, when a layer has an error (for example, when the default style for the layer is deleted), a service exception is printed as part of the capabilities document, making the document invalid. For clients that rely on a valid capabilities document, this can effectively make a GeoServer appear to be "offline".

An administrator may prefer to configure GeoServer to simply omit the problem layer from the capabilities document, thus retaining the document integrity and allowing clients to connect to other published layers.

There are two options:

- **OGC_EXCEPTION_REPORT**: This is the default behavior. Any layer errors will show up as Service Exceptions in the capabilities document, making it invalid.

- **SKIP_MISCONFIGURED_LAYERS**: With this setting, GeoServer will elect simply to not describe the problem layer at all, removing it from the capabilities document, and preserving the integrity of the rest of the document.

  Note that having a layer "disappear" may cause other errors in client functionality.

  This is the default setting starting with GeoServer 2.11 and allows for faster startups, as the stores connectivity does not need to be checked in advance.

#### Include stack trace in service exceptions {: #config_globalsettings_service_exceptions }

Verbose exception reporting returns service exceptions with full java stack traces (similar to how they appear in geoserver log file).

By default, this setting is disabled, and GeoServer returns single-line error messages.

This setting is only recommended for local troubleshooting and debugging. The excessive level of detail, can act as security vulnerability (for example a file not found exception revealing folder structure of your server).

## Internal Settings

Global Settings are also used to control the GeoServer application as a whole.

![](img/global_settings_internal.png)

*Global Settings Internal Configuration*

### Logging Settings

#### Log Location {: #config_globalsettings_log_location }

The log file location must be set using the `GEOSERVER_LOG_LOCATION` [application property](logging.md#logging_location). A log location may be a directory or a file, and can be specified as an absolute path (e.g., **`C:\GeoServer\GeoServer.log`**) or a relative one (for example, **`geoserver.log`**). Relative paths are relative to the GeoServer data directory. Default is **`logs/geoserver.log`**.

See [Configuring the log location](logging.md#logging_location) for details (this setting is applied to the FileAppender or RollingFile `geoserverlogfile` appender).

!!! note
    As of GeoServer 3.0, the log location can no longer be set via the Admin Console or REST API. Use the `GEOSERVER_LOG_LOCATION` application property instead.

#### Logging Profile {: #config_globalsettings_log_profile }

Select a **Logging profile** to determine the amount of detail GeoServer logs during operation.

The built-in logging profiles available on the global settings page are:

- **Default Logging** (`DEFAULT_LOGGING`) --- Provides a good mix of detail without being too verbose.

  Default logging enables `CONFIG` and `INFO` messages, with a few (chatty) GeoServer and GeoTools packages reduced to `WARN`.

  This logging level is useful for seeing the incoming requests to GeoServer in order to double check that requests being received have been parsed correctly.

- **GeoServer Developer Logging** (`GEOSERVER_DEVELOPER_LOGGING`) - A verbose logging profile that includes `DEBUG` information for GeoServer activities.

  This developer profile is recommended for active debugging of GeoServer.

- **GeoTools Developer Logging** (`GEOTOOLS_DEVELOPER_LOGGING`) - A verbose logging profile that includes `DEBUG` messages for the GeoTools library.

  This developer profile is recommended for active debugging of GeoTools. This is especially good for troubleshooting rendering and data access issues.

- **Production Logging** (`PRODUCTION_LOGGING`) - Minimal logging profile, with only `WARN` log messages.

  With production level logging, only problems are written to the log files.

- **Quiet Logging** (`QUIET_LOGGING`) - Turns off logging.

- **Verbose Logging** (`VERBOSE_LOGGING`) - Provides more detail by enabling `DEBUG` messages.

  This profile is only useful when troubleshooting.

Each profile corresponds to a log4j configuration file in the GeoServer data directory (Apache [log4j](https://logging.apache.org/log4j/2.x/) is a Java-based logging utility). Additional customized profiles can be added by copying one of the built-in profiles above, in the **`logs`** folder, and editing the log4j file. Use of log4j can be disabled using `RELINQUISH_LOG4J_CONTROL` property. See [Advanced log configuration](logging.md) for more information.

#### Log to StdOut {: #config_globalsettings_log_stdout }

Standard output determines where a program writes its output data. In GeoServer, the Log to StdOut setting enables logging to the text terminal that initiated the program.

If you are running GeoServer in a large J2EE container, you might not want your container-wide logs filled with GeoServer information. Clearing this option will suppress most GeoServer logging, with only FATAL exceptions still output to the console log.

This setting can be overridden by system property, see [Advanced log configuration](logging.md) for details (this setting removes Console `stdout` appender).

#### Enable Request Logging {: #config_globalsettings_log_request }

These settings enable the logging of the requested URL, and optionally request headers and the POST requests' contents, for all requests sent to GeoServer.

- **Enable Request Logging**: Select to enable logging of incoming requests, this will include the operation (`GET`, `POST`, etc...) and the URL requested.
- **Log Request Bodies**: Select to enable logging the body of the incoming request. Text content will be logged, or the number of bytes for binary content, based on the setting Number of characters to log for incoming requests setting below.
- **Number of characters to log for incoming POST requests**: In more verbose logging levels, GeoServer will log the body of incoming requests. It will only log the initial part of the request though, since it has to store (buffer) everything that gets logged for use in the parts of GeoServer that use it normally. This setting sets the size of this buffer, in characters. A setting of **0** will disable logging the body of the request.
- **Log Request Headers**: Select to enable logging of request header information.

We recommend leaving these settings disabled in day to day operations. For more information on applying these settings and their use in troubleshooting see [troubleshooting](../production/troubleshooting.md#troubleshooting_requests).

### Catalog Settings

#### Feature type cache size {: #config_globalsettings_type_cache }

GeoServer can cache datastore connections and schemas in memory for performance reasons. The cache size should generally be greater than the number of distinct featuretypes that are expected to be accessed simultaneously. If possible, make this value larger than the total number of featuretypes on the server, but a setting too high may produce out-of-memory errors. On the other hand, a value lower than the total number of your registered featuretypes may clear and reload the resource-cache more often, which can be expensive and e.g. delay WFS-Requests in the meantime. The default value for the Feature type cache size is 100.

#### File Locking {: #config_globalsettings_locking }

This configuration settings allows control of the type of file locking used when accessing the GeoServer Data Directory. This setting is used to protect the GeoServer configuration from being corrupted by multiple parties editing simultaneously. File locking should be employed when using the REST API to configure GeoServer, and can protected GeoServer when more than one administrator is making changes concurrently.

There are three options:

- **NIO File locking**: Uses Java New IO File Locks suitable for use in a clustered environment (with multiple GeoServers sharing the same data directory).
- **In-process locking**: Used to ensure individual configuration files cannot be modified by two web administration or REST sessions at the same time.
- **Disable Locking**: No file locking is used (default).

### WebUI Settings

#### WebUI Mode {: #config_globalsettings_webui }

This configuration setting allows control over WebUI redirecting behaviour. By default, when the user loads a page that contains input, a HTTP 302 Redirect response is returned that causes a reload of that same with a generated session ID in the request parameter. This session ID allows the state of the page to be remembered after a refresh and prevents any occurrence of the 'double submit problem'. However, this behaviour is incompatible with clustering of multiple geoserver instances.

There are three options:

- **DEFAULT**: Use redirecting unless a clustering module has been loaded.
- **REDIRECT**: Always use redirecting (incompatible with clustering).
- **DO_NOT_REDIRECT**: Never use redirecting (does not remember state when reloading a page and may cause double submit).

Note that a restart of GeoServer is necessary for a change in the setting to have effect.

### Web Administration Interface Settings {: #config_globalsettings_web_admin_interface }

The Web Administration Interface Settings control how user information and metadata are displayed throughout the GeoServer Web UI. These options allow administrators to customize the visibility of user profile details (such as names and e-mail addresses) and to toggle the display of creation, modification, and user-related metadata in administration lists.

![](img/web_admin_interface.png)

#### Logged-in User Display Mode {: #config_globalsettings_web_admin_interface_loggedin_display_mode }

This setting controls which user property value is displayed after "Logged in as" in the UI header, instead of the username. These profile properties are retrieved, when available, from the active user/group service.

There are several options:

- **USERNAME**: Default mode. The user's username is displayed.
- **PREFERRED_USERNAME**: User property `preferred_username` is displayed.
- **FULL_NAME**: A concatenation of the properties `first_name` and `last_name` is displayed.
- **FALLBACK**: Displays the user's full name if available; otherwise falls back to the preferred username, and finally to the username.

If the property corresponding to the selected display mode is not available, the username is displayed.

#### Show profile columns in users list {: #config_globalsettings_web_admin_interface_show_user_profile_columns }

When enabled, additional columns are displayed in the **Users list** table of the [Users, Groups, and Roles](../security/webadmin/ugr.md) page, showing the values for `preferred_username`, `first_name`, `last_name`, and `email` user profile properties. These profile properties are retrieved, when available, from the active user/group service.

#### Email Display Mode {: #config_globalsettings_web_admin_interface_email_display_mode }

This configuration defines how user e-mail addresses are displayed in the GeoServer Web UI.

There are several options:

- **HIDDEN**: The user's e-mail address is not shown.
- **DOMAIN_ONLY**: Default mode. Only the domain part (for example, `example.com`) is displayed.
- **MASKED**: The local part (before the `@`) is masked with `*`, leaving only the first character visible. The domain part is fully visible.
- **FULL**: The complete e-mail address is displayed.

#### Reveal Email at Click {: #config_globalsettings_web_admin_interface_reveal_email_at_click }

When enabled, clicking a partially visible email address in the GeoServer Web UI reveals the complete user's email address. This setting is only available when the [Email Display Mode](#config_globalsettings_web_admin_interface_email_display_mode) option is set to **DOMAIN_ONLY** or **MASKED**.

#### Display creation timestamps on administration lists {: #config_globalsettings_web_admin_interface_display_creation }

This check box can be used to toggle the display of the Date of Creation on the administration list pages for Workspaces, Stores, Layers, Layer Groups and Styles.

The Time of Creation can be viewed by hovering the mouse cursor over the displayed dates.

#### Display modification timestamps on administration lists {: #config_globalsettings_web_admin_interface_display_modify }

This check box can be used to toggle the display of the Date of Modification on the administration list pages for Workspaces, Stores, Layers, Layer Groups and Styles.

The Time of Modification can be viewed by hovering the mouse cursor over the displayed dates.

#### Display the user who performed last modification {: #config_globalsettings_web_admin_interface_display_modifier }

This check box can be used to toggle displaying the user that performed the last modification on the administration list pages for Workspaces, Stores, Layers, Layer Groups and Styles.

## Other Settings

Additional settings for GeoServer:

![](img/others.png)

### Other settings

#### REST Disable Resource not found Logging {: #config_globalsettings_rest_notfound }

This parameter can be used to mute exception logging when doing REST operations and the requested Resource is not present. This default setting can be overridden by adding to a REST call the following parameter: **quietOnNotFound=true/false**.

#### REST PathMapper Root directory path {: #config_globalsettings_rest_root_dir }

This parameter is used by the RESTful API as the `Root Directory` for the newly uploaded files, following the structure:

    ${rootDirectory}/workspace/store[/<file>]

#### Match URLs with trailing slash

This setting determine whether GeoServer matches URLs whether or not the request has a trailing slash. If enabled a request mapped to "/ogc/collections" also matches "/ogc/collections/". A restart is required for a change to this setting to take effect.

Note that trailing slash matches may be removed entirely in future versions of GeoServer due to introduced ambiguities that can lead to security vulnerabilities. Discussion of the issue can be found in [this Spring issue](https://github.com/spring-projects/spring-framework/issues/28552).
