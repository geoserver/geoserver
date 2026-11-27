/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wms.web;

import java.awt.image.BufferedImage;
import java.io.Serial;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.apache.wicket.model.IModel;
import org.apache.wicket.request.resource.DynamicImageResource;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.wms.GetLegendGraphicRequest;
import org.geoserver.wms.legendgraphic.BufferedImageLegendGraphicBuilder;
import org.geotools.api.style.Style;
import org.geotools.util.logging.Logging;

/**
 * Renders the legend of the style provided by a {@link StyleInfo} model.
 *
 * <p>Legend graphic rendered in-process as PNG, independent of the WMS service being enabled, global services,
 * workspace isolation or strict CITE compliance.
 */
public class LegendGraphicResource extends DynamicImageResource {

    @Serial
    private static final long serialVersionUID = -2405478627343493316L;

    private static final Logger LOGGER = Logging.getLogger(LegendGraphicResource.class);

    private final IModel<StyleInfo> styleInfoModel;

    public LegendGraphicResource() {
        this(null);
    }

    public LegendGraphicResource(IModel<StyleInfo> styleInfoModel) {
        super("png");
        this.styleInfoModel = styleInfoModel;
    }

    /**
     * Legend graphic to display.
     *
     * @return legend graphic, or {@code null} if not available
     */
    protected BufferedImage getLegendGraphic() {
        StyleInfo styleInfo = styleInfoModel != null ? styleInfoModel.getObject() : null;
        if (styleInfo == null) {
            return null;
        }
        try {
            return buildLegendGraphic(styleInfo.getStyle());
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Unable to render legend graphic for style " + styleInfo.prefixedName(), e);
            return null;
        }
    }

    @Override
    protected byte[] getImageData(Attributes attributes) {
        BufferedImage legend = getLegendGraphic();
        return legend != null ? toImageData(legend) : null;
    }

    /** Renders the legend graphic of a style, with labels forced on. */
    public static BufferedImage buildLegendGraphic(Style style) {
        GetLegendGraphicRequest request = new GetLegendGraphicRequest();
        request.setLayer(null);
        request.setStyle(style);
        request.setStrict(false);
        request.setLegendOptions(Map.of("forceLabels", "on", "fontAntiAliasing", "true"));
        return new BufferedImageLegendGraphicBuilder().buildLegendGraphic(request);
    }
}
