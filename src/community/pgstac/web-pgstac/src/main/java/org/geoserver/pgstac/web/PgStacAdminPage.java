/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.web;

import static org.geotools.jdbc.JDBCDataStoreFactory.DATABASE;
import static org.geotools.jdbc.JDBCDataStoreFactory.EVICTOR_TESTS_PER_RUN;
import static org.geotools.jdbc.JDBCDataStoreFactory.HOST;
import static org.geotools.jdbc.JDBCDataStoreFactory.MAXCONN;
import static org.geotools.jdbc.JDBCDataStoreFactory.MAXWAIT;
import static org.geotools.jdbc.JDBCDataStoreFactory.MAX_OPEN_PREPARED_STATEMENTS;
import static org.geotools.jdbc.JDBCDataStoreFactory.MINCONN;
import static org.geotools.jdbc.JDBCDataStoreFactory.MIN_EVICTABLE_TIME;
import static org.geotools.jdbc.JDBCDataStoreFactory.PASSWD;
import static org.geotools.jdbc.JDBCDataStoreFactory.PORT;
import static org.geotools.jdbc.JDBCDataStoreFactory.TEST_WHILE_IDLE;
import static org.geotools.jdbc.JDBCDataStoreFactory.TIME_BETWEEN_EVICTOR_RUNS;
import static org.geotools.jdbc.JDBCDataStoreFactory.USER;
import static org.geotools.jdbc.JDBCDataStoreFactory.VALIDATECONN;
import static org.geotools.jdbc.JDBCJNDIDataStoreFactory.JNDI_REFNAME;

import java.io.IOException;
import java.io.Serializable;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.wicket.ajax.AjaxRequestTarget;
import org.apache.wicket.ajax.form.AjaxFormComponentUpdatingBehavior;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.markup.html.form.DropDownChoice;
import org.apache.wicket.markup.html.form.EnumChoiceRenderer;
import org.apache.wicket.markup.html.form.Form;
import org.apache.wicket.markup.html.form.TextField;
import org.apache.wicket.markup.html.panel.EmptyPanel;
import org.apache.wicket.markup.html.panel.Panel;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.Model;
import org.apache.wicket.request.mapper.parameter.PageParameters;
import org.apache.wicket.validation.validator.RangeValidator;
import org.geoserver.catalog.DataStoreInfo;
import org.geoserver.catalog.impl.DataStoreInfoImpl;
import org.geoserver.pgstac.DefaultPgStacFacade;
import org.geoserver.pgstac.PgStacServiceInfo;
import org.geoserver.pgstac.PgStacServiceInfo.ServiceLevel;
import org.geoserver.web.GeoServerApplication;
import org.geoserver.web.GeoserverAjaxSubmitLink;
import org.geoserver.web.data.store.DefaultDataStoreEditPanel;
import org.geoserver.web.data.store.ParamInfo;
import org.geoserver.web.services.AdminPagePanel;
import org.geoserver.web.services.BaseServiceAdminPage;
import org.geoserver.web.wicket.ParamResourceModel;
import org.geotools.data.postgis.PostgisNGDataStoreFactory;
import org.geotools.data.postgis.PostgisNGJNDIDataStoreFactory;

/** Settings page of the PgSTAC service: the database connection, paging and whether transactions are allowed. */
public class PgStacAdminPage extends BaseServiceAdminPage<PgStacServiceInfo> {

    private static final String DIRECT = new PostgisNGDataStoreFactory().getDisplayName();

    private static final String JNDI = new PostgisNGJNDIDataStoreFactory().getDisplayName();

    /** The connection being edited, as a store only the PostGIS form sees; it never enters the catalog. */
    private DataStoreInfo connection;

    public PgStacAdminPage() {
        super();
    }

    /** Edits the global settings, whatever {@code workspace} parameter the link carries. */
    public PgStacAdminPage(PageParameters pageParams) {
        // the service reads the global settings only, a workspace copy would be saved and then ignored
        super(new PageParameters());
    }

    public PgStacAdminPage(PgStacServiceInfo service) {
        super(service);
    }

    @Override
    protected Class<PgStacServiceInfo> getServiceClass() {
        return PgStacServiceInfo.class;
    }

    @Override
    protected String getServiceName() {
        return "PgSTAC";
    }

    @Override
    protected String getServiceType() {
        return "PgSTAC";
    }

    @Override
    protected void onInitialize() {
        super.onInitialize();
        // no workspace chooser, for the same reason
        get("form:workspace").setVisible(false);
        get("form:workspaceHelp").setVisible(false);
    }

    @Override
    protected AdminPagePanel buildPanel(String id, IModel<PgStacServiceInfo> info, Form form) {
        // called from the super constructor, before this class runs its field initializers
        Map<String, Serializable> params = info.getObject().getConnectionParameters();
        connection = connectionStore(params.containsKey(JNDI_REFNAME.key) ? JNDI : DIRECT, params);
        return new PgStacAdminPanel(id, info);
    }

    /** A store of {@code type} on {@code params}, with the type defaults when {@code params} is empty. */
    private DataStoreInfo connectionStore(String type, Map<String, Serializable> params) {
        DataStoreInfoImpl store = (DataStoreInfoImpl) getCatalog().getFactory().createDataStore();
        store.setType(type);
        store.getConnectionParameters().putAll(params);
        store.getConnectionParameters().putIfAbsent("dbtype", "postgis");
        // a store with an id is not new, so the form keeps the values instead of resetting them to the defaults
        if (!params.isEmpty()) store.setId("pgstac");
        return store;
    }

