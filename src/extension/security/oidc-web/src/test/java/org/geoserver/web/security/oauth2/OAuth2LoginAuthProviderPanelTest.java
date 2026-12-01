/*
 * (c) 2018 Open Source Geospatial Foundation - all rights reserved This code is licensed under the
 * GPL 2.0 license, available at the root application directory.
 */
package org.geoserver.web.security.oauth2;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.apache.wicket.Component;
import org.apache.wicket.MarkupContainer;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.model.Model;
import org.apache.wicket.util.visit.IVisit;
import org.apache.wicket.util.visit.IVisitor;
import org.geoserver.platform.GeoServerEnvironment;
import org.geoserver.security.oauth2.config.GeoServerOAuth2LoginFilterConfig;
import org.geoserver.security.web.AbstractSecurityNamedServicePanelTest;
import org.geoserver.security.web.AbstractSecurityPage;
import org.geoserver.security.web.SecurityNamedServiceNewPage;
import org.geoserver.security.web.auth.AuthenticationPage;
import org.geoserver.web.FormTestPage;
import org.geoserver.web.security.oauth2.login.OAuth2LoginAuthProviderPanel;
import org.geoserver.web.security.oauth2.login.OAuth2LoginAuthProviderPanelInfo;
import org.junit.Before;
import org.junit.Test;

/** Tests for {@link OAuth2LoginAuthProviderPanel} */
public class OAuth2LoginAuthProviderPanelTest extends AbstractSecurityNamedServicePanelTest {

    @Before
    public void setup() {
        // This system property is the lowest-priority fallback in resolveBaseRedirectUri().
        // It must match the base URL used in testUserInputSaveModify() so that after save/reload
        // (where the transient baseRedirectUriExplicitlySet flag resets), the dynamic getter
        // resolves to the expected value.
        System.setProperty(
                GeoServerOAuth2LoginFilterConfig.OPENID_TEST_GS_PROXY_BASE, "https://localhost:9090/geoserver");
    }

    @Test
    public void smokeTest() {
        Model<GeoServerOAuth2LoginFilterConfig> model = new Model<>(new GeoServerOAuth2LoginFilterConfig());
        FormTestPage testPage = new FormTestPage(id -> new OAuth2LoginAuthProviderPanel(id, model));
        tester.startPage(testPage);
    }

    /**
     * Verifies that when a fresh OIDC filter is configured and saved <em>without</em> triggering the dropdown's AJAX
     * change event — i.e. the user accepts the default selection without re-picking it — the saved configuration still
     * reflects the underlying {@code *Enabled} boolean for the displayed provider.
     *
     * <p>Regression coverage for the issue where a fresh config's {@code getSelectedProvider()} fallback returned
     * {@code "oidc"} but the matching {@code oidcEnabled} flag stayed {@code false} because {@code setSelectedProvider}
     * was only called from the dropdown's {@code AjaxFormComponentUpdatingBehavior}, which never fires when the
     * displayed value does not actually change. Symptom: no login button appears.
     */
    @Test
    public void freshFilter_defaultProviderIsPersistedOnPanelConstruction() {
        GeoServerOAuth2LoginFilterConfig config = new GeoServerOAuth2LoginFilterConfig();
        assertFalse("Sanity: a fresh config has no provider enabled", config.isOidcEnabled());
        assertFalse(config.isGoogleEnabled());
        assertFalse(config.isGitHubEnabled());
        assertFalse(config.isMsEnabled());

        Model<GeoServerOAuth2LoginFilterConfig> model = new Model<>(config);
        FormTestPage testPage = new FormTestPage(id -> new OAuth2LoginAuthProviderPanel(id, model));
        tester.startPage(testPage);

        // Panel construction performs an eager write-through of getSelectedProvider() into the
        // underlying *Enabled flags; the dropdown's default fallback is "oidc" so we expect that one.
        assertTrue(
                "Panel construction must materialize the default selection into oidcEnabled", config.isOidcEnabled());
        assertFalse(config.isGoogleEnabled());
        assertFalse(config.isGitHubEnabled());
        assertFalse(config.isMsEnabled());
    }

