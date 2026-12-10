/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.geoserver.pgstac.PgStacGranuleDataStore.DATETIME;
import static org.geoserver.pgstac.PgStacGranuleDataStore.END_DATETIME;
import static org.geoserver.pgstac.PgStacGranuleDataStoreFactory.ASSET_KEY;
import static org.geoserver.pgstac.PgStacGranuleDataStoreFactory.BAND_ASSET_KEYS;
import static org.geoserver.pgstac.PgStacGranuleDataStoreFactory.COLLECTION;
import static org.geoserver.pgstac.PgStacGranuleDataStoreFactory.DBTYPE;

import it.geosolutions.imageio.core.SourceSPIProvider;
import java.awt.image.SampleModel;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageReader;
import javax.imageio.spi.ImageReaderSpi;
import javax.imageio.stream.FileImageInputStream;
import org.eclipse.imagen.ImageLayout;
import org.geoserver.catalog.CascadeDeleteVisitor;
import org.geoserver.catalog.Catalog;
import org.geoserver.catalog.CatalogBuilder;
import org.geoserver.catalog.CoverageInfo;
import org.geoserver.catalog.CoverageStoreInfo;
import org.geoserver.catalog.CoverageView;
import org.geoserver.catalog.CoverageView.CompositionType;
import org.geoserver.catalog.CoverageView.CoverageBand;
import org.geoserver.catalog.CoverageView.InputCoverageBand;
import org.geoserver.catalog.DimensionDefaultValueSetting;
import org.geoserver.catalog.DimensionDefaultValueSetting.Strategy;
import org.geoserver.catalog.DimensionInfo;
import org.geoserver.catalog.DimensionPresentation;
import org.geoserver.catalog.LayerInfo;
import org.geoserver.catalog.NamespaceInfo;
import org.geoserver.catalog.Predicates;
import org.geoserver.catalog.ResourceInfo;
import org.geoserver.catalog.StyleInfo;
import org.geoserver.catalog.WorkspaceInfo;
import org.geoserver.catalog.impl.DimensionInfoImpl;
import org.geoserver.catalog.util.CloseableIterator;
import org.geoserver.platform.resource.Paths;
import org.geoserver.platform.resource.Resource;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.Query;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.filter.Filter;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.api.referencing.operation.MathTransform;
import org.geotools.api.referencing.operation.TransformException;
import org.geotools.api.style.Style;
import org.geotools.brewer.styling.builder.ChannelSelectionBuilder;
import org.geotools.brewer.styling.builder.RasterSymbolizerBuilder;
import org.geotools.coverage.grid.io.AbstractGridCoverage2DReader;
import org.geotools.coverage.grid.io.AbstractGridFormat;
import org.geotools.coverage.grid.io.GridCoverage2DReader;
import org.geotools.coverage.grid.io.GridFormatFinder;
import org.geotools.coverage.grid.io.UnknownFormat;
import org.geotools.data.DataUtilities;
import org.geotools.gce.imagemosaic.ImageMosaicFormat;
import org.geotools.gce.imagemosaic.Utils;
import org.geotools.gce.imagemosaic.Utils.Prop;
import org.geotools.gce.imagemosaic.catalog.CogConfiguration;
import org.geotools.geometry.GeneralBounds;
import org.geotools.image.io.ImageIOExt;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.geotools.util.Version;
import org.geotools.util.factory.Hints;
import org.geotools.util.logging.Logging;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Publishes the {@link CollectionLayer}s as image mosaics reading their granules from PgSTAC, keeping the catalog and
 * the stored layers in step; changing them needs an administrator.
 */
@Component
public class CollectionLayerManager {

    /** Coverage, store and generated style metadata key holding the id of the collection they publish. */
    public static final String COLLECTION_KEY = "pgstac.collection";

    // a band of the mosaic, or one of its bands by index, as in B04 or TCI[0]
    private static final Pattern BAND_SPEC = Pattern.compile("([^\\[]+)(\\[(\\d+)\\])?");

    private static final Hints EXCLUDE_MOSAIC = new Hints(Utils.EXCLUDE_MOSAIC, true);

    private static final Logger LOGGER = Logging.getLogger(CollectionLayerManager.class);

    private final Catalog catalog;

    private final CollectionLayers layers;

    private final PgStacFacade facade;

    private final PgStacConnectionManager connections;

