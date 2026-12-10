package com.dbtool;

import com.dbtool.model.VisualJoinState;
import com.dbtool.ui.components.DatePickerField;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class WherePanelBetweenAndDateTest {

    @Test
    void testDateTypeDetectionHelper() {
        assertTrue(DatabaseManager.isDateType(Types.DATE, "DATE"));
        assertTrue(DatabaseManager.isDateType(Types.TIMESTAMP, "TIMESTAMP"));
        assertTrue(DatabaseManager.isDateType(Types.TIMESTAMP_WITH_TIMEZONE, "timestamptz"));
        assertTrue(DatabaseManager.isDateType(Types.VARCHAR, "datetime"));
        assertFalse(DatabaseManager.isDateType(Types.VARCHAR, "varchar"));
        assertFalse(DatabaseManager.isDateType(Types.INTEGER, "int4"));
    }

    @Test
    void testDatePickerFieldTogglesDateMode() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DatePickerField field = new DatePickerField();
            assertFalse(field.isDateMode());

            field.setDateMode(true);
            assertTrue(field.isDateMode());

            field.setText("2026-12-10");
            assertEquals("2026-12-10", field.getText());

            field.setDateMode(false);
            assertFalse(field.isDateMode());
        });
    }

    @Test
    void testWherePanelBetweenTwoFieldsAndDateSwitching() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE orders (id INTEGER PRIMARY KEY, order_date DATE, customer TEXT)");

            DatabaseManager dbm = new DatabaseManager();
            dbm.connection = conn;

            assertTrue(dbm.isDateColumn("orders", "order_date"));
            assertFalse(dbm.isDateColumn("orders", "customer"));

            SwingUtilities.invokeAndWait(() -> {
                Main main = new Main();
                DatabaseManager testDbm = main.getDbManager();
                testDbm.connection = conn;
                try {
                    List<Main.WherePanel> list = new ArrayList<>();
                    JPanel container = new JPanel();
                    Main.WherePanel wp = main.new WherePanel(true, list, container);
                    list.add(wp);
                    container.add(wp);

                    wp.tableDropdown.setAllItems(List.of("orders"));
                    wp.tableDropdown.setSelectedItem("orders");
                    wp.columnDropdown.setAllItems(List.of("id", "order_date", "customer"));

                    // Initially not BETWEEN
                    assertFalse(wp.valueField2.isVisible());
                    assertFalse(wp.betweenAndLabel.isVisible());

                    // Select BETWEEN -> two fields become visible
                    wp.operatorDropdown.setSelectedItem("BETWEEN");
                    assertTrue(wp.valueField.isVisible());
                    assertTrue(wp.betweenAndLabel.isVisible());
                    assertTrue(wp.valueField2.isVisible());

                    // Apply date mode for date column and build BETWEEN SQL
                    wp.columnDropdown.setSelectedItem("order_date");
                    wp.applyDateMode(testDbm.isDateColumn("orders", "order_date"));
                    assertTrue(wp.valueField.isDateMode());
                    assertTrue(wp.valueField2.isDateMode());

                    wp.valueField.setText("2026-01-01");
                    wp.valueField2.setText("2026-12-31");
                    String sql = wp.buildConditionClause(testDbm).trim();
                    assertTrue(sql.contains("BETWEEN '2026-01-01' AND '2026-12-31'"), "Unexpected SQL: " + sql);

                    // Numeric BETWEEN
                    wp.columnDropdown.setSelectedItem("id");
                    wp.applyDateMode(testDbm.isDateColumn("orders", "id"));
                    assertFalse(wp.valueField.isDateMode());
                    assertFalse(wp.valueField2.isDateMode());

                    wp.valueField.setText("10");
                    wp.valueField2.setText("20");
                    String numSql = wp.buildConditionClause(testDbm).trim();
                    assertTrue(numSql.contains("BETWEEN 10 AND 20"), "Unexpected numeric SQL: " + numSql);

                    // Capture and restore preserves value2
                    VisualJoinState.WhereState ws = wp.captureWhereState();
                    assertEquals("10", ws.value);
                    assertEquals("20", ws.value2);

                    Main.WherePanel wp2 = main.new WherePanel(true, list, container);
                    wp2.tableDropdown.setAllItems(List.of("orders"));
                    wp2.columnDropdown.setAllItems(List.of("id", "order_date", "customer"));
                    wp2.restoreWhereState(ws);
                    assertEquals("10", wp2.valueField.getText());
                    assertEquals("20", wp2.valueField2.getText());
                    assertTrue(wp2.valueField2.isVisible());
                } finally {
                    main.dispose();
                }
            });
        }
    }
}