    /**
     * Verifies that the oidcAllowUnSecureLogging checkbox is visible when a non-OIDC provider (Google) is selected. The
     * checkbox lives in the common GeoServer Parameters section and should be accessible for all providers.
     */
    @Test
    public void testOidcAllowUnSecureLoggingVisibleForGoogleProvider() throws Exception {
        String filterName = "LoggingCheckboxFilter";
        navigateToOpenIdPanel(filterName);

        String prefix = "panel:content:";

        // Select Google provider (index 1 in dropdown: OIDC=0, Google=1, GitHub=2, MS=3)
        formTester.select(prefix + "providerSelector", 1);
        Component providerSelectorComponent = formTester.getForm().get(prefix + "providerSelector");
        tester.executeAjaxEvent(providerSelectorComponent, "change");

        // The oidcAllowUnSecureLogging checkbox should be visible regardless of provider
        Component panel = formTester.getForm().get("panel:content");
        assertNotNull("Panel content should exist", panel);

        Component[] found = new Component[1];
        ((MarkupContainer) panel).visitChildren(Component.class, new IVisitor<Component, Void>() {
            @Override
            public void component(Component component, IVisit<Void> visit) {
                if ("oidcAllowUnSecureLogging".equals(component.getId()) && component.isVisibleInHierarchy()) {
                    found[0] = component;
                    visit.stop();
                }
            }
        });

        assertNotNull("oidcAllowUnSecureLogging checkbox should be visible when Google provider is selected", found[0]);
    }

    /**
     * Verifies that OIDC-specific advanced settings (force HTTPS, PKCE, signature validation, etc.) are visible only
     * when the OIDC provider is selected, and hidden for non-OIDC providers like Google.
     */
    @Test
    public void testOidcSpecificSettingsVisibleOnlyForOidcProvider() throws Exception {
        String filterName = "OidcVisibilityFilter";
        navigateToOpenIdPanel(filterName);

        String prefix = "panel:content:";

        // --- Part 1: Select OIDC provider (index 0) and verify OIDC-specific fields ARE visible ---
        formTester.select(prefix + "providerSelector", 0);
        Component providerSelectorComponent = formTester.getForm().get(prefix + "providerSelector");
        tester.executeAjaxEvent(providerSelectorComponent, "change");

        Component formPanel = formTester.getForm().get("panel:content");
        assertNotNull("Form panel content should exist after selecting OIDC", formPanel);

        String[] oidcSpecificFields = {
            "oidcTokenUri",
            "oidcAuthorizationUri",
            "oidcUsePKCE",
            "disableSignatureValidation",
            "oidcForceAuthorizationUriHttps",
            "oidcForceTokenUriHttps"
        };

        for (String fieldId : oidcSpecificFields) {
            Component[] found = new Component[1];
            ((MarkupContainer) formPanel).visitChildren(Component.class, new IVisitor<Component, Void>() {
                @Override
                public void component(Component component, IVisit<Void> visit) {
                    if (fieldId.equals(component.getId()) && component.isVisibleInHierarchy()) {
                        found[0] = component;
                        visit.stop();
                    }
                }
            });
            assertNotNull("OIDC provider selected: field '" + fieldId + "' should be visible", found[0]);
        }

        // --- Part 2: Select Google provider (index 1) and verify OIDC-specific fields are NOT visible ---
        formTester.select(prefix + "providerSelector", 1);
        providerSelectorComponent = formTester.getForm().get(prefix + "providerSelector");
        tester.executeAjaxEvent(providerSelectorComponent, "change");

        formPanel = formTester.getForm().get("panel:content");
        assertNotNull("Form panel content should exist after switching to Google", formPanel);

        for (String fieldId : oidcSpecificFields) {
            Component[] found = new Component[1];
            ((MarkupContainer) formPanel).visitChildren(Component.class, new IVisitor<Component, Void>() {
                @Override
                public void component(Component component, IVisit<Void> visit) {
                    if (fieldId.equals(component.getId()) && component.isVisibleInHierarchy()) {
                        found[0] = component;
                        visit.stop();
                    }
                }
            });
            assertNull(
                    "Google provider selected: OIDC-specific field '" + fieldId + "' should NOT be visible", found[0]);
        }
    }

