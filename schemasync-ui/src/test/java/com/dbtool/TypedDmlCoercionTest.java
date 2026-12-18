package com.dbtool;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

public class TypedDmlCoercionTest {

    @Test
    void testExecuteUpdateForTableCoercesStringInputsOnH2PostgresMode() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:typed_dml_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE items (id INT PRIMARY KEY, qty INT, active BOOLEAN, created_at DATE, note VARCHAR(50))");
            st.execute("INSERT INTO items VALUES (1, 10, TRUE, DATE '2026-01-01', 'initial')");

            DatabaseManager dbm = new DatabaseManager();
            dbm.connection = conn;

            // Pass raw Strings from UI fields for INT, BOOLEAN, DATE, and empty string "" (not NULL)
            dbm.executeUpdateForTable(
                    "items",
                    "UPDATE items SET qty = ?, active = ?, created_at = ?, note = ? WHERE id = ?",
                    Arrays.asList("qty", "active", "created_at", "note", "id"),
                    Arrays.asList("42", "false", "2026-12-18", "", "1")
            );

            try (ResultSet rs = st.executeQuery("SELECT qty, active, created_at, note FROM items WHERE id = 1")) {
                assertTrue(rs.next());
                assertEquals(42, rs.getInt("qty"));
                assertFalse(rs.getBoolean("active"));
                assertEquals("2026-12-18", rs.getDate("created_at").toString());
                assertEquals("", rs.getString("note"), "Empty string should remain '' and not silently become NULL");
            }
        }
    }
}
