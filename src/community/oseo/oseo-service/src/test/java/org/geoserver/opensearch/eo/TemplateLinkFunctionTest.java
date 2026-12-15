/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.opensearch.eo;

import static org.junit.Assert.assertEquals;

import org.geoserver.ows.Dispatcher;
import org.geoserver.ows.Request;
import org.geoserver.ows.URLMangler;
import org.geoserver.platform.GeoServerExtensionsHelper;
import org.geotools.api.filter.FilterFactory;
import org.geotools.factory.CommonFactoryFinder;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * Tests the links built by the <code>templateLink</code> function. The class is not in the package of the function on
 * purpose: {@link OpenSearchTemplates} copies the default templates from the first folder of that package it finds in
 * the classpath, and with a test class there it would be the folder of the test classes, which has no templates.
 */
public class TemplateLinkFunctionTest {

    private static final FilterFactory FF = CommonFactoryFinder.getFilterFactory();
    private static final String TEMPLATE = "${BASE_URL}/oseo/search?uid=1";

    private String baseURL;

    @Before
    public void setUp() {
        GeoServerExtensionsHelper.init(null);
        URLMangler mangler = (base, path, kvp, type) -> base.replace(0, base.length(), baseURL);
        GeoServerExtensionsHelper.singleton("baseURLMangler", mangler, URLMangler.class);

        Request request = new Request();
        request.setHttpRequest(new MockHttpServletRequest());
        Dispatcher.REQUEST.set(request);
    }

    @After
    public void cleanUp() {
        Dispatcher.REQUEST.remove();
        GeoServerExtensionsHelper.init(null);
    }

    @Test
    public void testBaseURL() {
        assertEquals("http://localhost/geoserver/oseo/search?uid=1", buildLink(TEMPLATE, "http://localhost/geoserver"));
    }

    @Test
    public void testEveryOccurrenceIsReplaced() {
        assertEquals("a-a-a", buildLink("${BASE_URL}-${BASE_URL}-${BASE_URL}", "a"));
        assertEquals("aaa", buildLink("${BASE_URL}${BASE_URL}${BASE_URL}", "a"));
    }

    /** A value is written as it is, and is not read again as a template: it may hold anything. */
    @Test(timeout = 10000)
    public void testValueHoldingItsOwnVariable() {
        assertEquals("${BASE_URL}/oseo/search?uid=1", buildLink(TEMPLATE, "${BASE_URL}"));
        assertEquals("${BASE_URL}a/oseo/search?uid=1", buildLink(TEMPLATE, "${BASE_URL}a"));
        assertEquals("a${BASE_URL}/oseo/search?uid=1", buildLink(TEMPLATE, "a${BASE_URL}"));
        // every occurrence gets the value once
        assertEquals("${BASE_URL}a ${BASE_URL}a", buildLink("${BASE_URL} ${BASE_URL}", "${BASE_URL}a"));
    }

    /** The end of a value and what follows it in the template do not make up a variable to replace. */
    @Test(timeout = 10000)
    public void testValueIsNotJoinedWithTheTemplate() {
        assertEquals("${BASE_URL}", buildLink("${BASE_URL}BASE_URL}", "${"));
        assertEquals("${BASE_URL}", buildLink("${${BASE_URL}", "BASE_URL}"));
    }

    private String buildLink(String template, String baseURL) {
        this.baseURL = baseURL;
        return FF.function("templateLink", FF.literal(template)).evaluate(null, String.class);
    }
}
