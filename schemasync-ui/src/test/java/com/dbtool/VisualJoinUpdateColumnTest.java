package com.dbtool;

import com.dbtool.panels.VisualJoinTabPanel;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class VisualJoinUpdateColumnTest {

    @Test
    void testExtractRowsForAliasedJoinedTableAndUpdatableTableAliasResolution() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:h2:mem:vj_update_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE departments (id INT PRIMARY KEY, name VARCHAR(50))");
            st.execute("CREATE TABLE employees (id INT PRIMARY KEY, dept_id INT, full_name VARCHAR(50))");
            st.execute("INSERT INTO departments VALUES (10, 'Engineering')");
            st.execute("INSERT INTO employees VALUES (1, 10, 'Alice')");

            SwingUtilities.invokeAndWait(() -> {
                Main main = new Main();
                main.getDbManager().connection = conn;
                try {
                    VisualJoinTabPanel panel = main.new VisualJoinTab();
                    panel.refreshTables();

                    DefaultTableModel model = new DefaultTableModel(
                            new Object[][]{
                                    {1, "Alice", 10, "Engineering"}
                            },
                            new String[]{"employees.id", "employees.full_name", "d.id", "d.name"}
                    );
                    panel.getJoinResultTable().setModel(model);

                    List<Map<String, Object>> extracted = panel.extractRowsForTable("d", "departments", new int[]{0});
                    assertEquals(1, extracted.size());
                    assertEquals(10, extracted.get(0).get("id"));
                    assertEquals("Engineering", extracted.get(0).get("name"));
                    assertFalse(extracted.get(0).containsKey("full_name"));

                    // Bare column headers (no table prefix, as returned by PostgreSQL JDBC ResultSetMetaData)
                    panel.loadFromSql("SELECT employees.id, employees.full_name, d.name FROM employees JOIN departments d ON employees.dept_id = d.id");
                    DefaultTableModel bareModel = new DefaultTableModel(
                            new Object[][]{{1, "Alice", "Engineering"}},
                            new String[]{"id", "full_name", "name"}
                    );
                    panel.getJoinResultTable().setModel(bareModel);
                    String[] resolvedName = panel.resolveColumnTarget("name");
                    assertNotNull(resolvedName);
                    assertEquals("departments", resolvedName[0].toLowerCase());
                    assertEquals("name", resolvedName[1].toLowerCase());
                } finally {
                    main.dispose();
                }
            });
        }
    }
}
