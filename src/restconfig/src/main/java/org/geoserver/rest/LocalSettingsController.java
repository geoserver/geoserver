/* (c) 2017 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.rest;

import freemarker.template.ObjectWrapper;
import java.lang.reflect.Type;
import java.util.Collections;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.config.ContactInfo;
import org.geoserver.config.GeoServer;
import org.geoserver.config.SettingsInfo;
import org.geoserver.config.impl.SettingsInfoImpl;
import org.geoserver.config.util.XStreamPersister;
import org.geoserver.config.util.patch.PatchContext;
import org.geoserver.ows.util.OwsUtils;
import org.geoserver.ows.util.PropertyCopyPolicy;
import org.geoserver.rest.converters.XStreamMessageConverter;
import org.geoserver.rest.util.MediaTypeExtensions;
import org.geoserver.rest.wrapper.RestWrapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Local Settings controller
 *
 * <p>Provides access to workspace-specific settings
 */
@RestController
@ControllerAdvice
@RequestMapping(path = RestBaseController.ROOT_PATH + "/workspaces/{workspaceName}/settings")
public class LocalSettingsController extends AbstractGeoServerController {

    @Autowired
    public LocalSettingsController(@Qualifier("geoServer") GeoServer geoServer) {
        super(geoServer);
    }

    @GetMapping(
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE, MediaType.TEXT_HTML_VALUE})
    public RestWrapper<SettingsInfo> localSettingsGet(@PathVariable String workspaceName) {

        WorkspaceInfo workspaceInfo = findWorkspace(workspaceName);
        SettingsInfo settingsInfo = geoServer.getSettings(workspaceInfo);
        if (settingsInfo == null) {
            settingsInfo = new SettingsInfoImpl();
            settingsInfo.setVerbose(false);
        }
        return wrapObject(settingsInfo, SettingsInfo.class);
    }

    @PostMapping(
            consumes = {
                MediaType.APPLICATION_JSON_VALUE,
                MediaTypeExtensions.TEXT_JSON_VALUE,
                MediaType.APPLICATION_XML_VALUE,
                MediaType.TEXT_XML_VALUE
            },
            produces = MediaType.TEXT_PLAIN_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public String localSettingsCreate(@PathVariable String workspaceName, @RequestBody SettingsInfo settingsInfo) {
        WorkspaceInfo workspaceInfo = findWorkspace(workspaceName);
        settingsInfo.setWorkspace(workspaceInfo);
        geoServer.add(settingsInfo);
        geoServer.save(geoServer.getSettings(workspaceInfo));
        return workspaceInfo.getName();
    }

    @PutMapping(
            consumes = {
                MediaType.APPLICATION_JSON_VALUE,
                MediaTypeExtensions.TEXT_JSON_VALUE,
                MediaType.APPLICATION_XML_VALUE,
                MediaType.TEXT_XML_VALUE
            })
    public void localSettingsPut(@PathVariable String workspaceName, @RequestBody SettingsInfo settingsInfo) {
        WorkspaceInfo workspaceInfo = findWorkspace(workspaceName);
        SettingsInfo original = geoServer.getSettings(workspaceInfo);
        if (original == null) {
            settingsInfo.setWorkspace(workspaceInfo);
            geoServer.add(settingsInfo);
            geoServer.save(geoServer.getSettings(workspaceInfo));
        } else {
            PropertyCopyPolicy copyPolicy = PatchContext.getMergePolicy(ContactInfo.class);
            OwsUtils.copy(settingsInfo, original, SettingsInfo.class, copyPolicy);
            original.setWorkspace(workspaceInfo);
            geoServer.save(original);
        }
    }

    @DeleteMapping
    public void localSettingsDelete(@PathVariable String workspaceName) {
        WorkspaceInfo workspaceInfo = findWorkspace(workspaceName);
        SettingsInfo settingsInfo = geoServer.getSettings(workspaceInfo);
        if (settingsInfo == null) {
            throw new RestException("Settings for workspace " + workspaceName + " do not exist", HttpStatus.NOT_FOUND);
        }
        geoServer.remove(settingsInfo);
    }

    private WorkspaceInfo findWorkspace(String workspaceName) {
        WorkspaceInfo ws = geoServer.getCatalog().getWorkspaceByName(workspaceName);
        if (ws == null) {
            throw new RestException("Workspace " + workspaceName + " does not exist", HttpStatus.NOT_FOUND);
        }
        return ws;
    }

    @Override
    public boolean supports(
            MethodParameter methodParameter, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        return SettingsInfo.class.isAssignableFrom(methodParameter.getParameterType());
    }

    @Override
    protected String getTemplateName(Object object) {
        return "localSettings";
    }

    @Override
    protected <T> ObjectWrapper createObjectWrapper(Class<T> clazz) {
        return new ObjectToMapWrapper<>(clazz, Collections.singletonList(WorkspaceInfo.class));
    }

    @Override
    public void configurePersister(XStreamPersister persister, XStreamMessageConverter converter) {
        persister.setHideFeatureTypeAttributes();
        persister.getXStream().alias("contact", ContactInfo.class);
    }
}
