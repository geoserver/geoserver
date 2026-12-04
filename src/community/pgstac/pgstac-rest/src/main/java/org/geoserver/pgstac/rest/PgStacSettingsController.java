/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import static org.geoserver.pgstac.PgStacFilters.validateRuleFilter;

import java.lang.reflect.Type;
import java.util.List;
import org.geoserver.config.GeoServer;
import org.geoserver.config.ServiceInfo;
import org.geoserver.config.util.XStreamPersister;
import org.geoserver.pgstac.AccessRule;
import org.geoserver.pgstac.PgStacException;
import org.geoserver.pgstac.PgStacServiceInfo;
import org.geoserver.rest.RestBaseController;
import org.geoserver.rest.RestException;
import org.geoserver.rest.converters.XStreamMessageConverter;
import org.geoserver.rest.service.ServiceSettingsController;
import org.geoserver.rest.util.MediaTypeExtensions;
import org.geoserver.rest.wrapper.RestWrapper;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The PgSTAC service settings, connection and access rules included; global only, as the service has no workspace
 * settings, the workspace path only deletes a leftover workspace copy. The database password is written encrypted, and
 * accepted either encrypted or in plain text.
 */
@RestController
@ControllerAdvice
@RequestMapping(
        path = RestBaseController.ROOT_PATH + "/services/stac",
        produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE, MediaType.TEXT_HTML_VALUE})
public class PgStacSettingsController extends ServiceSettingsController<PgStacServiceInfo> {

    public PgStacSettingsController(GeoServer geoServer) {
        super(geoServer, PgStacServiceInfo.class);
    }

    /** Returns the global settings. */
    @Override
    @GetMapping(
            value = "/settings",
            produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE, MediaType.TEXT_HTML_VALUE})
    public RestWrapper serviceSettingsGet(@PathVariable(required = false) String workspaceName) {
        return super.serviceSettingsGet(null);
    }

    /**
     * Copies the members the body carries onto the current settings, leaving the others as they are; 400 when an access
     * rule filter cannot be applied or a number is out of the range the service page allows.
     */
    @Override
    @PutMapping(
            value = "/settings",
            consumes = {
                MediaType.APPLICATION_JSON_VALUE,
                MediaTypeExtensions.TEXT_JSON_VALUE,
                MediaType.APPLICATION_XML_VALUE,
                MediaType.TEXT_XML_VALUE
            })
    public void serviceSettingsPut(
            @RequestBody PgStacServiceInfo info, @PathVariable(required = false) String workspaceName) {
        validate(info.getCollectionAccessRules());
        validate(info.getItemAccessRules());
        checkMinimum("maxFeatures", info.getMaxFeatures(), 1);
        checkMinimum("defaultPageSize", info.getDefaultPageSize(), 1);
        // 0 means no timeout, a negative one fails every statement
        checkMinimum("statementTimeout", info.getStatementTimeout(), 0);
        super.serviceSettingsPut(info, null);
    }

    private static void checkMinimum(String name, int value, int minimum) {
        if (value < minimum) {
            throw new RestException(
                    "Invalid " + name + " " + value + ", must be at least " + minimum, HttpStatus.BAD_REQUEST);
        }
    }

    /** Rejects what the security page dialog rejects: a bad rule would fail every non-administrator request. */
    private static void validate(List<AccessRule> rules) {
        // never null: the body is read over a copy of the current settings, the lists it leaves out included
        try {
            for (AccessRule rule : rules) validateRuleFilter(rule.getCqlFilter());
        } catch (PgStacException e) {
            throw new RestException(e.getMessage(), HttpStatus.BAD_REQUEST, e);
        }
    }

    @Override
    public String getTemplateName(Object object) {
        return "pgstacSettings";
    }

    @Override
    public boolean supports(
            MethodParameter methodParameter, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        return PgStacServiceInfo.class.isAssignableFrom(methodParameter.getParameterType());
    }

    @Override
    public void configurePersister(XStreamPersister persister, XStreamMessageConverter converter) {
        persister.setCallback(new XStreamPersister.Callback() {
            @Override
            protected ServiceInfo getServiceObject() {
                return geoServer.getService(PgStacServiceInfo.class);
            }

            @Override
            protected Class<PgStacServiceInfo> getObjectClass() {
                return PgStacServiceInfo.class;
            }
        });
    }
}