    /**
     * Creates a new configuration for a {@link GeoServerOAuth2LoginFilterConfig} providing all user input and verifies
     * the configuration object contains the input after saving and reopening. The OIDC provider is selected (default)
     * and configured. Further steps change the user input and verify changes are also written to configuration.
     *
     * <p>Note: The panel uses a mutually exclusive provider dropdown selector, so only one provider can be active at a
     * time. This test focuses on the OIDC provider which is the default and most feature-rich.
     *
     * @throws Exception
     */
    @Test
    public void testUserInputSaveModify() throws Exception {
        String filterName = "OpenIdFilter1";
        navigateToOpenIdPanel(filterName);

        String prefix = "panel:content:";
        String baseUrl = "https://localhost:9090";
        String baseUrlComponentPath = prefix + "baseRedirectUri";

        // --- Phase 1: trigger AJAX events to update dynamic state ---

        // baseRedirectUri AJAX: updates redirect URIs for all providers
        formTester.setValue(baseUrlComponentPath, baseUrl + "/geoserver");
        Component baseUriComponent = formTester.getForm().get(baseUrlComponentPath);
        tester.executeAjaxEvent(baseUriComponent, "change");

        // providerSelector AJAX: calls setSelectedProvider("oidc") which sets oidcEnabled=true
        // and updates container visibility. This is necessary because
        // AjaxFormComponentUpdatingBehavior explicitly calls config.setSelectedProvider().
        formTester.select(prefix + "providerSelector", 0);
        Component providerSelectorComponent = formTester.getForm().get(prefix + "providerSelector");
        tester.executeAjaxEvent(providerSelectorComponent, "change");

        // --- Phase 2: re-set ALL form values after AJAX events ---
        // (WicketTester clears queued form data on each AJAX request)

        // Common fields
        formTester.setValue(baseUrlComponentPath, baseUrl + "/geoserver");
        formTester.setValue(prefix + "name", filterName);
        formTester.setValue(prefix + "postLogoutRedirectUri", baseUrl + "/geoserver/postlogout");
        formTester.setValue(prefix + "enableRedirectAuthenticationEntryPoint", false);

        // Re-select OIDC provider so the dropdown value is submitted with the form save
        formTester.select(prefix + "providerSelector", 0);

        // OIDC provider settings (pfv:4 — the 4th provider panel added by addProviderComponents)
        prefix = "panel:content:pfv:4:settings:";
        formTester.setValue(prefix + "clientId", "oidcClientId");
        formTester.setValue(prefix + "clientSecret", "oidcClientSecret");
        formTester.setValue(prefix + "userNameAttribute", "oidcUserNameAttribute");
        formTester.setValue(prefix + "displayOnScopeSupport:scopes", "oidcScopes");

        String authUrl = "https://localhost:9000";
        formTester.setValue(prefix + "displayOnOidc:oidcTokenUri", authUrl + "/token");
        formTester.setValue(prefix + "displayOnOidc:oidcAuthorizationUri", authUrl + "/authorize");
        formTester.setValue(prefix + "displayOnOidc:oidcUserInfoUri", authUrl + "/userinfo");
        formTester.setValue(prefix + "displayOnOidc:oidcJwkSetUri", authUrl + "/jws.json");
        formTester.setValue(prefix + "displayOnOidc:oidcLogoutUri", authUrl + "/logout");

        formTester.setValue(prefix + "displayOnOidc:oidcForceAuthorizationUriHttps", true);
        formTester.setValue(prefix + "displayOnOidc:oidcForceTokenUriHttps", true);
        formTester.setValue(prefix + "displayOnOidc:disableSignatureValidation", true);
        formTester.setValue(prefix + "displayOnOidc:oidcUsePKCE", true);
        formTester.setValue("panel:content:oidcAllowUnSecureLogging", true);

        formTester.setValue(prefix + "displayOnOidc:oidcResponseMode", "query");
        formTester.setValue(prefix + "displayOnOidc:oidcAuthenticationMethodPostSecret", true);

        // when: save
        clickSave();

        // then: no error
        tester.assertNoErrorMessage();

        // when: open edit
        clickNamedServiceConfig(filterName);

        // then: assert all values present in configuration
        newFormTester("panel:panel:form");
        Component lPanel = formTester.getForm().get("panel");
        assertNotNull(lPanel);
        assertEquals(OAuth2LoginAuthProviderPanel.class, lPanel.getClass());
        OAuth2LoginAuthProviderPanel lOauthPanel = (OAuth2LoginAuthProviderPanel) lPanel;
        GeoServerOAuth2LoginFilterConfig lConfig = lOauthPanel.getConfigModel().getObject();

        // common
        assertEquals("https://localhost:9090/geoserver/", lConfig.getBaseRedirectUri());
        assertEquals("https://localhost:9090/geoserver/web/", lConfig.getPostLogoutRedirectUri());
        assertFalse(lConfig.getEnableRedirectAuthenticationEntryPoint());

        // OIDC should be the only enabled provider (dropdown is mutually exclusive)
        assertTrue(lConfig.isOidcEnabled());
        assertFalse(lConfig.isGoogleEnabled());
        assertFalse(lConfig.isGitHubEnabled());
        assertFalse(lConfig.isMsEnabled());

        // OIDC values
        assertEquals("oidcClientId", lConfig.getOidcClientId());
        assertEquals("oidcClientSecret", lConfig.getOidcClientSecret());
        assertEquals("oidcUserNameAttribute", lConfig.getOidcUserNameAttribute());
        assertEquals("oidcScopes", lConfig.getOidcScopes());
        // Scoped to the filter's name: each instance has its own callback URL so Spring can route
        // back to the correct ClientRegistration even when multiple OIDC filters share a provider type.
        assertEquals(
                "https://localhost:9090/geoserver/web/login/oauth2/code/" + filterName + "__oidc",
                lConfig.getOidcRedirectUri());

        assertTrue(lConfig.getOidcForceAuthorizationUriHttps());
        assertTrue(lConfig.isDisableSignatureValidation());
        assertTrue(lConfig.isOidcUsePKCE());
        assertTrue(lConfig.isOidcAllowUnSecureLogging());
        assertEquals("query", lConfig.getOidcResponseMode());
        assertTrue(lConfig.isOidcAuthenticationMethodPostSecret());

        tester.assertModelValue("panel:panel:form:panel:pfv:4:settings:displayOnOidc:oidcResponseMode", "query");

        // when: some values changed in edit mode
        prefix = "panel:pfv:4:settings:";

        formTester.setValue(prefix + "displayOnOidc:oidcForceAuthorizationUriHttps", false);
        formTester.setValue(prefix + "displayOnOidc:disableSignatureValidation", false);
        formTester.setValue(prefix + "displayOnOidc:oidcUsePKCE", false);
        formTester.setValue("panel:oidcAllowUnSecureLogging", false);
        formTester.setValue(prefix + "displayOnOidc:oidcResponseMode", "");
        formTester.setValue(prefix + "displayOnOidc:oidcAuthenticationMethodPostSecret", false);

        // when: saved
        clickSave();

        // then: no error
        tester.assertNoErrorMessage();
        clickNamedServiceConfig(filterName);

        // then: in edit mode all modified values must be present
        newFormTester("panel:panel:form");
        lPanel = formTester.getForm().get("panel");
        assertNotNull(lPanel);
        assertEquals(OAuth2LoginAuthProviderPanel.class, lPanel.getClass());
        lOauthPanel = (OAuth2LoginAuthProviderPanel) lPanel;
        lConfig = lOauthPanel.getConfigModel().getObject();

        assertFalse(lConfig.getOidcForceAuthorizationUriHttps());
        assertFalse(lConfig.isDisableSignatureValidation());
        assertFalse(lConfig.isOidcUsePKCE());
        assertFalse(lConfig.isOidcAllowUnSecureLogging());
        assertNull(lConfig.getOidcResponseMode());
        assertFalse(lConfig.isOidcAuthenticationMethodPostSecret());
    }

