/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.geoserver.platform.resource.Resource;
import org.geoserver.security.SecurityConfigDiagnostics.ComponentType;
import org.geoserver.security.SecurityConfigDiagnostics.DisabledComponent;
import org.geoserver.security.config.SecurityManagerConfig;
import org.geoserver.security.config.SecurityRoleServiceConfig;
import org.geoserver.security.xml.XMLConstants;
import org.geoserver.security.xml.XMLRoleService;
import org.geoserver.security.xml.XMLRoleServiceConfig;
import org.junit.After;
import org.junit.Test;

/**
 * An active role service whose configuration reads fine but which fails to initialize is replaced by the default role
 * service. The replacement must be recorded in the configuration diagnostics shown on the administrator home page, not
 * only in the log.
 */
public class ActiveRoleServiceFallbackTest extends GeoServerSecurityTestSupport {

    private static final String BROKEN = "broken";

    @After
    public void restoreDefaultRoleService() throws Exception {
        GeoServerSecurityManager secMgr = getSecurityManager();
        SecurityManagerConfig config = secMgr.loadSecurityConfig();
        if (!XMLRoleService.DEFAULT_NAME.equals(config.getRoleServiceName())) {
            config.setRoleServiceName(XMLRoleService.DEFAULT_NAME);
            secMgr.saveSecurityConfig(config);
        }
        SecurityRoleServiceConfig broken = secMgr.loadRoleServiceConfig(BROKEN);
        if (broken != null) {
            // removing an XML role service reads its roles file, so drop the damaged one first
            rolesFile().delete();
            secMgr.removeRoleService(broken);
        }
    }

    @Test
    public void testRoleServiceThatFailsToInitializeIsReported() throws Exception {
        GeoServerSecurityManager secMgr = getSecurityManager();

        XMLRoleServiceConfig roleConfig = new XMLRoleServiceConfig();
        roleConfig.setName(BROKEN);
        roleConfig.setClassName(XMLRoleService.class.getName());
        roleConfig.setFileName(XMLConstants.FILE_RR);
        roleConfig.setCheckInterval(0);
        roleConfig.setValidating(true);
        roleConfig.setAdminRoleName(XMLRoleService.DEFAULT_LOCAL_ADMIN_ROLE);
        roleConfig.setGroupAdminRoleName(XMLRoleService.DEFAULT_LOCAL_GROUP_ADMIN_ROLE);
        secMgr.saveRoleService(roleConfig);

        SecurityManagerConfig config = secMgr.loadSecurityConfig();
        config.setRoleServiceName(BROKEN);
        secMgr.saveSecurityConfig(config);

        // a role service that loads is used and not reported
        assertEquals(BROKEN, secMgr.getActiveRoleService().getName());
        assertNull(disabledRoleService(secMgr));

        // damage its roles file, then load the configuration again, as GeoServer does at startup
        try (OutputStream out = rolesFile().out()) {
            out.write("<roleRegistry".getBytes(StandardCharsets.UTF_8));
        }
        secMgr.reload();

        assertEquals(XMLRoleService.DEFAULT_NAME, secMgr.getActiveRoleService().getName());
        DisabledComponent disabled = disabledRoleService(secMgr);
        assertNotNull("the replaced role service should be listed on the home page", disabled);
        // the reason is the failure itself, not the message used for a service left by an uninstalled plugin
        String reason = disabled.reason();
        assertTrue(reason, reason.startsWith("Role service 'broken' could not be loaded: "));
        assertTrue(reason, reason.contains("default role service"));
        assertFalse(reason, reason.contains("no longer installed"));
    }

    private Resource rolesFile() {
        return getResourceLoader().get("security/role/" + BROKEN + "/" + XMLConstants.FILE_RR);
    }

    private static DisabledComponent disabledRoleService(GeoServerSecurityManager secMgr) {
        return secMgr.getConfigDiagnostics().getDisabledComponents().stream()
                .filter(c -> c.type() == ComponentType.ROLE_SERVICE && BROKEN.equals(c.name()))
                .findFirst()
                .orElse(null);
    }
}
