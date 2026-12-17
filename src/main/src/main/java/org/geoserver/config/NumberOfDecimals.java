/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.config;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.measure.Unit;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.catalog.MetadataMap;
import org.geotools.api.referencing.ReferenceIdentifier;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.api.referencing.crs.SingleCRS;
import org.geotools.measure.Units;
import org.geotools.referencing.CRS;
import org.geotools.util.logging.Logging;

/**
 * Number of decimals used when encoding numeric values, such as coordinates values resolved for an output coordinate
 * reference system.
 *
 * <p>The number of decimals override is stored in the metadata map of {@link SettingsInfo} and {@link FeatureTypeInfo}
 * under {@link #OVERRIDE}, as lines of {@code key=decimals}:
 *
 * <p>A CRS code takes precedence over an authority, which takes precedence over a unit of measure:
 *
 * <ul>
 *   <li>CRS code: {@code 28992} (EPSG assumed), {@code CRS84}, {@code IAU:49900}
 *   <li>Authority, matching any CRS code from that authority: {@code EPSG}
 *   <li>Unit of measure of the CRS: {@code m}, {@code km}, {@code degree}, {@code ft}, {@code Foot_US}
 *   <li>Keys that cannot be parsed are logged and ignored
 * </ul>
 *
 * Standard resolution order, the first value found is used:
 *
 * <ul>
 *   <li>Layer override
 *   <li>Settings override
 *   <li>Layer number of decimals (if greater than zero)
 *   <li>Settings number of decimals
 * </ul>
 */
public class NumberOfDecimals {

    static final Logger LOGGER = Logging.getLogger(NumberOfDecimals.class);

    /** Metadata map key for the number of decimals override by CRS code, authority or unit. */
    public static final String OVERRIDE = "numDecimalsOverride";

    private NumberOfDecimals() {}

    /**
     * Number of decimals for a layer, without falling back to settings default.
     *
     * @param featureType layer configuration, may be null
     * @param settings workspace or global settings
     * @param crs output coordinate reference system, may be null
     * @return number of decimals, or -1 if no override or layer number of decimals applies
     */
    public static int getNumDecimals(
            FeatureTypeInfo featureType, SettingsInfo settings, CoordinateReferenceSystem crs) {
        if (featureType != null) {
            int override = lookup(featureType.getMetadata(), crs);
            if (override >= 0) {
                return override;
            }
        }
        if (settings != null) {
            int override = lookup(settings.getMetadata(), crs);
            if (override >= 0) {
                return override;
            }
        }
        if (featureType != null && featureType.getNumDecimals() > 0) {
            return featureType.getNumDecimals();
        }
        return -1;
    }

    /**
     * Number of decimals for settings, falling back to the settings default.
     *
     * @param settings workspace or global settings
     * @param crs output coordinate reference system, may be null
     * @return number of decimals
     */
    public static int getNumDecimals(SettingsInfo settings, CoordinateReferenceSystem crs) {
        int override = lookup(settings.getMetadata(), crs);
        if (override >= 0) {
            return override;
        }
        return settings.getNumDecimals();
    }

    /**
     * Look up number of decimals override stored in metadata.
     *
     * @param metadata metadata map, may be null
     * @param crs output coordinate reference system, may be null
     * @return number of decimals, or -1 if not found
     */
    static int lookup(MetadataMap metadata, CoordinateReferenceSystem crs) {
        if (metadata == null || crs == null) {
            return -1;
        }
        String override = metadata.get(OVERRIDE, String.class);
        if (override == null || override.isBlank()) {
            return -1;
        }
        return lookup(parse(override), crs);
    }

    /**
     * Look up number of decimals by CRS code, then by CRS authority, and then by the unit of measure of the CRS.
     *
     * @param override number of decimals by key
     * @param crs output coordinate reference system
     * @return number of decimals, or {@code -1} if not found
     */
    static int lookup(Map<String, Integer> override, CoordinateReferenceSystem crs) {
        for (Map.Entry<String, Integer> entry : override.entrySet()) {
            if (isCRSKey(entry.getKey()) && matchesCRS(entry.getKey(), crs)) {
                return entry.getValue();
            }
        }
        for (Map.Entry<String, Integer> entry : override.entrySet()) {
            if (!isCRSKey(entry.getKey()) && matchesAuthority(entry.getKey(), crs)) {
                return entry.getValue();
            }
        }
        Unit<?> unit = getUnit(crs);
        if (unit == null) {
            return -1;
        }
        for (Map.Entry<String, Integer> entry : override.entrySet()) {
            if (!isCRSKey(entry.getKey()) && matchesUnit(entry.getKey(), unit)) {
                return entry.getValue();
            }
        }
        return -1;
    }

