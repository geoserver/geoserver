/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.web.admin;

import static org.hamcrest.CoreMatchers.hasItem;
import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.apache.wicket.Component;
import org.apache.wicket.Page;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.list.ListView;
import org.apache.wicket.markup.html.panel.Panel;
import org.apache.wicket.serialize.ISerializer;
import org.apache.wicket.util.tester.TagTester;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.DataStoreInfo;
import org.geoserver.data.test.MockData;
import org.geoserver.data.test.SystemTestData;
import org.geoserver.platform.ModuleStatus;
import org.geoserver.web.GeoServerWicketTestSupport;
import org.geotools.api.data.DataAccess;
import org.junit.Before;
import org.junit.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;

public class StatusPageTest extends GeoServerWicketTestSupport {
    @Override
    protected void onSetUp(SystemTestData testData) throws Exception {
        super.onSetUp(testData);

        // print(tester.getLastRenderedPage(), true, true);
    }

    @Before
    public void setupTests() {
        login();
        tester.startPage(StatusPage.class);
    }

    @Test
    public void testValues() throws Exception {
        // the page does not connect to stores anymore, make sure at least one resource is cached
        getCatalog().getResourcePool().getCRS("EPSG:4326");
        tester.startPage(StatusPage.class);
        tester.assertRenderedPage(StatusPage.class);
        tester.assertLabel("tabs:panel:locks", "0");
        tester.assertLabel("tabs:panel:jai.memory.used", "0 KB");

        Label resourceCache = (Label) tester.getComponentFromLastRenderedPage("tabs:panel:resourceCache");
        assertNotEquals("0", resourceCache.getDefaultModelObjectAsString());
    }