    /**
     * The stored default for {@code allowAdminLogin} is "allowed", expressed as a null field resolved by the getter.
     * The checkbox must therefore render checked on a filter that has never been configured, otherwise the panel tells
     * the operator that identity-provider logins for {@code admin} are blocked while they are in fact permitted.
     */
    @Test
    public void allowAdminLoginRendersCheckedForAFreshFilter() throws Exception {
        navigateToOpenIdPanel("AdminLoginDefaultFilter");

        Component checkbox = formTester.getForm().get("panel:content:allowAdminLogin");
        assertNotNull("allowAdminLogin checkbox should be present", checkbox);
        assertEquals(
                "a fresh filter must render the box checked", Boolean.TRUE, ((CheckBox) checkbox).getModelObject());
    }

    /** Unchecking the box must persist as an explicit false, and re-checking it must persist as an explicit true. */
    @Test
    public void allowAdminLoginSurvivesSaveAndReopen() throws Exception {
        String filterName = "AdminLoginRoundTripFilter";
        navigateToOpenIdPanel(filterName);

        String prefix = "panel:content:";
        String baseUrl = "https://localhost:9090";

        formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
        tester.executeAjaxEvent(formTester.getForm().get(prefix + "baseRedirectUri"), "change");

        formTester.select(prefix + "providerSelector", 0);
        tester.executeAjaxEvent(formTester.getForm().get(prefix + "providerSelector"), "change");

        // WicketTester drops queued form data on each AJAX request, so set everything again
        formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
        formTester.setValue(prefix + "name", filterName);
        formTester.select(prefix + "providerSelector", 0);
        formTester.setValue(prefix + "allowAdminLogin", false);

        String oidcPrefix = "panel:content:pfv:4:settings:";
        formTester.setValue(oidcPrefix + "clientId", "oidcClientId");
        formTester.setValue(oidcPrefix + "clientSecret", "oidcClientSecret");
        formTester.setValue(oidcPrefix + "userNameAttribute", "preferred_username");
        formTester.setValue(oidcPrefix + "displayOnScopeSupport:scopes", "openid");
        formTester.setValue(oidcPrefix + "displayOnOidc:oidcTokenUri", "https://localhost:9000/token");
        formTester.setValue(oidcPrefix + "displayOnOidc:oidcAuthorizationUri", "https://localhost:9000/authorize");
        formTester.setValue(oidcPrefix + "displayOnOidc:oidcUserInfoUri", "https://localhost:9000/userinfo");
        formTester.setValue(oidcPrefix + "displayOnOidc:oidcJwkSetUri", "https://localhost:9000/jws.json");

        clickSave();
        tester.assertNoErrorMessage();

        clickNamedServiceConfig(filterName);
        newFormTester("panel:panel:form");
        OAuth2LoginAuthProviderPanel panel =
                (OAuth2LoginAuthProviderPanel) formTester.getForm().get("panel");
        assertEquals(Boolean.FALSE, panel.getConfigModel().getObject().getAllowAdminLogin());

        // and back on again
        formTester.setValue("panel:allowAdminLogin", true);
        clickSave();
        tester.assertNoErrorMessage();

        clickNamedServiceConfig(filterName);
        newFormTester("panel:panel:form");
        panel = (OAuth2LoginAuthProviderPanel) formTester.getForm().get("panel");
        assertEquals(Boolean.TRUE, panel.getConfigModel().getObject().getAllowAdminLogin());
    }

