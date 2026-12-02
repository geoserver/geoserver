/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import java.io.IOException;
import org.geoserver.pgstac.CollectionSummaries;
import org.geoserver.rest.RestBaseController;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ObjectNode;

/** Recomputes the summaries and the extent of a collection from its items, for collections loaded without them. */
@RestController
@RequestMapping(
        path = RestBaseController.ROOT_PATH + "/services/stac/collections/{collectionId}",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class CollectionSummariesController extends PgStacRestController {

    private final CollectionSummaries summaries;

    public CollectionSummariesController(CollectionSummaries summaries) {
        this.summaries = summaries;
    }

    /** The stored summaries and extent, as {@code {"summaries": ..., "extent": ...}}; 404 when no such collection. */
    @PostMapping("summaries/recompute")
    public ObjectNode recompute(@PathVariable String collectionId) throws IOException {
        return summaries.recompute(collectionId).retain("summaries", "extent");
    }
}
