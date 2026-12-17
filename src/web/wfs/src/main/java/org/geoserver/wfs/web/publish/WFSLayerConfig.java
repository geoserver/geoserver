/* (c) 2014 - 2016 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs.web.publish;

import static org.geoserver.web.util.WebUtils.IsWicketCssFileEmpty;

import java.io.Serial;
import java.util.List;
import org.apache.wicket.ajax.AjaxRequestTarget;
import org.apache.wicket.ajax.form.AjaxFormComponentUpdatingBehavior;
import org.apache.wicket.ajax.markup.html.AjaxLink;
import org.apache.wicket.markup.html.WebMarkupContainer;
import org.apache.wicket.markup.html.border.Border;
import org.apache.wicket.markup.html.form.CheckBox;
import org.apache.wicket.markup.html.form.TextArea;
import org.apache.wicket.markup.html.form.TextField;
import org.apache.wicket.markup.html.form.validation.FormComponentFeedbackBorder;
import org.apache.wicket.model.IModel;
import org.apache.wicket.model.PropertyModel;
import org.apache.wicket.model.StringResourceModel;
import org.apache.wicket.validation.validator.RangeValidator;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.config.NumberOfDecimals;
import org.geoserver.web.publish.PublishedConfigurationPanel;
import org.geoserver.web.util.MetadataMapModel;
import org.geoserver.web.wicket.GeoServerDialog;
import org.geoserver.web.wicket.LiveCollectionModel;
import org.geoserver.web.wicket.SRSListTextArea;

public class WFSLayerConfig extends PublishedConfigurationPanel<LayerInfo> {

    private static final boolean isCssEmpty = IsWicketCssFileEmpty(WFSLayerConfig.class);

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

    @Serial
    private static final long serialVersionUID = 4264296611272179367L;

    protected GeoServerDialog dialog;

    public WFSLayerConfig(String id, IModel<LayerInfo> model) {
        super(id, model);

        TextField<Integer> maxFeatures =
                new TextField<>("perReqFeatureLimit", new PropertyModel<>(model, "resource.maxFeatures"));
        maxFeatures.add(RangeValidator.minimum(0));
        Border mfb = new FormComponentFeedbackBorder("perReqFeaturesBorder");
        mfb.add(maxFeatures);
        add(mfb);
        TextField<Integer> maxDecimals =
                new TextField<>("maxDecimals", new PropertyModel<>(model, "resource.numDecimals"));
        maxDecimals.add(RangeValidator.minimum(0));
        Border mdb = new FormComponentFeedbackBorder("maxDecimalsBorder");
        mdb.add(maxDecimals);
        add(mdb);
        add(new TextArea<>(
                "numDecimalsOverride",
                new MetadataMapModel<>(
                        new PropertyModel<>(model, "resource.metadata"), NumberOfDecimals.OVERRIDE, String.class)));
        CheckBox padWithZeros = new CheckBox("padWithZeros", new PropertyModel<>(model, "resource.padWithZeros"));
        Border pwzb = new FormComponentFeedbackBorder("padWithZerosBorder");
        pwzb.add(padWithZeros);
        add(pwzb);

        CheckBox forcedDecimal = new CheckBox("forcedDecimal", new PropertyModel<>(model, "resource.forcedDecimal"));
        Border fdb = new FormComponentFeedbackBorder("forcedDecimalBorder");
        fdb.add(forcedDecimal);
        add(fdb);
        CheckBox skipNumberMatched =
                new CheckBox("skipNumberMatched", new PropertyModel<>(model, "resource.skipNumberMatched"));
        add(skipNumberMatched);

        // coordinates measures encoding
        CheckBox encodeMeasures = new CheckBox("encodeMeasures", new PropertyModel<>(model, "resource.encodeMeasures"));
        add(encodeMeasures);

        CheckBox complexToSimple =
                new CheckBox("complexToSimple", new PropertyModel<>(model, "resource.simpleConversionEnabled"));
        Border complexToSimpleBorder = new FormComponentFeedbackBorder("complexToSimpleBorder");
        complexToSimpleBorder.add(complexToSimple);
        add(complexToSimpleBorder);

        // other srs list
        dialog = new GeoServerDialog("wfsDialog");
        add(dialog);
        PropertyModel<Boolean> overrideServiceSRSModel = new PropertyModel<>(model, "resource.overridingServiceSRS");
        final CheckBox overrideServiceSRS = new CheckBox("overridingServiceSRS", overrideServiceSRSModel);
        add(overrideServiceSRS);
        final WebMarkupContainer otherSrsContainer = new WebMarkupContainer("otherSRSContainer");
        otherSrsContainer.setOutputMarkupId(true);
        add(otherSrsContainer);
        final TextArea<List<String>> srsList = new SRSListTextArea(
                "srs", LiveCollectionModel.list(new PropertyModel<>(model, "resource.responseSRS")));
        srsList.setOutputMarkupId(true);
        srsList.setVisible(Boolean.TRUE.equals(overrideServiceSRSModel.getObject()));
        otherSrsContainer.add(srsList);
        overrideServiceSRS.add(new AjaxFormComponentUpdatingBehavior("change") {
            @Serial
            private static final long serialVersionUID = -6590810763209350915L;

            @Override
            protected void onUpdate(AjaxRequestTarget target) {
                Boolean visible = overrideServiceSRS.getConvertedInput();
                srsList.setVisible(visible);
                target.add(otherSrsContainer);
            }
        });
        add(new AjaxLink<String>("skipNumberMatchedHelp") {
            @Serial
            private static final long serialVersionUID = 9222171216768726057L;

            @Override
            public void onClick(AjaxRequestTarget target) {
                dialog.showInfo(
                        target,
                        new StringResourceModel("skipNumberMatched", WFSLayerConfig.this, null),
                        new StringResourceModel("skipNumberMatched.message", WFSLayerConfig.this, null));
            }
        });
        add(new AjaxLink<String>("otherSRSHelp") {
            @Serial
            private static final long serialVersionUID = -1239179491855142211L;

            @Override
            public void onClick(AjaxRequestTarget target) {
                dialog.showInfo(
                        target,
                        new StringResourceModel("otherSRS", WFSLayerConfig.this, null),
                        new StringResourceModel("otherSRS.message", WFSLayerConfig.this, null));
            }
        });
        add(new AjaxLink<String>("coordinatesEncodingHelp") {
            @Serial
            private static final long serialVersionUID = 926171216768726057L;

            @Override
            public void onClick(AjaxRequestTarget target) {
                dialog.showInfo(
                        target,
                        new StringResourceModel("coordinatesEncodingTitle", WFSLayerConfig.this, null),
                        new StringResourceModel("coordinatesEncodingHelp.message", WFSLayerConfig.this, null));
            }
        });
    }
}