    /**
     * Layers published in {@code catalog} and stored through {@code layers}, which decides who can change them, the
     * mosaics reading the database of {@code connections}; collections are deleted through {@code facade}.
     */
    public CollectionLayerManager(
            @Qualifier("rawCatalog") Catalog catalog,
            CollectionLayers layers,
            PgStacFacade facade,
            PgStacConnectionManager connections) {
        this.catalog = catalog;
        this.layers = layers;
        this.facade = facade;
        this.connections = connections;
    }

    /**
     * As {@link #publish(String, CollectionLayer)}, but fails with a 409 when not {@code replace} and the collection
     * has a layer of that name; returns whether it replaced one.
     */
    public synchronized boolean publish(String collectionId, CollectionLayer layer, boolean replace)
            throws IOException {
        // checked under the same lock as the publish, so two concurrent requests cannot both pass it
        boolean exists = find(layers.getLayers(collectionId), layer.layer()) != null;
        if (exists && !replace) {
            String message = "Layer " + layer.layer() + " of collection " + collectionId + " exists already";
            throw new PgStacException(409, message);
        }
        publish(collectionId, layer);
        return exists;
    }

    /**
     * Publishes the layer as the default one, then removes the previous default when of another name; returns whether
     * the collection had a default.
     */
    public synchronized boolean publishDefault(String collectionId, CollectionLayer layer) throws IOException {
        CollectionLayer previous = layers.getLayers(collectionId).stream()
                .filter(CollectionLayer::defaultLayer)
                .findFirst()
                .orElse(null);
        publish(collectionId, layer.withDefaultLayer(true));
        // removed once the new one is in, so a failed publish keeps it
        if (previous != null && !previous.layer().equals(layer.layer())) remove(collectionId, previous.layer());
        return previous != null;
    }

    /** Publishes the layer, replacing the one of the same name; on failure, the collection layers stay as they were. */
    public synchronized void publish(String collectionId, CollectionLayer layer) throws IOException {
        // a 400 on a bad configuration, a 409 on names used by others, a 412 or 417 with no granule to set up from
        WorkspaceInfo workspace = workspace(layer);
        // a 404 on a missing collection, before looking for its items
        List<CollectionLayer> stored = layers.getLayers(collectionId);
        // stored with the layer, so that the asset read does not change with the items added later
        if (!layer.separateBands() && layer.assetKey() == null) {
            layer = layer.withAssetKey(dataAssetKey(collectionId));
        }
        CollectionLayer previous = find(stored, layer.layer());
        // the COG password is kept in the mosaic files only, a layer sent without it keeps the one it had
        String password = previous == null ? null : cogPassword(previous);
        if (password != null) {
            previous = previous.withCogPassword(password);
            if (layer.cogPassword() == null) layer = layer.withCogPassword(password);
        }
        boolean replacing = previous != null && previous.workspace().equals(layer.workspace());
        NamespaceInfo namespace = catalog.getNamespaceByPrefix(workspace.getName());
        CoverageStoreInfo existing = catalog.getCoverageStoreByName(workspace, layer.layer());
        // the name is the layer's to reuse only while its store, if any, is still the mosaic of the collection, also
        // when a workspace rename moved it away from the workspace of the stored layer
        boolean ours = existing == null ? replacing : previous != null && isMosaicOf(existing, collectionId);
        boolean taken = existing != null
                || catalog.getResourceByName(namespace, layer.layer(), ResourceInfo.class) != null
                || mosaicDirectory(layer).getType() != Resource.Type.UNDEFINED;
        String name = layer.workspace() + ":" + layer.layer();
        if (taken && !ours) throw new PgStacException(409, "Store or layer " + name + " exists already");
        boolean browsing = layer.browseBands() != null && !layer.browseBands().isEmpty();
        if (browsing && styleTaken(collectionId, layer)) {
            throw new PgStacException(409, "Style " + name + " exists already");
        }
        String conflict = bandConflict(stored, layer);
        if (conflict != null) throw new PgStacException(409, conflict);
        // only the default flag or the COG password change: the catalog objects stay as edited since, but the bounds
        boolean sameMosaic = replacing
                && layer.withDefaultLayer(previous.defaultLayer())
                        .withCogPassword(password)
                        .equals(previous);
        if (sameMosaic && existing != null) {
            layers.saveLayer(collectionId, layer);
            if (!Objects.equals(layer.cogPassword(), password)) setCogPassword(layer);
            refreshBounds(existing);
            return;
        }

        layers.saveLayer(collectionId, layer);
        if (previous != null) removeMosaic(collectionId, previous);
        // the store moved by a workspace rename, not found under the workspace of the stored layer
        if (existing != null && !replacing) removeMosaic(collectionId, layer);
        try {
            createMosaic(collectionId, layer, workspace);
        } catch (Exception e) {
            IOException failure = e instanceof IOException io
                    ? io
                    : new IOException("Could not publish layer " + layer.layer() + " of collection " + collectionId, e);
            throw rollback(collectionId, layer, stored, previous, failure);
        }
    }

