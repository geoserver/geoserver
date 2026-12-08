/* (c) 2019 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */

package org.geoserver.mapml;

import static org.geoserver.mapml.MapMLConstants.MAPML_USE_MULTIEXTENTS;
import static org.geoserver.mapml.MapMLConstants.MAPML_USE_TILES;
import static org.geoserver.mapml.MapMLLayerConfigurationPanel.getAvailableMimeTypes;
import static org.geoserver.web.util.WebUtils.IsWicketCssFileEmpty;

import java.io.Serial;
import java.util.logging.Logger;
import org.apache.wicket.ajax.AjaxRequestTarget;
import org.apache.wicket.ajax.form.OnChangeAjaxBehavior;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.markup.html.form.DropDownChoice;
import org.apache.wicket.markup.html.form.TextField;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.PropertyModel;
import org.geoserver.catalog.LayerGroupInfo;
import org.geoserver.mapml.web.MapMLChoices;
import org.geoserver.web.GeoServerApplication;
import org.geoserver.web.publish.PublishedConfigurationPanel;
import org.geoserver.web.util.MapModel;
import org.geotools.util.logging.Logging;

/**
 * LayerGroup configuration panel for MapML
 *
 * @author prushforth
 */
public class MapMLLayerGroupConfigurationPanel extends PublishedConfigurationPanel<LayerGroupInfo> {

    private static final boolean isCssEmpty = IsWicketCssFileEmpty(MapMLLayerGroupConfigurationPanel.class);

    @Override
    public void renderHead(org.apache.wicket.markup.head.IHeaderResponse response) {
        super.renderHead(response);
        // if the panel-specific CSS file contains actual css then have the browser load the css
        if (!isCssEmpty) {
            response.render(org.apache.wicket.markup.head.CssHeaderItem.forReference(
                    new org.apache.wicket.request.resource.PackageResourceReference(
                            getClass(), getClass().getSimpleName() + ".css")));
        }
    }

    static final Logger LOGGER = Logging.getLogger(MapMLLayerGroupConfigurationPanel.class);

    @Serial
    private static final long serialVersionUID = 1L;

    public static final String METADATA = "metadata";

    DropDownChoice<String> mime;

    /**
     * Adds MapML configuration panel
     *
     * @param panelId
     * @param model
     */
    public MapMLLayerGroupConfigurationPanel(final String panelId, final IModel<LayerGroupInfo> model) {
        super(panelId, model);

        // a layer group's HTML document options start as the global ones, and are stored with it when it's saved
        MapMLHTMLOptions.seedFromGlobal(
                model.getObject().getMetadata(),
                MapMLHTMLOptions.getGlobalMetadata(GeoServerApplication.get().getGeoServer()));
        MapMLChoices.addViewerChoice(
                this, new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.MAPML_VIEWER));
        MapMLChoices.addContentChoice(
                this, new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.MAPML_CONTENT));

        MapModel<String> licenseTitleModel =
                new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.LICENSE_TITLE);
        TextField<String> licenseTitle = new TextField<>("licenseTitle", licenseTitleModel);
        add(licenseTitle);

        MapModel<String> licenseLinkModel =
                new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.LICENSE_LINK);
        TextField<String> licenseLink = new TextField<>("licenseLink", licenseLinkModel);
        add(licenseLink);

        // add the checkbox to select tiled or not
        MapModel<Boolean> useTilesModel = new MapModel<>(new PropertyModel<>(model, METADATA), MAPML_USE_TILES);
        CheckBox useTiles = new CheckBox("useTiles", useTilesModel);
        Label useTilesOption =
                MapMLChoices.formatOption(MapMLConstants.USE_TILES, MapMLConstants.MAPML_USE_TILES_REP, useTilesModel);
        add(useTilesOption);
        useTiles.add(new OnChangeAjaxBehavior() {
            @Override
            protected void onUpdate(AjaxRequestTarget ajaxRequestTarget) {
                ajaxRequestTarget.add(mime, useTilesOption);
                boolean useTilesChecked = useTiles.getConvertedInput();
                mime.setChoices(getAvailableMimeTypes(model.getObject(), useTilesChecked));
            }
        });
        add(useTiles);

        // add the checkbox to select features or not
        MapModel<Boolean> useFeaturesModel =
                new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.MAPML_USE_FEATURES);
        CheckBox useFeatures = new CheckBox(MapMLConstants.USE_FEATURES, useFeaturesModel);
        Label useFeaturesOption = MapMLChoices.formatOption(
                MapMLConstants.USE_FEATURES, MapMLConstants.MAPML_CREATE_FEATURE_LINKS, useFeaturesModel);
        add(useFeaturesOption);
        useFeatures.add(new OnChangeAjaxBehavior() {
            @Override
            protected void onUpdate(AjaxRequestTarget target) {
                target.add(mime, useFeaturesOption);
                // if we are using features, we don't use a default mime type
                mime.setEnabled(!useFeatures.getConvertedInput());
            }
        });
        add(useFeatures);

        // add the checkbox to expose sub-layers / set usemultiextents:true or :false
        MapModel<Boolean> useMultiExtentsModel =
                new MapModel<>(new PropertyModel<>(model, METADATA), MAPML_USE_MULTIEXTENTS);
        CheckBox useMultiExtents = new CheckBox("useMultiExtents", useMultiExtentsModel);
        Label useMultiExtentsOption = MapMLChoices.formatOption(
                MapMLConstants.USE_MULTIEXTENTS, MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT, useMultiExtentsModel);
        MapMLChoices.updateOnChange(useMultiExtents, useMultiExtentsOption);
        add(useMultiExtents, useMultiExtentsOption);

        MapModel<String> mimeModel = new MapModel<>(new PropertyModel<>(model, METADATA), MapMLConstants.MAPML_MIME);
        boolean useTilesFromModel =
                Boolean.TRUE.equals(model.getObject().getMetadata().get(MAPML_USE_TILES, Boolean.class));
        mime = new DropDownChoice<>(
                MapMLConstants.MIME, mimeModel, getAvailableMimeTypes(model.getObject(), useTilesFromModel));
        mime.setOutputMarkupId(true);
        mime.setNullValid(false);
        // if we are using features, we don't use a mime type
        if (useFeaturesModel.getObject() != null) {
            String useFeaturesString = String.valueOf(useFeaturesModel.getObject());
            boolean useFeaturesBoolean = Boolean.parseBoolean(useFeaturesString);
            mime.setEnabled(!useFeaturesBoolean);
        }
        add(mime);
    }
}
