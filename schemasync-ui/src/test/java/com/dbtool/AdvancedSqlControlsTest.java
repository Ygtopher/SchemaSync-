package com.dbtool;

import com.dbtool.panels.DataCompareTabPanel;
import com.dbtool.panels.DualDatabaseComparePanel;
import com.dbtool.panels.DataOpsPanel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

public class AdvancedSqlControlsTest {

    @Test
    public void testDataCompareTabPanelQueryBuilder() {
        DatabaseManager dbm = new DatabaseManager();
        DualDatabaseComparePanel parent = new DualDatabaseComparePanel(dbm);
        DataCompareTabPanel tab = new DataCompareTabPanel(parent);

        String basicQuery = tab.buildQueryForDatabase(dbm, "employees", "id");
        assertNotNull(basicQuery);
        assertTrue(basicQuery.startsWith("SELECT * FROM employees"));

        // Test with table sample and lock
        tab.copyStateFrom(tab); // verify copyStateFrom
        String sampleQuery = tab.buildQueryForDatabase(dbm, "employees", "id");
        assertTrue(sampleQuery.contains("FROM employees"));
    }

    @Test
    public void testDataOpsPanelBuildSqlOperations() throws Exception {
        DatabaseManager dbm = new DatabaseManager();
        DataOpsPanel panel = new DataOpsPanel(dbm);
        assertNotNull(panel);

        // Reflection test on buildSql for operations that do not require an active DB connection
        Method buildSqlMethod = DataOpsPanel.class.getDeclaredMethod("buildSql");
        buildSqlMethod.setAccessible(true);

        java.lang.reflect.Field opField = DataOpsPanel.class.getDeclaredField("operationCb");
        opField.setAccessible(true);
        javax.swing.JComboBox<String> opCb = (javax.swing.JComboBox<String>) opField.get(panel);

        // Test TRANSACTION ISOLATION
        opCb.setSelectedItem("TRANSACTION ISOLATION");
        String isoSql = (String) buildSqlMethod.invoke(panel);
        assertNotNull(isoSql);
        assertTrue(isoSql.contains("TRANSACTION ISOLATION LEVEL"));

        // Test ADVISORY LOCK
        opCb.setSelectedItem("ADVISORY LOCK");
        String advSql = (String) buildSqlMethod.invoke(panel);
        assertNotNull(advSql);
        assertTrue(advSql.contains("pg_advisory_lock"));

        // Test LISTEN / NOTIFY
        opCb.setSelectedItem("LISTEN / NOTIFY");
        String pubSql = (String) buildSqlMethod.invoke(panel);
        assertNotNull(pubSql);
        assertTrue(pubSql.contains("NOTIFY"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void testDataOpsPanelMultiConditionWhereGuidedInsertAndPills() throws Exception {
        DatabaseManager dbm = new DatabaseManager();
        dbm.connection = java.sql.DriverManager.getConnection("jdbc:sqlite::memory:");
        try (java.sql.Statement st = dbm.connection.createStatement()) {
            st.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, status TEXT)");
            st.execute("INSERT INTO users (id, name, status) VALUES (1, 'Alice', 'active')");
        }

        DataOpsPanel panel = new DataOpsPanel(dbm);
        panel.refreshTables();

        Method buildSqlMethod = DataOpsPanel.class.getDeclaredMethod("buildSql");
        buildSqlMethod.setAccessible(true);

        java.lang.reflect.Field opField = DataOpsPanel.class.getDeclaredField("operationCb");
        opField.setAccessible(true);
        javax.swing.JComboBox<String> opCb = (javax.swing.JComboBox<String>) opField.get(panel);

        java.lang.reflect.Field pillsField = DataOpsPanel.class.getDeclaredField("opPillButtons");
        pillsField.setAccessible(true);
        java.util.Map<String, javax.swing.JToggleButton> pills =
                (java.util.Map<String, javax.swing.JToggleButton>) pillsField.get(panel);

        assertEquals(12, pills.size());
        assertFalse(pills.get("VACUUM / ANALYZE").isEnabled(), "PostgreSQL-only op should be disabled on SQLite");
        assertFalse(pills.get("ADVISORY LOCK").isEnabled(), "PostgreSQL-only op should be disabled on SQLite");
        assertFalse(pills.get("LISTEN / NOTIFY").isEnabled(), "PostgreSQL-only op should be disabled on SQLite");
        assertFalse(pills.get("REFRESH MATERIALIZED VIEW").isEnabled(), "PostgreSQL-only op should be disabled on SQLite");
        assertTrue(pills.get("UPDATE").isEnabled());

        java.lang.reflect.Field mainTableField = DataOpsPanel.class.getDeclaredField("mainTableCb");
        mainTableField.setAccessible(true);
        javax.swing.JComboBox<String> mainTableCb = (javax.swing.JComboBox<String>) mainTableField.get(panel);
        assertNull(mainTableCb.getSelectedItem(), "Table picker should start empty before user searches or selects");
        mainTableCb.setSelectedItem("users");

        // Test multi-condition WHERE builder on DELETE
        opCb.setSelectedItem("DELETE");
        assertTrue(pills.get("DELETE").isSelected());

        java.lang.reflect.Field whereRowsField = DataOpsPanel.class.getDeclaredField("whereRows");
        whereRowsField.setAccessible(true);
        java.util.List<?> whereRows = (java.util.List<?>) whereRowsField.get(panel);

        Method addWhereMethod = DataOpsPanel.class.getDeclaredMethod("addWhereRow");
        addWhereMethod.setAccessible(true);
        if (whereRows.size() < 2) {
            addWhereMethod.invoke(panel);
        }
        assertTrue(whereRows.size() >= 2);

        Object row0 = whereRows.get(0);
        Object row1 = whereRows.get(1);
        Class<?> whereRowCls = row0.getClass();
        java.lang.reflect.Field colFld = whereRowCls.getDeclaredField("colCb");
        java.lang.reflect.Field opRowFld = whereRowCls.getDeclaredField("opCb");
        java.lang.reflect.Field valFld = whereRowCls.getDeclaredField("valFld");
        colFld.setAccessible(true);
        opRowFld.setAccessible(true);
        valFld.setAccessible(true);

        ((javax.swing.JComboBox<String>) colFld.get(row0)).setSelectedItem("status");
        ((javax.swing.JComboBox<String>) opRowFld.get(row0)).setSelectedItem("=");
        ((javax.swing.JTextField) valFld.get(row0)).setText("active");

        ((javax.swing.JComboBox<String>) colFld.get(row1)).setSelectedItem("name");
        ((javax.swing.JComboBox<String>) opRowFld.get(row1)).setSelectedItem("IS NOT NULL");

        String deleteSql = (String) buildSqlMethod.invoke(panel);
        assertTrue(deleteSql.contains("DELETE FROM users WHERE"), "Expected DELETE WHERE, got: " + deleteSql);
        assertTrue(deleteSql.contains("status = 'active' AND name IS NOT NULL"), "Expected multi-condition AND, got: " + deleteSql);

        // Test guided column INSERT / UPSERT
        opCb.setSelectedItem("INSERT / UPSERT");
        java.lang.reflect.Field insertRowsField = DataOpsPanel.class.getDeclaredField("guidedInsertRows");
        insertRowsField.setAccessible(true);
        java.util.List<?> insertRows = (java.util.List<?>) insertRowsField.get(panel);
        assertFalse(insertRows.isEmpty(), "Guided insert rows should populate from table columns");

        Object ins0 = insertRows.get(0);
        java.lang.reflect.Field insValFld = ins0.getClass().getDeclaredField("valFld");
        insValFld.setAccessible(true);
        ((javax.swing.JTextField) insValFld.get(ins0)).setText("42");

        String insertSql = (String) buildSqlMethod.invoke(panel);
        assertTrue(insertSql.startsWith("INSERT INTO users ("), "Expected guided INSERT, got: " + insertSql);
        assertTrue(insertSql.contains("VALUES ('42')"), "Expected VALUES ('42'), got: " + insertSql);

        dbm.connection.close();
    }
}
