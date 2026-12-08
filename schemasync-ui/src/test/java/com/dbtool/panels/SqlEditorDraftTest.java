package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.SwingUtilities;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class SqlEditorDraftTest {

    @TempDir
    Path tempDir;

    private File tempDraftFile;

    @BeforeEach
    void setUp() {
        tempDraftFile = tempDir.resolve("test_sql_editor_draft.sql").toFile();
        SqlEditorPanel.setDraftFileForTesting(tempDraftFile);
    }

    @AfterEach
    void tearDown() {
        SqlEditorPanel.setDraftFileForTesting(null);
    }

    @Test
    void testDefaultTemplateWhenNoDraftExists() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SqlEditorPanel panel = new SqlEditorPanel(new DatabaseManager());
            assertEquals("-- Write your SQL here\nSELECT 1;", panel.getEditorText().trim());
        });
    }

    @Test
    void testSaveAndRestoreDraft() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            SqlEditorPanel panel = new SqlEditorPanel(new DatabaseManager());
            String customSql = "SELECT id, full_name, salary FROM employees WHERE status = 'ACTIVE';";
            panel.setEditorText(customSql);
            panel.saveEditorDraft();
        });

        assertTrue(tempDraftFile.exists());
        String savedOnDisk = new String(Files.readAllBytes(tempDraftFile.toPath()), StandardCharsets.UTF_8);
        assertTrue(savedOnDisk.contains("SELECT id, full_name, salary FROM employees"));

        // Creating a new panel should automatically restore this draft
        SwingUtilities.invokeAndWait(() -> {
            SqlEditorPanel restoredPanel = new SqlEditorPanel(new DatabaseManager());
            assertEquals("SELECT id, full_name, salary FROM employees WHERE status = 'ACTIVE';", restoredPanel.getEditorText());
        });
    }

    @Test
    void testEmptyDraftFallsBackToDefault() throws Exception {
        Files.write(tempDraftFile.toPath(), "   \n\t  ".getBytes(StandardCharsets.UTF_8));
        SwingUtilities.invokeAndWait(() -> {
            SqlEditorPanel panel = new SqlEditorPanel(new DatabaseManager());
            assertEquals("-- Write your SQL here\nSELECT 1;", panel.getEditorText().trim());
        });
    }

    @Test
    void testSaveTabAsSqlAndOpenSqlFileAsTab() throws Exception {
        File sqlFile = tempDir.resolve("customers_report.sql").toFile();
        SwingUtilities.invokeAndWait(() -> {
            SqlEditorPanel panel = new SqlEditorPanel(new DatabaseManager(), false, false);
            assertEquals("", panel.getEditorText());

            panel.setEditorText("SELECT id, email FROM customers;");
            assertTrue(panel.saveActiveTabToFile(sqlFile));
            assertTrue(sqlFile.exists());

            // Modify another file and open it as a second tab
            try {
                File secondFile = tempDir.resolve("orders_report.sql").toFile();
                Files.write(secondFile.toPath(), "SELECT * FROM orders;".getBytes(StandardCharsets.UTF_8));
                panel.openSqlFileAsTab(secondFile);
                assertEquals("SELECT * FROM orders;", panel.getEditorText());

                // Opening first file again should focus it rather than duplicating
                panel.openSqlFileAsTab(sqlFile);
                assertEquals("SELECT id, email FROM customers;", panel.getEditorText());
            } catch (Exception ex) {
                fail(ex);
            }
        });

        File defaultDir = SqlEditorPanel.getDefaultSqlScriptsDirectory();
        assertTrue(defaultDir.isDirectory());
        assertEquals("SchemaSync SQL", defaultDir.getName());

        java.util.List<File> recents = SqlEditorPanel.getRecentSqlFiles();
        assertFalse(recents.isEmpty(), "Recent SQL files should record saved/opened files");
        assertTrue(recents.stream().anyMatch(f -> f.getName().equals("customers_report.sql")));
        assertTrue(recents.stream().anyMatch(f -> f.getName().equals("orders_report.sql")));
    }
}
