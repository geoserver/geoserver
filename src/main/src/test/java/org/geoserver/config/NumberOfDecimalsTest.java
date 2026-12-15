/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.config;

import static org.junit.Assert.assertEquals;

import java.util.Map;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.catalog.impl.FeatureTypeInfoImpl;
import org.geoserver.config.impl.SettingsInfoImpl;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.geotools.referencing.cs.DefaultEllipsoidalCS;
import org.geotools.referencing.datum.DefaultGeodeticDatum;
import org.junit.Before;
import org.junit.Test;

public class NumberOfDecimalsTest {

    static final String EXAMPLE = "degree=8\nm=4\n28992=2\nCRS84=7\n";

    SettingsInfo settings;

    FeatureTypeInfo featureType;

    @Before
    public void setUp() {
        settings = new SettingsInfoImpl();
        settings.setNumDecimals(3);
        featureType = new FeatureTypeInfoImpl(null);
    }

    @Test
    public void testParse() {
        Map<String, Integer> perUnit = NumberOfDecimals.parse("degree = 8\r\n\nIAU:49900=6\nm=x\nnone");
        assertEquals(Map.of("degree", 8, "IAU:49900", 6), perUnit);
    }

    @Test
    public void testSettingsDefault() throws Exception {
        assertEquals(3, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:28992")));
        assertEquals(3, NumberOfDecimals.getNumDecimals(settings, null));
        assertEquals(-1, NumberOfDecimals.getNumDecimals(featureType, settings, CRS.decode("EPSG:28992")));
    }

    @Test
    public void testSettingsPerUnit() throws Exception {
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, EXAMPLE);

        assertEquals(2, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:28992")));
        assertEquals(4, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:3857")));
        assertEquals(8, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:4326")));
        assertEquals(7, NumberOfDecimals.getNumDecimals(settings, DefaultGeographicCRS.WGS84));
        assertEquals(7, NumberOfDecimals.getNumDecimals(settings, CRS.decode("CRS:84")));
        assertEquals(3, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:2227")));
        assertEquals(3, NumberOfDecimals.getNumDecimals(settings, null));
        assertEquals(2, NumberOfDecimals.getNumDecimals(featureType, settings, CRS.decode("EPSG:28992")));
    }

    @Test
    public void testCRS84Spellings() throws Exception {
        for (String key : new String[] {"CRS84", "OGC:CRS84", "CRS:84"}) {
            settings.getMetadata().put(NumberOfDecimals.OVERRIDE, "degree=8\n" + key + "=7");
            assertEquals(key, 7, NumberOfDecimals.getNumDecimals(settings, DefaultGeographicCRS.WGS84));
            assertEquals(key, 7, NumberOfDecimals.getNumDecimals(settings, CRS.decode("CRS:84")));
            assertEquals(
                    key,
                    7,
                    NumberOfDecimals.getNumDecimals(
                            settings, CRS.decode("http://www.opengis.net/def/crs/OGC/1.3/CRS84")));
        }
    }

    @Test
    public void testAxisOrder() throws Exception {
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, "degree=8\n4326=6");

        assertEquals(6, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:4326", true)));
        assertEquals(6, NumberOfDecimals.getNumDecimals(settings, CRS.decode("urn:ogc:def:crs:EPSG::4326")));
        assertEquals(8, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:4258")));
    }

    @Test
    public void testAuthority() throws Exception {
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, "degree=8\nm=4\n28992=2\nEPSG=6");

        assertEquals(2, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:28992")));
        assertEquals(6, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:3857")));
        assertEquals(6, NumberOfDecimals.getNumDecimals(settings, CRS.decode("urn:ogc:def:crs:EPSG::4326")));
        CoordinateReferenceSystem custom =
                new DefaultGeographicCRS("custom", DefaultGeodeticDatum.WGS84, DefaultEllipsoidalCS.GEODETIC_2D);
        assertEquals(8, NumberOfDecimals.getNumDecimals(settings, custom));
    }

    @Test
    public void testFeetUnits() throws Exception {
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, "ft=1\nFoot_US=2");

        assertEquals(2, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:2227")));
        assertEquals(1, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:2222")));
    }

    @Test
    public void testLayerPrecedence() throws Exception {
        CoordinateReferenceSystem rd = CRS.decode("EPSG:28992");
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, EXAMPLE);

        featureType.setNumDecimals(5);
        assertEquals(2, NumberOfDecimals.getNumDecimals(featureType, settings, rd));
        assertEquals(5, NumberOfDecimals.getNumDecimals(featureType, settings, CRS.decode("EPSG:2227")));

        featureType.getMetadata().put(NumberOfDecimals.OVERRIDE, "m=1");
        assertEquals(1, NumberOfDecimals.getNumDecimals(featureType, settings, rd));
        assertEquals(8, NumberOfDecimals.getNumDecimals(featureType, settings, CRS.decode("EPSG:4326")));
    }

    @Test
    public void testInvalidKeysIgnored() throws Exception {
        settings.getMetadata().put(NumberOfDecimals.OVERRIDE, "FOO:1=1\nbanana=2\nm=4");

        assertEquals(4, NumberOfDecimals.getNumDecimals(settings, CRS.decode("EPSG:28992")));
    }
}
