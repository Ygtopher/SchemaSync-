package com.dbtool;

import com.dbtool.session.DatabaseSession;
import com.dbtool.session.SessionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies that switching between multiple connected database sessions in SchemaSync
 * preserves each session's own SQL Editor queries, Browse & Search table selection,
 * WHERE filters, and Visual Join workspaces without wiping state.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class SessionWorkspaceIsolationTest {

    private Main mainWindow;

    @AfterEach
    void tearDown() throws Exception {
        SessionManager.getInstance().closeAllSessions();
        if (mainWindow != null) {
            SwingUtilities.invokeAndWait(() -> mainWindow.dispose());
            mainWindow = null;
        }
    }

    @Test
    void testSwitchingBetweenDatabasesPreservesSqlQueriesAndBrowseFilters() throws Exception {
        DatabaseManager db1 = new DatabaseManager();
        db1.connection = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = db1.connection.createStatement()) {
            st.execute("CREATE TABLE ad_cli (id_client INTEGER PRIMARY KEY, n_guichet INTEGER, nom TEXT)");
            st.execute("INSERT INTO ad_cli VALUES (701006142, 17, 'Alice')");
        }

        DatabaseManager db2 = new DatabaseManager();
        db2.connection = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = db2.connection.createStatement()) {
            st.execute("CREATE TABLE sandbox_users (id INTEGER PRIMARY KEY, name TEXT)");
            st.execute("INSERT INTO sandbox_users VALUES (1, 'Bob')");
        }

        AtomicReference<Throwable> failure = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            try {
                SessionManager.getInstance().closeAllSessions();
                mainWindow = new Main();
                assertEquals(0, mainWindow.getBrowseTabContainer().getTabs().size(),
                        "Browse & Search must start with all tabs closed by default");
                assertTrue(mainWindow.isSidebarMinimized(),
                        "Left schema sidebar must start minimized by default");
                assertTrue(mainWindow.isQueryLogMinimized(),
                        "Global Query Log must start minimized by default");

                // 1. Connect & activate DB #1
                DatabaseSession s1 = SessionManager.getInstance().registerSession("acb_gicumbi", "SQLITE", db1);
                mainWindow.activateSession(s1);

                String queryDb1 = "SELECT * FROM ad_cli WHERE id_client = 701006142;";
                mainWindow.getSqlEditorPanel().setEditorText(queryDb1);

                Main.BrowseTab browse1 = mainWindow.getBrowseTabContainer().addNewTabAndGet();
                assertNotNull(browse1);
                browse1.setBrowseTableDropdownValue("ad_cli");
                browse1.addBrowseWhereRow();
                assertEquals("ad_cli", browse1.browseTableDropdown.getSelectedItem());
                assertEquals(1, browse1.captureBrowseState().wheres.size());

                // 2. Connect & activate DB #2
                DatabaseSession s2 = SessionManager.getInstance().registerSession("Sandbox (In-Memory)", "SQLITE", db2);
                mainWindow.activateSession(s2);

                Main.BrowseTab browse2 = mainWindow.getBrowseTabContainer().addNewTabAndGet();
                assertNotSame(browse1, browse2,
                        "Second database session must have its own isolated Browse workspace");

                String queryDb2 = "SELECT * FROM sandbox_users;";
                mainWindow.getSqlEditorPanel().setEditorText(queryDb2);
                assertNotNull(browse2);
                browse2.setBrowseTableDropdownValue("sandbox_users");
                assertEquals("sandbox_users", browse2.browseTableDropdown.getSelectedItem());

                // 3. Switch BACK to DB #1 -> query, table, and WHERE filter must all still be intact!
                mainWindow.activateSession(s1);
                assertEquals(queryDb1, mainWindow.getSqlEditorPanel().getEditorText(),
                        "Returning to DB #1 must preserve its SQL Editor query");
                Main.BrowseTab restoredBrowse1 = mainWindow.getBrowseTabContainer().getActiveTab();
                assertSame(browse1, restoredBrowse1, "Returning to DB #1 must restore its live Browse tab");
                assertEquals("ad_cli", restoredBrowse1.browseTableDropdown.getSelectedItem(),
                        "Returning to DB #1 must preserve its selected table");
                assertEquals(1, restoredBrowse1.captureBrowseState().wheres.size(),
                        "Returning to DB #1 must preserve its active WHERE filter");

                // 4. Refreshing tables on DB #1 must ALSO preserve the WHERE filter
                restoredBrowse1.refreshTables();
                assertEquals("ad_cli", restoredBrowse1.browseTableDropdown.getSelectedItem());
                assertEquals(1, restoredBrowse1.captureBrowseState().wheres.size(),
                        "refreshTables() must not wipe active WHERE filters when the table still exists");

                // 5. Switch BACK to DB #2 -> its query & table must also remain intact!
                mainWindow.activateSession(s2);
                assertEquals(queryDb2, mainWindow.getSqlEditorPanel().getEditorText(),
                        "Returning to DB #2 must preserve its SQL Editor query");
                assertEquals("sandbox_users",
                        mainWindow.getBrowseTabContainer().getActiveTab().browseTableDropdown.getSelectedItem());
            } catch (Throwable t) {
                failure.set(t);
            }
        });

        if (failure.get() != null) {
            fail("Session workspace isolation check failed", failure.get());
        }
    }

    @Test
    void testDetachAndReattachPreservesSqlQueriesAndBrowseFilters() throws Exception {
        DatabaseManager db1 = new DatabaseManager();
        db1.connection = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = db1.connection.createStatement()) {
            st.execute("CREATE TABLE ad_cli (id_client INTEGER PRIMARY KEY, n_guichet INTEGER, nom TEXT)");
            st.execute("INSERT INTO ad_cli VALUES (701006142, 17, 'Alice')");
        }

        AtomicReference<Throwable> failure = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            try {
                SessionManager.getInstance().closeAllSessions();
                mainWindow = new Main();

                DatabaseSession s1 = SessionManager.getInstance().registerSession("acb_gicumbi", "SQLITE", db1);
                mainWindow.activateSession(s1);

                String initialQuery = "SELECT * FROM ad_cli WHERE n_guichet = 17;";
                mainWindow.getSqlEditorPanel().setEditorText(initialQuery);
                Main.BrowseTab browse1 = mainWindow.getBrowseTabContainer().addNewTabAndGet();
                assertNotNull(browse1);
                browse1.setBrowseTableDropdownValue("ad_cli");
                browse1.addBrowseWhereRow();
                assertEquals("ad_cli", browse1.browseTableDropdown.getSelectedItem());
                assertEquals(1, browse1.captureBrowseState().wheres.size());

                // Detach session -> detached window must preserve SQL query, selected table, WHERE filter, and custom tab names!
                mainWindow.getBrowseTabContainer().setTabTitle(browse1, "Clients (ad_cli)");
                mainWindow.getSqlEditorPanel().renameScratchpad(0, "Client Lookup");
                assertEquals("Clients (ad_cli)", mainWindow.getBrowseTabContainer().getTabTitle(browse1));

                mainWindow.detachSession(s1);
                Main detached = s1.getDetachedWindow();
                assertNotNull(detached, "Detached window must be created");
                assertTrue(detached.isSidebarMinimized(),
                        "Detached window must start with left schema sidebar minimized");
                assertTrue(detached.isQueryLogMinimized(),
                        "Detached window must start with Global Query Log minimized");
                assertTrue(s1.isDetached());
                assertEquals(initialQuery, detached.getSqlEditorPanel().getEditorText(),
                        "Detached window must preserve the SQL query from before detaching");
                assertEquals("Client Lookup", detached.getSqlEditorPanel().captureScratchpadState().titles.get(0),
                        "Detached window must preserve renamed SQL scratchpad title");
                Main.BrowseTab detachedBrowse = detached.getBrowseTabContainer().getActiveTab();
                assertNotNull(detachedBrowse);
                assertEquals("Clients (ad_cli)", detached.getBrowseTabContainer().getTabTitle(detachedBrowse),
                        "Detached window must preserve renamed Browse tab title");
                assertEquals("ad_cli", detachedBrowse.browseTableDropdown.getSelectedItem(),
                        "Detached window must preserve the selected Browse table");
                assertEquals(1, detachedBrowse.captureBrowseState().wheres.size(),
                        "Detached window must preserve active Browse WHERE filters");

                // Edit query & rename tab inside detached window and re-attach back to Main -> edits must carry back!
                String updatedQuery = "SELECT id_client, nom FROM ad_cli WHERE n_guichet = 17;";
                detached.getSqlEditorPanel().setEditorText(updatedQuery);
                detached.getBrowseTabContainer().setTabTitle(detachedBrowse, "Gicumbi Clients");
                detached.reattachToMain();
            } catch (Throwable t) {
                failure.set(t);
            }
        });

        // Wait for invokeLater inside reattachSession to complete on EDT
        SwingUtilities.invokeAndWait(() -> {
            try {
                assertEquals("SELECT id_client, nom FROM ad_cli WHERE n_guichet = 17;",
                        mainWindow.getSqlEditorPanel().getEditorText(),
                        "Re-attaching must bring back SQL edits made in the detached window");
                Main.BrowseTab reattachedBrowse = mainWindow.getBrowseTabContainer().getActiveTab();
                assertNotNull(reattachedBrowse);
                assertEquals("Gicumbi Clients", mainWindow.getBrowseTabContainer().getTabTitle(reattachedBrowse),
                        "Re-attaching must preserve custom Browse tab title edited in detached window");
                mainWindow.getBrowseTabContainer().resetTabTitle(reattachedBrowse);
                assertEquals("Browse 1", mainWindow.getBrowseTabContainer().getTabTitle(reattachedBrowse),
                        "Resetting tab title must restore default Browse 1 label");
                assertEquals("ad_cli", reattachedBrowse.browseTableDropdown.getSelectedItem(),
                        "Re-attaching must preserve the Browse table");
                assertEquals(1, reattachedBrowse.captureBrowseState().wheres.size(),
                        "Re-attaching must preserve Browse WHERE filters");
            } catch (Throwable t) {
                failure.set(t);
            }
        });

        if (failure.get() != null) {
            fail("Detach/reattach workspace preservation failed", failure.get());
        }
    }

    @Test
    void testDisconnectClearsBrowseTableDataAndFilters() throws Exception {
        DatabaseManager db1 = new DatabaseManager();
        db1.connection = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = db1.connection.createStatement()) {
            st.execute("CREATE TABLE ad_cli (id_client INTEGER PRIMARY KEY, nom TEXT)");
            st.execute("INSERT INTO ad_cli VALUES (1924, 'Alice'), (1919, 'Bob')");
        }

        AtomicReference<Throwable> failure = new AtomicReference<>();

        SwingUtilities.invokeAndWait(() -> {
            try {
                SessionManager.getInstance().closeAllSessions();
                mainWindow = new Main();

                DatabaseSession s1 = SessionManager.getInstance().registerSession("acb_gicumbi", "SQLITE", db1);
                mainWindow.activateSession(s1);

                Main.BrowseTab browse1 = mainWindow.getBrowseTabContainer().addNewTabAndGet();
                assertNotNull(browse1);
                browse1.setBrowseTableDropdownValue("ad_cli");
                browse1.addBrowseWhereRow();
                // Populate table model directly to simulate loaded rows
                javax.swing.table.DefaultTableModel populated = new javax.swing.table.DefaultTableModel(
                        new Object[][]{{1924, "Alice"}, {1919, "Bob"}},
                        new String[]{"id_client", "nom"}
                );
                browse1.getBrowseTable().setModel(populated);
                assertEquals(2, browse1.getBrowseTable().getRowCount());
                assertEquals(2, browse1.getBrowseTable().getColumnCount());

                // Disconnect / close the only session -> all table rows, columns, and filters must be cleared!
                mainWindow.closeSession(s1);

                assertEquals(0, browse1.getBrowseTable().getRowCount(),
                        "Disconnecting database must clear all rows from the Browse table");
                assertEquals(0, browse1.getBrowseTable().getColumnCount(),
                        "Disconnecting database must clear all columns from the Browse table");
                assertEquals(0, browse1.captureBrowseState().wheres.size(),
                        "Disconnecting database must clear Browse WHERE filters");
            } catch (Throwable t) {
                failure.set(t);
            }
        });

        if (failure.get() != null) {
            fail("Disconnect data clearing check failed", failure.get());
        }
    }
}
