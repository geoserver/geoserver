/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.util.List;
import java.util.Map;
import org.apache.commons.lang3.builder.ReflectionToStringBuilder;

/**
 * A GeoServer layer published from a collection (with the JSON names of the OpenSearch for EO layer API, to ease the
 * migration from an existing OpenSearch for EO setup).
 *
 * @param workspace the workspace the layer is published in, which must exist
 * @param layer the layer name, unique within the collection
 * @param separateBands whether each band is a file of its own, one mosaic per band
 * @param bands the bands of the layer, in order
 * @param browseBands the bands of the default style, when not the layer ones
 * @param heterogeneousCRS whether the granules come in different CRSs
 * @param mosaicCRS the CRS of the mosaic and the layer; if null, WGS84 with heterogeneous CRSs, else the granule one
 * @param defaultLayer whether this is the layer of the collection served first; one per collection at most
 * @param timeRanges whether the time dimension uses start and end, not a single instant
 * @param cog whether the granules are Cloud Optimized GeoTIFFs read remotely
 * @param cogUser the user reading the remote granules, when they need credentials
 * @param cogPassword in clear, kept only in the mosaic files, so null on the stored layers
 * @param cogRangeReader the class reading the COG byte ranges, the GeoTools default when null
 * @param bandAssetKeys the asset key of each band, when not the band name
 * @param assetKey the asset a single-file layer reads, by default found when published and stored with the layer
 */
public record CollectionLayer(
        String workspace,
        String layer,
        boolean separateBands,
        List<String> bands,
        List<String> browseBands,
        boolean heterogeneousCRS,
        String mosaicCRS,
        boolean defaultLayer,
        boolean timeRanges,
        boolean cog,
        String cogUser,
        String cogPassword,
        String cogRangeReader,
        Map<String, String> bandAssetKeys,
        String assetKey) {

    /** This layer, default or not as {@code defaultLayer} says. */
    public CollectionLayer withDefaultLayer(boolean defaultLayer) {
        return new CollectionLayer(
                workspace,
                layer,
                separateBands,
                bands,
                browseBands,
                heterogeneousCRS,
                mosaicCRS,
                defaultLayer,
                timeRanges,
                cog,
                cogUser,
                cogPassword,
                cogRangeReader,
                bandAssetKeys,
                assetKey);
    }

    /** This layer, reading the remote granules with {@code cogPassword}. */
    public CollectionLayer withCogPassword(String cogPassword) {
        return new CollectionLayer(
                workspace,
                layer,
                separateBands,
                bands,
                browseBands,
                heterogeneousCRS,
                mosaicCRS,
                defaultLayer,
                timeRanges,
                cog,
                cogUser,
                cogPassword,
                cogRangeReader,
                bandAssetKeys,
                assetKey);
    }

    /** This layer, reading the asset {@code assetKey}. */
    public CollectionLayer withAssetKey(String assetKey) {
        return new CollectionLayer(
                workspace,
                layer,
                separateBands,
                bands,
                browseBands,
                heterogeneousCRS,
                mosaicCRS,
                defaultLayer,
                timeRanges,
                cog,
                cogUser,
                cogPassword,
                cogRangeReader,
                bandAssetKeys,
                assetKey);
    }

    /** The components of the layer, without the COG password. */
    @Override
    public String toString() {
        return ReflectionToStringBuilder.toStringExclude(this, "cogPassword");
    }
}
