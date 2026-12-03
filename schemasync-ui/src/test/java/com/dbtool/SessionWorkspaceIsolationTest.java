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

                // 1. Connect & activate DB #1
                DatabaseSession s1 = SessionManager.getInstance().registerSession("acb_gicumbi", "SQLITE", db1);
                mainWindow.activateSession(s1);

                String queryDb1 = "SELECT * FROM ad_cli WHERE id_client = 701006142;";
                mainWindow.getSqlEditorPanel().setEditorText(queryDb1);

                Main.BrowseTab browse1 = mainWindow.getBrowseTabContainer().getActiveTab();
                assertNotNull(browse1);
                browse1.setBrowseTableDropdownValue("ad_cli");
                browse1.addBrowseWhereRow();
                assertEquals("ad_cli", browse1.browseTableDropdown.getSelectedItem());
                assertEquals(1, browse1.captureBrowseState().wheres.size());

                // 2. Connect & activate DB #2
                DatabaseSession s2 = SessionManager.getInstance().registerSession("Sandbox (In-Memory)", "SQLITE", db2);
                mainWindow.activateSession(s2);

                assertNotSame(browse1, mainWindow.getBrowseTabContainer().getActiveTab(),
                        "Second database session must have its own isolated Browse workspace");

                String queryDb2 = "SELECT * FROM sandbox_users;";
                mainWindow.getSqlEditorPanel().setEditorText(queryDb2);
                Main.BrowseTab browse2 = mainWindow.getBrowseTabContainer().getActiveTab();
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
}
