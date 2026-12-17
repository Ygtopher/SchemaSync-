package com.dbtool;

import com.dbtool.model.VisualJoinState;
import com.dbtool.panels.VisualJoinTabPanel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import javax.swing.*;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class VisualJoinAliasTest {

    @Test
    void testSelfJoinWithExplicitAliasesBuildsAndExecutesValidSql() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE ad_gui (id_gui INTEGER, libel_gui TEXT, id_ag INTEGER)");
            st.execute("CREATE TABLE ad_log (login TEXT, guichet INTEGER, n_agence INTEGER, n_guichet INTEGER, id_ag INTEGER)");
            st.execute("CREATE TABLE adsys_niveau_agence (id INTEGER, id_ag INTEGER, libelle_niveau TEXT)");

            st.execute("INSERT INTO ad_gui VALUES (1, 'Caisse 1', 1)");
            st.execute("INSERT INTO ad_log VALUES ('alice', 1, 10, 20, 1)");
            st.execute("INSERT INTO adsys_niveau_agence VALUES (10, 1, 'Agence Centrale')");
            st.execute("INSERT INTO adsys_niveau_agence VALUES (20, 1, 'Guichet Nord')");

            String json = """
                {
                  "baseTable": "ad_gui",
                  "baseTableAlias": "gui",
                  "distinct": false,
                  "selectedColumns": [
                    "gui.id_gui",
                    "gui.libel_gui",
                    "l.login",
                    "a.libelle_niveau AS agence",
                    "g.libelle_niveau AS niveau_guichet"
                  ],
                  "joins": [
                    {
                      "type": "LEFT JOIN",
                      "table": "ad_log",
                      "alias": "l",
                      "conditions": [
                        {"operator": "ON", "leftTable": "gui", "leftCol": "id_gui", "rightCol": "guichet"},
                        {"operator": "AND", "leftTable": "gui", "leftCol": "id_ag", "rightCol": "id_ag"}
                      ]
                    },
                    {
                      "type": "LEFT JOIN",
                      "table": "adsys_niveau_agence",
                      "alias": "a",
                      "conditions": [
                        {"operator": "ON", "leftTable": "l", "leftCol": "n_agence", "rightCol": "id"},
                        {"operator": "AND", "leftTable": "l", "leftCol": "id_ag", "rightCol": "id_ag"}
                      ]
                    },
                    {
                      "type": "LEFT JOIN",
                      "table": "adsys_niveau_agence",
                      "alias": "g",
                      "conditions": [
                        {"operator": "ON", "leftTable": "l", "leftCol": "n_guichet", "rightCol": "id"},
                        {"operator": "AND", "leftTable": "l", "leftCol": "id_ag", "rightCol": "id_ag"}
                      ]
                    }
                  ],
                  "wheres": [],
                  "orderBys": [
                    {"table": "a", "column": "libelle_niveau", "direction": "ASC"},
                    {"table": "g", "column": "libelle_niveau", "direction": "ASC"},
                    {"table": "gui", "column": "id_gui", "direction": "ASC"}
                  ]
                }
                """;

            VisualJoinState state = new ObjectMapper().readValue(json, VisualJoinState.class);

            final String[] builtSql = new String[1];
            SwingUtilities.invokeAndWait(() -> {
                Main main = new Main();
                main.getDbManager().connection = conn;
                try {
                    VisualJoinTabPanel panel = new VisualJoinTabPanel(main);
                    panel.restoreJoinState(state);
                    builtSql[0] = panel.buildCurrentJoinQuery();
                    VisualJoinState recaptured = panel.captureJoinState();
                    assertEquals("gui", recaptured.baseTableAlias);
                    assertEquals(3, recaptured.joins.size());
                    assertEquals("a", recaptured.joins.get(1).alias);
                    assertEquals("g", recaptured.joins.get(2).alias);
                } finally {
                    main.dispose();
                }
            });

            String sql = builtSql[0];
            assertNotNull(sql);
            assertTrue(sql.contains("FROM ad_gui gui"), "Missing base alias: " + sql);
            assertTrue(sql.contains("LEFT JOIN ad_log l"), "Missing join l: " + sql);
            assertTrue(sql.contains("LEFT JOIN adsys_niveau_agence a"), "Missing join a: " + sql);
            assertTrue(sql.contains("LEFT JOIN adsys_niveau_agence g"), "Missing join g: " + sql);
            assertTrue(sql.contains("a.libelle_niveau AS agence"), "Missing col alias agence: " + sql);
            assertTrue(sql.contains("g.libelle_niveau AS niveau_guichet"), "Missing col alias niveau_guichet: " + sql);

            try (ResultSet rs = st.executeQuery(sql)) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt("id_gui"));
                assertEquals("Caisse 1", rs.getString("libel_gui"));
                assertEquals("alice", rs.getString("login"));
                assertEquals("Agence Centrale", rs.getString("agence"));
                assertEquals("Guichet Nord", rs.getString("niveau_guichet"));
            }
        }
    }
}