    /** The asset a single-file layer reads by default, from an item of the collection; a 412 without items. */
    private String dataAssetKey(String collectionId) throws IOException {
        SearchRequest request = new SearchRequest().collections(List.of(collectionId));
        ArrayNode items = facade.search(
                        request.include(List.of("assets")).limit(1).context("off"))
                .features();
        String key = items.isEmpty() ? null : new StacItem((ObjectNode) items.get(0)).dataAssetKey();
        if (key != null) return key;
        throw new PgStacException(412, "Collection " + collectionId + " has no granule to set the mosaic up");
    }

    /** Sets the bounds of the coverages of the store to the collection extent, which may have grown since. */
    private void refreshBounds(CoverageStoreInfo store) throws IOException {
        // the cached reader keeps the extent read when it was opened
        catalog.getResourcePool().clear(store);
        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setStore(store);
        for (CoverageInfo coverage : catalog.getCoveragesByCoverageStore(store)) {
            // the builder computes again from the reader only what is unset
            coverage.setNativeBoundingBox(null);
            coverage.setLatLonBoundingBox(null);
            coverage.setGrid(null);
            try {
                builder.initCoverage(coverage);
            } catch (Exception e) {
                throw new IOException("Could not refresh the bounds of coverage " + coverage.getName(), e);
            }
            catalog.save(coverage);
        }
    }

    /** The COG password of the published layer, read from its mosaic files; null when it has none. */
    private String cogPassword(CollectionLayer layer) throws IOException {
        Resource indexer = mosaicDirectory(layer).get("indexer.properties");
        return indexer.getType() == Resource.Type.RESOURCE ? load(indexer).getProperty(Prop.COG_PASSWORD) : null;
    }

    /** Writes the COG password of the layer in the mosaic files reading the granules. */
    private void setCogPassword(CollectionLayer layer) throws IOException {
        for (Resource file : mosaicDirectory(layer).list()) {
            if (!file.name().endsWith(".properties")) continue;
            Properties properties = load(file);
            // the indexer and the coverage files, not the datastore one
            if (!properties.containsKey(Prop.COG)) continue;
            properties.put(Prop.COG_PASSWORD, layer.cogPassword());
            store(file, properties);
        }
    }

    /**
     * Stores the layers back as they were, removes the mosaic of the failed layer and publishes the replaced one again;
     * returns {@code failure}, or when that cannot be done an error telling how to recover.
     */
    private IOException rollback(
            String collectionId,
            CollectionLayer layer,
            List<CollectionLayer> stored,
            CollectionLayer previous,
            IOException failure) {
        // no transaction spans PgSTAC and the catalog: the new layer is stored and the old mosaic gone, undo by hand
        try {
            // the stored layers first, they are what a new publish recovers from
            layers.setLayers(collectionId, stored);
            removeMosaic(collectionId, layer);
            if (previous != null) createMosaic(collectionId, previous, workspace(previous));
            return failure;
        } catch (Exception e) {
            CollectionLayer lost = previous != null ? previous : layer;
            String message = "Layer " + lost.workspace() + ":" + lost.layer() + " of collection " + collectionId
                    + " was not restored after a failed publish, publish its stored configuration again";
            LOGGER.log(Level.SEVERE, message + ". The publish failed with: " + failure.getMessage(), e);
            int status = failure instanceof PgStacException pe ? pe.getHttpStatus() : 500;
            PgStacException error = new PgStacException(status, failure.getMessage() + ". " + message, failure);
            error.addSuppressed(e);
            return error;
        }
    }

    /** The workspace of the layer, once checked the layer can be published; fails with a 400 otherwise. */
    private WorkspaceInfo workspace(CollectionLayer layer) throws PgStacException {
        if (layer.layer() == null) throw new PgStacException(400, "Layer without name");
        if (layer.separateBands() && (layer.bands() == null || layer.bands().isEmpty())) {
            throw new PgStacException(400, "Layer " + layer.layer() + " has separate bands, but no bands");
        }
        mosaicCRS(layer);
        WorkspaceInfo workspace = layer.workspace() == null ? null : catalog.getWorkspaceByName(layer.workspace());
        if (workspace == null) {
            throw new PgStacException(400, "Unknown workspace " + layer.workspace() + " for layer " + layer.layer());
        }
        return workspace;
    }

