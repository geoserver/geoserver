/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.web;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.platform.GeoServerExtensions;
import org.geoserver.security.RESTfulDefinitionSource;
import org.geoserver.security.impl.RESTAccessRuleDAO;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

public class RESTServiceDescriptionProviderTest extends GeoServerWicketTestSupport {

    @Before
    public void loginReader() {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        "reader", null, List.of(new SimpleGrantedAuthority("ROLE_AUTHENTICATED"))));
    }

    @After
    public void restoreRules() throws Exception {
        setRules("/**:GET,HEAD,OPTIONS=ADMIN", "/**:POST,DELETE,PUT=ADMIN");
        logout();
    }

    private void setRules(String... rules) throws Exception {
        RESTAccessRuleDAO dao = RESTAccessRuleDAO.get();
        dao.clear();
        for (String rule : rules) {
            dao.addRule(rule);
        }
        dao.storeRules();
        GeoServerExtensions.bean(RESTfulDefinitionSource.class).reload();
    }

    private boolean isAdmin(WorkspaceInfo workspace) {
        return new RESTServiceDescriptionProvider()
                .getServices(workspace, null)
                .get(0)
                .isAdmin();
    }

    @Test
    public void testAdminOnlyByDefault() {
        assertTrue(isAdmin(null));
    }

    @Test
    public void testAuthenticatedAccess() throws Exception {
        setRules("/rest:GET=ROLE_AUTHENTICATED", "/**:GET,HEAD,OPTIONS=ADMIN");
        assertFalse(isAdmin(null));
        assertTrue(isAdmin(getCatalog().getWorkspaceByName("cite")));

        setRules("/rest/workspaces/**:GET=ROLE_AUTHENTICATED", "/**:GET,HEAD,OPTIONS=ADMIN");
        assertFalse(isAdmin(getCatalog().getWorkspaceByName("cite")));
    }
}
