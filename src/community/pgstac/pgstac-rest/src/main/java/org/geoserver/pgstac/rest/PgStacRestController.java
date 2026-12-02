/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import org.geoserver.pgstac.PgStacException;
import org.geoserver.rest.RestBaseController;
import org.geoserver.rest.RestException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.ExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** A PgSTAC REST controller, answering the PgSTAC errors with their status. */
abstract class PgStacRestController extends RestBaseController {

    static final JsonMapper MAPPER = new JsonMapper();

    /** The body as a JSON object; fails with a 400 otherwise. */
    static ObjectNode readObject(InputStream body) {
        // read here, the XStream converter would claim an ObjectNode body
        JsonNode json;
        try {
            json = MAPPER.readTree(body);
        } catch (JacksonException e) {
            throw new RestException("The body is not valid JSON: " + e.getOriginalMessage(), HttpStatus.BAD_REQUEST);
        }
        if (!(json instanceof ObjectNode object)) {
            throw new RestException("The body must be a JSON object", HttpStatus.BAD_REQUEST);
        }
        return object;
    }

    /** Answers with the status the PgSTAC error maps to and its message as plain text, as for a RestException. */
    @ExceptionHandler(PgStacException.class)
    public void handlePgStacException(PgStacException e, HttpServletResponse response) throws IOException {
        response.setStatus(e.getHttpStatus());
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        response.getWriter().write(e.getMessage());
    }
}