    /**
     * With environment parametrization active the page takes placeholders, saves them as they are written and shows
     * them again, while the configuration the filter is built from has their values.
     */
    @Test
    public void placeholdersSurviveSaveAndReopen() throws Exception {
        System.setProperty("OIDC_PANEL_TEST_IDP", "https://idp.example.org/realms/test");
        System.setProperty("OIDC_PANEL_TEST_CLIENT_ID", "the-client");
        System.setProperty("ALLOW_ENV_PARAMETRIZATION", "true");
        GeoServerEnvironment.reloadAllowEnvParametrization();
        try {
            String filterName = "PlaceholdersFilter";
            navigateToOpenIdPanel(filterName);

            String prefix = "panel:content:";
            String baseUrl = "https://localhost:9090";

            formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
            tester.executeAjaxEvent(formTester.getForm().get(prefix + "baseRedirectUri"), "change");

            formTester.select(prefix + "providerSelector", 0);
            tester.executeAjaxEvent(formTester.getForm().get(prefix + "providerSelector"), "change");

            // WicketTester drops queued form data on each AJAX request, so set everything again
            formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
            formTester.setValue(prefix + "name", filterName);
            formTester.select(prefix + "providerSelector", 0);

            String oidcPrefix = "panel:content:pfv:4:settings:";
            formTester.setValue(oidcPrefix + "clientId", "${OIDC_PANEL_TEST_CLIENT_ID}");
            formTester.setValue(oidcPrefix + "clientSecret", "oidcClientSecret");
            formTester.setValue(oidcPrefix + "userNameAttribute", "preferred_username");
            formTester.setValue(oidcPrefix + "displayOnScopeSupport:scopes", "openid");
            formTester.setValue(oidcPrefix + "displayOnOidc:oidcTokenUri", "${OIDC_PANEL_TEST_IDP}/token");
            formTester.setValue(oidcPrefix + "displayOnOidc:oidcAuthorizationUri", "${OIDC_PANEL_TEST_IDP}/authorize");
            formTester.setValue(oidcPrefix + "displayOnOidc:oidcUserInfoUri", "${OIDC_PANEL_TEST_IDP}/userinfo");
            formTester.setValue(oidcPrefix + "displayOnOidc:oidcJwkSetUri", "${OIDC_PANEL_TEST_IDP}/jws.json");

            clickSave();
            tester.assertNoErrorMessage();

            // the page shows what was written
            clickNamedServiceConfig(filterName);
            newFormTester("panel:panel:form");
            OAuth2LoginAuthProviderPanel panel =
                    (OAuth2LoginAuthProviderPanel) formTester.getForm().get("panel");
            GeoServerOAuth2LoginFilterConfig shown = panel.getConfigModel().getObject();
            assertEquals("${OIDC_PANEL_TEST_CLIENT_ID}", shown.getOidcClientId());
            assertEquals("${OIDC_PANEL_TEST_IDP}/token", shown.getOidcTokenUri());

            // and saving it again from the page keeps it that way
            clickSave();
            tester.assertNoErrorMessage();

            GeoServerOAuth2LoginFilterConfig stored =
                    (GeoServerOAuth2LoginFilterConfig) getSecurityManager().loadFilterConfig(filterName, false);
            assertEquals("${OIDC_PANEL_TEST_CLIENT_ID}", stored.getOidcClientId());
            assertEquals("${OIDC_PANEL_TEST_IDP}/authorize", stored.getOidcAuthorizationUri());

            GeoServerOAuth2LoginFilterConfig used =
                    (GeoServerOAuth2LoginFilterConfig) getSecurityManager().loadFilterConfig(filterName, true);
            assertEquals("the-client", used.getOidcClientId());
            assertEquals("https://idp.example.org/realms/test/authorize", used.getOidcAuthorizationUri());
            assertEquals("https://idp.example.org/realms/test/token", used.getOidcTokenUri());
        } finally {
            System.clearProperty("OIDC_PANEL_TEST_IDP");
            System.clearProperty("OIDC_PANEL_TEST_CLIENT_ID");
            System.clearProperty("ALLOW_ENV_PARAMETRIZATION");
            GeoServerEnvironment.reloadAllowEnvParametrization();
        }
    }

