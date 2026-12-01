/* (c) 2015 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.wps.jdbc;

import static org.junit.Assert.assertEquals;

import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Properties;
import org.geoserver.wps.executor.ExecutionStatus;
import org.geotools.api.data.DataStoreFinder;
import org.geotools.api.data.Transaction;
import org.geotools.data.DataUtilities;
import org.geotools.feature.NameImpl;
import org.geotools.jdbc.Index;
import org.geotools.jdbc.JDBCDataStore;
import org.junit.Test;

public class H2JDBCStatusStoreTest extends AbstractJDBCStatusStoreTest {

    @Override
    String getFixtureId() {
        return "wps-h2";
    }

    @Override
    protected Properties getFixture() {
        Properties fixture = new Properties();
        fixture.put("driver", "org.h2.Driver");
        fixture.put("url", "jdbc:h2:target/wps-store");
        fixture.put("user", "geotools");
        fixture.put("password", "geotools");
        fixture.put("dbtype", "h2");
        return fixture;
    }

    /** A failed index creation leaves a working store, as the indexes only speed up the lookups */
    @Test
    public void testIndexFailure() throws Exception {
        Properties fixture = getFixture();
        fixture.put("database", "target/wps-store-index-failure");
        JDBCDataStore jdbc =
                (JDBCDataStore) DataStoreFinder.getDataStore(DataUtilities.toConnectionParameters(fixture));
        try {
            // index names are unique in a H2 schema, so this one makes the processId index fail
            try (Connection cx = jdbc.getConnection(Transaction.AUTO_COMMIT);
                    Statement st = cx.createStatement()) {
                st.execute("DROP ALL OBJECTS");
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
