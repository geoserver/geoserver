/* (c) 2023 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.acl.plugin.web.components;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.apache.wicket.Component;
import org.apache.wicket.markup.html.list.ListView;
import org.apache.wicket.markup.repeater.OddEvenItem;
import org.apache.wicket.markup.repeater.data.DataView;
import org.apache.wicket.util.tester.FormTester;
import org.apache.wicket.util.tester.TagTester;
import org.geoserver.acl.domain.adminrules.AdminRule;
import org.geoserver.acl.domain.adminrules.AdminRuleAdminService;
import org.geoserver.acl.plugin.web.adminrules.model.AdminRulesTableDataProvider;
import org.geoserver.acl.plugin.web.adminrules.model.MutableAdminRule;
import org.geoserver.acl.plugin.web.support.AclWicketTestSupport;
import org.geoserver.web.wicket.GeoServerDataProvider.Property;
import org.geoserver.web.wicket.GeoServerTablePanel;
import org.geoserver.web.wicket.ImageAjaxLink;
import org.junit.After;
import org.junit.Test;

@SuppressWarnings("unused")
public class RulesTablePanelTest extends AclWicketTestSupport {

    private static final String HIDDEN = "visibility-hidden";

    private static final String VISIBLE = "visibility-visible";

    private static final Pattern INLINE_STYLE = Pattern.compile("\\sstyle=\"[^\"]*\"");

    List<AdminRule> createTestRules(final int count) {
        AdminRuleAdminService adminService = adminService();
        assertEquals(0, adminService.count());
        IntStream.rangeClosed(1, count).mapToObj(this::testRule).forEach(adminService::insert);
        return adminService.getAll().collect(Collectors.toList());
    }

    private AdminRule testRule(int i) {
        return AdminRule.user().withRolename("ROLE_" + i).withWorkspace("workspace-" + i);
    }

    // The table keeps the search text in the session, and the tests of this class share one session
    @After
    public void forgetSearchText() {
        tester.getSession().removeAttribute(GeoServerTablePanel.FILTER_INPUTS);
    }

    @Test
    public void testEmpty() {
        RulesDataProvider<MutableAdminRule> data = new AdminRulesTableDataProvider();
        assertEquals(0, data.size());

        RulesTablePanel<MutableAdminRule> table =
                tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", data));

        // print(table, false, false);
        assertEquals(0, table.getDataProvider().size());

        tester.assertNoErrorMessage();
        // selectable = true
        tester.assertVisible("rulesPanel:listContainer:selectAllContainer:selectAll");
    }

    @Test
    public void testRows() {
        createTestRules(10);

        AdminRulesTableDataProvider data = new AdminRulesTableDataProvider();
        assertEquals(10, data.size());

        RulesTablePanel<MutableAdminRule> table =
                tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", data));

        assertEquals(10, table.getDataProvider().size());

        tester.assertNoErrorMessage();
        // print(table, true, true);

        List<Property<MutableAdminRule>> expectedProperties = data.getProperties();
        for (int i = 1; i <= 10; i++) {
            String itemPath = "rulesPanel:listContainer:items:" + i;
            tester.assertComponent(itemPath, OddEvenItem.class);

            @SuppressWarnings("unchecked")
            ListView<MutableAdminRule> listView =
                    (ListView<MutableAdminRule>) tester.getComponentFromLastRenderedPage(itemPath + ":itemProperties");
            assertNotNull(listView);

            tester.assertComponent(itemPath + ":itemProperties:5:component:up", ImageAjaxLink.class);
            tester.assertComponent(itemPath + ":itemProperties:5:component:down", ImageAjaxLink.class);
            tester.assertComponent(itemPath + ":itemProperties:5:component:edit", ImageAjaxLink.class);
        }
    }

    @Test
    public void testUpDown() {
        List<AdminRule> rules = createTestRules(3);
        List<MutableAdminRule> mutableRules =
                rules.stream().map(MutableAdminRule::new).collect(Collectors.toList());

        AdminRulesTableDataProvider data = spy(new AdminRulesTableDataProvider());

        RulesTablePanel<MutableAdminRule> table =
                tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", data));

        tester.assertNoErrorMessage();

        // move item 1 down
        tester.clickLink("rulesPanel:listContainer:items:1:itemProperties:5:component:down:link");
        MutableAdminRule rule = mutableRules.get(0).clone();
        rule.setPriority(2); // priority is changed after moveDown
        verify(data, times(1)).moveDown(eq(rule));

        // move item 1 up
        //        print(table, true, true);
        // tester.clickLink("rulesPanel:listContainer:items:3:itemProperties:5:component:up:link");
        // note we have to use items:6 instead of items:3 since the table is not reusing items and
        // hence creates items with new ids on each update
        tester.clickLink("rulesPanel:listContainer:items:6:itemProperties:5:component:up:link");
        rule = mutableRules.get(2).clone();
        assertEquals(3, rule.getPriority());
        rule.setPriority(2); // priority is changed after moveUp
        verify(data, times(1)).moveUp(eq(rule));
    }

    @Test
    public void testSecondPage() {
        createTestRules(30);
        tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", new AdminRulesTableDataProvider()));
        assertEquals(25, rows().size());

        tester.clickLink("rulesPanel:navigatorBottom:navigator:next", true);

        tester.assertNoErrorMessage();
        List<MutableAdminRule> rows = rows();
        assertEquals(5, rows.size());
        assertEquals(26, rows.get(0).getPriority());
    }

    @Test
    public void testSearchBox() {
        createTestRules(30);
        RulesTablePanel<MutableAdminRule> table =
                tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", new AdminRulesTableDataProvider()));

        FormTester searchForm = tester.newFormTester("rulesPanel:filterForm");
        searchForm.setValue("filter", "ROLE_3");
        searchForm.submit("submit");

        tester.assertNoErrorMessage();
        List<MutableAdminRule> rows = rows();
        assertEquals(List.of(3L, 30L), priorities(rows));
        RulesDataProvider<MutableAdminRule> data = table.getDataProvider();
        for (MutableAdminRule row : rows) {
            assertFalse(data.canUp(row));
            assertFalse(data.canDown(row));
        }
    }

    @Test
    public void testLastPageRemoved() {
        createTestRules(30);
        RulesTablePanel<MutableAdminRule> table =
                tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", new AdminRulesTableDataProvider()));
        tester.clickLink("rulesPanel:navigatorBottom:navigator:next", true);
        List<MutableAdminRule> lastPage = rows();
        assertEquals(5, lastPage.size());

        table.getDataProvider().remove(lastPage);
        tester.startPage(tester.getLastRenderedPage());

        tester.assertNoErrorMessage();
        List<MutableAdminRule> rows = rows();
        assertEquals(25, rows.size());
        assertEquals(1, rows.get(0).getPriority());
    }

    @Test
    public void testEdgeArrowsHidden() {
        createTestRules(3);
        tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", new AdminRulesTableDataProvider()));

        assertEquals(HIDDEN, arrowClass(1, "up"));
        assertEquals(VISIBLE, arrowClass(1, "down"));
        assertEquals(VISIBLE, arrowClass(3, "up"));
        assertEquals(HIDDEN, arrowClass(3, "down"));
    }

    // GeoServer's content security policy ignores inline styles
    @Test
    public void testNoInlineStyles() {
        createTestRules(3);
        tester.startComponentInPage(new RulesTablePanel<>("rulesPanel", new AdminRulesTableDataProvider()));

        String markup = tester.getLastResponseAsString();
        Stream<MatchResult> inlineStyles = INLINE_STYLE.matcher(markup).results();
        assertEquals(List.of(), inlineStyles.map(MatchResult::group).collect(Collectors.toList()));
    }

    private String arrowClass(int row, String arrow) {
        String path = "rulesPanel:listContainer:items:" + row + ":itemProperties:5:component:" + arrow;
        Component link = tester.getComponentFromLastRenderedPage(path);
        TagTester tag = tester.getTagById(link.getMarkupId());
        return tag.getAttribute("class");
    }

    private List<MutableAdminRule> rows() {
        @SuppressWarnings("unchecked")
        DataView<MutableAdminRule> items =
                (DataView<MutableAdminRule>) tester.getComponentFromLastRenderedPage("rulesPanel:listContainer:items");
        List<MutableAdminRule> rows = new ArrayList<>();
        items.getItems().forEachRemaining(item -> rows.add(item.getModelObject()));
        return rows;
    }

    private List<Long> priorities(List<MutableAdminRule> rules) {
        return rules.stream().map(MutableAdminRule::getPriority).collect(Collectors.toList());
    }
}
