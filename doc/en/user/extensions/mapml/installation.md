---
render_macros: true
---


# Installation

1.  Login, and navigate to **About & Status > About GeoServer** and check **Build Information** to determine the exact version of GeoServer you are running.

2.  Visit the [website download](https://geoserver.org/download) page, change the **Archive** tab, and locate your release.

    From the list of **Output Formats** extensions download **MapML**.

    - {{ release }} example: [mapml](https://sourceforge.net/projects/geoserver/files/GeoServer/{{ release }}/extensions/geoserver-{{ release }}-mapml-plugin.zip)
    - {{ snapshot }} example: [mapml]({{ nightly_extension }}mapml-plugin.zip)

    Verify that the version number in the filename corresponds to the version of GeoServer you are running (for example {{ release }} above).

3.  Extract the contents of the archive into the **`WEB-INF/lib`** directory of the GeoServer installation.

4.  Restart GeoServer.