    /** The CRS the granules are mosaicked in, WGS84 when the layer names none; fails with a 400 on an unknown CRS. */
    private static CoordinateReferenceSystem mosaicCRS(CollectionLayer layer) throws PgStacException {
        if (layer.mosaicCRS() == null) return DefaultGeographicCRS.WGS84;
        try {
            return CRS.decode(layer.mosaicCRS(), true);
        } catch (FactoryException e) {
            throw new PgStacException(400, "Unknown mosaic CRS " + layer.mosaicCRS(), e);
        }
    }

    /** Whether the mosaic reads each granule in its own CRS, on a grid in the mosaic CRS. */
    private static boolean heterogeneous(CollectionLayer layer) throws PgStacException {
        // a grid from the WGS84 footprints does not line up with the granule pixels, shifting them sub-pixel
        return layer.heterogeneousCRS() || !CRS.equalsIgnoreMetadata(DefaultGeographicCRS.WGS84, mosaicCRS(layer));
    }

    /** Removes the layer from catalog and storage, false if the collection has no layer of that name. */
    public synchronized boolean remove(String collectionId, String layerName) throws IOException {
        CollectionLayer layer = find(layers.getLayers(collectionId), layerName);
        if (layer == null || !layers.removeLayer(collectionId, layerName)) return false;
        removeMosaic(collectionId, layer);
        return true;
    }

    /** Deletes the collection with its items and published layers; the layers stay when the delete fails. */
    public synchronized void deleteCollection(String collectionId) throws IOException {
        List<CollectionLayer> published = layers.getLayers(collectionId);
        facade.deleteCollection(collectionId);
        // the stored layers went with the collection, the catalog is all that is left
        published.forEach(layer -> removeMosaic(collectionId, layer));
    }

    /** The layers of {@code catalog} publishing each collection, as found in the catalog, so the ones being served. */
    public static Map<String, List<LayerInfo>> layersByCollection(Catalog catalog) {
        Map<String, List<LayerInfo>> layers = new HashMap<>();
        // the collection is in the coverage metadata, the catalog cannot filter on a key few layers have
        Filter mosaics = Predicates.equal("resource.store.type", new ImageMosaicFormat().getName());
        try (CloseableIterator<LayerInfo> found = catalog.list(LayerInfo.class, mosaics)) {
            while (found.hasNext()) {
                LayerInfo layer = found.next();
                Object collection = layer.getResource().getMetadata().get(COLLECTION_KEY);
                if (collection instanceof String id)
                    layers.computeIfAbsent(id, c -> new ArrayList<>()).add(layer);
            }
        }
        return layers;
    }

    private static CollectionLayer find(List<CollectionLayer> layers, String name) {
        return layers.stream().filter(l -> l.layer().equals(name)).findFirst().orElse(null);
    }

    /**
     * Why a band of the layer clashes with another layer of the collection, null if none: the bands of a collection
     * share their granules by name, so a name reads the same asset in every layer.
     */
    private static String bandConflict(List<CollectionLayer> stored, CollectionLayer layer) {
        if (!layer.separateBands()) return null;
        for (CollectionLayer other : stored) {
            if (!other.separateBands() || other.layer().equals(layer.layer())) continue;
            String band = layer.bands().stream()
                    .filter(b ->
                            other.bands().contains(b) && !assetKey(other, b).equals(assetKey(layer, b)))
                    .findFirst()
                    .orElse(null);
            if (band != null) {
                return "Band " + band + " reads asset " + assetKey(other, band) + " in layer " + other.layer()
                        + ", not " + assetKey(layer, band);
            }
        }
        return null;
    }

    private static String assetKey(CollectionLayer layer, String band) {
        return layer.bandAssetKeys() == null ? band : layer.bandAssetKeys().getOrDefault(band, band);
    }

