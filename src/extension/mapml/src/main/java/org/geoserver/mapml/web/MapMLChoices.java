/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.mapml.web;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.apache.wicket.MarkupContainer;
import org.apache.wicket.ajax.AjaxRequestTarget;
import org.apache.wicket.ajax.form.AjaxFormChoiceComponentUpdatingBehavior;
import org.apache.wicket.ajax.form.AjaxFormComponentUpdatingBehavior;
import org.apache.wicket.markup.html.basic.Label;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.markup.html.form.ChoiceRenderer;
import org.apache.wicket.markup.html.form.RadioChoice;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.ResourceModel;
import org.geoserver.mapml.MapMLConstants;
import org.geoserver.mapml.MapMLHTMLOptions;

/**
 * The controls of the MapML HTML document options, shared by the layer, layer group and global settings, each with a
 * label showing its FORMAT_OPTIONS parameter and current value, e.g. "mapmlviewer:leaflet"
 */
public class MapMLChoices {

    /** Suffix of the id of the label showing a control's FORMAT_OPTIONS parameter */
    public static final String OPTION_SUFFIX = "Option";

    private MapMLChoices() {}

    /** Add the viewer choice, and its FORMAT_OPTIONS label, to {@code parent} */
    public static void addViewerChoice(MarkupContainer parent, IModel<String> model) {
        addChoice(
                parent,
                viewerChoice(MapMLConstants.VIEWER, model),
                formatOption(
                        MapMLConstants.VIEWER,
                        MapMLConstants.MAPML_VIEWER_FO,
                        model,
                        MapMLHTMLOptions.Viewer.LEAFLET.getValue()));
    }

    /** Add the content choice, and its FORMAT_OPTIONS label, to {@code parent} */
    public static void addContentChoice(MarkupContainer parent, IModel<String> model) {
        addChoice(
                parent,
                contentChoice(MapMLConstants.CONTENT, model),
                formatOption(
                        MapMLConstants.CONTENT,
                        MapMLConstants.MAPML_CONTENT_FO,
                        model,
                        MapMLHTMLOptions.Content.REMOTE.getValue()));
    }

    private static void addChoice(MarkupContainer parent, RadioChoice<String> choice, Label option) {
        choice.add(new AjaxFormChoiceComponentUpdatingBehavior() {
            @Override
            protected void onUpdate(AjaxRequestTarget target) {
                target.add(option);
            }
        });
        parent.add(choice, option);
    }

    /**
     * @param checkBoxId the id of the checkbox the label is for
     * @param option the FORMAT_OPTIONS parameter, e.g. "mapmlusetiles"
     * @return a label showing the parameter with the checkbox's value, e.g. "mapmlusetiles:false", to be updated (with
     *     {@link AjaxRequestTarget#add}) when the checkbox changes
     */
    public static Label formatOption(String checkBoxId, String option, IModel<Boolean> model) {
        return formatOption(checkBoxId, option, model, "false");
    }

    /** Update {@code option} when {@code checkBox} changes */
    public static void updateOnChange(CheckBox checkBox, Label option) {
        checkBox.add(new AjaxFormComponentUpdatingBehavior("change") {
            @Override
            protected void onUpdate(AjaxRequestTarget target) {
                target.add(option);
            }
        });
    }

    private static Label formatOption(String controlId, String option, IModel<?> model, String defaultValue) {
        Label label = new Label(
                controlId + OPTION_SUFFIX, () -> option + ":" + Objects.toString(model.getObject(), defaultValue));
        label.setOutputMarkupId(true);
        return label;
    }

    /** @return a choice of {@link MapMLHTMLOptions.Viewer} values, e.g. "leaflet" */
    public static RadioChoice<String> viewerChoice(String id, IModel<String> model) {
        List<String> values = Arrays.stream(MapMLHTMLOptions.Viewer.values())
                .map(MapMLHTMLOptions.Viewer::getValue)
                .collect(Collectors.toList());
        return choice(id, model, values, "MapMLHTMLOptions.viewer.");
    }

    /** @return a choice of {@link MapMLHTMLOptions.Content} values, e.g. "remote" */
    public static RadioChoice<String> contentChoice(String id, IModel<String> model) {
        List<String> values = Arrays.stream(MapMLHTMLOptions.Content.values())
                .map(MapMLHTMLOptions.Content::getValue)
                .collect(Collectors.toList());
        return choice(id, model, values, "MapMLHTMLOptions.content.");
    }

    private static RadioChoice<String> choice(String id, IModel<String> model, List<String> values, String prefix) {
        RadioChoice<String> choice = new RadioChoice<>(id, model, values, new ChoiceRenderer<>() {
            @Override
            public Object getDisplayValue(String value) {
                return new ResourceModel(prefix + value, value).getObject();
            }

            @Override
            public String getIdValue(String value, int index) {
                return value;
            }
        });
        // Wrap each radio input + label pair in a <div>...</div>
        choice.setPrefix("<div>");
        choice.setSuffix("</div>");
        return choice;
    }
}
