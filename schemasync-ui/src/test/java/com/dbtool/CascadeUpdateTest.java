package com.dbtool;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Enterprise automated unit tests for SchemaSync's Multi-Table Cascade Update Engine.
 * Verifies relational dependency graph traversal, column mapping detection,
 * transaction execution, and rollback safeguards.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class CascadeUpdateTest {

    private DatabaseManager dbManager;
    private Connection rawConn;

    @BeforeEach
    void setUp() throws Exception {
        dbManager = new DatabaseManager();
        // Use in-memory SQLite database
        rawConn = DriverManager.getConnection("jdbc:sqlite::memory:");
        dbManager.connection = rawConn;

        try (Statement st = rawConn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");

            // 1. Root Users table
            st.execute("CREATE TABLE users (" +
                    "id INTEGER PRIMARY KEY, " +
                    "first_name TEXT, " +
                    "last_name TEXT, " +
                    "email TEXT" +
                    ");");

            // 2. Profiles table with direct exact match 'first_name' and foreign key to users.id
            st.execute("CREATE TABLE profiles (" +
                    "id INTEGER PRIMARY KEY, " +
                    "user_id INTEGER, " +
                    "first_name TEXT, " +
                    "bio TEXT, " +
                    "FOREIGN KEY (user_id) REFERENCES users(id)" +
                    ");");

            // 3. Orders table with suffix match 'customer_first_name' and foreign key customer_id -> users.id
            st.execute("CREATE TABLE orders (" +
                    "id INTEGER PRIMARY KEY, " +
                    "customer_id INTEGER, " +
                    "customer_first_name TEXT, " +
                    "amount REAL, " +
                    "FOREIGN KEY (customer_id) REFERENCES users(id)" +
                    ");");

            // 4. Addresses table with no first_name column
            st.execute("CREATE TABLE addresses (" +
                    "id INTEGER PRIMARY KEY, " +
                    "user_id INTEGER, " +
                    "city TEXT, " +
                    "FOREIGN KEY (user_id) REFERENCES users(id)" +
                    ");");

            // Seed sample data
            st.execute("INSERT INTO users (id, first_name, last_name, email) VALUES (1, 'John', 'Doe', 'john@example.com');");
            st.execute("INSERT INTO users (id, first_name, last_name, email) VALUES (2, 'Jane', 'Smith', 'jane@example.com');");

            st.execute("INSERT INTO profiles (id, user_id, first_name, bio) VALUES (101, 1, 'John', 'Software Architect');");
            st.execute("INSERT INTO profiles (id, user_id, first_name, bio) VALUES (102, 2, 'Jane', 'Data Scientist');");

            st.execute("INSERT INTO orders (id, customer_id, customer_first_name, amount) VALUES (201, 1, 'John', 149.99);");
            st.execute("INSERT INTO orders (id, customer_id, customer_first_name, amount) VALUES (202, 1, 'John', 89.50);");
            st.execute("INSERT INTO orders (id, customer_id, customer_first_name, amount) VALUES (203, 2, 'Jane', 29.99);");

            st.execute("INSERT INTO addresses (id, user_id, city) VALUES (301, 1, 'San Francisco');");
            st.execute("INSERT INTO addresses (id, user_id, city) VALUES (302, 2, 'Seattle');");
        }
    }

    @AfterEach
    void tearDown() throws Exception {
        if (rawConn != null && !rawConn.isClosed()) {
            rawConn.close();
        }
    }

    @Test
    void testBuildCascadeUpdatePlanDiscoversRelatedTablesAndColumns() {
        Map<String, Object> targetRow = new HashMap<>();
        targetRow.put("id", 1);
        targetRow.put("first_name", "John");

        Map<String, Object> fieldUpdates = new HashMap<>();
        fieldUpdates.put("first_name", "Jonathan");

        DatabaseManager.CascadeUpdatePlan plan = dbManager.buildCascadeUpdatePlan(
                "users",
                Collections.singletonList(targetRow),
                fieldUpdates
        );

        assertNotNull(plan);
        assertEquals("users", plan.rootTable);
        assertEquals(1, plan.rootNodes.size());

        // Users mapping
        DatabaseManager.CascadeUpdateTableMapping userMapping = plan.tableMappings.get("users");
        assertNotNull(userMapping);
        assertTrue(userMapping.isIncluded);
        assertEquals("first_name", userMapping.targetColumn);
        assertEquals("Jonathan", userMapping.newValue);

        // Profiles mapping (exact column match)
        DatabaseManager.CascadeUpdateTableMapping profileMapping = plan.tableMappings.get("profiles");
        assertNotNull(profileMapping);
        assertTrue(profileMapping.isIncluded);
        assertEquals("first_name", profileMapping.targetColumn);
        assertEquals("Jonathan", profileMapping.newValue);

        // Orders mapping (suffix column match: customer_first_name)
        DatabaseManager.CascadeUpdateTableMapping orderMapping = plan.tableMappings.get("orders");
        assertNotNull(orderMapping);
        assertTrue(orderMapping.isIncluded);
        assertEquals("customer_first_name", orderMapping.targetColumn);
        assertEquals("Jonathan", orderMapping.newValue);

        // SQL Script should be generated
        assertNotNull(plan.fullScript);
        assertTrue(plan.fullScript.contains("UPDATE"));
        assertTrue(plan.fullScript.contains("Jonathan"));
    }

    @Test
    void testExecuteCascadeUpdatePlanAtomicallyUpdatesAllLinkedTables() throws Exception {
        Map<String, Object> targetRow = new HashMap<>();
        targetRow.put("id", 1);
        targetRow.put("first_name", "John");

        Map<String, Object> fieldUpdates = new HashMap<>();
        fieldUpdates.put("first_name", "Jonathan");

        DatabaseManager.CascadeUpdatePlan plan = dbManager.buildCascadeUpdatePlan(
                "users",
                Collections.singletonList(targetRow),
                fieldUpdates
        );

        // Execute safe cascade update
        dbManager.executeCascadeUpdatePlan(plan);

        // Verify root users table updated
        try (Statement st = rawConn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM users WHERE id = 1")) {
                assertTrue(rs.next());
                assertEquals("Jonathan", rs.getString("first_name"));
            }
            // User 2 should NOT be updated
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM users WHERE id = 2")) {
                assertTrue(rs.next());
                assertEquals("Jane", rs.getString("first_name"));
            }

            // Verify profiles table updated for user 1
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM profiles WHERE user_id = 1")) {
                assertTrue(rs.next());
                assertEquals("Jonathan", rs.getString("first_name"));
            }
            // Profile for user 2 should remain Jane
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM profiles WHERE user_id = 2")) {
                assertTrue(rs.next());
                assertEquals("Jane", rs.getString("first_name"));
            }

            // Verify orders table updated for customer_id = 1
            try (ResultSet rs = st.executeQuery("SELECT customer_first_name FROM orders WHERE customer_id = 1")) {
                int count = 0;
                while (rs.next()) {
                    assertEquals("Jonathan", rs.getString("customer_first_name"));
                    count++;
                }
                assertEquals(2, count);
            }
            // Order for customer_id = 2 should remain Jane
            try (ResultSet rs = st.executeQuery("SELECT customer_first_name FROM orders WHERE customer_id = 2")) {
                assertTrue(rs.next());
                assertEquals("Jane", rs.getString("customer_first_name"));
            }

            // Addresses should remain intact
            try (ResultSet rs = st.executeQuery("SELECT city FROM addresses WHERE user_id = 1")) {
                assertTrue(rs.next());
                assertEquals("San Francisco", rs.getString("city"));
            }
        }
    }

    @Test
    void testTableExclusionPreventsUpdateOnExcludedTable() throws Exception {
        Map<String, Object> targetRow = new HashMap<>();
        targetRow.put("id", 1);
        targetRow.put("first_name", "John");

        Map<String, Object> fieldUpdates = new HashMap<>();
        fieldUpdates.put("first_name", "Jonathan");

        Set<String> excluded = new HashSet<>();
        excluded.add("orders");

        DatabaseManager.CascadeUpdatePlan plan = dbManager.buildCascadeUpdatePlan(
                "users",
                Collections.singletonList(targetRow),
                fieldUpdates,
                null,
                null,
                excluded
        );

        // Verify orders is excluded
        DatabaseManager.CascadeUpdateTableMapping orderMapping = plan.tableMappings.get("orders");
        assertNotNull(orderMapping);
        assertFalse(orderMapping.isIncluded);

        dbManager.executeCascadeUpdatePlan(plan);

        // Users and profiles are updated, but orders is NOT
        try (Statement st = rawConn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM users WHERE id = 1")) {
                assertTrue(rs.next());
                assertEquals("Jonathan", rs.getString("first_name"));
            }
            try (ResultSet rs = st.executeQuery("SELECT first_name FROM profiles WHERE user_id = 1")) {
                assertTrue(rs.next());
                assertEquals("Jonathan", rs.getString("first_name"));
            }
            try (ResultSet rs = st.executeQuery("SELECT customer_first_name FROM orders WHERE customer_id = 1")) {
                while (rs.next()) {
                    assertEquals("John", rs.getString("customer_first_name"), "Excluded table must retain original value");
                }
            }
        }
    }

    @Test
    void testMultiRowTargetUpdatesLinkedRecordsForAllTargetIds() throws Exception {
        List<Map<String, Object>> targetRows = new ArrayList<>();
        Map<String, Object> u1 = new HashMap<>();
        u1.put("id", 1);
        u1.put("first_name", "John");
        targetRows.add(u1);

        Map<String, Object> u2 = new HashMap<>();
        u2.put("id", 2);
        u2.put("first_name", "Jane");
        targetRows.add(u2);

        Map<String, Object> fieldUpdates = new HashMap<>();
        fieldUpdates.put("first_name", "GlobalName");

        DatabaseManager.CascadeUpdatePlan plan = dbManager.buildCascadeUpdatePlan(
                "users",
                targetRows,
                fieldUpdates
        );

        dbManager.executeCascadeUpdatePlan(plan);

        // Both user 1 and user 2 should be updated
        try (Statement st = rawConn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM users WHERE first_name = 'GlobalName'")) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM profiles WHERE first_name = 'GlobalName'")) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM orders WHERE customer_first_name = 'GlobalName'")) {
                assertTrue(rs.next());
                assertEquals(3, rs.getInt(1));
            }
        }
    }

    @Test
    void testCoerceValueForColumnHandlesStrictPostgresTypes() {
        DatabaseManager.ColumnDefinition intCol = new DatabaseManager.ColumnDefinition();
        intCol.name = "n_guichet";
        intCol.dataType = java.sql.Types.INTEGER;
        intCol.typeName = "int4";

        Object coercedInt = DatabaseManager.coerceValueForColumn("17", intCol);
        assertInstanceOf(Integer.class, coercedInt);
        assertEquals(17, coercedInt);
        assertNull(DatabaseManager.coerceValueForColumn("", intCol));
        assertNull(DatabaseManager.coerceValueForColumn("<NULL>", intCol));
        assertNull(DatabaseManager.coerceValueForColumn("null", intCol));

        DatabaseManager.ColumnDefinition bigIntCol = new DatabaseManager.ColumnDefinition();
        bigIntCol.name = "id_client";
        bigIntCol.dataType = java.sql.Types.BIGINT;
        bigIntCol.typeName = "int8";
        Object coercedLong = DatabaseManager.coerceValueForColumn("701006142000", bigIntCol);
        assertInstanceOf(Long.class, coercedLong);
        assertEquals(701006142000L, coercedLong);

        DatabaseManager.ColumnDefinition numCol = new DatabaseManager.ColumnDefinition();
        numCol.name = "solde";
        numCol.dataType = java.sql.Types.NUMERIC;
        numCol.typeName = "numeric";
        Object coercedDec = DatabaseManager.coerceValueForColumn("1250.75", numCol);
        assertInstanceOf(java.math.BigDecimal.class, coercedDec);
        assertEquals(new java.math.BigDecimal("1250.75"), coercedDec);

        DatabaseManager.ColumnDefinition boolCol = new DatabaseManager.ColumnDefinition();
        boolCol.name = "actif";
        boolCol.dataType = java.sql.Types.BOOLEAN;
        boolCol.typeName = "bool";
        assertEquals(Boolean.TRUE, DatabaseManager.coerceValueForColumn("true", boolCol));
        assertEquals(Boolean.TRUE, DatabaseManager.coerceValueForColumn("1", boolCol));
        assertEquals(Boolean.FALSE, DatabaseManager.coerceValueForColumn("false", boolCol));
        assertEquals(Boolean.FALSE, DatabaseManager.coerceValueForColumn("0", boolCol));

        DatabaseManager.ColumnDefinition dateCol = new DatabaseManager.ColumnDefinition();
        dateCol.name = "date_creation";
        dateCol.dataType = java.sql.Types.DATE;
        dateCol.typeName = "date";
        assertEquals(java.sql.Date.valueOf("2026-12-03"), DatabaseManager.coerceValueForColumn("2026-12-03", dateCol));

        DatabaseManager.ColumnDefinition tsCol = new DatabaseManager.ColumnDefinition();
        tsCol.name = "updated_at";
        tsCol.dataType = java.sql.Types.TIMESTAMP;
        tsCol.typeName = "timestamp";
        assertEquals(java.sql.Timestamp.valueOf("2026-12-03 10:15:30"),
                DatabaseManager.coerceValueForColumn("2026-12-03T10:15:30", tsCol));

        DatabaseManager.ColumnDefinition uuidCol = new DatabaseManager.ColumnDefinition();
        uuidCol.name = "ext_uid";
        uuidCol.dataType = java.sql.Types.OTHER;
        uuidCol.typeName = "uuid";
        String uuidStr = "550e8400-e29b-41d4-a716-446655440000";
        assertEquals(UUID.fromString(uuidStr), DatabaseManager.coerceValueForColumn(uuidStr, uuidCol));

        DatabaseManager.ColumnDefinition textCol = new DatabaseManager.ColumnDefinition();
        textCol.name = "code_guichet";
        textCol.dataType = java.sql.Types.VARCHAR;
        textCol.typeName = "varchar";
        assertEquals("17", DatabaseManager.coerceValueForColumn("17", textCol));
        assertEquals("", DatabaseManager.coerceValueForColumn("", textCol));
        assertNull(DatabaseManager.coerceValueForColumn("<NULL>", textCol));
    }

    @Test
    void testCascadeUpdateOnIntegerColumnCoercesStringValuesAndUpdatesLinkedTables() throws Exception {
        DatabaseManager pgDb = new DatabaseManager();
        try (Connection h2Conn = DriverManager.getConnection(
                "jdbc:h2:mem:test_pg_cascade_int_" + System.nanoTime() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")) {
            pgDb.connection = h2Conn;

            try (Statement st = h2Conn.createStatement()) {
                st.execute("CREATE TABLE ad_cli (" +
                        "id_client INTEGER PRIMARY KEY, " +
                        "n_guichet INTEGER" +
                        ")");
                st.execute("CREATE TABLE ad_cpt (" +
                        "id_cpt INTEGER PRIMARY KEY, " +
                        "id_client INTEGER REFERENCES ad_cli(id_client), " +
                        "n_guichet INTEGER" +
                        ")");
                st.execute("INSERT INTO ad_cli (id_client, n_guichet) VALUES (701006142, NULL)");
                st.execute("INSERT INTO ad_cpt (id_cpt, id_client, n_guichet) VALUES (1, 701006142, NULL)");
            }

            // Simulate UI strings coming from JTextField / JTable
            Map<String, Object> targetRow = new LinkedHashMap<>();
            targetRow.put("id_client", "701006142");
            targetRow.put("n_guichet", null);

            Map<String, Object> fieldUpdates = new LinkedHashMap<>();
            fieldUpdates.put("n_guichet", "17");

            DatabaseManager.CascadeUpdatePlan plan = pgDb.buildCascadeUpdatePlan(
                    "ad_cli",
                    Collections.singletonList(targetRow),
                    fieldUpdates
            );

            assertEquals(2, plan.totalRows, "Both ad_cli and linked ad_cpt row should be traced");
            assertEquals(1, plan.tableMappings.get("ad_cpt").affectedRowCount);
            assertFalse(plan.executableUpdates.isEmpty());
            for (DatabaseManager.PreparedUpdate pu : plan.executableUpdates) {
                assertInstanceOf(Integer.class, pu.params.get(0),
                        "SET parameter for INTEGER column must be coerced to Integer, not String");
                assertEquals(17, pu.params.get(0));
            }
            assertTrue(plan.fullScript.contains("= 17"), "Generated SQL preview should render numeric literal unquoted");
            assertFalse(plan.fullScript.contains("= '17'"), "Generated SQL preview must not quote integer literals");

            pgDb.executeCascadeUpdatePlan(plan);

            try (Statement st = h2Conn.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT n_guichet FROM ad_cli WHERE id_client = 701006142")) {
                    assertTrue(rs.next());
                    assertEquals(17, rs.getInt(1));
                }
                try (ResultSet rs = st.executeQuery("SELECT n_guichet FROM ad_cpt WHERE id_cpt = 1")) {
                    assertTrue(rs.next());
                    assertEquals(17, rs.getInt(1));
                }
            }

            // Also verify setting an integer column back to NULL via empty string / <NULL>
            Map<String, Object> clearUpdates = new LinkedHashMap<>();
            clearUpdates.put("n_guichet", "<NULL>");
            DatabaseManager.CascadeUpdatePlan clearPlan = pgDb.buildCascadeUpdatePlan(
                    "ad_cli",
                    Collections.singletonList(targetRow),
                    clearUpdates
            );
            pgDb.executeCascadeUpdatePlan(clearPlan);

            try (Statement st = h2Conn.createStatement();
                 ResultSet rs = st.executeQuery("SELECT n_guichet FROM ad_cli WHERE id_client = 701006142")) {
                assertTrue(rs.next());
                assertNull(rs.getObject(1), "Clearing integer column with <NULL> must persist SQL NULL");
            }
        }
    }

    @Test
    void testMultiColumnCascadeUpdateUpdatesAllMatchingColumnsAcrossLinkedTables() throws Exception {
        DatabaseManager pgDb = new DatabaseManager();
        try (Connection h2Conn = DriverManager.getConnection(
                "jdbc:h2:mem:test_pg_cascade_multi_" + System.nanoTime() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")) {
            pgDb.connection = h2Conn;

            try (Statement st = h2Conn.createStatement()) {
                st.execute("CREATE TABLE ad_cli (" +
                        "id_client INTEGER PRIMARY KEY, " +
                        "n_guichet INTEGER, " +
                        "id_ag INTEGER, " +
                        "statut VARCHAR(30)" +
                        ")");
                // Child table has TWO matching columns (n_guichet & id_ag)
                st.execute("CREATE TABLE ad_cpt (" +
                        "id_cpt INTEGER PRIMARY KEY, " +
                        "id_client INTEGER REFERENCES ad_cli(id_client), " +
                        "n_guichet INTEGER, " +
                        "id_ag INTEGER" +
                        ")");
                // Second child table has only ONE matching column (statut)
                st.execute("CREATE TABLE ad_dcr (" +
                        "id_dcr INTEGER PRIMARY KEY, " +
                        "id_client INTEGER REFERENCES ad_cli(id_client), " +
                        "statut VARCHAR(30)" +
                        ")");

                st.execute("INSERT INTO ad_cli (id_client, n_guichet, id_ag, statut) VALUES (701006142, 5, 1, 'EN_ATTENTE')");
                st.execute("INSERT INTO ad_cpt (id_cpt, id_client, n_guichet, id_ag) VALUES (10, 701006142, 5, 1)");
                st.execute("INSERT INTO ad_dcr (id_dcr, id_client, statut) VALUES (20, 701006142, 'EN_ATTENTE')");
            }

            Map<String, Object> targetRow = new LinkedHashMap<>();
            targetRow.put("id_client", 701006142);
            targetRow.put("n_guichet", 5);
            targetRow.put("id_ag", 1);
            targetRow.put("statut", "EN_ATTENTE");

            // Update 3 columns simultaneously (mixed strict integer + varchar types)
            Map<String, Object> fieldUpdates = new LinkedHashMap<>();
            fieldUpdates.put("n_guichet", "17");
            fieldUpdates.put("id_ag", "2");
            fieldUpdates.put("statut", "ACTIF");

            DatabaseManager.CascadeUpdatePlan plan = pgDb.buildCascadeUpdatePlan(
                    "ad_cli",
                    Collections.singletonList(targetRow),
                    fieldUpdates
            );

            assertEquals(3, plan.totalRows, "All 3 rows (ad_cli, ad_cpt, ad_dcr) should be included");
            assertEquals(3, plan.tableMappings.get("ad_cli").columnUpdates.size());
            assertEquals(2, plan.tableMappings.get("ad_cpt").columnUpdates.size());
            assertEquals(1, plan.tableMappings.get("ad_dcr").columnUpdates.size());
            assertTrue(plan.rootNodes.get(0).getDisplayLabel().contains("n_guichet"));
            assertTrue(plan.rootNodes.get(0).getDisplayLabel().contains("id_ag"));
            assertTrue(plan.rootNodes.get(0).getDisplayLabel().contains("statut"));

            pgDb.executeCascadeUpdatePlan(plan);

            try (Statement st = h2Conn.createStatement()) {
                try (ResultSet rs = st.executeQuery("SELECT n_guichet, id_ag, statut FROM ad_cli WHERE id_client = 701006142")) {
                    assertTrue(rs.next());
                    assertEquals(17, rs.getInt("n_guichet"));
                    assertEquals(2, rs.getInt("id_ag"));
                    assertEquals("ACTIF", rs.getString("statut"));
                }
                try (ResultSet rs = st.executeQuery("SELECT n_guichet, id_ag FROM ad_cpt WHERE id_cpt = 10")) {
                    assertTrue(rs.next());
                    assertEquals(17, rs.getInt("n_guichet"));
                    assertEquals(2, rs.getInt("id_ag"));
                }
                try (ResultSet rs = st.executeQuery("SELECT statut FROM ad_dcr WHERE id_dcr = 20")) {
                    assertTrue(rs.next());
                    assertEquals("ACTIF", rs.getString("statut"));
                }
            }
        }
    }

    @Test
    void testCascadeUpdateDoesNotFanOutToParentLookupSiblingsOrUnrelatedTables() throws Exception {
        DatabaseManager pgDb = new DatabaseManager();
        try (Connection h2Conn = DriverManager.getConnection(
                "jdbc:h2:mem:test_pg_no_explosion_" + System.nanoTime() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")) {
            pgDb.connection = h2Conn;

            try (Statement st = h2Conn.createStatement()) {
                // Shared parent lookup table (e.g. agency/branch)
                st.execute("CREATE TABLE ad_agc (" +
                        "id_ag INTEGER PRIMARY KEY, " +
                        "n_agence INTEGER" +
                        ")");
                st.execute("INSERT INTO ad_agc (id_ag, n_agence) VALUES (1, 10)");

                // Client table with 100 sibling clients referencing the same agency
                st.execute("CREATE TABLE ad_cli (" +
                        "id_client INTEGER PRIMARY KEY, " +
                        "id_ag INTEGER REFERENCES ad_agc(id_ag), " +
                        "n_guichet INTEGER, " +
                        "n_agence INTEGER" +
                        ")");
                for (int i = 1; i <= 100; i++) {
                    st.execute("INSERT INTO ad_cli (id_client, id_ag, n_guichet, n_agence) VALUES (" + i + ", 1, 5, 10)");
                }

                // Relevant child table with matching columns
                st.execute("CREATE TABLE ad_cpt (" +
                        "id_cpt INTEGER PRIMARY KEY, " +
                        "id_client INTEGER REFERENCES ad_cli(id_client), " +
                        "n_guichet INTEGER, " +
                        "n_agence INTEGER" +
                        ")");
                st.execute("INSERT INTO ad_cpt (id_cpt, id_client, n_guichet, n_agence) VALUES (1001, 1, 5, 10)");

                // Unrelated child table (no matching columns) - should be pruned without loading rows
                st.execute("CREATE TABLE ad_his (" +
                        "id_his INTEGER PRIMARY KEY, " +
                        "id_client INTEGER REFERENCES ad_cli(id_client), " +
                        "montant NUMERIC(12,2)" +
                        ")");
                st.execute("INSERT INTO ad_his (id_his, id_client, montant) VALUES (9001, 1, 500.00)");
            }

            Map<String, Object> targetRow = new LinkedHashMap<>();
            targetRow.put("id_client", 1);
            targetRow.put("id_ag", 1);
            targetRow.put("n_guichet", 5);
            targetRow.put("n_agence", 10);

            Map<String, Object> fieldUpdates = new LinkedHashMap<>();
            fieldUpdates.put("n_guichet", "17");
            fieldUpdates.put("n_agence", "16");

            DatabaseManager.CascadeUpdatePlan plan = pgDb.buildCascadeUpdatePlan(
                    "ad_cli",
                    Collections.singletonList(targetRow),
                    fieldUpdates
            );

            assertEquals(2, plan.totalRows, "Must update ONLY the 1 target client + its 1 linked account (no parent/sibling explosion!)");
            assertFalse(plan.tableMappings.containsKey("ad_agc"), "Must not pull shared parent lookup table into cascade");
            assertFalse(plan.tableMappings.containsKey("ad_his"), "Must prune child table with no matching columns");

            pgDb.executeCascadeUpdatePlan(plan);

            try (Statement st = h2Conn.createStatement()) {
                // Only 1 client should have n_guichet = 17, the other 99 siblings stay untouched!
                try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM ad_cli WHERE n_guichet = 17 AND n_agence = 16")) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
                // Parent lookup table untouched
                try (ResultSet rs = st.executeQuery("SELECT n_agence FROM ad_agc WHERE id_ag = 1")) {
                    assertTrue(rs.next());
                    assertEquals(10, rs.getInt(1));
                }
                // Linked account updated
                try (ResultSet rs = st.executeQuery("SELECT n_guichet, n_agence FROM ad_cpt WHERE id_cpt = 1001")) {
                    assertTrue(rs.next());
                    assertEquals(17, rs.getInt("n_guichet"));
                    assertEquals(16, rs.getInt("n_agence"));
                }
            }

            // Verify single-table mode (traceForeignKeys = false) updates ONLY the selected row
            DatabaseManager.CascadeUpdatePlan singleRowPlan = pgDb.buildCascadeUpdatePlan(
                    "ad_cli",
                    Collections.singletonList(targetRow),
                    fieldUpdates,
                    null, null, null,
                    false,
                    null
            );
            assertEquals(1, singleRowPlan.totalRows, "Single-table mode must target only the selected root row");
            assertEquals(1, singleRowPlan.tableCounts.size());
            assertTrue(singleRowPlan.tableCounts.containsKey("ad_cli"));
        }
    }
}