    /**
     * Removes store, coverage, layer and generated style of the layer, and its mosaic directory; a store of that name
     * that is not the mosaic of the collection is left in place, with its directory.
     */
    private void removeMosaic(String collectionId, CollectionLayer layer) {
        CascadeDeleteVisitor delete = new CascadeDeleteVisitor(catalog);
        // the generated style, default or not, never a style only named like it
        StyleInfo style = catalog.getStyleByName(layer.workspace(), layer.layer());
        if (style != null && isStyleOf(style, collectionId)) {
            delete.visit(style);
            // the catalog keeps the file of a removed style
            styleFile(layer).delete();
        }
        CoverageStoreInfo store = catalog.getCoverageStoreByName(layer.workspace(), layer.layer());
        if (store != null && !isMosaicOf(store, collectionId)) {
            String name = layer.workspace() + ":" + layer.layer();
            LOGGER.warning("Store " + name + " is not the mosaic of collection " + collectionId + ", left in place");
            return;
        }
        if (store != null) delete.visit(store);
        mosaicDirectory(layer).delete();
    }

    /** Whether the store was created for the collection, by its mark, or by its coverage for stores made before it. */
    private boolean isMosaicOf(CoverageStoreInfo store, String collectionId) {
        if (collectionId.equals(store.getMetadata().get(COLLECTION_KEY))) return true;
        return catalog.getCoveragesByCoverageStore(store).stream()
                .anyMatch(c -> collectionId.equals(c.getMetadata().get(COLLECTION_KEY)));
    }

    /** Whether a style, or its file, has the name of the style generated for the layer, without being it. */
    private boolean styleTaken(String collectionId, CollectionLayer layer) {
        StyleInfo style = catalog.getStyleByName(layer.workspace(), layer.layer());
        if (style != null) return !isStyleOf(style, collectionId);
        return styleFile(layer).getType() != Resource.Type.UNDEFINED;
    }

    private static boolean isStyleOf(StyleInfo style, String collectionId) {
        return collectionId.equals(style.getMetadata().get(COLLECTION_KEY));
    }

    private Resource styleFile(CollectionLayer layer) {
        String file = layer.layer() + ".sld";
        return catalog.getResourceLoader().get(Paths.path("workspaces", layer.workspace(), "styles", file));
    }

    private Resource mosaicDirectory(CollectionLayer layer) {
        return catalog.getResourceLoader().get(mosaicPath(layer));
    }

    private static String mosaicPath(CollectionLayer layer) {
        return "data/" + layer.workspace() + "/" + layer.layer();
    }

    private void createMosaic(String collectionId, CollectionLayer layer, WorkspaceInfo workspace) throws Exception {
        Resource directory = mosaicDirectory(layer);
        Map<String, String> bands = bandAssetKeys(layer);
        String assetKey = layer.separateBands() ? null : layer.assetKey();
        DataStore granules = new PgStacGranuleDataStore(connections, collectionId, assetKey, bands);
        try {
            writeCoverageConfigs(collectionId, layer, granules, directory);
        } finally {
            // the mosaic reads through a store of its own, made by the factory
            granules.dispose();
        }
        // needed by separate bands too, mosaics of granules in different CRSs fail without
        Properties indexer = mosaicProperties(collectionId, layer);
        indexer.put(Prop.USE_EXISTING_SCHEMA, "true");
        // ImageMosaic files the time domain under the type name, a coverage of another name would have no time
        indexer.put(Prop.NAME, collectionId);
        if (layer.cog()) indexer.put(Prop.CAN_BE_EMPTY, "true");
        store(directory.get("indexer.properties"), indexer);
        // the factory, not a catalog store, which an administrator could rename, delete or publish without the rules
        Properties datastore = new Properties();
        datastore.put("SPI", PgStacGranuleDataStoreFactory.class.getName());
        datastore.put(DBTYPE.key, PgStacGranuleDataStoreFactory.TYPE);
        datastore.put(COLLECTION.key, collectionId);
        if (assetKey != null) datastore.put(ASSET_KEY.key, assetKey);
        else datastore.put(BAND_ASSET_KEYS.key, PgStacGranuleDataStoreFactory.toJson(bands));
        store(directory.get("datastore.properties"), datastore);

        CatalogBuilder builder = new CatalogBuilder(catalog);
        builder.setWorkspace(workspace);
        CoverageStoreInfo store = builder.buildCoverageStore(layer.layer());
        store.setType(new ImageMosaicFormat().getName());
        store.setDescription("Image mosaic of PgSTAC collection " + collectionId);
        // the mark telling this store from a user one of the same name, set before it gets a coverage
        store.getMetadata().put(COLLECTION_KEY, collectionId);
        store.setURL("file:" + mosaicPath(layer));
        catalog.add(store);
        builder.setStore(store);
        CoverageInfo coverage = layer.separateBands()
                ? coverageView(layer, store).createCoverageInfo(layer.layer(), store, builder)
                : builder.buildCoverage(collectionId);
        coverage.setName(layer.layer());
        coverage.getMetadata().put(COLLECTION_KEY, collectionId);
        coverage.getMetadata().put(ResourceInfo.TIME, timeDimension());
        catalog.add(coverage);
        LayerInfo published = builder.buildLayer(coverage);
        catalog.add(published);
        addBrowseStyle(collectionId, layer, published, store);
    }

