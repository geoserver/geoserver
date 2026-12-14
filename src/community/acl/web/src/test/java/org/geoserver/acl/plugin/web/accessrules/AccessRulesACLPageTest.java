/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 *
 * Original from GeoServer 2.24-SNAPSHOT under GPL 2.0 license (org.geoserver.geofence.server.web.GeofenceServerPageTest)
 */
package org.geoserver.acl.plugin.web.accessrules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.apache.wicket.ajax.AjaxEventBehavior;
import org.apache.wicket.ajax.markup.html.AjaxLink;
import org.apache.wicket.markup.html.form.FormComponent;
import org.apache.wicket.markup.repeater.Item;
import org.apache.wicket.markup.repeater.data.DataView;
import org.apache.wicket.util.tester.FormTester;
import org.apache.wicket.util.tester.WicketTesterHelper;
import org.geoserver.acl.domain.rules.Rule;
import org.geoserver.acl.plugin.web.accessrules.model.MutableRule;
import org.geoserver.acl.plugin.web.adminrules.model.MutableAdminRule;
import org.geoserver.acl.plugin.web.support.AclWicketTestSupport;
import org.geoserver.web.wicket.GeoServerTablePanel;
import org.junit.Ignore;
import org.junit.Test;
import org.springframework.util.SerializationUtils;

public class AccessRulesACLPageTest extends AclWicketTestSupport {

    @Test
    public void testLoads() {
        tester.startPage(AccessRulesACLPage.class);
        tester.assertNoErrorMessage();
    }

    @Test
    public void testSimulatorView() {
        insertTwoRules();
        tester.startPage(AccessRulesACLPage.class);
        assertEquals(2, rowCount());

        tester.clickLink("headerPanel:simulator");

        tester.assertNoErrorMessage();
        // no request was simulated yet, and no rule matches
        assertEquals(0, rowCount());
        tester.assertInvisible("rulesPanel:filterForm:navigatorTop");
        tester.assertInvisible("rulesPanel:navigatorBottom");
    }

    @Test
    public void testSimulatorMatches() {
        insertTwoRules();
        tester.startPage(AccessRulesACLPage.class);
        tester.clickLink("headerPanel:simulator");

        typeInSimulator("workspace", "workspace-2");

        tester.assertNoErrorMessage();
        assertEquals(List.of("workspace-2"), workspacesOfRows());
    }

    @Test
    public void testSerializable() {
        insertTwoRules();
        AccessRulesACLPage page = tester.startPage(AccessRulesACLPage.class);
        tester.clickLink("headerPanel:simulator");

        byte[] serialized = SerializationUtils.serialize(page);
        @SuppressWarnings("deprecation")
        AccessRulesACLPage deserialized = (AccessRulesACLPage) SerializationUtils.deserialize(serialized);
        assertNotNull(deserialized);
    }

    @Test
    @Ignore("TODO")
    public void testAddNewRuleLink() {
        tester.startPage(AccessRulesACLPage.class);
        tester.assertRenderedPage(AccessRulesACLPage.class);
        tester.assertComponent("addNew", AjaxLink.class);
        tester.clickLink("addNew");
        tester.assertRenderedPage(DataAccessRuleEditPage.class);

        // submit a new rule
        FormTester form = tester.newFormTester("form");
        form.submit("save");

        tester.assertRenderedPage(AccessRulesACLPage.class);

        // check the rules model
        @SuppressWarnings("unchecked")
        GeoServerTablePanel<MutableAdminRule> rulesPanel =
                (GeoServerTablePanel<MutableAdminRule>) tester.getComponentFromLastRenderedPage("rulesPanel");
        assertEquals(1, rulesPanel.getDataProvider().size());
    }

    private void insertTwoRules() {
        ruleService().insert(Rule.allow().withWorkspace("workspace-1"));
        ruleService().insert(Rule.deny().withWorkspace("workspace-2"));
    }

    // A browser sends the value of a field to each listener of its changes
    private void typeInSimulator(String fieldId, String value) {
        FormComponent<?> field =
                (FormComponent<?>) tester.getComponentFromLastRenderedPage("simulatorPanel:" + fieldId);
        List<AjaxEventBehavior> listeners = WicketTesterHelper.findAjaxEventBehaviors(field, "change");
        for (AjaxEventBehavior listener : listeners) {
            tester.getRequest().getPostParameters().setParameterValue(field.getInputName(), value);
            tester.executeBehavior(listener);
        }
    }

    private long rowCount() {
        return rows().size();
    }

    private List<String> workspacesOfRows() {
        List<String> workspaces = new ArrayList<>();
        Iterator<Item<MutableRule>> rows = rows().getItems();
        rows.forEachRemaining(row -> workspaces.add(row.getModelObject().getWorkspace()));
        return workspaces;
    }

    @SuppressWarnings("unchecked")
    private DataView<MutableRule> rows() {
        return (DataView<MutableRule>) tester.getComponentFromLastRenderedPage("rulesPanel:listContainer:items");
    }
}
