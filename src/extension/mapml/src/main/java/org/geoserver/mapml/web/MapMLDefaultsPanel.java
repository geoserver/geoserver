/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml.web;

import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.markup.html.panel.Panel;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.PropertyModel;
import org.geoserver.catalog.MetadataMap;
import org.geoserver.config.SettingsInfo;
import org.geoserver.mapml.MapMLConstants;
import org.geoserver.mapml.MapMLHTMLOptions;
import org.geoserver.web.util.MapModel;

/**
 * The global defaults of the MapML HTML document options, which new layers and layer groups start with, and which
 * multi-layer requests use
 */
public class MapMLDefaultsPanel extends Panel {

    public MapMLDefaultsPanel(String id, IModel<SettingsInfo> settingsModel) {
        super(id, settingsModel);
        PropertyModel<MetadataMap> metadata = new PropertyModel<>(settingsModel, "metadata");
        // show the built-in defaults until some are saved
        MapMLHTMLOptions.seedFromGlobal(metadata.getObject(), metadata.getObject());

        MapMLChoices.addViewerChoice(this, new MapModel<>(metadata, MapMLConstants.MAPML_VIEWER));
        MapMLChoices.addContentChoice(this, new MapModel<>(metadata, MapMLConstants.MAPML_CONTENT));
        addCheckBox(
                metadata, MapMLConstants.USE_TILES, MapMLConstants.MAPML_USE_TILES, MapMLConstants.MAPML_USE_TILES_REP);
        addCheckBox(
                metadata,
                MapMLConstants.USE_FEATURES,
                MapMLConstants.MAPML_USE_FEATURES,
                MapMLConstants.MAPML_CREATE_FEATURE_LINKS);
        addCheckBox(
                metadata,
                MapMLConstants.USE_MULTIEXTENTS,
                MapMLConstants.MAPML_USE_MULTIEXTENTS,
                MapMLConstants.MAPML_MULTILAYER_AS_MULTIEXTENT);
    }

    private void addCheckBox(IModel<MetadataMap> metadata, String id, String key, String formatOption) {
        MapModel<Boolean> model = new MapModel<>(metadata, key);
        CheckBox checkBox = new CheckBox(id, model);
        Label option = MapMLChoices.formatOption(id, formatOption, model);
        MapMLChoices.updateOnChange(checkBox, option);
        add(checkBox, option);
    }
}
