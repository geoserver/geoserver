/* (c) 2014 Open Source Geospatial Foundation - all rights reserved
 * (c) 2001 - 2013 OpenPlans
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wfs.response;

import java.util.Set;
import org.geoserver.config.GeoServer;
import org.geoserver.excel.ExcelWriter;

/**
 * Excel 97-2003 WFS output format
 *
 * @author Shane StClair, Axiom Consulting, shane@axiomalaska.com
 */
public class Excel97OutputFormat extends ExcelOutputFormat {

    static final String SHORT_NAME = "excel";
    static final String MIME_TYPE = "application/vnd.ms-excel";

    /** Constructor setting the format type as "excel" in addition to file extension, and mime type */
    public Excel97OutputFormat(GeoServer gs) {
        super(gs, Set.of(SHORT_NAME, MIME_TYPE));
        fileExtension = "xls";
        mimeType = MIME_TYPE;
    }

    @Override
    public String getCapabilitiesElementName() {
        return SHORT_NAME;
    }

    @Override
    protected ExcelWriter.ExcelFormat excelFormat() {
        return ExcelWriter.ExcelFormat.XLS;
    }
}
