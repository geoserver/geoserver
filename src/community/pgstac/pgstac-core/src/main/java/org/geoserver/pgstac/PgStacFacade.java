/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.util.List;
import tools.jackson.databind.node.ObjectNode;

/**
 * Thin JDBC facade over the PgSTAC PostgreSQL functions: every read/write goes through exactly one {@code pgstac.*}
 * function call, except {@link #getCollectionPrivate} / {@link #setCollectionPrivate}, which read and write
 * {@code collections.private} directly since no PgSTAC function exposes it, and {@link #getQueryableRows}, which reads
 * {@code pgstac.queryables}.
 */
public interface PgStacFacade {

    /** Runs an item search; returns the page as a FeatureCollection. The request may be changed. */
    SearchPage search(SearchRequest request) throws IOException;

    /** The collection, or null if there is no such collection. */
    ObjectNode getCollection(String id) throws IOException;

    /** Runs a collection search; returns the page of collections. The request may be changed. */
    SearchPage collectionSearch(SearchRequest request) throws IOException;

    /** The item, or null if there is no such item. */
    ObjectNode getItem(String collectionId, String itemId) throws IOException;

    /** The queryables JSON schema of a collection, or the global one when the id is null. */
    ObjectNode getQueryables(String collectionId) throws IOException;

    /**
     * The registered queryables as {@code {"queryables": [...]}}, one object per {@code pgstac.queryables} row with the
     * column names as keys; all of them when {@code name} is null, an empty array when none match.
     */
    ObjectNode getQueryableRows(String name) throws IOException;

    /**
     * Registers the queryable {@code name}, replacing the rows of that name for the same collections; the other columns
     * come from the {@code queryable} keys, any {@code name} key in it is ignored.
     */
    void upsertQueryable(String name, ObjectNode queryable) throws IOException;

    /** Removes the queryable row of {@code name} for exactly these collections, the global one when null or empty. */
    void deleteQueryable(String name, List<String> collectionIds) throws IOException;

    /** Result of {@code pgstac.get_version()}, failing if the version is not supported. */
    String getVersion() throws IOException;

    /** Operator-only metadata stored in {@code collections.private}, never returned by the STAC API. */
    ObjectNode getCollectionPrivate(String id) throws IOException;

    /** Replaces the operator-only metadata of the collection. */
    void setCollectionPrivate(String id, ObjectNode metadata) throws IOException;

    /** Fails with a 409 if the id is already used. */
    void createCollection(ObjectNode collection) throws IOException;

    /**
     * Keeps the stored {@link StacDocument#GEOSERVER} entries the payload does not carry; read and write are not
     * atomic, so concurrent updates of the same collection follow last-write-wins.
     */
    void updateCollection(ObjectNode collection) throws IOException;

    /**
     * Sets the given summaries, keeping the other stored ones, and recomputes the extent from the items, kept as stored
     * when the collection has none; needs no transactions enabled. Fails with a 404 if the collection does not exist.
     */
    void refreshCollection(String id, ObjectNode summaries) throws IOException;

    /** Deletes the collection with all its items; fails with a 404 if it does not exist. */
    void deleteCollection(String id) throws IOException;

    /** Fails with a 409 if the collection already has an item with that id. */
    void createItem(ObjectNode item) throws IOException;

    /**
     * Keeps the stored {@link StacDocument#GEOSERVER} entries the payload does not carry, matching assets by key; read
     * and write are not atomic, so concurrent updates of the same item follow last-write-wins.
     */
    void updateItem(ObjectNode item) throws IOException;

    /** Fails with a 404 if the item does not exist. */
    void deleteItem(String collectionId, String itemId) throws IOException;
}
