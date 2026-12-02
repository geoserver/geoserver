/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@link CollectionLayer}s of each collection, kept in its private metadata without the COG password; changing them
 * needs an administrator, and concurrent changes of the same collection follow last-write-wins. A collection with
 * layers always has a default one, the first layer when none is flagged.
 */
@Component
public class CollectionLayers {

    // the entry of the private metadata holding what GeoServer stores there
    static final String GEOSERVER = "geoserver";

    static final String LAYERS = "layers";

    private static final String COG_PASSWORD = "cogPassword";

    private static final JsonMapper MAPPER = new JsonMapper();

    private final PgStacFacade facade;

    /** Layers read and written through {@code facade}, which decides who can change them. */
    public CollectionLayers(PgStacFacade facade) {
        this.facade = facade;
    }

    /** The layers of the collection, without COG password; fails with a 404 if there is no such collection. */
    public List<CollectionLayer> getLayers(String collectionId) throws IOException {
        List<CollectionLayer> layers = new ArrayList<>();
        for (JsonNode stored : storedLayers(privateMetadata(collectionId))) {
            layers.add(MAPPER.treeToValue(stored, CollectionLayer.class));
        }
        return layers;
    }

    /**
     * Adds the layer, or replaces the one of the same name; a default layer makes the others non-default. Fails with a
     * 404 if there is no such collection, a 400 if the layer has no name.
     */
    public void saveLayer(String collectionId, CollectionLayer layer) throws IOException {
        if (layer.layer() == null) throw new PgStacException(400, "Layer without name in collection " + collectionId);
        ObjectNode metadata = privateMetadata(collectionId);
        ArrayNode layers = storedLayers(metadata);
        ObjectNode node = toStored(layer);
        if (layer.defaultLayer()) layers.forEach(other -> ((ObjectNode) other).put("defaultLayer", false));
        int index = indexOf(layers, layer.layer());
        if (index < 0) {
            layers.add(node);
        } else {
            layers.set(index, node);
        }
        keepDefault(layers);
        facade.setCollectionPrivate(collectionId, metadata);
    }

    private static void keepDefault(ArrayNode layers) {
        for (JsonNode layer : layers) {
            if (layer.path("defaultLayer").asBoolean()) return;
        }
        if (!layers.isEmpty()) ((ObjectNode) layers.get(0)).put("defaultLayer", true);
    }

    /** Replaces all the layers of the collection, as {@link #getLayers} returned them; fails with a 404 as it does. */
    void setLayers(String collectionId, List<CollectionLayer> layers) throws IOException {
        ObjectNode metadata = privateMetadata(collectionId);
        ArrayNode stored = storedLayers(metadata).removeAll();
        for (CollectionLayer layer : layers) stored.add(toStored(layer));
        facade.setCollectionPrivate(collectionId, metadata);
    }

    private static ObjectNode toStored(CollectionLayer layer) {
        ObjectNode node = MAPPER.valueToTree(layer);
        // kept in the mosaic files only, where an administrator may change it by hand
        node.remove(COG_PASSWORD);
        return node;
    }

    /**
     * Removes the layer, false if the collection has no layer of that name; fails with a 404 if there is no such
     * collection.
     */
    public boolean removeLayer(String collectionId, String layerName) throws IOException {
        ObjectNode metadata = privateMetadata(collectionId);
        ArrayNode layers = storedLayers(metadata);
        int index = indexOf(layers, layerName);
        if (index < 0) return false;
        layers.remove(index);
        keepDefault(layers);
        facade.setCollectionPrivate(collectionId, metadata);
        return true;
    }

    /** The private metadata of the collection, empty when it has none. */
    private ObjectNode privateMetadata(String collectionId) throws IOException {
        // the private column reads null for a missing collection too
        if (facade.getCollection(collectionId) == null) {
            throw new PgStacException(404, "Collection not found: " + collectionId);
        }
        ObjectNode metadata = facade.getCollectionPrivate(collectionId);
        return metadata == null ? MAPPER.createObjectNode() : metadata;
    }

    private static ArrayNode storedLayers(ObjectNode metadata) {
        ArrayNode layers = metadata.withObjectProperty(GEOSERVER).withArrayProperty(LAYERS);
        // stored by earlier versions, dropped with the next change
        layers.forEach(layer -> ((ObjectNode) layer).remove(COG_PASSWORD));
        return layers;
    }

    private static int indexOf(ArrayNode layers, String layerName) {
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).path("layer").asString("").equals(layerName)) return i;
        }
        return -1;
    }
}
