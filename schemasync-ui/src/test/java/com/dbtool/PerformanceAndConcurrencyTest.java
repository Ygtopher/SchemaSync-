package com.dbtool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

public class PerformanceAndConcurrencyTest {

    @Test
    void testSqliteBorrowConnectionFromDifferentThreadDoesNotDeadlock(@TempDir File tempDir) throws Exception {
        File dbFile = new File(tempDir, "test_lock.db");
        DatabaseManager dbm = new DatabaseManager();
        try {
            dbm.connectSQLite(dbFile.getAbsolutePath());
            assertNotNull(dbm.connection);
            assertFalse(dbm.connection.isClosed());

            // Borrow from another thread; previously this blocked 30s and timed out
            CompletableFuture<Boolean> future = CompletableFuture.supplyAsync(() -> {
                try (Connection c = dbm.borrowConnection();
                     Statement st = c.createStatement()) {
                    st.execute("CREATE TABLE IF NOT EXISTS t (id INTEGER PRIMARY KEY)");
                    return true;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });

            assertTrue(future.get(5, TimeUnit.SECONDS));
        } finally {
            dbm.closePool();
        }
    }

    @Test
    void testClosingDerivedDatabaseManagerDoesNotCloseSourceConnection(@TempDir File tempDir) throws Exception {
        File dbFile = new File(tempDir, "test_derived.db");
        DatabaseManager source = new DatabaseManager();
        DatabaseManager derived = new DatabaseManager();
        try {
            source.connectSQLite(dbFile.getAbsolutePath());
            derived.useExistingConnection(source);
            derived.closePool();

            assertFalse(source.connection.isClosed(), "Closing derived DatabaseManager must not close source connection");
        } finally {
            source.closePool();
        }
    }
}