    /** Writes the configuration of each coverage of the mosaic, from its first granule. */
    private void writeCoverageConfigs(String collectionId, CollectionLayer layer, DataStore granules, Resource dir)
            throws Exception {
        if (layer.separateBands()) {
            for (String band : layer.bands()) writeBandConfig(collectionId, band, layer, granules, dir);
            return;
        }
        SimpleFeature granule = first(granules, collectionId);
        if (granule == null) {
            throw new PgStacException(412, "Collection " + collectionId + " has no granule to set the mosaic up");
        }
        writeMosaicConfig(collectionId, collectionId, granule, layer, dir);
    }

    private static CoverageView coverageView(CollectionLayer layer, CoverageStoreInfo store) throws IOException {
        return new CoverageView(layer.layer(), coverageBands(store, layer.bands()));
    }

    /** The asset key of each band of a separate-band layer, in the band order; empty for a single-file layer. */
    private static Map<String, String> bandAssetKeys(CollectionLayer layer) {
        Map<String, String> keys = new LinkedHashMap<>();
        if (layer.separateBands()) layer.bands().forEach(band -> keys.put(band, assetKey(layer, band)));
        return keys;
    }

    private static SimpleFeature first(DataStore granules, String typeName) throws IOException {
        Query query = new Query(typeName);
        // a single row read from the database, not the whole collection
        query.setMaxFeatures(1);
        return DataUtilities.first(granules.getFeatureSource(typeName).getFeatures(query));
    }

    /** The properties shared by the indexer and the band mosaics. */
    private static Properties mosaicProperties(String typeName, CollectionLayer layer) throws PgStacException {
        Properties properties = new Properties();
        properties.put(Prop.TYPENAME, typeName);
        properties.put(Prop.ABSOLUTE_PATH, "true");
        properties.put(Prop.TIME_ATTRIBUTE, layer.timeRanges() ? DATETIME + ";" + END_DATETIME : DATETIME);
        // the footprints are WGS84, ImageMosaic reprojects them to the mosaic CRS; without, it takes the granule CRS
        if (heterogeneous(layer)) {
            properties.put(Prop.HETEROGENEOUS_CRS, "true");
            properties.put(Prop.MOSAIC_CRS, layer.mosaicCRS() == null ? "EPSG:4326" : layer.mosaicCRS());
            properties.put(Prop.CRS_ATTRIBUTE, PgStacGranuleDataStore.CRS);
        }
        if (!layer.cog()) return properties;
        properties.put(Prop.COG, "true");
        // one at a time, as the sample read: Google Storage takes the user alone, a credentials file URL
        if (layer.cogUser() != null) properties.put(Prop.COG_USER, layer.cogUser());
        if (layer.cogPassword() != null) properties.put(Prop.COG_PASSWORD, layer.cogPassword());
        if (layer.cogRangeReader() != null) properties.put(Prop.COG_RANGE_READER, layer.cogRangeReader());
        return properties;
    }

    private void writeBandConfig(String collection, String band, CollectionLayer layer, DataStore store, Resource dir)
            throws Exception {
        String typeName = collection + PgStacGranuleDataStore.BAND_SEPARATOR + band;
        SimpleFeature granule = first(store, typeName);
        if (granule == null) {
            throw new PgStacException(417, "No granule for band " + band + " of collection " + collection);
        }
        writeMosaicConfig(typeName, band, granule, layer, dir);
    }

