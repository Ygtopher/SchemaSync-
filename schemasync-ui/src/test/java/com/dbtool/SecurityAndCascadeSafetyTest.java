package com.dbtool;

import com.dbtool.core.dialect.DialectRegistry;
import com.dbtool.core.diff.ColumnDiff;
import com.dbtool.core.diff.DataDiffResult;
import com.dbtool.core.diff.DataSyncSqlGenerator;
import com.dbtool.core.diff.DdlMigrationGenerator;
import com.dbtool.core.diff.DifferenceType;
import com.dbtool.core.diff.RowDiff;
import com.dbtool.core.diff.TableDiff;
import com.dbtool.core.model.ColumnMetadata;
import com.dbtool.model.SessionSnapshot;
import com.dbtool.util.SqlQueryAnalyzer;
import com.dbtool.util.UpdateChecker;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class SecurityAndCascadeSafetyTest {

    @Test
    void testCascadeUpdateReEnablesFkChecksOnFailureInSqlite() throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
             Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON;");
            st.execute("CREATE TABLE parent (id INTEGER PRIMARY KEY);");

            DatabaseManager dbm = new DatabaseManager();
            dbm.connection = conn;

            DatabaseManager.CascadeUpdatePlan plan = new DatabaseManager.CascadeUpdatePlan();
            // Intentionally invalid table to force SQLException mid-transaction
            plan.executableUpdates.add(new DatabaseManager.PreparedUpdate(
                    "nonexistent_table",
                    "UPDATE nonexistent_table SET id = ? WHERE id = ?",
                    List.of(2, 1),
                    "UPDATE nonexistent_table SET id = 2 WHERE id = 1",
                    "id", 1, 2, "test"
            ));

            assertThrows(SQLException.class, () -> dbm.executeCascadeUpdatePlan(plan, true));

            // Verify PRAGMA foreign_keys was restored to ON (1) in finally
            try (ResultSet rs = st.executeQuery("PRAGMA foreign_keys;")) {
                assertTrue(rs.next());
                assertEquals(1, rs.getInt(1), "Foreign key checks must be re-enabled after failed cascade update");
            }
        }
    }

    @Test
    void testUpdateCheckerFailsClosedWhenManifestUrlMissing(@TempDir File tempDir) {
        assertThrows(SecurityException.class, () ->
                UpdateChecker.downloadAndVerifyManifest(null, null, null, tempDir));
        assertThrows(SecurityException.class, () ->
                UpdateChecker.downloadAndVerifyManifest("", "", null, tempDir));
    }

    @Test
    void testSessionSnapshotDoesNotSerializePassword() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        SessionSnapshot snap = new SessionSnapshot();
        snap.connection.type = "POSTGRES";
        snap.connection.host = "localhost";
        snap.connection.user = "dbuser";

        String json = mapper.writeValueAsString(snap);
        assertFalse(json.contains("\"pass\""), "SessionSnapshot must never serialize plaintext pass field");

        // Legacy recovery JSON with "pass" must still deserialize cleanly
        String legacy = "{\"connection\":{\"type\":\"POSTGRES\",\"host\":\"localhost\",\"user\":\"dbuser\",\"pass\":\"secret\"}}";
        SessionSnapshot restored = mapper.readValue(legacy, SessionSnapshot.class);
        assertEquals("dbuser", restored.connection.user);
    }

    @Test
    void testSqlQueryAnalyzerEscapesQuotedInjectionInput() {
        String sql = "SELECT * FROM users WHERE name = :name";
        String bound = SqlQueryAnalyzer.bindParameters(sql, Map.of("name", "'1' OR '1'='1'"));
        assertEquals("SELECT * FROM users WHERE name = '1'' OR ''1''=''1'", bound);
    }

    @Test
    void testCoreGeneratorsQuoteIdentifiersAndEscapePrimaryKeys() {
        DataDiffResult diff = new DataDiffResult("order items");
        diff.addRowDiff(new RowDiff("a' OR '1'='1", DifferenceType.REMOVED, null, null));
        DataSyncSqlGenerator syncGen = new DataSyncSqlGenerator(DialectRegistry.getInstance().getDialect(com.dbtool.core.dialect.DialectType.POSTGRESQL));
        List<String> syncSql = syncGen.generateSyncSql(diff);
        assertEquals(1, syncSql.size());
        assertEquals("DELETE FROM \"order items\" WHERE id = 'a'' OR ''1''=''1';", syncSql.get(0));

        TableDiff tDiff = new TableDiff("user table", DifferenceType.MODIFIED);
        ColumnMetadata col = new ColumnMetadata("select", "VARCHAR(50)", Types.VARCHAR);
        col.setNullable(true);
        tDiff.addColumnDiff(new ColumnDiff("select", DifferenceType.ADDED, null, col, "added"));
        DdlMigrationGenerator ddlGen = new DdlMigrationGenerator();
        List<String> ddlSql = ddlGen.generateMigrationSql(tDiff);
        assertEquals(Collections.singletonList("ALTER TABLE \"user table\" ADD COLUMN \"select\" VARCHAR(50);"), ddlSql);
    }
}
