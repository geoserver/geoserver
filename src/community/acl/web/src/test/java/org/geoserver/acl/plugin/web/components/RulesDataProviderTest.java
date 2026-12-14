/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.acl.plugin.web.components;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.geoserver.acl.domain.adminrules.AdminRule;
import org.geoserver.acl.domain.adminrules.AdminRuleAdminService;
import org.geoserver.acl.domain.listing.Listing;
import org.geoserver.acl.plugin.web.adminrules.model.AdminRulesTableDataProvider;
import org.geoserver.acl.plugin.web.adminrules.model.MutableAdminRule;
import org.geoserver.acl.plugin.web.support.AclWicketTestSupport;
import org.junit.Before;
import org.junit.Test;

public class RulesDataProviderTest extends AclWicketTestSupport {

    private RulesDataProvider<MutableAdminRule> data;

    @Before
    public void createProvider() {
        data = spy(new AdminRulesTableDataProvider());
    }

    @Test
    public void readsOnePage() {
        insertRules(30);
        assertEquals(List.of(26L, 27L, 28L, 29L, 30L), priorities(page(25, 5)));
        verify(data).list(new Listing(List.of(), 25, 5));
        verify(data, never()).list(Listing.all());
    }

    @Test
    public void readsOncePerRequest() {
        insertRules(3);
        page(0, 25);
        page(0, 25);
        data.size();
        data.size();
        verify(data, times(1)).list(any(Listing.class));
        verify(data, times(1)).countAll();

        data.detach();
        adminService().insert(rule(4));
        assertEquals(4, data.size());
        assertEquals(4, page(0, 25).size());
    }

    @Test
    public void countsMatchesAndRules() {
        insertRules(30);
        data.setKeywords(new String[] {"workspace-1"});
        // workspace-1 and workspace-10 to workspace-19
        assertEquals(11, data.size());
        assertEquals(30, data.fullSize());
    }

    @Test
    public void searchesByKeywords() {
        insertRules(30);
        data.setKeywords(new String[] {"ROLE_3", "workspace-7"});
        assertEquals(List.of(3L, 7L, 30L), priorities(page(0, 25)));
    }

    @Test
    public void pagesSearchMatches() {
        insertRules(60);
        data.setKeywords(new String[] {"workspace"});
        assertEquals(26L, page(25, 25).get(0).getPriority());
        verify(data).list(new Listing(List.of("workspace"), 25, 25));
    }

    @Test
    public void dropsKeywordQuotes() {
        insertRules(30);
        // plain text, not whole word: ROLE_3 and ROLE_30
        data.setKeywords(new String[] {"\"ROLE_3\""});
        assertEquals(2, data.size());
        data.setKeywords(new String[] {"'ROLE_3'"});
        assertEquals(2, data.size());
    }

    @Test
    public void ignoresBlankKeywords() {
        insertRules(3);
        // the keywords given by the table for the text " ROLE_3"
        data.setKeywords(new String[] {"", "ROLE_3"});
        assertEquals(1, data.size());
        data.setKeywords(new String[] {""});
        assertEquals(3, data.size());
    }

    @Test
    public void arrowsStopAtListEdges() {
        insertRules(30);
        List<MutableAdminRule> firstPage = page(0, 25);
        assertFalse(data.canUp(firstPage.get(0)));
        assertTrue(data.canDown(firstPage.get(0)));
        assertTrue(data.canUp(firstPage.get(24)));
        assertTrue(data.canDown(firstPage.get(24)));

        data.detach();
        List<MutableAdminRule> lastPage = page(25, 5);
        assertTrue(data.canUp(lastPage.get(0)));
        assertTrue(data.canDown(lastPage.get(0)));
        assertFalse(data.canDown(lastPage.get(4)));
    }

    @Test
    public void movesUpAcrossPages() {
        insertRules(30);
        MutableAdminRule rule26 = page(25, 5).get(0);
        // the click arrives in a later request
        data.detach();
        data.moveUp(rule26);
        assertEquals("ROLE_26", roleAtPriority(25));
        assertEquals("ROLE_25", roleAtPriority(26));
    }

    @Test
    public void movesDownAcrossPages() {
        insertRules(30);
        MutableAdminRule rule25 = page(0, 25).get(24);
        data.detach();
        data.moveDown(rule25);
        assertEquals("ROLE_26", roleAtPriority(25));
        assertEquals("ROLE_25", roleAtPriority(26));
    }

    @Test
    public void noArrowsWhileSearching() {
        insertRules(3);
        data.setKeywords(new String[] {"ROLE"});
        MutableAdminRule rule2 = page(0, 25).get(1);
        assertFalse(data.canUp(rule2));
        assertFalse(data.canDown(rule2));
        data.moveUp(rule2);
        assertEquals("ROLE_2", roleAtPriority(2));
    }

    @Test
    public void moveOfDeletedRuleDoesNothing() {
        insertRules(3);
        MutableAdminRule rule2 = page(0, 25).get(1);
        data.detach();
        adminService().delete(rule2.getId());
        data.moveUp(rule2);
        assertEquals(List.of("ROLE_1", "ROLE_3"), roles(page(0, 25)));
    }

    @Test
    public void removeForgetsReadRules() {
        insertRules(3);
        List<MutableAdminRule> page = page(0, 25);
        assertEquals(3, data.size());
        data.remove(List.of(page.get(0)));
        assertEquals(2, data.size());
        assertEquals(List.of("ROLE_2", "ROLE_3"), roles(page(0, 25)));
    }

    @Test
    public void showsOnlyChosenRules() {
        List<AdminRule> rules = insertRules(5);
        Set<String> ids = Set.of(rules.get(3).id(), rules.get(0).id());
        data.setShownRuleIds(() -> ids);
        assertEquals(2, data.size());
        assertEquals(2, data.fullSize());
        List<MutableAdminRule> shown = page(0, 2);
        assertEquals(List.of(1L, 4L), priorities(shown));
        assertEquals(2, data.getItems().size());
        assertFalse(data.canDown(shown.get(0)));
        verify(data, never()).list(any(Listing.class));

        data.setShownRuleIds(null);
        assertEquals(5, data.size());
    }

    @Test
    public void skipsDeletedChosenRule() {
        List<AdminRule> rules = insertRules(2);
        Set<String> ids = Set.of(rules.get(0).id(), "missing");
        data.setShownRuleIds(() -> ids);
        assertEquals(1, data.size());
    }

    /** Inserts rules of priorities 1 to count, with role ROLE_i and workspace workspace-i. */
    private List<AdminRule> insertRules(int count) {
        AdminRuleAdminService service = adminService();
        IntStream.rangeClosed(1, count).mapToObj(this::rule).forEach(service::insert);
        return service.getAll().collect(Collectors.toList());
    }

    private AdminRule rule(int i) {
        return AdminRule.user().withRolename("ROLE_" + i).withWorkspace("workspace-" + i);
    }

    private List<MutableAdminRule> page(long first, long count) {
        List<MutableAdminRule> page = new ArrayList<>();
        data.iterator(first, count).forEachRemaining(page::add);
        return page;
    }

    private List<Long> priorities(List<MutableAdminRule> rules) {
        return rules.stream().map(MutableAdminRule::getPriority).collect(Collectors.toList());
    }

    private List<String> roles(List<MutableAdminRule> rules) {
        return rules.stream().map(MutableAdminRule::getRoleName).collect(Collectors.toList());
    }

    private String roleAtPriority(long priority) {
        AdminRule rule = adminService().getRuleByPriority(priority).orElseThrow();
        return rule.identifier().rolename();
    }
}
