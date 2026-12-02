/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import java.io.IOException;
import java.io.Serializable;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.sql.DataSource;
import org.geoserver.config.GeoServer;
import org.geotools.jdbc.JDBCDataStore;
import org.postgresql.PGConnection;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Unfiltered JDBC {@link PgStacFacade} over the {@code pgstac.*} functions (plain SQL only for
 * {@code collections.private} and the queryable rows), failing with PostgreSQL errors translated to HTTP status codes;
 * see {@link SecurePgStacFacade} for the access rules.
 */
@Component
public class DefaultPgStacFacade implements PgStacFacade {

    /** Supported PgSTAC major.minor; minors can break the SQL API too, so each one needs a review before enabling. */
    private static final int SUPPORTED_MAJOR = 0;

    private static final int SUPPORTED_MINOR = 10;

    private final PgStacConnectionManager connectionManager;
    private final GeoServer geoServer;
    private final JsonMapper mapper = new JsonMapper();

    /** The version found on {@code pool}, checked again on a new pool as it may reach another database. */
    private record CachedVersion(DataSource pool, String version) {}

    private volatile CachedVersion cachedVersion;

    /** Physical connections whose session is already set up for PgSTAC; weak, so closed ones drop out. */
    final Set<Object> onSearchPath = Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<>()));

    public DefaultPgStacFacade(PgStacConnectionManager connectionManager, GeoServer geoServer) {
        this.connectionManager = connectionManager;
        this.geoServer = geoServer;
    }

    @Override
    public String getVersion() throws IOException {
        DataSource pool;
        try {
            pool = connectionManager.getDataSource();
        } catch (IOException e) {
            throw unavailable(e);
        }
        CachedVersion cached = cachedVersion;
        if (cached != null && cached.pool() == pool) return cached.version();
        String version = queryText("SELECT pgstac.get_version()");
        if (!isSupportedVersion(version)) throw unsupportedVersion(version);
        cachedVersion = new CachedVersion(pool, version);
        return version;
    }

    /**
     * Connects with {@code params} on a pool of its own, closed before returning, and returns the PgSTAC version found
     * there; fails when the database cannot be reached, has no PgSTAC schema or runs an unsupported version.
     */
    public String testConnection(Map<String, Serializable> params) throws IOException {
        JDBCDataStore store = connectionManager.createStore(params);
        try (Connection c = store.getDataSource().getConnection();
                Statement st = c.createStatement();
                ResultSet rs = st.executeQuery("SELECT pgstac.get_version()")) {
            String version = rs.next() ? rs.getString(1) : null;
            if (!isSupportedVersion(version)) throw unsupportedVersion(version);
            return version;
        } catch (SQLException e) {
            throw translate(e);
        } finally {
            store.dispose();
        }
    }

    private static PgStacException unsupportedVersion(String version) {
        String next = SUPPORTED_MAJOR + "." + (SUPPORTED_MINOR + 1);
        String expected = ">=" + SUPPORTED_MAJOR + "." + SUPPORTED_MINOR + ", <" + next;
        return new PgStacException(500, "Unsupported PgSTAC version " + version + ", expected " + expected);
    }

    static boolean isSupportedVersion(String version) {
        if (version == null) return false;
        String[] parts = version.split("\\.");
        if (parts.length < 2) return false;
        try {
            return Integer.parseInt(parts[0]) == SUPPORTED_MAJOR && Integer.parseInt(parts[1]) == SUPPORTED_MINOR;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    @Override
    public SearchPage search(SearchRequest request) throws IOException {
        getVersion();
        boolean apiHydrate =
                geoServer.getFacade().getService(PgStacServiceInfo.class).isUseApiHydrate();
        // don't delegate on PgStac hydrate.
        if (apiHydrate) request.noHydrate();
        String json = mapper.writeValueAsString(request.json());
        SearchPage page = new SearchPage(callForObject("SELECT pgstac.search(?::jsonb)", json));
        // without hydration PgSTAC also skips the fields projection, hydrate() applies it
        if (apiHydrate) PgStacHydration.hydrate(page.features(), request.fields());
        return page;
    }

    @Override
    public ObjectNode getCollection(String id) throws IOException {
        getVersion();
        return callForObject("SELECT pgstac.get_collection(?)", id);
    }

    @Override
    public SearchPage collectionSearch(SearchRequest request) throws IOException {
        getVersion();
        String json = mapper.writeValueAsString(request.json());
        return new SearchPage(callForObject("SELECT pgstac.collection_search(?::jsonb)", json));
    }

    @Override
    public ObjectNode getItem(String collectionId, String itemId) throws IOException {
        getVersion();
        return callForObject("SELECT pgstac.get_item(?, ?)", itemId, collectionId);
    }

    @Override
    public ObjectNode getQueryables(String collectionId) throws IOException {
        getVersion();
        return callForObject("SELECT pgstac.get_queryables(?)", collectionId);
    }

    /** Returns the queryables merged over the given collections; an empty set means every collection, as in PgSTAC. */
    ObjectNode getQueryablesOf(Set<String> collectionIds) throws IOException {
        getVersion();
        String ids = mapper.writeValueAsString(collectionIds);
        return callForObject("SELECT pgstac.get_queryables(pgstac.to_text_array(?::jsonb))", ids);
    }

    @Override
    public ObjectNode getQueryableRows(String name) throws IOException {
        getVersion();
        // a table read, as no PgSTAC function returns the rows: get_queryables answers the STAC queryables document,
        // one schema per property name, without the collections each row applies to or its index settings
        String sql =
                """
                SELECT jsonb_build_object('queryables', coalesce(jsonb_agg(to_jsonb(q) - 'id' ORDER BY name, id), '[]'))
                FROM pgstac.queryables q
                WHERE ?::text IS NULL OR name = pgstac.strip_properties_prefix(?)""";
        return callForObject(sql, name, name);
    }

    @Override
    public void upsertQueryable(String name, ObjectNode queryable) throws IOException {
        getVersion();
        // a JSON null member reads as a missing one
        String sql =
                """
                SELECT pgstac.upsert_queryable(?, nullif(q->'definition', 'null'), q->>'property_wrapper',
                    q->>'property_index_type', pgstac.to_text_array(nullif(q->'collection_ids', 'null')),
                    pgstac.to_text_array(nullif(q->'property_path', 'null')))
                FROM (SELECT ?::jsonb AS q) body""";
        call(sql, name, mapper.writeValueAsString(queryable));
    }

    @Override
    public void deleteQueryable(String name, List<String> collectionIds) throws IOException {
        getVersion();
        String[] ids = collectionIds == null ? null : collectionIds.toArray(String[]::new);
        String scope = ids == null || ids.length == 0 ? "all collections" : "collections " + String.join(", ", ids);
        String notFound = "Queryable " + name + " for " + scope + " not found";
        write(404, notFound, "SELECT pgstac.delete_queryable(?, ?::text[])", name, ids);
    }

    /**
     * Reads the {@code private jsonb} column of {@code pgstac.collections} (one column, not a separate table) - the
     * operator-metadata store no PgSTAC function exposes, see {@link PgStacFacade}.
     */
    @Override
    public ObjectNode getCollectionPrivate(String id) throws IOException {
        getVersion();
        return callForObject("SELECT private FROM pgstac.collections WHERE id = ?", id);
    }

    @Override
    public void setCollectionPrivate(String id, ObjectNode metadata) throws IOException {
        getVersion();
        call("UPDATE pgstac.collections SET private = ?::jsonb WHERE id = ?", mapper.writeValueAsString(metadata), id);
    }

    @Override
    public void createCollection(ObjectNode collection) throws IOException {
        getVersion();
        String json = mapper.writeValueAsString(collection);
        String id = collection.path("id").asString();
        write(409, "Collection " + id + " already exists", "SELECT pgstac.create_collection(?::jsonb)", json);
    }

    @Override
    public void updateCollection(ObjectNode collection) throws IOException {
        getVersion();
        // _geoserver never reaches API clients, so a GET-then-PUT round trip would otherwise wipe it
        String id = collection.path("id").asString();
        new StacDocument(collection).graft(getCollection(id));
        String json = mapper.writeValueAsString(collection);
        write(404, "Collection " + id + " not found", "SELECT pgstac.update_collection(?::jsonb)", json);
    }

    @Override
    public void refreshCollection(String id, ObjectNode summaries) throws IOException {
        getVersion();
        // one statement, so a concurrent update is not overwritten with an older copy; return_target keeps the
        // stored extent where collection_extent gives null, a collection without items
        String sql =
                """
                SELECT pgstac.update_collection(
                    jsonb_set_lax(c, '{extent}', pgstac.collection_extent(?, true), true, 'return_target')
                    || jsonb_build_object('summaries', coalesce(c->'summaries', '{}') || ?::jsonb))
                FROM (SELECT pgstac.get_collection(?) AS c) stored
                """;
        String json = mapper.writeValueAsString(summaries);
        write(404, "Collection " + id + " not found", sql, id, json, id);
    }

    @Override
    public void deleteCollection(String id) throws IOException {
        getVersion();
        write(404, "Collection " + id + " not found", "SELECT pgstac.delete_collection(?)", id);
    }

    @Override
    public void createItem(ObjectNode item) throws IOException {
        getVersion();
        String json = mapper.writeValueAsString(item);
        write(409, itemName(item) + " already exists", "SELECT pgstac.create_item(?::jsonb)", json);
    }

    @Override
    public void updateItem(ObjectNode item) throws IOException {
        getVersion();
        ObjectNode stored =
                getItem(item.path("collection").asString(), item.path("id").asString());
        new StacItem(item).graft(stored);
        String json = mapper.writeValueAsString(item);
        write(404, itemName(item) + " not found", "SELECT pgstac.update_item(?::jsonb)", json);
    }

    @Override
    public void deleteItem(String collectionId, String itemId) throws IOException {
        getVersion();
        String notFound = itemName(collectionId, itemId) + " not found";
        write(404, notFound, "SELECT pgstac.delete_item(?, ?)", itemId, collectionId);
    }

    private static String itemName(ObjectNode item) {
        return itemName(item.path("collection").asString(), item.path("id").asString());
    }

    private static String itemName(String collectionId, String itemId) {
        return "Item " + itemId + " in collection " + collectionId;
    }

    /**
     * Runs a write, replacing the PgSTAC message of the expected failure with one naming the object: PostgreSQL reports
     * a missing row as "query returned no rows" and a duplicate with the constraint name.
     */
    private void write(int status, String message, String sql, Object... params) throws IOException {
        try {
            call(sql, params);
        } catch (PgStacException e) {
            if (e.getHttpStatus() != status) throw e;
            throw new PgStacException(status, message, e);
        }
    }

    private ObjectNode callForObject(String sql, Object... params) throws IOException {
        try (Connection c = connect();
                PreparedStatement ps = prepare(c, sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                String json = rs.getString(1);
                return json == null ? null : (ObjectNode) mapper.readTree(json);
            }
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    private String queryText(String sql, Object... params) throws IOException {
        try (Connection c = connect();
                PreparedStatement ps = prepare(c, sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    private void call(String sql, Object... params) throws IOException {
        try (Connection c = connect();
                PreparedStatement ps = prepare(c, sql)) {
            bind(ps, params);
            ps.execute();
        } catch (SQLException e) {
            throw translate(e);
        }
    }

    private static PgStacException unavailable(Exception e) {
        // no driver text: it names the database host and user, the cause keeps it for the log
        return new PgStacException(503, "The PgSTAC database is not available", e);
    }

    /**
     * Borrows a pooled connection whose search_path lets PgSTAC functions resolve their own tables, and whose session
     * prints times in UTC.
     */
    private Connection connect() throws IOException, SQLException {
        Connection c;
        try {
            c = connectionManager.getConnection();
        } catch (IOException | SQLException e) {
            throw unavailable(e);
        }
        // PgSTAC functions reference their tables unqualified (search() fails with "relation searches does not
        // exist" otherwise), and the database/role default cannot be relied upon
        try {
            // the session setting lives on the physical connection, the pool wraps it anew on each borrow
            Object physical = c.isWrapperFor(PGConnection.class) ? c.unwrap(PGConnection.class) : c;
            if (onSearchPath.contains(physical)) return c;
            try (Statement st = c.createStatement()) {
                st.execute("SET search_path TO pgstac, public");
                // the driver gives the session the JVM time zone, which PgSTAC uses for the collection extent
                st.execute("SET TIME ZONE 'UTC'");
            }
            onSearchPath.add(physical);
            return c;
        } catch (SQLException e) {
            c.close();
            throw e;
        }
    }

    /** Prepares the statement with the configured timeout, past which PostgreSQL cancels it with error 57014. */
    private PreparedStatement prepare(Connection c, String sql) throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        try {
            ps.setQueryTimeout(
                    geoServer.getFacade().getService(PgStacServiceInfo.class).getStatementTimeout());
            return ps;
        } catch (SQLException e) {
            ps.close();
            throw e;
        }
    }

    private static void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            ps.setObject(i + 1, params[i]);
        }
    }

    /** Maps PostgreSQL/PgSTAC errors to HTTP status, per the facade error translation table. */
    static PgStacException translate(SQLException e) {
        String sqlState = e.getSQLState() == null ? "" : e.getSQLState();
        // the server message alone: getMessage() appends the PL/pgSQL context, function names and line numbers
        ServerErrorMessage server = e instanceof PSQLException pe ? pe.getServerErrorMessage() : null;
        String message = server == null ? e.getMessage() : server.getMessage();
        if (sqlState.equals("23505")) {
            return new PgStacException(409, "Conflict: " + message, e);
        }
        // the other integrity violations, e.g. 23503 missing collection, 23514 queryable rule
        if (sqlState.startsWith("23")) {
            return new PgStacException(400, "Bad request: " + message, e);
        }
        // PgSTAC rejects bad input (filters, limit, sortby, datetime) with a plain RAISE (P0001) or a class 22 data
        // exception, e.g. 22023 invalid_parameter_value, 22003 integer out of range
        if (sqlState.equals("P0001") || sqlState.startsWith("22")) {
            return new PgStacException(400, message, e);
        }
        // raised as no_data_found, e.g. "Collection x does not exist"
        if (sqlState.equals("P0002")) {
            return new PgStacException(404, message, e);
        }
        // query_canceled, here by the statement timeout
        if (sqlState.equals("57014")) {
            return new PgStacException(503, "The query took too long, try a more selective request", e);
        }
        // class 08, connection exceptions: the link to the database broke during the call
        if (sqlState.startsWith("08")) {
            return new PgStacException(503, "The PgSTAC database is not available", e);
        }
        return new PgStacException(500, "PgSTAC call failed: " + message, e);
    }
}
