/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.web;

import static org.geoserver.pgstac.PgStacServiceInfo.ServiceLevel.TRANSACTIONAL;
import static org.geotools.jdbc.JDBCJNDIDataStoreFactory.JNDI_REFNAME;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.commons.dbcp.BasicDataSource;
import org.apache.wicket.Component;
import org.apache.wicket.feedback.FeedbackMessage;
import org.apache.wicket.markup.html.list.ListItem;
import org.apache.wicket.markup.html.list.ListView;
import org.apache.wicket.markup.html.panel.EmptyPanel;
import org.apache.wicket.request.mapper.parameter.PageParameters;
import org.apache.wicket.util.tester.FormTester;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.pgstac.PgStacServiceInfo;
import org.geoserver.pgstac.PgStacTestResource;
import org.geoserver.web.GeoServerWicketTestSupport;
import org.geoserver.web.data.store.panel.ParamPanel;
import org.geotools.util.factory.GeoTools;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Test;

public class PgStacAdminPageTest extends GeoServerWicketTestSupport {

    @ClassRule
    public static final PgStacTestResource PGSTAC = new PgStacTestResource();

    private static final String PANEL = "tabs:panel:initial:";

    private static final String TEST_LINK = "form:" + PANEL + "connectionForm:test";

    private static final String CONNECTION_TYPE = PANEL + "connectionForm:connectionType";

    private static final String PARAMETERS = PANEL + "connectionForm:connection:parameters";

    @Before
    public void reset() {
        setConnection(PGSTAC.getConnectionParameters());
        login();
    }

    @Test
    public void testSave() throws Exception {
        openServiceTab();
        FormTester form = tester.newFormTester("form");
        form.setValue(PANEL + "maxFeatures", "50");
        form.select(PANEL + "serviceLevel", 1);
        form.submit("apply");
        tester.assertNoErrorMessage();

        PgStacServiceInfo info = getGeoServer().getService(PgStacServiceInfo.class);
        assertEquals(50, info.getMaxFeatures());
        assertEquals(TRANSACTIONAL, info.getServiceLevel());
        // the connection went through the PostGIS form and came back unchanged
        Map<String, Serializable> expected = PGSTAC.getConnectionParameters();
        assertEquals(expected.get("passwd"), info.getConnectionParameters().get("passwd"));
        assertEquals(expected.get("database"), info.getConnectionParameters().get("database"));
    }

    @Test
    public void testConnectionFormShowsPoolParameters() {
        openServiceTab();
        ListView<?> parameters = (ListView<?>) tester.getComponentFromLastRenderedPage("form:" + PARAMETERS);
        List<Object> shown = new ArrayList<>();
        for (Component child : parameters) {
            ListItem<?> item = (ListItem<?>) child;
            if (!(item.get("parameterPanel") instanceof EmptyPanel)) shown.add(item.getModelObject());
        }
        assertThat(
                shown,
                containsInAnyOrder(
                        "host",
                        "port",
                        "database",
                        "user",
                        "passwd",
                        "SSL mode",
                        "max connections",
                        "min connections",
                        "Connection timeout",
                        "validate connections",
                        "Test while idle",
                        "Evictor run periodicity",
                        "Max connection idle time",
                        "Evictor tests per run",
                        "Max open prepared statements"));
    }

    @Test
    public void testJndiConnection() throws Exception {
        String name = "java:comp/env/jdbc/pgstac";
        BasicDataSource containerPool = PGSTAC.createDataSource();
        try {
            PgStacTestResource.bindJndi(Map.of(name, containerPool));
            openServiceTab();
            tester.newFormTester("form").select(CONNECTION_TYPE, 1);
            tester.executeAjaxEvent("form:" + CONNECTION_TYPE, "change");
            String jndiName = parameterPath(JNDI_REFNAME.key);

            tester.newFormTester("form").setValue(jndiName, name);
            tester.clickLink(TEST_LINK, true);
            assertThat(messages(FeedbackMessage.INFO), contains(startsWith("Connected, PgSTAC version 0.10.")));

            FormTester form = tester.newFormTester("form");
            form.setValue(jndiName, name);
            form.submit("apply");
            tester.assertNoErrorMessage();
            Map<String, Serializable> saved =
                    getGeoServer().getService(PgStacServiceInfo.class).getConnectionParameters();
            assertEquals(name, saved.get(JNDI_REFNAME.key));
            assertThat(saved, not(hasKey("host")));
        } finally {
            GeoTools.clearInitialContext();
            containerPool.close();
        }
    }

    /** The path of the input of a connection parameter, relative to the page form. */
    private String parameterPath(String key) {
        ListView<?> parameters = (ListView<?>) tester.getComponentFromLastRenderedPage("form:" + PARAMETERS);
        for (Component item : parameters) {
            if (!key.equals(item.getDefaultModelObject())) continue;
            // the input sits in a feedback border, whose markup path the panel knows
            ParamPanel<?> panel = (ParamPanel<?>) ((ListItem<?>) item).get("parameterPanel");
            return panel.getFormComponent().getPageRelativePath().substring("form:".length());
        }
        throw new AssertionError("No " + key + " parameter in the form");
    }

    @Test
    public void testGlobalOnly() throws Exception {
        // a workspace link, as the workspace pages build for services
        tester.startPage(PgStacAdminPage.class, new PageParameters().add("workspace", "sf"));
        tester.assertInvisible("form:workspace");
        tester.newFormTester("form").submit("apply");
        tester.assertNoErrorMessage();

        WorkspaceInfo sf = getCatalog().getWorkspaceByName("sf");
        assertNull(getGeoServer().getFacade().getService(sf, PgStacServiceInfo.class));
    }

    @Test
    public void testConnectionCheck() throws Exception {
        openServiceTab();
        tester.clickLink(TEST_LINK, true);
        tester.assertNoErrorMessage();
        assertThat(messages(FeedbackMessage.INFO), contains(startsWith("Connected, PgSTAC version 0.10.")));
    }

    @Test
    public void testConnectionCheckFails() throws Exception {
        Map<String, Serializable> params = PGSTAC.getConnectionParameters();
        params.put("passwd", "wrong");
        setConnection(params);

        openServiceTab();
        tester.clickLink(TEST_LINK, true);
        assertThat(messages(FeedbackMessage.ERROR), contains(startsWith("Connection failed: ")));
    }

    private void openServiceTab() {
        tester.startPage(PgStacAdminPage.class);
        tester.clickLink("form:tabs:tabs-container:tabs:1:link");
    }

    private List<String> messages(int level) {
        return tester.getMessages(level).stream().map(Object::toString).toList();
    }

    private void setConnection(Map<String, Serializable> params) {
        GeoServer gs = getGeoServer();
        PgStacServiceInfo info = gs.getService(PgStacServiceInfo.class);
        info.setConnectionParameters(params);
        gs.save(info);
    }
}
