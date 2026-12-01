/* (c) 2015 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.jdbc;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import org.geoserver.wps.executor.ExecutionStatus;
import org.geotools.api.data.DataStore;
import org.geotools.api.data.DataStoreFinder;
import org.geotools.api.data.Transaction;
import org.geotools.feature.NameImpl;
import org.geotools.jdbc.Index;
import org.geotools.jdbc.JDBCDataStore;
import org.junit.Test;

public class GeoPkgJDBCStatusStoreTest extends AbstractJDBCStatusStoreTest {

    @Override
    protected DataStore createDataStore() throws IOException {
        return geoPackage("target/wps-store");
    }

    private static DataStore geoPackage(String database) throws IOException {
        return DataStoreFinder.getDataStore(Map.of("database", database, "dbtype", "geopkg", "read_only", "false"));
    }

    /** A failed index creation leaves a working store, as the indexes only speed up the lookups */
    @Test
    public void testIndexFailure() throws Exception {
        Path database = Path.of("target/wps-store-index-failure.gpkg");
        Files.deleteIfExists(database);
        JDBCDataStore jdbc = (JDBCDataStore) geoPackage(database.toString());
        try {
            // index names are unique in a SQLite database, so this one makes the processId index fail
            try (Connection cx = jdbc.getConnection(Transaction.AUTO_COMMIT);
                    Statement st = cx.createStatement()) {
                st.execute("CREATE TABLE clash (id INTEGER)");
                st.execute("CREATE INDEX \"status_processId_idx\" ON clash (id)");
            }

            JDBCStatusStore statuses = new JDBCStatusStore(jdbc);

            ExecutionStatus status = new ExecutionStatus(new NameImpl("test"), "indexFailure", true);
            statuses.save(status);
            assertEquals(status, statuses.get("indexFailure"));
            List<String> indexed = jdbc.getIndexes(statuses.actualStatusName).stream()
                    .filter(index -> !index.isUnique())
                    .map(Index::getAttributes)
                    .flatMap(List::stream)
                    .toList();
            assertEquals(List.of("lastUpdated"), indexed);
        } finally {
            jdbc.dispose();
        }
    }
}