    @Test
    public void testMicrosoftTenantId() throws Exception {
        String filterName = "MicrosoftFilter";
        navigateToOpenIdPanel(filterName);

        String prefix = "panel:content:";
        String baseUrl = "https://localhost:9090";
        formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
        Component baseUriComponent = formTester.getForm().get(prefix + "baseRedirectUri");
        tester.executeAjaxEvent(baseUriComponent, "change");

        formTester.select(prefix + "providerSelector", 3);
        Component providerSelectorComponent = formTester.getForm().get(prefix + "providerSelector");
        tester.executeAjaxEvent(providerSelectorComponent, "change");

        formTester.setValue(prefix + "baseRedirectUri", baseUrl + "/geoserver");
        formTester.setValue(prefix + "name", filterName);
        formTester.select(prefix + "providerSelector", 3);

        prefix = "panel:content:pfv:3:settings:";
        formTester.setValue(prefix + "clientId", "msClientId");
        formTester.setValue(prefix + "clientSecret", "msClientSecret");
        formTester.setValue(prefix + "userNameAttribute", "msUserNameAttribute");
        formTester.setValue(prefix + "displayOnScopeSupport:scopes", "openid profile email");
        formTester.setValue(prefix + "displayOnMicrosoft:tenantId", "12345678-1234-1234-1234-123456789abc");

        clickSave();

        tester.assertNoErrorMessage();
        clickNamedServiceConfig(filterName);

        newFormTester("panel:panel:form");
        OAuth2LoginAuthProviderPanel panel =
                (OAuth2LoginAuthProviderPanel) formTester.getForm().get("panel");
        GeoServerOAuth2LoginFilterConfig config = panel.getConfigModel().getObject();
        assertTrue(config.isMsEnabled());
        assertEquals("12345678-1234-1234-1234-123456789abc", config.getMsTenantId());
    }

    @Override
    protected AbstractSecurityPage getBasePage() {
        return new AuthenticationPage();
    }

    @Override
    protected String getBasePanelId() {
        return "form:authFilters";
    }

    @Override
    protected Integer getTabIndex() {
        return 2;
    }

    @Override
    protected Class<? extends Component> getNamedServicesClass() {
        return OAuth2LoginAuthProviderPanel.class;
    }

    @Override
    protected String getDetailsFormComponentId() {
        return "authenticationFilterPanel:namedConfig";
    }

    protected void navigateToOpenIdPanel(String name) throws Exception {
        initializeForXML();

        activatePanel();

        // Test simple add
        clickAddNew();

        tester.assertRenderedPage(SecurityNamedServiceNewPage.class);
        setSecurityConfigClassName(OAuth2LoginAuthProviderPanelInfo.class);

        newFormTester();
        setSecurityConfigName(name);
    }
}
