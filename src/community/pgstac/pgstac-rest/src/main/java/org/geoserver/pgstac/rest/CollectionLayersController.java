/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac.rest;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import org.geoserver.ows.URLMangler.URLType;
import org.geoserver.ows.util.ResponseUtils;
import org.geoserver.pgstac.CollectionLayer;
import org.geoserver.pgstac.CollectionLayerManager;
import org.geoserver.pgstac.CollectionLayers;
import org.geoserver.rest.RestBaseController;
import org.geoserver.rest.RestException;
import org.geoserver.security.GeoServerSecurityManager;
import org.geoserver.security.password.ConfigurationPasswordEncryptionHelper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The map layers of a collection (in case of an existing OpenSearch for EO setup, its layer payloads are accepted as
 * they are).
 */
@RestController
@RequestMapping(
        path = RestBaseController.ROOT_PATH + "/services/stac/collections/{collectionId}",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class CollectionLayersController extends PgStacRestController {

    private static final String COG_PASSWORD = "cogPassword";

    private final CollectionLayers layers;

    private final CollectionLayerManager manager;

    private final GeoServerSecurityManager securityManager;

    public CollectionLayersController(
            CollectionLayers layers, CollectionLayerManager manager, GeoServerSecurityManager securityManager) {
        this.layers = layers;
        this.manager = manager;
        this.securityManager = securityManager;
    }

    /** The names and links of the layers, as {@code {"layers": [{"name": ..., "href": ...}]}}. */
    @GetMapping("layers")
    public ObjectNode getLayers(@PathVariable String collectionId, HttpServletRequest request) throws IOException {
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode references = result.putArray("layers");
        for (CollectionLayer layer : layers.getLayers(collectionId)) {
            String name = layer.layer();
            references.addObject().put("name", name).put("href", href(request, collectionId, name));
        }
        return result;
    }

    /** Publishes a new layer; 409 when the collection has a layer of that name. */
    @PostMapping(path = "layers", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> postLayer(
            @PathVariable String collectionId, InputStream body, HttpServletRequest request) throws IOException {
        CollectionLayer layer = read(body, null, false);
        if (find(collectionId, layer.layer()) != null) {
            String message = "Layer " + layer.layer() + " of collection " + collectionId + " exists already";
            throw new RestException(message, HttpStatus.CONFLICT);
        }
        manager.publish(collectionId, layer);
        return created(request, collectionId, layer.layer());
    }

    /** The layer of that name; 404 when missing. */
    @GetMapping("layers/{name}")
    public ObjectNode getLayer(@PathVariable String collectionId, @PathVariable String name) throws IOException {
        return toJson(require(collectionId, name));
    }

    /** Publishes the layer, replacing the one of that name; 400 when the body names another layer. */
    @PutMapping(path = "layers/{name}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> putLayer(
            @PathVariable String collectionId, @PathVariable String name, InputStream body, HttpServletRequest request)
            throws IOException {
        CollectionLayer layer = read(body, name, false);
        CollectionLayer previous = find(collectionId, name);
        manager.publish(collectionId, layer);
        return previous == null
                ? created(request, collectionId, layer.layer())
                : ResponseEntity.ok().build();
    }

    /** Removes the layer of that name, another one becomes the default if it was; 404 when missing. */
    @DeleteMapping("layers/{name}")
    public void deleteLayer(@PathVariable String collectionId, @PathVariable String name) throws IOException {
        manager.remove(collectionId, require(collectionId, name).layer());
    }

    /** The default layer; 404 when the collection has no layers. */
    @GetMapping("layer")
    public ObjectNode getDefaultLayer(@PathVariable String collectionId) throws IOException {
        return toJson(require(collectionId, null));
    }

    /** Publishes the layer as the default one, replacing the previous default whatever its name. */
    @RequestMapping(
            path = "layer",
            method = {RequestMethod.PUT, RequestMethod.POST},
            consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> putDefaultLayer(
            @PathVariable String collectionId, InputStream body, HttpServletRequest request) throws IOException {
        CollectionLayer layer = read(body, null, true);
        CollectionLayer previous = find(collectionId, null);
        manager.publish(collectionId, layer);
        if (previous == null) return created(request, collectionId, layer.layer());
        // removed once the new one is in, so a failed publish keeps it
        if (!previous.layer().equals(layer.layer())) manager.remove(collectionId, previous.layer());
        return ResponseEntity.ok().build();
    }

    /** Removes the default layer, another one becomes the default; 404 when the collection has no layers. */
    @DeleteMapping("layer")
    public void deleteDefaultLayer(@PathVariable String collectionId) throws IOException {
        manager.remove(collectionId, require(collectionId, null).layer());
    }

    /** The layer of that name, the default one when null; null when missing. */
    private CollectionLayer find(String collectionId, String name) throws IOException {
        return layers.getLayers(collectionId).stream()
                .filter(l -> name == null ? l.defaultLayer() : l.layer().equals(name))
                .findFirst()
                .orElse(null);
    }

    /** As {@link #find}, failing with a 404 when missing. */
    private CollectionLayer require(String collectionId, String name) throws IOException {
        CollectionLayer layer = find(collectionId, name);
        if (layer != null) return layer;
        String message = name == null
                ? "Collection " + collectionId + " has no layers"
                : "Layer " + name + " of collection " + collectionId + " not found";
        throw new RestException(message, HttpStatus.NOT_FOUND);
    }

    /** The layer in the body, named {@code name} when given; 400 when invalid. */
    private CollectionLayer read(InputStream body, String name, boolean defaultLayer) {
        ObjectNode json = readObject(body);
        JsonNode named = json.path("layer");
        if (name != null && named.isString() && !named.asString().equals(name)) {
            String message = "The body names layer " + named.asString() + ", not " + name;
            throw new RestException(message, HttpStatus.BAD_REQUEST);
        }
        if (name != null) json.put("layer", name);
        if (!json.path("layer").isString()) throw new RestException("Layer without name", HttpStatus.BAD_REQUEST);
        if (defaultLayer) json.put("defaultLayer", true);
        JsonNode password = json.path(COG_PASSWORD);
        if (password.isString()) json.put(COG_PASSWORD, passwords().decode(password.asString()));
        try {
            return MAPPER.treeToValue(json, CollectionLayer.class);
        } catch (JacksonException e) {
            throw new RestException("Invalid layer: " + e.getOriginalMessage(), HttpStatus.BAD_REQUEST);
        }
    }

    private ObjectNode toJson(CollectionLayer layer) {
        ObjectNode json = MAPPER.valueToTree(layer);
        if (layer.cogPassword() != null) json.put(COG_PASSWORD, passwords().encode(layer.cogPassword()));
        return json;
    }

    private static ResponseEntity<Void> created(HttpServletRequest request, String collectionId, String name) {
        return ResponseEntity.created(URI.create(href(request, collectionId, name)))
                .build();
    }

    private static String href(HttpServletRequest request, String collectionId, String name) {
        String path = ROOT_PATH + "/services/stac/collections/" + collectionId + "/layers/" + name;
        return ResponseUtils.buildURL(ResponseUtils.baseURL(request), path, null, URLType.RESOURCE);
    }

    private ConfigurationPasswordEncryptionHelper passwords() {
        return securityManager.getConfigPasswordEncryptionHelper();
    }
}