    @Override
    protected void handleSubmit(PgStacServiceInfo info) {
        info.setConnectionParameters(new LinkedHashMap<>(connection.getConnectionParameters()));
        super.handleSubmit(info);
    }

    private class PgStacAdminPanel extends AdminPagePanel {

        PgStacAdminPanel(String id, IModel<PgStacServiceInfo> info) {
            super(id, info);

            // nested, as the PostGIS form wants a store as its form model; submitted with the page form
            Form<DataStoreInfo> connectionForm = new Form<>("connectionForm", new Model<>(connection));
            connectionForm.setOutputMarkupId(true);
            connectionForm.add(connectionType(connectionForm));
            connectionForm.add(new ConnectionPanel("connection", connectionForm));
            connectionForm.add(testLink(connectionForm));
            add(connectionForm);

            TextField<Integer> maxFeatures = new TextField<>("maxFeatures", Integer.class);
            maxFeatures.add(RangeValidator.minimum(1));
            maxFeatures.setRequired(true);
            add(maxFeatures);
            TextField<Integer> defaultPageSize = new TextField<>("defaultPageSize", Integer.class);
            defaultPageSize.add(RangeValidator.minimum(1));
            defaultPageSize.setRequired(true);
            add(defaultPageSize);
            add(new CheckBox("skipNumberMatched"));
            add(new CheckBox("useApiHydrate"));
            TextField<Integer> statementTimeout = new TextField<>("statementTimeout", Integer.class);
            statementTimeout.add(RangeValidator.minimum(0));
            statementTimeout.setRequired(true);
            add(statementTimeout);
            add(new DropDownChoice<>("serviceLevel", Arrays.asList(ServiceLevel.values()), new ServiceLevelRenderer()));
        }

        /** Labels from {@code PgStacServiceLevel.*} keys: the default {@code ServiceLevel.*} ones are too generic. */
        private class ServiceLevelRenderer extends EnumChoiceRenderer<ServiceLevel> {

            ServiceLevelRenderer() {
                super(PgStacAdminPanel.this);
            }

            @Override
            protected String resourceKey(ServiceLevel level) {
                return "PgStacServiceLevel." + level.name();
            }
        }

        /** Switches between a pool of GeoServer and one of the container, starting a new form of the chosen type. */
        private DropDownChoice<String> connectionType(Form<DataStoreInfo> connectionForm) {
            IModel<String> type = Model.of(connection.getType());
            DropDownChoice<String> choice = new DropDownChoice<>("connectionType", type, List.of(DIRECT, JNDI));
            choice.add(new AjaxFormComponentUpdatingBehavior("change") {
                @Override
                protected void onUpdate(AjaxRequestTarget target) {
                    connection = connectionStore(type.getObject(), Map.of());
                    connectionForm.setModelObject(connection);
                    connectionForm.addOrReplace(new ConnectionPanel("connection", connectionForm));
                    target.add(connectionForm);
                }
            });
            return choice;
        }

        private GeoserverAjaxSubmitLink testLink(Form<DataStoreInfo> connectionForm) {
            return new GeoserverAjaxSubmitLink("test", connectionForm, PgStacAdminPage.this) {
                @Override
                protected void onSubmitInternal(AjaxRequestTarget target) {
                    DefaultPgStacFacade facade = GeoServerApplication.get().getBeanOfType(DefaultPgStacFacade.class);
                    PgStacAdminPage page = PgStacAdminPage.this;
                    try {
                        String version = facade.testConnection(connection.getConnectionParameters());
                        info(new ParamResourceModel("connectionOk", page, version).getString());
                    } catch (IOException e) {
                        error(new ParamResourceModel("connectionFailed", page, e.getMessage()).getString());
                    }
                }
            };
        }
    }

    /** The PostGIS store forms reduced to the connection and pool parameters, the only ones the service uses. */
    private static class ConnectionPanel extends DefaultDataStoreEditPanel {

        // the parameters building the connection pool, the others configure what a store does with its tables
        private static final Set<String> SHOWN = Set.of(
                JNDI_REFNAME.key,
                HOST.key,
                PORT.key,
                DATABASE.key,
                USER.key,
                PASSWD.key,
                PostgisNGDataStoreFactory.SSL_MODE.key,
                MAXCONN.key,
                MINCONN.key,
                MAXWAIT.key,
                VALIDATECONN.key,
                TEST_WHILE_IDLE.key,
                TIME_BETWEEN_EVICTOR_RUNS.key,
                MIN_EVICTABLE_TIME.key,
                EVICTOR_TESTS_PER_RUN.key,
                MAX_OPEN_PREPARED_STATEMENTS.key);

        ConnectionPanel(String id, Form<DataStoreInfo> form) {
            super(id, form);
        }

        @Override
        protected Panel getInputComponent(
                String componentId, IModel<Map<String, Serializable>> paramsModel, ParamInfo paramMetadata) {
            // not built at all, the namespace one would fail on the missing namespace; stored values are kept
            if (!SHOWN.contains(paramMetadata.getName())) return new EmptyPanel(componentId);
            return super.getInputComponent(componentId, paramsModel, paramMetadata);
        }
    }
}
