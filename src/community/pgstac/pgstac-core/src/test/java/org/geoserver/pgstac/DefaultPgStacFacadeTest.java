/* (c) 2026 Open Source Geospatial Foundation - all rights reserved
 * This code is licensed under the GPL 2.0 license, available at the root
 * application directory.
 */
package org.geoserver.pgstac;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.SQLException;
import org.junit.Test;

public class DefaultPgStacFacadeTest {

    @Test
    public void testIsSupportedVersion() {
        assertTrue(DefaultPgStacFacade.isSupportedVersion("0.10.0"));
        assertTrue(DefaultPgStacFacade.isSupportedVersion("0.10.1"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion("0.9.11"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion("0.11.0"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion("1.0.0"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion("0"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion(""));
        assertFalse(DefaultPgStacFacade.isSupportedVersion("foo"));
        assertFalse(DefaultPgStacFacade.isSupportedVersion(null));
    }

    @Test
    public void testTranslate() {
        // the mapping goes by SQLSTATE only, the message plays no part
        assertStatus(409, "23505"); // unique violation
        assertStatus(400, "23503"); // other integrity violations, e.g. foreign key
        assertStatus(400, "P0001"); // plain RAISE, PgSTAC rejecting the input
        assertStatus(400, "22023"); // data exceptions
        assertStatus(404, "P0002"); // no_data_found
        assertStatus(503, "57014"); // query_canceled, by the statement timeout
        assertStatus(503, "08006"); // connection exceptions
        assertStatus(500, "58000");
        assertStatus(500, null);
    }

    private static void assertStatus(int expected, String sqlState) {
        SQLException e = new SQLException("test", sqlState);
        assertEquals(sqlState, expected, DefaultPgStacFacade.translate(e).getHttpStatus());
    }
}
