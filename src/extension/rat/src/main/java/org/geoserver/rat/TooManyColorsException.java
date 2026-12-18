/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rat;

/** Thrown when a raster attribute table carries more distinct colors than a color map can have. */
public class TooManyColorsException extends IllegalArgumentException {

    public TooManyColorsException(String message) {
        super(message);
    }
}
