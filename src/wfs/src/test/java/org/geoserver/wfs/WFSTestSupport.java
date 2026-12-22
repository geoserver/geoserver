/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.custommonkey.xmlunit.SimpleNamespaceContext;
import org.custommonkey.xmlunit.XMLUnit;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.FeatureTypeInfo;
import org.geoserver.data.test.CiteTestData;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.platform.Service;
import org.geoserver.test.GeoServerSystemTestSupport;
import org.geoserver.wfs.xml.v1_0_0.WFSConfiguration;
import org.junit.After;
import org.w3c.dom.Document;

/**
 * New Base support class for wfs tests.
 *
 * <p>Deriving from this test class provides the test case with preconfigured geoserver and wfs objects.
 *
 * @author Niels Charlier
 */
public abstract class WFSTestSupport extends GeoServerSystemTestSupport {
    /** @return The global wfs instance from the application context. */
    protected WFSInfo getWFS() {
        return getGeoServer().getService(WFSInfo.class);
    }

    /** @return The 1.0 service descriptor. */
    protected Service getServiceDescriptor10() {
        return (Service) GeoServerExtensions.bean("wfsService-1.0.0");
    }

    /** @return The 1.1 service descriptor. */
    protected Service getServiceDescriptor11() {
        return (Service) GeoServerExtensions.bean("wfsService-1.1.0");
    }

    /** @return The 1.0 xml configuration. */
    protected WFSConfiguration getXmlConfiguration10() {
        return (WFSConfiguration) applicationContext.getBean("wfsXmlConfiguration-1.0");
    }

    /** @return The 1.1 xml configuration. */
    protected org.geoserver.wfs.xml.v1_1_0.WFSConfiguration getXmlConfiguration11() {
        return (org.geoserver.wfs.xml.v1_1_0.WFSConfiguration) applicationContext.getBean("wfsXmlConfiguration-1.1");
    }

    @Override
    protected void setUpTestData(SystemTestData testData) throws Exception {
        super.setUpTestData(testData);
        testData.setupIAULayers(false, true);
    }

    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {

        // init xmlunit
        Map<String, String> namespaces = getNamespaces();

        CiteTestData.registerNamespaces(namespaces);

        setUpNamespaces(namespaces);
        XMLUnit.setXpathNamespaceContext(new SimpleNamespaceContext(namespaces));

        setUpInternal(testData);
    }

    public Map<String, String> getNamespaces() {
        Map<String, String> namespaces = new HashMap<>();
        namespaces.put("wfs", "http://www.opengis.net/wfs");
        namespaces.put("ows", "http://www.opengis.net/ows");
        namespaces.put("ogc", "http://www.opengis.net/ogc");
        namespaces.put("xs", "http://www.w3.org/2001/XMLSchema");
        namespaces.put("xsd", "http://www.w3.org/2001/XMLSchema");
        namespaces.put("gml", "http://www.opengis.net/gml");
        namespaces.put("xlink", "http://www.w3.org/1999/xlink");
        namespaces.put("xsi", "http://www.w3.org/2001/XMLSchema-instance");
        namespaces.put("gs", "http://geoserver.org");
        namespaces.put("soap12", "http://www.w3.org/2003/05/soap-envelope");
        return namespaces;
    }

    protected void setUpInternal(SystemTestData testData) throws Exception {}

    protected void setUpNamespaces(Map<String, String> namespaces) {}

    protected List<String> getSupportedSpatialOperatorsList(boolean wfs1_0_0) {
        return Arrays.asList(new String[] {
            "Disjoint",
            "Equals",
            "DWithin",
            "Beyond",
            "Intersect" + (wfs1_0_0 ? "" : "s"),
            "Touches",
            "Crosses",
            "Within",
            "Contains",
            "Overlaps",
            "BBOX"
        });
    }

    protected Boolean citeCompliant;

    protected void setCiteCompliant(boolean value) {
        WFSInfo wfs = getWFS();
        citeCompliant = wfs.isCiteCompliant();
        wfs.setCiteCompliant(value);
        getGeoServer().save(wfs);
    }

    @After
    public void resetCiteCompliant() {
        if (Objects.nonNull(citeCompliant)) {
            WFSInfo wfs = getWFS();
            wfs.setCiteCompliant(citeCompliant);
            getGeoServer().save(wfs);
        }
    }

    /**
     * Helper method that activates or deactivates geometries measures encoding for the feature type matching the
     * provided name.
     */
    protected static void setMeasuresEncoding(Catalog catalog, String featureTypeName, boolean encodeMeasures) {
        // get the feature type from the catalog
        FeatureTypeInfo featureTypeInfo = catalog.getFeatureTypeByName(featureTypeName);
        if (featureTypeInfo == null) {
            // ouch, feature type not found
            throw new RuntimeException(
                    "No feature type matching the provided name '%s' found.".formatted(featureTypeName));
        }
        // set encode measures and save
        featureTypeInfo.setEncodeMeasures(encodeMeasures);
        catalog.save(featureTypeInfo);
    }

    /** The location given to a namespace by the xsi:schemaLocation of the root element, or null if there is none. */
    protected static String getSchemaLocation(Document doc, String namespace) {
        String schemaLocation = doc.getDocumentElement().getAttribute("xsi:schemaLocation");
        String[] namespacesAndLocations = schemaLocation.trim().split("\\s+");
        for (int i = 0; i + 1 < namespacesAndLocations.length; i += 2) {
            if (namespacesAndLocations[i].equals(namespace)) {
                return namespacesAndLocations[i + 1];
            }
        }
        return null;
    }
}
