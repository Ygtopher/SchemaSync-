package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeNode;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Enterprise automated tests for DependencyGraphPanel.
 * Verifies stored functions vs procedures classification, tree hierarchy construction,
 * interactive editor loading, and Save & Apply DDL execution.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class DependencyGraphPanelTest {

    private DatabaseManager dbManager;
    private Connection conn;
    private DependencyGraphPanel panel;

    @BeforeEach
    void setUp() throws Exception {
        dbManager = new DatabaseManager();
        conn = DriverManager.getConnection("jdbc:sqlite::memory:");
        dbManager.connection = conn;

        try (Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE users (id INTEGER PRIMARY KEY, name TEXT, balance REAL);");
            st.execute("CREATE TABLE orders (id INTEGER PRIMARY KEY, user_id INTEGER, amount REAL);");
        }

        panel = new DependencyGraphPanel(dbManager);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (conn != null && !conn.isClosed()) {
            conn.close();
        }
    }

    @Test
    void testFunctionAndProcedureSeparationInCache() {
        panel.addTableForTesting("users", "CREATE TABLE users (id INT, name TEXT);");
        panel.addFunctionForTesting("calculate_tax", "CREATE FUNCTION calculate_tax(amount REAL) RETURNS REAL AS $$ BEGIN RETURN amount * 0.18; END; $$ LANGUAGE plpgsql;");
        panel.addProcedureForTesting("archive_logs", "CREATE PROCEDURE archive_logs() AS $$ BEGIN DELETE FROM users WHERE balance < 0; END; $$ LANGUAGE plpgsql;");

        assertEquals(1, panel.getAllFunctions().size());
        assertEquals("calculate_tax", panel.getAllFunctions().get(0));
        assertEquals(1, panel.getAllProcedures().size());
        assertEquals("archive_logs", panel.getAllProcedures().get(0));
        assertEquals(1, panel.getAllTables().size());
        assertEquals("users", panel.getAllTables().get(0));

        assertTrue(panel.getObjectDefinitions().containsKey("Function: calculate_tax"));
        assertTrue(panel.getObjectDefinitions().containsKey("Procedure: archive_logs"));
        assertTrue(panel.getObjectDefinitions().containsKey("Table: users"));
    }

    @Test
    void testTreeStructureGeneration() {
        panel.addTableForTesting("users", "CREATE TABLE users (id INT);");
        panel.addFunctionForTesting("get_user_discount", "SELECT balance FROM users;");
        panel.addProcedureForTesting("process_payments", "UPDATE users SET balance = 0;");

        panel.buildTreeFromCache("");

        DefaultMutableTreeNode root = (DefaultMutableTreeNode) panel.getTree().getModel().getRoot();
        assertNotNull(root);
        assertEquals("Database Objects", root.getUserObject());

        // Should have Tables, Functions, and Procedures category nodes
        boolean foundTables = false;
        boolean foundFunctions = false;
        boolean foundProcedures = false;

        for (int i = 0; i < root.getChildCount(); i++) {
            TreeNode child = root.getChildAt(i);
            String title = child.toString();
            if (title.startsWith("Tables (")) foundTables = true;
            if (title.startsWith("Functions (")) foundFunctions = true;
            if (title.startsWith("Procedures (")) foundProcedures = true;
        }

        assertTrue(foundTables, "Tree must contain Tables category node");
        assertTrue(foundFunctions, "Tree must contain Functions category node");
        assertTrue(foundProcedures, "Tree must contain Procedures category node");
    }

    @Test
    void testResolveDefinitionKey() {
        panel.addFunctionForTesting("format_currency", "CREATE FUNCTION format_currency(val NUMERIC) RETURNS TEXT AS ...;");
        panel.addProcedureForTesting("reindex_all", "CREATE PROCEDURE reindex_all() AS ...;");
        panel.addTableForTesting("orders", "CREATE TABLE orders (id INT);");

        assertEquals("Function: format_currency", panel.resolveDefinitionKey("Function: format_currency"));
        assertEquals("Function: format_currency", panel.resolveDefinitionKey("format_currency"));
        assertEquals("Procedure: reindex_all", panel.resolveDefinitionKey("Procedure: reindex_all"));
        assertEquals("Procedure: reindex_all", panel.resolveDefinitionKey("reindex_all"));
        assertEquals("Table: orders", panel.resolveDefinitionKey("Table: orders"));
        assertEquals("Table: orders", panel.resolveDefinitionKey("orders"));
        assertNull(panel.resolveDefinitionKey("non_existent_object"));
    }

    @Test
    void testLoadObjectIntoEditor() {
        String funcDdl = "CREATE FUNCTION calc_subtotal(qty INT, price NUMERIC) RETURNS NUMERIC AS $$ BEGIN RETURN qty * price; END; $$ LANGUAGE plpgsql;";
        panel.addFunctionForTesting("calc_subtotal", funcDdl);

        panel.loadObjectIntoEditor("Function: calc_subtotal");

        assertEquals("Function: calc_subtotal", panel.getCurrentSelectedKey());
        assertNotNull(panel.getEditorArea());
        assertEquals(funcDdl, panel.getEditorArea().getText());
        assertTrue(panel.getEditorArea().isEditable(), "Function editor should be editable");
        assertTrue(panel.getSaveBtn().isEnabled(), "Save button should be enabled for functions");

        // When loading a table, it should be read-only schema
        panel.addTableForTesting("products", "CREATE TABLE products (id INT);");
        panel.loadObjectIntoEditor("Table: products");
        assertEquals("Table: products", panel.getCurrentSelectedKey());
        assertFalse(panel.getEditorArea().isEditable(), "Table DDL is generated and read-only");
        assertFalse(panel.getSaveBtn().isEnabled(), "Save button should be disabled for table DDL");
    }

    @Test
    void testFilterObjectsInTree() {
        panel.addFunctionForTesting("calc_tax", "SELECT 1;");
        panel.addFunctionForTesting("calc_discount", "SELECT 2;");
        panel.addFunctionForTesting("send_email", "SELECT 3;");

        // Filter for 'tax'
        panel.buildTreeFromCache("tax");
        DefaultMutableTreeNode root = (DefaultMutableTreeNode) panel.getTree().getModel().getRoot();

        // Search for Functions node
        DefaultMutableTreeNode funcsNode = null;
        for (int i = 0; i < root.getChildCount(); i++) {
            DefaultMutableTreeNode child = (DefaultMutableTreeNode) root.getChildAt(i);
            if (child.toString().startsWith("Functions")) {
                funcsNode = child;
                break;
            }
        }

        assertNotNull(funcsNode);
        assertEquals(1, funcsNode.getChildCount(), "Should only display the matched function");
        assertEquals("Function: calc_tax", funcsNode.getChildAt(0).toString());
    }

    @Test
    void testSaveCurrentDefinitionExecution() throws Exception {
        panel.addFunctionForTesting("create_temp_audit", "CREATE TABLE temp_audit (audit_id INT);");
        panel.loadObjectIntoEditor("Function: create_temp_audit");

        // Execute save (which runs the DDL against our SQLite database)
        panel.saveCurrentDefinition();

        // Allow worker to finish
        Thread.sleep(300);

        // Verify the table temp_audit was actually created in the DB!
        try (Statement st = conn.createStatement();
             var rs = st.executeQuery("SELECT count(*) FROM temp_audit;")) {
            assertTrue(rs.next());
            assertEquals(0, rs.getInt(1));
        }
    }

    @Test
    void testCtrlFFindBarSearchNavigationAndWrapAround() {
        String funcDdl = "CREATE OR REPLACE FUNCTION calc_order_total(order_id INT)\n"
                + "RETURNS NUMERIC AS $$\n"
                + "DECLARE\n"
                + "    total NUMERIC := 0;\n"
                + "BEGIN\n"
                + "    SELECT SUM(amount) INTO total FROM orders WHERE id = order_id;\n"
                + "    RETURN COALESCE(total, 0);\n"
                + "END;\n"
                + "$$ LANGUAGE plpgsql;";
        panel.addFunctionForTesting("calc_order_total", funcDdl);
        panel.loadObjectIntoEditor("Function: calc_order_total");

        assertNotNull(panel.getFindBar());
        assertFalse(panel.getFindBar().isVisible(), "Find bar should start hidden");

        // Trigger Ctrl+F action
        panel.openEditorFind();
        assertTrue(panel.getFindBar().isVisible(), "Find bar should open when a function is selected");

        // Type query 'total' (appears 4 times: calc_order_total, total NUMERIC, INTO total, COALESCE(total, 0))
        panel.getFindBar().getSearchField().setText("total");
        assertEquals("1 / 4", panel.getFindBar().getMatchCountLabel().getText());
        assertEquals("total", panel.getEditorArea().getSelectedText());

        // Navigate Next through all matches and verify wrap-around
        assertTrue(panel.getFindBar().findNext());
        assertEquals("2 / 4", panel.getFindBar().getMatchCountLabel().getText());
        assertTrue(panel.getFindBar().findNext());
        assertEquals("3 / 4", panel.getFindBar().getMatchCountLabel().getText());
        assertTrue(panel.getFindBar().findNext());
        assertEquals("4 / 4", panel.getFindBar().getMatchCountLabel().getText());
        assertTrue(panel.getFindBar().findNext());
        assertEquals("1 / 4", panel.getFindBar().getMatchCountLabel().getText());

        // Navigate Previous wraps back to last match
        assertTrue(panel.getFindBar().findPrevious());
        assertEquals("4 / 4", panel.getFindBar().getMatchCountLabel().getText());

        // Match Case toggle
        panel.getFindBar().getMatchCaseBox().setSelected(true);
        panel.getFindBar().getSearchField().setText("TOTAL");
        assertEquals("No matches", panel.getFindBar().getMatchCountLabel().getText());

        // Regex toggle & invalid regex safety ('order_total', 'order_id' param, 'order_id' WHERE)
        panel.getFindBar().getMatchCaseBox().setSelected(false);
        panel.getFindBar().getRegexBox().setSelected(true);
        panel.getFindBar().getSearchField().setText("order_\\w+");
        assertEquals("1 / 3", panel.getFindBar().getMatchCountLabel().getText());

        panel.getFindBar().getSearchField().setText("[unclosed");
        assertEquals("Bad regex", panel.getFindBar().getMatchCountLabel().getText());

        // Close clears state and hides bar
        panel.getFindBar().closeFindBar();
        assertFalse(panel.getFindBar().isVisible());
        assertEquals("", panel.getFindBar().getMatchCountLabel().getText());
    }

    @Test
    void testFindBarPrefillsSelectionAndRefreshesOnObjectSwitch() {
        panel.addFunctionForTesting("fn_one", "SELECT alpha, beta FROM users WHERE alpha > 0;");
        panel.addFunctionForTesting("fn_two", "SELECT alpha FROM orders;");
        panel.loadObjectIntoEditor("Function: fn_one");

        // Select 'alpha' in editor before opening Ctrl+F
        int idx = panel.getEditorArea().getText().indexOf("alpha");
        panel.getEditorArea().select(idx, idx + 5);

        panel.openEditorFind();
        assertEquals("alpha", panel.getFindBar().getSearchField().getText());
        assertEquals("1 / 2", panel.getFindBar().getMatchCountLabel().getText());

        // Switch to second function while find bar stays open -> count updates automatically
        panel.loadObjectIntoEditor("Function: fn_two");
        assertEquals("1 / 1", panel.getFindBar().getMatchCountLabel().getText());
    }

    @Test
    void testEnsureTrailingSemicolonForPostgresFunctionsAndViews() {
        String pgFuncRaw = "CREATE OR REPLACE FUNCTION public.test_fn()\n"
                + " RETURNS void\n"
                + " LANGUAGE plpgsql\n"
                + "AS $function$\n"
                + "BEGIN\n"
                + "    RETURN;\n"
                + "END\n"
                + "$function$\n";
        String normalized = DependencyGraphPanel.ensureTrailingSemicolon(pgFuncRaw);
        assertTrue(normalized.endsWith("$function$;"), "PostgreSQL pg_get_functiondef output must end with ';'");
        assertFalse(normalized.endsWith(";;"), "Must not duplicate semicolons");

        // Idempotent when already terminated with ';'
        assertEquals(normalized, DependencyGraphPanel.ensureTrailingSemicolon(normalized));

        // Single-line comment placeholders stay untouched
        assertEquals("-- Stored Function: foo", DependencyGraphPanel.ensureTrailingSemicolon("-- Stored Function: foo"));
        assertNull(DependencyGraphPanel.ensureTrailingSemicolon(null));
    }

    @Test
    void testRefreshOpenViewAndTableFromLiveDatabase() throws Exception {
        // 1. Create a view in SQLite and load its initial DDL into the editor
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE VIEW active_users AS SELECT id, name FROM users;");
        }
        panel.putObjectDefinition("View: active_users", "CREATE VIEW active_users AS SELECT id, name FROM users;");
        panel.loadObjectIntoEditor("View: active_users");
        assertNotNull(panel.getRefreshDefBtn());
        assertTrue(panel.getRefreshDefBtn().isEnabled());

        // 2. Simulate an external change to the view in the database
        try (Statement st = conn.createStatement()) {
            st.execute("DROP VIEW active_users;");
            st.execute("CREATE VIEW active_users AS SELECT id, name, balance FROM users WHERE balance > 0;");
        }

        // 3. Refresh the open view directly from DB
        panel.refreshCurrentDefinition(true);
        Thread.sleep(300);

        String refreshedView = panel.getEditorArea().getText();
        assertTrue(refreshedView.contains("balance > 0"), "Editor should reflect updated view from DB, got: " + refreshedView);
        assertTrue(refreshedView.endsWith(";"), "Refreshed view DDL should end with ';'");

        // 4. Simulate an external ALTER TABLE on 'users' and refresh the open table
        panel.addTableForTesting("users", "CREATE TABLE users (\n    id INTEGER,\n    name TEXT\n);");
        panel.loadObjectIntoEditor("Table: users");

        try (Statement st = conn.createStatement()) {
            st.execute("ALTER TABLE users ADD COLUMN status TEXT;");
        }

        panel.refreshCurrentDefinition(true);
        Thread.sleep(300);

        String refreshedTable = panel.getEditorArea().getText();
        assertTrue(refreshedTable.contains("status"), "Refreshed table DDL should include newly added column 'status', got: " + refreshedTable);
    }
}