    /**
     * Parse lines of {@code key=decimals}, skipping blank lines and values that are not a number.
     *
     * @param text number of decimals override
     * @return number of decimals by key, in the order provided
     */
    public static Map<String, Integer> parse(String text) {
        Map<String, Integer> override = new LinkedHashMap<>();
        if (text == null) {
            return override;
        }
        for (String line : text.split("\\R")) {
            int split = line.lastIndexOf('=');
            if (split == -1) {
                continue;
            }
            String key = line.substring(0, split).trim();
            String value = line.substring(split + 1).trim();
            try {
                override.put(key, Integer.parseInt(value));
            } catch (NumberFormatException huh) {
                LOGGER.fine("Number of decimals '" + value + "' for '" + key + "' ignored");
            }
        }
        return override;
    }

    /**
     * Check if key is a CRS code rather than a unit of measure.
     *
     * @param key override key
     * @return true for {@code AUTHORITY:CODE}, an EPSG number, or {@code CRS84}
     */
    static boolean isCRSKey(String key) {
        return key.contains(":") || key.chars().allMatch(Character::isDigit) || "CRS84".equalsIgnoreCase(key);
    }

    /**
     * Compare CRS key with output CRS identifiers (ignoring axis order), and then by decoding the key.
     *
     * <p>Has some special handling for {@code CRS84} which is built-in to WMS 1.3.0.
     *
     * @param key CRS key
     * @param crs output coordinate reference system
     * @return true if CRS matches
     */
    static boolean matchesCRS(String key, CoordinateReferenceSystem crs) {
        String code = key;
        if (key.chars().allMatch(Character::isDigit)) {
            code = "EPSG:" + key;
        } else if ("CRS84".equalsIgnoreCase(key) || "OGC:CRS84".equalsIgnoreCase(key)) {
            code = "CRS:84";
        }
        if (matchesIdentifier(code, crs)) {
            return true;
        }
        try {
            return CRS.equalsIgnoreMetadata(CRS.decode(code), crs);
        } catch (Exception eek) {
            LOGGER.log(Level.FINE, "Number of decimals CRS '" + key + "' ignored", eek);
            return false;
        }
    }

    /**
     * Compare code with the identifiers of the output CRS.
     *
     * @param code CRS code as {@code AUTHORITY:CODE}
     * @param crs output coordinate reference system
     * @return true if an identifier matches
     */
    static boolean matchesIdentifier(String code, CoordinateReferenceSystem crs) {
        for (ReferenceIdentifier identifier : crs.getIdentifiers()) {
            String id = identifier.getCodeSpace() + ":" + identifier.getCode();
            if (code.equalsIgnoreCase(id)) {
                return true;
            }
            if ("CRS:84".equalsIgnoreCase(code) && "OGC:CRS84".equalsIgnoreCase(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compare authority key with the identifiers of the output CRS.
     *
     * @param key authority such as {@code EPSG}
     * @param crs output coordinate reference system
     * @return true if an identifier is defined by the authority
     */
    static boolean matchesAuthority(String key, CoordinateReferenceSystem crs) {
        for (ReferenceIdentifier identifier : crs.getIdentifiers()) {
            if (key.equalsIgnoreCase(identifier.getCodeSpace())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parse unit key and compare with CRS unit of measure.
     *
     * @param key unit of measure label
     * @param unit unit of measure of the output CRS
     * @return true if units are equivalent
     */
    static boolean matchesUnit(String key, Unit<?> unit) {
        try {
            return Units.equals(Units.parseUnit(key), unit);
        } catch (Exception eek) {
            LOGGER.log(Level.FINE, "Number of decimals unit '" + key + "' ignored", eek);
            return false;
        }
    }

    /**
     * Unit of measure of the first axis of the horizontal CRS.
     *
     * @param crs output coordinate reference system
     * @return unit of measure, or null if not available
     */
    static Unit<?> getUnit(CoordinateReferenceSystem crs) {
        SingleCRS horizontal = CRS.getHorizontalCRS(crs);
        if (horizontal == null) {
            return null;
        }
        return horizontal.getCoordinateSystem().getAxis(0).getUnit();
    }
}