    @Test
    public void testFreeLocks() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:panel:free.locks", false);
        tester.assertRenderedPage(StatusPage.class);
    }

    @Test
    public void testFreeMemory() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:panel:free.memory", false);
        tester.assertRenderedPage(StatusPage.class);
    }

    @Test
    public void testFreeMemoryJAI() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:panel:free.memory.jai", false);
        tester.assertRenderedPage(StatusPage.class);
    }

    @Test
    public void testClearCache() throws IOException {
        tester.assertRenderedPage(StatusPage.class);

        // Use the cache prior to testing clear
        // and trigger a model reload with unrelated action
        getCatalog().getResourcePool().getCRS("EPSG:900913");
        tester.clickLink("tabs:panel:free.memory.jai", false);

        tester.assertRenderedPage(StatusPage.class);
        Label resourceCache = (Label) tester.getComponentFromLastRenderedPage("tabs:panel:resourceCache");
        int before = Integer.valueOf(resourceCache.getDefaultModelObjectAsString());

        tester.clickLink("tabs:panel:clear.resourceCache", true);
        tester.assertRenderedPage(StatusPage.class);

        resourceCache = (Label) tester.getComponentFromLastRenderedPage("tabs:panel:resourceCache");
        int after = Integer.valueOf(resourceCache.getDefaultModelObjectAsString());

        assertTrue("cleared", before > after);
    }

    @Test
    public void testReloadConfig() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:panel:reload.catalogConfig", true);
        tester.assertRenderedPage(StatusPage.class);
    }

    @Test
    public void testReload() throws Exception {
        // the status page was rendered as expected
        tester.assertRenderedPage(StatusPage.class);

        // now force a config reload
        getGeoServer().reload();

        // force the page reload
        login();
        tester.startPage(StatusPage.class);

        // check we did not NPE
        tester.assertRenderedPage(StatusPage.class);
    }

    @Test
    public void testModuleStatusPanel() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        tester.assertContains("gs-main");
    }

    @SuppressWarnings("unchecked")
    @Test
    public void testModuleStatusPanelOrder() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        tester.assertContains("gs-main");
        Component component = tester.getComponentFromLastRenderedPage("tabs:panel:listViewContainer:modules");
        assertThat(component, instanceOf(ListView.class));
        List<ModuleStatus> statuses = ((ListView<ModuleStatus>) component).getList();
        List<String> modules = statuses.stream().map(ModuleStatus::getModule).collect(Collectors.toList());

        // verify that the expected modules are present
        assertThat(modules, hasItem("gs-main"));
        assertThat(modules, hasItem("gs-web-core"));
        assertThat(modules, hasItem("jvm"));

        // check the modules are sorted the way the panel sorts them, by category and then by name.
        // Sorting by module id looks the same only while every module is in the same category
        Comparator<ModuleStatus> order = Comparator.comparing(ModuleStatus::getCategory)
                .thenComparing(ModuleStatus::getName, String::compareToIgnoreCase);
        List<String> sorted =
                statuses.stream().sorted(order).map(ModuleStatus::getModule).collect(Collectors.toList());
        assertEquals(sorted, modules);
    }

    @Test
    public void testModuleStatusPanelVersion() {
        tester.assertRenderedPage(StatusPage.class);

        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        tester.assertContains("jvm");

        @SuppressWarnings("unchecked")
        ListView<ModuleStatus> modules = (ListView<ModuleStatus>)
                tester.getComponentFromLastRenderedPage("tabs:panel:listViewContainer:modules");
        int index = 0;
        int found = -1;
        for (ModuleStatus item : modules.getList()) {
            if (item.getModule().equals("jvm")) {
                assertEquals(
                        System.getProperty("java.version"), item.getVersion().get());
                found = index;
            }
            index++;
        }
        if (found == -1) {
            fail("Module jvm not found, required for version check");
        }
        Component version =
                tester.getComponentFromLastRenderedPage("tabs:panel:listViewContainer:modules:" + found + ":version");
        assertTrue(version instanceof Label);
        assertNotNull(version.getDefaultModelObjectAsString());
        assertEquals(
                System.getProperty("java.version"),
                version.getDefaultModelObjectAsString().trim());
    }

    @Test
    public void testModuleStatusPopup() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        tester.clickLink("tabs:panel:listViewContainer:modules:0:msg", true);
        tester.assertRenderedPage(StatusPage.class);
        tester.assertContains("GeoServer Main");
        tester.assertContains("gs-main");
        tester.assertContains("Message:");
    }

    @Test
    public void testModuleStatusPanelCachingImages() {
        // test that icons are rendered as CSS icon elements (gs-icon-*), not img tags
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        List<TagTester> icons = TagTester.createTags(
                tester.getLastResponseAsString(),
                tag -> tag.getName().equalsIgnoreCase("i")
                        && tag.getAttribute("class") != null
                        && tag.getAttribute("class").toString().contains("gs-icon"),
                false);
        assertThat(icons, not(empty()));
        icons.stream()
                .map(icon -> icon.getAttribute("class"))
                .forEach(cls -> assertThat(cls, containsString("gs-icon")));
    }

    @Test
    public void testExtraTabExists() {
        // render the page, GeoServer status tab is show
        tester.assertRenderedPage(StatusPage.class);
        // click on the extra tab link
        tester.clickLink("tabs:tabs-container:tabs:4:link", true);
        // render extra tab content
        tester.assertRenderedPage(StatusPage.class);
        // check that extra tab content was rendered
        tester.assertContains("extra tab content");
        // check that the tab has the correct title
        Component component = tester.getComponentFromLastRenderedPage("tabs:tabs-container:tabs:4:link:title");
        assertThat(component, instanceOf(Label.class));
        Label label = (Label) component;
        assertThat(label.getDefaultModel(), notNullValue());
        assertThat(label.getDefaultModel().getObject(), is("extra"));
    }

    @Test
    public void testExtraTabPageSerializes() {
        tester.assertRenderedPage(StatusPage.class);
        tester.clickLink("tabs:tabs-container:tabs:4:link", true);
        // the tab holds the definition, so a definition that cannot be serialized makes the whole
        // page impossible to store, and Wicket returns null instead of bytes
        ISerializer serializer = tester.getApplication().getFrameworkSettings().getSerializer();
        assertNotNull(serializer.serialize(tester.getLastRenderedPage()));
    }

    /** Extra tab definition that will be added to GeoServer status page. */
    @SuppressWarnings("serial")
    public static final class ExtraTabDefinition implements StatusPage.TabDefinition {

        @Override
        public String getTitleKey() {
            return "StatusPageTest.extra";
        }

        @Override
        public Panel createPanel(String panelId, Page containerPage) {
            return new ExtraTabPanel(panelId);
        }
    }

    @Test
    public void redirectUnauthorizedToLogin() throws Exception {
        logout();
        MockHttpServletResponse response =
                getAsServletResponse("web/wicket/bookmarkable/org.geoserver.web.admin" + ".StatusPage");
        assertEquals(HttpStatus.FOUND.value(), response.getStatus());
        assertEquals("./org.geoserver.web.GeoServerLoginPage", response.getHeader("Location"));
    }

    @Test
    public void testTabSwitch() {
        // render the page, GeoServer status tab is show
        tester.assertRenderedPage(StatusPage.class);
        // click on the system status tab
        tester.clickLink("tabs:tabs-container:tabs:2:link", true);
        // render the system monitoring information
        tester.assertRenderedPage(StatusPage.class);
        // check that we have system monitoring tab expected content
        tester.assertContains("CPUs");
        // now click on modules tab
        tester.clickLink("tabs:tabs-container:tabs:1:link", true);
        // no rendering error should happen
        tester.assertRenderedPage(StatusPage.class);
        // check that we have a valid content
        tester.assertContains("gs-main");
    }

    @Test
    public void testStatusPageDoesNotConnectToStores() throws Exception {
        // start from a pool with no connected data store
        Catalog catalog = getCatalog();
        Map<String, DataAccess> dataStoreCache = catalog.getResourcePool().getDataStoreCache();
        dataStoreCache.clear();

        tester.startPage(StatusPage.class);
        tester.assertRenderedPage(StatusPage.class);
        tester.assertLabel("tabs:panel:locks", "0");
        // the page must not connect to the data stores just to count them
        assertTrue("Status page connected to data stores: " + dataStoreCache.keySet(), dataStoreCache.isEmpty());
        int notConnected = getConnections();

        // a connected store is counted
        DataStoreInfo store = catalog.getDataStoreByName(MockData.CITE_PREFIX);
        assertNotNull(store.getDataStore(null));
        tester.startPage(StatusPage.class);
        tester.assertRenderedPage(StatusPage.class);
        assertEquals(notConnected + 1, getConnections());
        assertEquals(1, dataStoreCache.size());
    }

    private int getConnections() {
        Label connections = (Label) tester.getComponentFromLastRenderedPage("tabs:panel:connections");
        return Integer.parseInt(connections.getDefaultModelObjectAsString());
    }
}