    /**
     * Writes the mosaic configuration and sample image of a coverage from its first granule: ImageMosaic cannot build
     * them for a band of a coverage view, and would read every granule of the collection to build them otherwise.
     */
    private void writeMosaicConfig(
            String typeName, String name, SimpleFeature granule, CollectionLayer layer, Resource dir) throws Exception {
        String location = (String) granule.getAttribute(PgStacGranuleDataStore.LOCATION);
        Object source = granuleSource(location, layer);
        AbstractGridFormat format = GridFormatFinder.findFormat(source, EXCLUDE_MOSAIC);
        // no format reading the source gives UnknownFormat, not null
        AbstractGridCoverage2DReader reader = format instanceof UnknownFormat ? null : format.getReader(source);
        if (reader == null) throw new PgStacException(412, "No coverage reader able to read granule " + location);
        ImageLayout imageLayout;
        CoordinateReferenceSystem crs;
        double[] resolution;
        try {
            imageLayout = reader.getImageLayout();
            // without heterogeneous CRS, the mosaic takes the CRS of the granules
            crs = heterogeneous(layer) ? mosaicCRS(layer) : reader.getCoordinateReferenceSystem();
            resolution = resolution(reader, crs);
        } finally {
            reader.dispose();
        }

        Properties config = mosaicProperties(typeName, layer);
        config.put(Prop.NAME, name);
        config.put(Prop.LEVELS, resolution[0] + "," + resolution[1]);
        // no full scan of the EPSG database, slow within the publish lock: a CRS without its code is left out
        String code = CRS.lookupIdentifier(crs, false);
        if (code != null) config.putIfAbsent(Prop.MOSAIC_CRS, code);
        config.put(Prop.HETEROGENEOUS, "true");
        // a single type name, no type to scan for
        config.put("TypeNames", "false");
        config.put(Prop.CACHING, "false");
        config.put(Prop.LOCATION_ATTRIBUTE, PgStacGranuleDataStore.LOCATION);
        config.put(Prop.CAN_BE_EMPTY, "true");
        ImageReaderSpi spi = readerSpi(source);
        if (spi != null) config.put(Prop.SUGGESTED_SPI, spi.getClass().getName());
        store(dir.get(name + ".properties"), config);
        File sample = dir.get(name + Utils.SAMPLE_IMAGE_NAME).file();
        Utils.storeSampleImage(sample, imageLayout.getSampleModel(null), imageLayout.getColorModel(null));
    }

    /** The file of the granule, or a COG source reading it remotely. */
    private static Object granuleSource(String location, CollectionLayer layer) throws IOException {
        if (layer.cog()) return cogConfiguration(layer).getSourceSPIProvider(new URL(location));
        File file = new File(location);
        if (!file.exists()) throw new PgStacException(417, "Sample granule " + location + " not found");
        return file;
    }

    private static CogConfiguration cogConfiguration(CollectionLayer layer) throws PgStacException {
        CogConfiguration cog = new CogConfiguration();
        cog.setUser(layer.cogUser());
        cog.setPassword(layer.cogPassword());
        cog.setRangeReader(rangeReader(layer.cogRangeReader()));
        return cog;
    }

    private static String rangeReader(String className) throws PgStacException {
        if (className == null) return Utils.DEFAULT_RANGE_READER;
        try {
            Class.forName(className);
            return className;
        } catch (ClassNotFoundException e) {
            throw new PgStacException(400, "COG range reader " + className + " not found", e);
        }
    }

    private static ImageReaderSpi readerSpi(Object source) throws IOException {
        if (source instanceof SourceSPIProvider provider) return provider.getReaderSpi();
        try (FileImageInputStream input = new FileImageInputStream((File) source)) {
            ImageReader reader = ImageIOExt.getImageioReader(input);
            return reader == null ? null : reader.getOriginatingProvider();
        }
    }

    /** The native resolution of the reader, as distances in {@code target} at the center of its envelope. */
    private static double[] resolution(GridCoverage2DReader reader, CoordinateReferenceSystem target)
            throws FactoryException, TransformException, IOException {
        double[] resolution = reader.getResolutionLevels()[0];
        GeneralBounds envelope = reader.getOriginalEnvelope();
        double x = envelope.getMedian(0);
        double y = envelope.getMedian(1);
        // the center, a step east and a step north of it
        double[] points = {x, y, x + resolution[0], y, x, y + resolution[1]};
        CoordinateReferenceSystem crs = reader.getCoordinateReferenceSystem();
        MathTransform transform = CRS.findMathTransform(crs, target);
        transform.transform(points, 0, points, 0, 3);
        double dx = Math.hypot(points[2] - points[0], points[3] - points[1]);
        double dy = Math.hypot(points[4] - points[0], points[5] - points[1]);
        return new double[] {dx, dy};
    }

    private static Properties load(Resource resource) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = resource.in()) {
            properties.load(in);
        }
        return properties;
    }

    private static void store(Resource resource, Properties properties) throws IOException {
        try (OutputStream out = resource.out()) {
            properties.store(out, null);
        }
    }

    /** The bands of the coverage view, a mosaic band split in one band each when it has many. */
    private static List<CoverageBand> coverageBands(CoverageStoreInfo store, List<String> bandSpecs)
            throws IOException {
        GridCoverage2DReader reader = (GridCoverage2DReader) store.getGridCoverageReader(null, null);
        List<String> names = Arrays.asList(reader.getGridCoverageNames());
        List<CoverageBand> bands = new ArrayList<>();
        for (String spec : bandSpecs) {
            Matcher matcher = BAND_SPEC.matcher(spec);
            if (!matcher.matches() || !names.contains(matcher.group(1))) {
                throw new PgStacException(400, "Band " + spec + " is not one of " + names + ", or one of their bands");
            }
            String name = matcher.group(1);
            if (matcher.group(3) != null) {
                bands.add(band(name, matcher.group(3), name + "_" + matcher.group(3), bands.size()));
                continue;
            }
            SampleModel sampleModel = reader.getImageLayout(name).getSampleModel(null);
            int count = sampleModel.getNumBands();
            for (int b = 0; b < count; b++) {
                bands.add(band(name, String.valueOf(b), count == 1 ? name : name + "_" + b, bands.size()));
            }
        }
        return bands;
    }

    private static CoverageBand band(String coverage, String index, String name, int position) {
        // persisted with the coverage: XStream cannot write List.of lists unless java.util is opened to it
        List<InputCoverageBand> input = Collections.singletonList(new InputCoverageBand(coverage, index));
        return new CoverageBand(input, name, position, CompositionType.BAND_SELECT);
    }

    /** Time enabled on the start of the granules, defaulting to the latest. */
    private static DimensionInfo timeDimension() {
        DimensionInfo dimension = new DimensionInfoImpl();
        dimension.setEnabled(true);
        dimension.setAttribute(DATETIME);
        dimension.setUnits(DimensionInfo.TIME_UNITS);
        dimension.setPresentation(DimensionPresentation.CONTINUOUS_INTERVAL);
        DimensionDefaultValueSetting defaultValue = new DimensionDefaultValueSetting();
        defaultValue.setStrategyType(Strategy.MAXIMUM);
        dimension.setDefaultValue(defaultValue);
        return dimension;
    }

    /** A style picking the browse bands as gray or RGB channels, when they are not the layer bands. */
    private void addBrowseStyle(
            String collectionId, CollectionLayer layer, LayerInfo published, CoverageStoreInfo store)
            throws IOException {
        List<String> bandSpecs = layer.bands() != null
                ? layer.bands()
                : Arrays.asList(store.getGridCoverageReader(null, null).getGridCoverageNames());
        List<String> browse = layer.browseBands();
        if (browse == null || browse.isEmpty() || browse.equals(bandSpecs)) return;
        List<CoverageBand> bands = coverageBands(store, bandSpecs);
        List<CoverageBand> browseBands = coverageBands(store, browse);
        RasterSymbolizerBuilder symbolizer = new RasterSymbolizerBuilder();
        ChannelSelectionBuilder channels = symbolizer.channelSelection();
        if (browseBands.size() == 1) {
            channels.gray().channelName(channel(browseBands.get(0), bands));
        } else if (browseBands.size() == 3) {
            channels.red().channelName(channel(browseBands.get(0), bands));
            channels.green().channelName(channel(browseBands.get(1), bands));
            channels.blue().channelName(channel(browseBands.get(2), bands));
        } else {
            throw new PgStacException(412, "Browse bands select " + browseBands.size() + " bands, not 1 or 3");
        }
        Style style = symbolizer.buildStyle();
        StyleInfo info = catalog.getFactory().createStyle();
        info.setFormat("SLD");
        info.setFormatVersion(new Version("1.0"));
        info.setName(published.getName());
        info.setWorkspace(store.getWorkspace());
        info.setFilename(published.getName() + ".sld");
        info.getMetadata().put(COLLECTION_KEY, collectionId);
        catalog.getResourcePool().writeStyle(info, style);
        catalog.add(info);
        // the layer as saved in the catalog, the built one is not a catalog proxy
        LayerInfo saved = catalog.getLayer(published.getId());
        saved.setDefaultStyle(info);
        catalog.save(saved);
    }

    /** The 1-based channel of the band among the layer bands. */
    private static String channel(CoverageBand band, List<CoverageBand> bands) throws PgStacException {
        int index = bands.indexOf(band);
        if (index < 0) throw new PgStacException(400, "Browse band " + band.getDefinition() + " is not a layer band");
        return String.valueOf(index + 1);
    }
}
