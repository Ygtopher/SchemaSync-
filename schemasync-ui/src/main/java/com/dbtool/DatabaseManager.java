package com.dbtool;

import javax.swing.table.DefaultTableModel;
import java.io.*;
import java.sql.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.swing.filechooser.FileSystemView;

public class DatabaseManager {
    private String lastHost, lastPort, lastDbName, lastUser, lastPass;
    private String lastDumpFile;
    private String lastType = "POSTGRESQL";
    private com.dbtool.core.model.SslMode lastSslMode = com.dbtool.core.model.SslMode.PREFER;
    private final String connectionId = "db-" + System.identityHashCode(this);
    private volatile com.dbtool.core.connection.SessionPoolManager sessionPool;
    private volatile boolean ownsSessionPool = true;

    public void autoReconnect() throws Exception {
        if ("MYSQL".equalsIgnoreCase(lastType) && lastHost != null) {
            connectMySQL(lastHost, lastPort, lastDbName, lastUser, lastPass, lastSslMode);
        } else if ("SQLITE".equalsIgnoreCase(lastType) && (lastDumpFile != null || lastDbName != null)) {
            connectSQLite(lastDumpFile != null ? lastDumpFile : lastDbName);
        } else if ("ACCESS".equalsIgnoreCase(lastType) && lastDumpFile != null) {
            connect(lastDumpFile);
        } else if (isSandbox()) {
            connectSandbox();
        } else if (lastHost != null) {
            connectExistingPostgres(lastHost, lastPort, lastDbName, lastUser, lastPass, lastSslMode);
        }
    }

    public String getLastType() { return lastType; }
    public String getLastHost() { return lastHost; }
    public String getLastPort() { return lastPort; }
    public String getLastDbName() { return lastDbName; }
    public String getLastUser() { return lastUser; }
    public String getLastPass() { return lastPass; }
    public String getLastDumpFile() { return lastDumpFile; }
    public boolean isSandbox() { return lastDbName != null && lastDbName.startsWith("Sandbox"); }
    public boolean isConnected() {
        return (sessionPool != null && sessionPool.isAlive()) || connection != null;
    }

    public String getConnectionId() { return connectionId; }
    public com.dbtool.core.connection.SessionPoolManager getSessionPool() { return sessionPool; }

    public synchronized void closePool() {
        com.dbtool.core.connection.SessionPoolManager oldPool = this.sessionPool;
        boolean shouldClosePool = this.ownsSessionPool;
        this.sessionPool = null;
        this.ownsSessionPool = true;
        if (connection != null && shouldClosePool) {
            try {
                if (!connection.isClosed()) connection.close();
            } catch (Exception ignored) {}
        }
        connection = null;
        if (oldPool != null && shouldClosePool) {
            oldPool.close();
        }
        com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                new com.dbtool.core.events.ConnectionChangedEvent(connectionId, false, lastDbName, resolveDatabaseTypeEnum()));
    }

    private synchronized void replaceSessionPool(com.dbtool.core.connection.SessionPoolManager newPool, boolean ownsPool, boolean publishConnected) throws SQLException {
        com.dbtool.core.connection.SessionPoolManager oldPool = this.sessionPool;
        boolean shouldCloseOld = this.ownsSessionPool;
        if (connection != null && shouldCloseOld) {
            try {
                if (!connection.isClosed()) connection.close();
            } catch (Exception ignored) {}
        }
        connection = null;
        if (oldPool != null && oldPool != newPool && shouldCloseOld) {
            oldPool.close();
        }
        this.sessionPool = newPool;
        this.ownsSessionPool = ownsPool;
        if (newPool != null) {
            if (newPool.isEmbeddedLockDb()) {
                this.connection = newPool.createNonLockingEmbeddedProxy();
            } else {
                this.connection = newPool.openPinnedSession();
            }
        }
        if (publishConnected) {
            com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                    new com.dbtool.core.events.ConnectionChangedEvent(connectionId, true, lastDbName, resolveDatabaseTypeEnum()));
        }
    }

    private com.dbtool.core.model.DatabaseType resolveDatabaseTypeEnum() {
        if ("POSTGRESQL".equalsIgnoreCase(lastType)) return com.dbtool.core.model.DatabaseType.POSTGRESQL;
        if ("MYSQL".equalsIgnoreCase(lastType)) return com.dbtool.core.model.DatabaseType.MYSQL;
        if ("SQLITE".equalsIgnoreCase(lastType)) return com.dbtool.core.model.DatabaseType.SQLITE;
        if ("ACCESS".equalsIgnoreCase(lastType)) return com.dbtool.core.model.DatabaseType.MS_ACCESS;
        if ("SANDBOX".equalsIgnoreCase(lastType) || "H2".equalsIgnoreCase(lastType)) return com.dbtool.core.model.DatabaseType.H2;
        return com.dbtool.core.model.DatabaseType.GENERIC;
    }

    /**
     * Borrows a pooled JDBC connection whose {@code close()} returns it to the pool.
     * Falls back to a non-closing proxy over {@link #connection} when tests assign {@code connection} directly.
     */
    public Connection borrowConnection() throws SQLException {
        com.dbtool.core.connection.SessionPoolManager pool = this.sessionPool;
        if (pool != null && pool.isAlive()) {
            return pool.borrowConnection();
        }
        if (connection == null) {
            throw new SQLException("Not connected to a database.");
        }
        return nonClosingProxy(connection);
    }

    /**
     * Opens an isolated non-pooled session suitable for stateful manual transactions (SQL Editor).
     */
    public Connection openPinnedSession() throws SQLException {
        com.dbtool.core.connection.SessionPoolManager pool = this.sessionPool;
        if (pool != null && pool.isAlive()) {
            return pool.openPinnedSession();
        }
        if (connection == null) {
            throw new SQLException("Not connected to a database.");
        }
        return nonClosingProxy(connection);
    }

    private static Connection nonClosingProxy(Connection delegate) {
        return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                Connection.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if ("close".equals(method.getName()) && (args == null || args.length == 0)) {
                        return null;
                    }
                    try {
                        return method.invoke(delegate, args);
                    } catch (java.lang.reflect.InvocationTargetException ite) {
                        throw ite.getTargetException();
                    }
                }
        );
    }

    public Connection connection;
    private java.util.Properties learnedJoins = new java.util.Properties();
    private volatile File learnedJoinsFile;
    private java.util.Map<String, java.util.List<String>> columnCache = new java.util.concurrent.ConcurrentHashMap<>();
    void columnCachePutTest(String table, java.util.List<String> cols) { columnCache.put(table, cols); }
    private java.util.Map<String, java.util.Map<String, String[]>> fkCache = new java.util.concurrent.ConcurrentHashMap<>();
    private java.util.Map<String, java.util.List<String>> pkCache = new java.util.concurrent.ConcurrentHashMap<>();
    private java.util.List<String> tableCache = null;

    private File getSaveFile(String filename) {
        File docsFolder = FileSystemView.getFileSystemView().getDefaultDirectory();
        File savesFolder = new File(docsFolder, "SchemaSyncSaves");
        if (!savesFolder.exists()) {
            savesFolder.mkdirs();
        }
        return new File(savesFolder, filename);
    }

    public DatabaseManager() {
        com.dbtool.core.concurrency.TaskCoordinator.shared().submitRunnable("LoadLearnedJoins", () -> {
            File f = getSaveFile("learned_joins.properties");
            learnedJoinsFile = f;
            if (f.exists()) {
                try (FileInputStream in = new FileInputStream(f)) {
                    learnedJoins.load(in);
                } catch (Exception ignored) {}
            }
        });
    }


    private volatile long lastValidCheckMs = 0;

    private void ensureConnectionValid() {
        if (connection == null) return;
        long now = System.currentTimeMillis();
        if (now - lastValidCheckMs < 15000) return;
        try {
            if (!connection.isValid(2)) {
                autoReconnect();
            }
            lastValidCheckMs = System.currentTimeMillis();
        } catch (Exception ignored) {}
    }

    public void clearCache() {
        columnCache.clear();
        fkCache.clear();
        pkCache.clear();
        tableCache = null;
        lastValidCheckMs = 0;
        com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                new com.dbtool.core.events.SchemaInvalidatedEvent(connectionId, null));
    }

    public int getCachedTableCount() {
        return tableCache != null ? tableCache.size() : columnCache.size();
    }

    public int getCachedColumnCount() {
        int total = 0;
        for (Map.Entry<String, List<String>> e : columnCache.entrySet()) {
            if (e.getKey() != null && !e.getKey().contains(".") && e.getValue() != null) {
                total += e.getValue().size();
            }
        }
        return total;
    }

    public int getCachedFkCount() {
        int total = 0;
        for (Map.Entry<String, Map<String, String[]>> e : fkCache.entrySet()) {
            if (e.getKey() != null && !e.getKey().contains(".") && e.getValue() != null) {
                total += e.getValue().size();
            }
        }
        return total;
    }

    public void preloadAllColumns() {
        if (connection == null) return;
        try {
            String currentSchema = null;
            try {
                currentSchema = connection.getSchema();
            } catch (Throwable ignored) {}
            if (currentSchema == null || currentSchema.trim().isEmpty()) {
                currentSchema = "public";
            }

            if (isPostgres()) {
                String sql = "SELECT table_schema, table_name, column_name FROM information_schema.columns "
                        + "WHERE table_schema NOT IN ('pg_catalog', 'information_schema') "
                        + "ORDER BY table_schema, table_name, ordinal_position";
                try (Connection c = borrowConnection();
                     Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery(sql)) {
                    while (rs.next()) {
                        cachePreloadedColumn(currentSchema, rs.getString(1), rs.getString(2), rs.getString(3));
                    }
                    return;
                } catch (Exception ignored) {
                    // Fall back to DatabaseMetaData below
                }
            }

            DatabaseMetaData metaData = connection.getMetaData();
            String schemaPattern = isMySQL() ? null : currentSchema;
            try (ResultSet rs = metaData.getColumns(null, schemaPattern, "%", "%")) {
                while (rs.next()) {
                    cachePreloadedColumn(currentSchema, rs.getString("TABLE_SCHEM"), rs.getString("TABLE_NAME"), rs.getString("COLUMN_NAME"));
                }
            }
        } catch (Exception ignored) {
            // Non-fatal, getColumnNames will fall back to per-table metadata query
        }
    }

    private void cachePreloadedColumn(String currentSchema, String sch, String tbl, String col) {
        if (tbl == null || col == null || col.trim().isEmpty()) return;
        String cleanCol = col.trim();
        if (sch == null || sch.isEmpty() || sch.equalsIgnoreCase(currentSchema)) {
            List<String> list = columnCache.computeIfAbsent(tbl, k -> new ArrayList<>());
            if (!list.contains(cleanCol)) {
                list.add(cleanCol);
            }
        }
        if (sch != null && !sch.isEmpty()) {
            List<String> listWithSchema = columnCache.computeIfAbsent(sch + "." + tbl, k -> new ArrayList<>());
            if (!listWithSchema.contains(cleanCol)) {
                listWithSchema.add(cleanCol);
            }
        }
    }

    public void preloadAllForeignKeys() {
        if (connection == null) return;
        try {
            List<String> allTables = getTableNames();
            if (allTables != null) {
                for (String t : allTables) {
                    fkCache.computeIfAbsent(t, k -> new java.util.HashMap<>());
                }
            }
            if (isPostgres()) {
                String sql = "SELECT nsp.nspname, cls.relname, att.attname, fcls.relname, fatt.attname "
                        + "FROM pg_constraint con "
                        + "JOIN pg_class cls ON cls.oid = con.conrelid "
                        + "JOIN pg_namespace nsp ON nsp.oid = cls.relnamespace "
                        + "JOIN pg_class fcls ON fcls.oid = con.confrelid "
                        + "JOIN pg_attribute att ON att.attrelid = cls.oid AND att.attnum = con.conkey[1] "
                        + "JOIN pg_attribute fatt ON fatt.attrelid = fcls.oid AND fatt.attnum = con.confkey[1] "
                        + "WHERE con.contype = 'f' AND nsp.nspname NOT IN ('pg_catalog', 'information_schema')";
                try (Connection c = borrowConnection();
                     Statement st = c.createStatement();
                     ResultSet rs = st.executeQuery(sql)) {
                    while (rs.next()) {
                        cachePreloadedFk(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));
                    }
                    return;
                } catch (Exception ignored) {
                    // Fall back to DatabaseMetaData below
                }
            }
            DatabaseMetaData metaData = connection.getMetaData();
            String currentSchema = null;
            try { currentSchema = connection.getSchema(); } catch (Throwable ignored) {}
            try (ResultSet rs = metaData.getImportedKeys(null, currentSchema, null)) {
                while (rs.next()) {
                    cachePreloadedFk(rs.getString("FKTABLE_SCHEM"), rs.getString("FKTABLE_NAME"),
                            rs.getString("FKCOLUMN_NAME"), rs.getString("PKTABLE_NAME"), rs.getString("PKCOLUMN_NAME"));
                }
            }
        } catch (Exception ignored) {
            // Non-fatal, getForeignKeys will fall back to per-table query if needed
        }
    }

    private void cachePreloadedFk(String fkSchema, String fkTable, String fkCol, String pkTable, String pkCol) {
        if (fkTable == null || fkCol == null || pkTable == null || pkCol == null) return;
        fkCache.computeIfAbsent(fkTable, k -> new java.util.HashMap<>()).put(fkCol, new String[]{pkTable, pkCol});
        if (fkSchema != null && !fkSchema.equalsIgnoreCase("public") && !fkSchema.isEmpty()) {
            fkCache.computeIfAbsent(fkSchema + "." + fkTable, k -> new java.util.HashMap<>()).put(fkCol, new String[]{pkTable, pkCol});
        }
    }

    public java.util.Map<String, String[]> getCachedForeignKeys(String table) {
        if (table == null) return java.util.Collections.emptyMap();
        java.util.Map<String, String[]> cached = fkCache.get(table);
        return cached != null ? cached : java.util.Collections.emptyMap();
    }
    public void connect(String dbFilePath) throws Exception {
        // Fallback for old method without credentials
        connectPostgres(dbFilePath, "localhost", "5432", "postgres", "postgres", "analyzer_db");
    }

    public void connectPostgres(String dbFilePath, String host, String port, String user, String pass, String dbName) throws Exception {
        this.lastHost = host; this.lastPort = port; this.lastDbName = dbName; this.lastUser = user; this.lastPass = pass; this.lastDumpFile = dbFilePath;
        columnCache.clear();
        tableCache = null;
        // Close existing connection if any
        if (connection != null && !connection.isClosed()) {
            connection.close();
        }

        if (dbFilePath.toLowerCase().endsWith(".sql.gz") || dbFilePath.toLowerCase().endsWith(".sql")) {
            System.out.println("Connecting to PostgreSQL to create database...");
            
            // Connect to the default 'postgres' database to create the new one
            String baseUrl = "jdbc:postgresql://" + host + ":" + port + "/postgres?tcpKeepAlive=true&gssEncMode=disable";
            try (Connection tempConn = com.dbtool.core.connection.ConnectionUtil.getConnection(baseUrl, user, pass);
                 Statement stmt = tempConn.createStatement()) {
                
                // Drop database if exists (safe for our analyzer_db)
                // Postgres requires no active connections to drop, so this might fail if in use,
                // but we try our best.
                try {
                    stmt.execute("DROP DATABASE IF EXISTS " + dbName);
                } catch (Exception e) {
                    System.err.println("Could not drop database, it might not exist or is in use.");
                }
                
                stmt.execute("CREATE DATABASE " + dbName);
            }
            
            // Connect to the new database for dump import (single connection first)
            String targetUrl = "jdbc:postgresql://" + host + ":" + port + "/" + dbName + "?tcpKeepAlive=true&gssEncMode=disable&connectTimeout=10&socketTimeout=30";
            connection = com.dbtool.core.connection.ConnectionUtil.getConnection(targetUrl, user, pass);
            try {
                importSqlDump(dbFilePath);
            } finally {
                // Close dump-import connection and initialize clean SessionPoolManager so session-level state does not leak
                if (connection != null && !connection.isClosed()) {
                    connection.close();
                    connection = null;
                }
            }
            this.lastType = "POSTGRESQL";
            replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                    com.dbtool.core.model.DatabaseType.POSTGRESQL, targetUrl, user, pass, 30), true, true);
            com.dbtool.util.AppUsageTracker.recordConnection("PostgreSQL");
            
        } else if (dbFilePath.toLowerCase().endsWith(".accdb") || dbFilePath.toLowerCase().endsWith(".mdb")) {
            System.out.println("Connecting to MS Access Database...");
            this.lastType = "ACCESS";
            this.lastDumpFile = dbFilePath;
            this.lastHost = null; this.lastPort = null; this.lastDbName = new File(dbFilePath).getName(); this.lastUser = null; this.lastPass = null;
            clearCache();
            String url = "jdbc:ucanaccess://" + dbFilePath;
            replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                    com.dbtool.core.model.DatabaseType.MS_ACCESS, url, null, null, 30), true, true);
            com.dbtool.util.AppUsageTracker.recordConnection("MS Access");
        } else if (dbFilePath.toLowerCase().endsWith(".sqlite") || dbFilePath.toLowerCase().endsWith(".db") || dbFilePath.toLowerCase().endsWith(".sqlite3")) {
            System.out.println("Connecting to SQLite Database...");
            connectSQLite(dbFilePath);
        } else {
            throw new SQLException("Unsupported file format. Please select .accdb, .mdb, .sqlite, .db, .sql, or .sql.gz");
        }
    }

    public void connectExistingPostgres(String host, String port, String dbName, String user, String pass) throws Exception {
        connectExistingPostgres(host, port, dbName, user, pass, com.dbtool.core.model.SslMode.PREFER);
    }

    public void connectExistingPostgres(String host, String port, String dbName, String user, String pass, com.dbtool.core.model.SslMode sslMode) throws Exception {
        this.lastType = "POSTGRESQL";
        this.lastHost = host; this.lastPort = port; this.lastDbName = dbName; this.lastUser = user; this.lastPass = pass; this.lastDumpFile = null;
        this.lastSslMode = sslMode != null ? sslMode : com.dbtool.core.model.SslMode.PREFER;
        clearCache();
        int portNum = 5432;
        try { portNum = Integer.parseInt(port); } catch (Exception ignored) {}
        com.dbtool.core.model.ConnectionConfig cfg = new com.dbtool.core.model.ConnectionConfig();
        cfg.setType(com.dbtool.core.model.DatabaseType.POSTGRESQL);
        cfg.setHost(host);
        cfg.setPort(portNum);
        cfg.setDatabaseName(dbName);
        cfg.setSslMode(this.lastSslMode);
        String targetUrl = com.dbtool.core.connection.JdbcUrlBuilder.buildUrl(cfg) + "&connectTimeout=10&socketTimeout=30";
        replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                com.dbtool.core.model.DatabaseType.POSTGRESQL, targetUrl, user, pass, 30), true, true);
        com.dbtool.util.AppUsageTracker.recordConnection("PostgreSQL");
    }

    public void connectMySQL(String host, String port, String dbName, String user, String pass) throws Exception {
        connectMySQL(host, port, dbName, user, pass, com.dbtool.core.model.SslMode.PREFER);
    }

    public void connectMySQL(String host, String port, String dbName, String user, String pass, com.dbtool.core.model.SslMode sslMode) throws Exception {
        this.lastType = "MYSQL";
        this.lastHost = host; this.lastPort = port; this.lastDbName = dbName; this.lastUser = user; this.lastPass = pass; this.lastDumpFile = null;
        this.lastSslMode = sslMode != null ? sslMode : com.dbtool.core.model.SslMode.PREFER;
        clearCache();
        int portNum = 3306;
        try { portNum = Integer.parseInt(port); } catch (Exception ignored) {}
        com.dbtool.core.model.ConnectionConfig cfg = new com.dbtool.core.model.ConnectionConfig();
        cfg.setType(com.dbtool.core.model.DatabaseType.MYSQL);
        cfg.setHost(host);
        cfg.setPort(portNum);
        cfg.setDatabaseName(dbName);
        cfg.setTimeoutSeconds(10);
        cfg.setSslMode(this.lastSslMode);
        String targetUrl = com.dbtool.core.connection.JdbcUrlBuilder.buildUrl(cfg);
        replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                com.dbtool.core.model.DatabaseType.MYSQL, targetUrl, user, pass, 30), true, true);
        com.dbtool.util.AppUsageTracker.recordConnection("MySQL / MariaDB");
    }

    /**
     * Auto-discovers all accessible databases on a remote PostgreSQL or MySQL server
     * using the provided host, port, username, and password credentials.
     */
    public List<String> discoverRemoteDatabases(String type, String host, String port, String user, String pass, com.dbtool.core.model.SslMode sslMode) throws Exception {
        com.dbtool.core.model.DatabaseType dbType = "MySQL".equalsIgnoreCase(type)
                ? com.dbtool.core.model.DatabaseType.MYSQL
                : com.dbtool.core.model.DatabaseType.POSTGRESQL;
        int portNum = "MySQL".equalsIgnoreCase(type) ? 3306 : 5432;
        try {
            if (port != null && !port.trim().isEmpty()) {
                portNum = Integer.parseInt(port.trim());
            }
        } catch (Exception ignored) {}
        return com.dbtool.core.connection.ConnectionUtil.listDatabases(dbType, host, portNum, user, pass, sslMode, 6);
    }

    public void connectSQLite(String dbFilePath) throws Exception {
        this.lastType = "SQLITE";
        this.lastHost = null; this.lastPort = null; this.lastDbName = new File(dbFilePath).getName(); this.lastUser = null; this.lastPass = null; this.lastDumpFile = dbFilePath;
        clearCache();
        String targetUrl = "jdbc:sqlite:" + dbFilePath;
        replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                com.dbtool.core.model.DatabaseType.SQLITE, targetUrl, null, null, 30), true, true);
        com.dbtool.util.AppUsageTracker.recordConnection("SQLite");
    }

    public boolean isPostgres() {
        if (connection == null) return false;
        try {
            String prod = connection.getMetaData().getDatabaseProductName();
            return prod != null && prod.toLowerCase().contains("postgres");
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isMySQL() {
        if (connection == null) return false;
        try {
            String prod = connection.getMetaData().getDatabaseProductName();
            return prod != null && (prod.toLowerCase().contains("mysql") || prod.toLowerCase().contains("mariadb"));
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isSQLite() {
        if (connection == null) return false;
        try {
            String prod = connection.getMetaData().getDatabaseProductName();
            return prod != null && prod.toLowerCase().contains("sqlite");
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isAccess() {
        if (connection == null) return false;
        try {
            String prod = connection.getMetaData().getDatabaseProductName();
            return prod != null && (prod.toLowerCase().contains("access") || prod.toLowerCase().contains("ucanaccess"));
        } catch (Exception e) {
            return false;
        }
    }

    public String getDatabaseType() {
        if (connection == null) return "NONE";
        if (isPostgres()) return "POSTGRESQL";
        if (isMySQL()) return "MYSQL";
        if (isSQLite()) return "SQLITE";
        if (isAccess()) return "ACCESS";
        if (isH2()) return "H2";
        return "GENERIC";
    }

    public boolean isH2() {
        if (connection == null) return false;
        try {
            String prod = connection.getMetaData().getDatabaseProductName();
            return prod != null && prod.toLowerCase().contains("h2");
        } catch (Exception e) {
            return false;
        }
    }

    public List<String> getPrimaryKeys(String tableName) {
        List<String> pks = new ArrayList<>();
        if (connection == null || tableName == null) return pks;
        List<String> cached = pkCache.get(tableName);
        if (cached != null) return new ArrayList<>(cached);
        try {
            DatabaseMetaData meta = connection.getMetaData();
            String rawTable = tableName;
            String schema = null;
            if (tableName.contains(".")) {
                String[] parts = tableName.split("\\.", 2);
                schema = parts[0];
                rawTable = parts[1];
            }
            // 1. Try with schema
            try (ResultSet rs = meta.getPrimaryKeys(null, schema, rawTable)) {
                while (rs.next()) {
                    String col = rs.getString("COLUMN_NAME");
                    if (col != null && !pks.contains(col)) pks.add(col);
                }
            }
            // 2. Try without schema
            if (pks.isEmpty()) {
                try (ResultSet rs = meta.getPrimaryKeys(null, null, rawTable)) {
                    while (rs.next()) {
                        String col = rs.getString("COLUMN_NAME");
                        if (col != null && !pks.contains(col)) pks.add(col);
                    }
                }
            }
            // 3. Try uppercase
            if (pks.isEmpty()) {
                try (ResultSet rs = meta.getPrimaryKeys(null, null, rawTable.toUpperCase())) {
                    while (rs.next()) {
                        String col = rs.getString("COLUMN_NAME");
                        if (col != null && !pks.contains(col)) pks.add(col);
                    }
                }
            }
            // 4. Try lowercase
            if (pks.isEmpty()) {
                try (ResultSet rs = meta.getPrimaryKeys(null, null, rawTable.toLowerCase())) {
                    while (rs.next()) {
                        String col = rs.getString("COLUMN_NAME");
                        if (col != null && !pks.contains(col)) pks.add(col);
                    }
                }
            }
            // 5. Special check for SQLite: PRAGMA table_info
            if (pks.isEmpty() && isSQLite()) {
                try (Statement stmt = connection.createStatement();
                     ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + quoteTableName(tableName) + ")")) {
                    while (rs.next()) {
                        if (rs.getInt("pk") > 0) {
                            String col = rs.getString("name");
                            if (col != null && !pks.contains(col)) pks.add(col);
                        }
                    }
                }
            }
            pkCache.put(tableName, new ArrayList<>(pks));
        } catch (Exception ignored) {}
        return pks;
    }

    public void connectSandbox() throws Exception {
        connectSandbox("schemasync_sandbox");
    }

    public void connectSandbox(String memDbName) throws Exception {
        String dbLabel = "schemasync_sandbox".equals(memDbName) ? "Sandbox (In-Memory)" : "Sandbox (" + memDbName + ")";
        this.lastType = "SANDBOX";
        this.lastHost = null; this.lastPort = null; this.lastDbName = dbLabel; this.lastUser = "sa"; this.lastPass = ""; this.lastDumpFile = null;
        clearCache();
        String url = "jdbc:h2:mem:" + memDbName + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
        replaceSessionPool(new com.dbtool.core.connection.SessionPoolManager(
                com.dbtool.core.model.DatabaseType.H2, url, "sa", "", 30), true, true);
        com.dbtool.util.AppUsageTracker.recordConnection("H2 Sandbox");
        seedSampleSchema();
    }

    public void useExistingConnection(DatabaseManager source) {
        if (source == null) return;
        this.lastType = source.getLastType();
        this.lastHost = source.getLastHost();
        this.lastPort = source.getLastPort();
        this.lastDbName = source.getLastDbName();
        this.lastUser = source.getLastUser();
        this.lastPass = source.getLastPass();
        this.lastDumpFile = source.getLastDumpFile();
        this.lastSslMode = source.lastSslMode;
        clearCache();
        if (source.sessionPool != null && source.sessionPool.isAlive()) {
            try {
                replaceSessionPool(source.sessionPool, false, true);
                return;
            } catch (SQLException ignored) {}
        }
        if (source.connection != null) {
            this.connection = source.connection;
            this.ownsSessionPool = false;
            com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                    new com.dbtool.core.events.ConnectionChangedEvent(connectionId, true, lastDbName, resolveDatabaseTypeEnum()));
        }
    }

    public void seedSampleSchema() throws SQLException {
        if (connection == null) return;
        boolean isPg = isPostgres();
        try (Statement stmt = connection.createStatement()) {
            // 1. Departments
            stmt.execute("CREATE TABLE IF NOT EXISTS departments (\n" +
                         "  id INT PRIMARY KEY,\n" +
                         "  dept_name VARCHAR(100) NOT NULL,\n" +
                         "  location VARCHAR(100),\n" +
                         "  closed INT DEFAULT 0\n" +
                         ");");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM departments")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO departments (id, dept_name, location, closed) VALUES\n" +
                                 "(1, 'IT', 'NYC', 0),\n" +
                                 "(2, 'HR', 'Chicago', 0),\n" +
                                 "(3, 'Finance', 'NYC', 0),\n" +
                                 "(4, 'Marketing', 'San Francisco', 0),\n" +
                                 "(5, 'Legal', 'Boston', 1);");
                }
            }

            // 2. Employees (Supports both 'dept' and 'department', 'name' and 'first_name'/'last_name')
            String idCol = "id SERIAL PRIMARY KEY";
            stmt.execute("CREATE TABLE IF NOT EXISTS employees (\n" +
                         "  " + idCol + ",\n" +
                         "  first_name VARCHAR(100),\n" +
                         "  last_name VARCHAR(100),\n" +
                         "  name VARCHAR(100),\n" +
                         "  email VARCHAR(150) UNIQUE,\n" +
                         "  dept VARCHAR(50),\n" +
                         "  department VARCHAR(50),\n" +
                         "  dept_id INT,\n" +
                         "  salary DECIMAL(10,2) DEFAULT 0,\n" +
                         "  hire_date DATE,\n" +
                         "  manager_id INT,\n" +
                         "  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP\n" +
                         ");");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM employees")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO employees (first_name, last_name, name, email, dept, department, dept_id, salary, hire_date, manager_id) VALUES\n" +
                                 "('Alice', 'Smith', 'Alice Smith', 'alice@company.com', 'IT', 'IT', 1, 75000.00, '2015-03-12', NULL),\n" +
                                 "('Bob', 'Jones', 'Bob Jones', 'bob@company.com', 'IT', 'IT', 1, 62000.00, '2018-06-01', 1),\n" +
                                 "('Charlie', 'Brown', 'Charlie Brown', 'charlie@company.com', 'HR', 'HR', 2, 54000.00, '2019-09-15', NULL),\n" +
                                 "('Diana', 'Prince', 'Diana Prince', 'diana@company.com', 'Finance', 'Finance', 3, 95000.00, '2012-01-10', NULL),\n" +
                                 "('Evan', 'Wright', 'Evan Wright', 'evan@company.com', 'IT', 'IT', 1, 82000.00, '2020-04-20', 1),\n" +
                                 "('Fiona', 'Gallagher', 'Fiona Gallagher', 'fiona@company.com', 'Finance', 'Finance', 3, 48000.00, '2021-11-05', 4),\n" +
                                 "('George', 'Clark', 'George Clark', 'george@company.com', 'HR', 'HR', 2, 45000.00, '2022-02-18', 3),\n" +
                                 "('Hannah', 'Abbott', 'Hannah Abbott', 'hannah@company.com', 'IT', 'IT', 1, 105000.00, '2010-08-25', 1),\n" +
                                 "('Ian', 'Malcolm', 'Ian Malcolm', 'ian@company.com', 'Finance', 'Finance', 3, 115000.00, '2008-05-14', 4),\n" +
                                 "('Julia', 'Roberts', 'Julia Roberts', 'julia@company.com', 'Marketing', 'Marketing', 4, 68000.00, '2023-01-09', NULL);");
                }
            }

            // 3. Contractors
            stmt.execute("CREATE TABLE IF NOT EXISTS contractors (name VARCHAR(100));");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM contractors")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO contractors VALUES ('Dave Miller'), ('Eve Torres'), ('Frank Castle'), ('Alice Smith');");
                }
            }

            // 4. New Hires
            stmt.execute("CREATE TABLE IF NOT EXISTS new_hires (name VARCHAR(100), dept VARCHAR(50));");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM new_hires")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO new_hires VALUES ('Grace Hopper', 'IT'), ('Alan Turing', 'IT');");
                }
            }

            // 5. Projects
            stmt.execute("CREATE TABLE IF NOT EXISTS projects (id INT PRIMARY KEY, emp_id INT, name VARCHAR(100));");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM projects")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO projects VALUES (1, 1, 'Cloud Migration'), (2, 2, 'Auth System'), (3, 4, 'Financial Audit');");
                }
            }

            // 6. Accounts
            stmt.execute("CREATE TABLE IF NOT EXISTS accounts (id INT PRIMARY KEY, balance DECIMAL(10,2));");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM accounts")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO accounts VALUES (1, 5000.00), (2, 2500.00);");
                }
            }

            // 7. Orders
            stmt.execute("CREATE TABLE IF NOT EXISTS orders (\n" +
                         "  id INT PRIMARY KEY,\n" +
                         "  dept VARCHAR(50),\n" +
                         "  region VARCHAR(50),\n" +
                         "  amount DECIMAL(10,2),\n" +
                         "  sales DECIMAL(10,2),\n" +
                         "  status VARCHAR(20) DEFAULT 'pending'\n" +
                         ");");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM orders")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO orders VALUES\n" +
                                 "(1, 'IT', 'North', 1500.00, 1500.00, 'completed'),\n" +
                                 "(2, 'IT', 'South', 2200.00, 2200.00, 'completed'),\n" +
                                 "(3, 'Finance', 'North', 3100.00, 3100.00, 'pending'),\n" +
                                 "(4, 'Finance', 'West', 4500.00, 4500.00, 'completed'),\n" +
                                 "(5, 'HR', 'East', 800.00, 800.00, 'pending');");
                }
            }

            // 8. Sales
            stmt.execute("CREATE TABLE IF NOT EXISTS sales (quarter VARCHAR(10), amount DECIMAL(10,2));");
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM sales")) {
                if (rs.next() && rs.getInt(1) == 0) {
                    stmt.execute("INSERT INTO sales VALUES ('Q1', 45000.00), ('Q2', 52000.00), ('Q3', 61000.00), ('Q4', 78000.00);");
                }
            }

            // 9. Audit Log
            stmt.execute("CREATE TABLE IF NOT EXISTS audit_log (\n" +
                         "  emp_id INT,\n" +
                         "  old_sal DECIMAL(10,2),\n" +
                         "  new_sal DECIMAL(10,2),\n" +
                         "  changed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP\n" +
                         ");");
        }
        clearCache();
    }

    private void importSqlDump(String dbFilePath) throws Exception {
        try (InputStream rawIn = new FileInputStream(dbFilePath);
             InputStream in = dbFilePath.toLowerCase().endsWith(".gz") ? new GZIPInputStream(rawIn) : rawIn;
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"));
             Statement stmt = connection.createStatement()) {
            StringBuilder currentStatement = new StringBuilder();
            boolean inDollarQuote = false;
            String dollarMarker = "";

            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                
                // Skip comments outside of quotes
                if (!inDollarQuote && (trimmed.startsWith("--") || (trimmed.startsWith("/*") && !trimmed.contains("*/")) || trimmed.isEmpty())) {
                    continue;
                }

                // Check for COPY FROM STDIN
                if (!inDollarQuote && trimmed.toUpperCase().startsWith("COPY ") && trimmed.toUpperCase().contains(" FROM STDIN;")) {
                    String copySql = trimmed;
                    
                    // Use Postgres CopyManager to stream the data efficiently
                    org.postgresql.copy.CopyManager copyManager = new org.postgresql.copy.CopyManager(connection.unwrap(org.postgresql.core.BaseConnection.class));
                    try {
                        copyManager.copyIn(copySql, new Reader() {
                            private String currentLine = null;
                            private int index = 0;
                            @Override
                            public int read(char[] cbuf, int off, int len) throws IOException {
                                if (currentLine == null) {
                                    currentLine = reader.readLine();
                                    if (currentLine == null || currentLine.equals("\\.")) {
                                        return -1; // EOF for this COPY block
                                    }
                                    currentLine += "\n";
                                    index = 0;
                                }
                                int available = currentLine.length() - index;
                                if (available == 0) {
                                    currentLine = null;
                                    return read(cbuf, off, len);
                                }
                                int toRead = Math.min(len, available);
                                currentLine.getChars(index, index + toRead, cbuf, off);
                                index += toRead;
                                return toRead;
                            }
                            @Override
                            public void close() {}
                        });
                    } catch (Exception e) {
                        System.err.println("Warning: COPY data failed: " + e.getMessage());
                    }
                    
                    currentStatement.setLength(0);
                    continue;
                }

                currentStatement.append(line).append("\n");

                // Track PostgreSQL dollar quotes (e.g. $$ or $BODY$)
                if (!inDollarQuote) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\$([a-zA-Z0-9_]*)\\$").matcher(line);
                    if (m.find()) {
                        inDollarQuote = true;
                        dollarMarker = m.group();
                        // Check if it closes on the very same line
                        if (line.indexOf(dollarMarker, m.end()) != -1) {
                            inDollarQuote = false;
                        }
                    }
                } else {
                    if (line.contains(dollarMarker)) {
                        inDollarQuote = false;
                    }
                }

                // Execute when we hit a semicolon and we are NOT inside a dollar quote block
                if (trimmed.endsWith(";") && !inDollarQuote) {
                    String sql = currentStatement.toString();
                    currentStatement.setLength(0);
                    
                    try {
                        stmt.execute(sql);
                    } catch (SQLException e) {
                        System.err.println("Warning: Statement failed (ignored): " + e.getMessage());
                    }
                }
            }
        }
        System.out.println("SQL Dump imported successfully to PostgreSQL.");
    }

    public List<String> getTableNames() {
        if (tableCache != null) return tableCache;
        List<String> tables = new ArrayList<>();
        if (connection == null) return tables;

        if (isPostgres()) {
            String sql = "SELECT table_schema, table_name FROM information_schema.tables "
                    + "WHERE table_schema NOT IN ('pg_catalog', 'information_schema') "
                    + "AND table_type IN ('BASE TABLE', 'VIEW') "
                    + "ORDER BY table_schema, table_name";
            try (Connection c = borrowConnection();
                 Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    String schema = rs.getString(1);
                    String table = rs.getString(2);
                    if (schema != null && !schema.equalsIgnoreCase("public") && !schema.isEmpty()) {
                        tables.add(schema + "." + table);
                    } else {
                        tables.add(table);
                    }
                }
                tableCache = tables;
                return tables;
            } catch (Exception ignored) {
                tables.clear();
            }
        }

        try {
            DatabaseMetaData metaData = connection.getMetaData();
            try (ResultSet rs = metaData.getTables(null, null, "%", new String[]{"TABLE", "VIEW"})) {
                while (rs.next()) {
                    String schema = rs.getString("TABLE_SCHEM");
                    String table = rs.getString("TABLE_NAME");
                    
                    // Skip internal Postgres system schemas
                    if (schema != null && (schema.equalsIgnoreCase("information_schema") || schema.equalsIgnoreCase("pg_catalog"))) {
                        continue;
                    }
                    
                    if (schema != null && !schema.equalsIgnoreCase("public") && !schema.isEmpty()) {
                        tables.add(schema + "." + table);
                    } else {
                        tables.add(table);
                    }
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        tableCache = tables;
        return tables;
    }

    public List<String> getColumnNames(String tableName) {
        if (columnCache.containsKey(tableName)) {
            return new ArrayList<>(new LinkedHashSet<>(columnCache.get(tableName)));
        }
        if (connection == null || tableName == null) return new ArrayList<>();

        String schema = null;
        String rawTable = tableName;
        if (tableName.contains(".")) {
            String[] parts = tableName.split("\\.", 2);
            schema = parts[0];
            rawTable = parts[1];
        } else {
            try {
                schema = connection.getSchema();
            } catch (Throwable ignored) {}
        }

        Set<String> columnSet = new LinkedHashSet<>();

        try {
            DatabaseMetaData metaData = connection.getMetaData();
            String escape = metaData.getSearchStringEscape();
            String escapedTableName = rawTable;
            if (escape != null && !escape.isEmpty()) {
                escapedTableName = escapedTableName.replace("_", escape + "_").replace("%", escape + "%");
            }

            final String targetTable = rawTable;
            java.util.function.Consumer<ResultSet> processor = (rs) -> {
                try {
                    while (rs.next()) {
                        String tName = rs.getString("TABLE_NAME");
                        if (targetTable.equalsIgnoreCase(tName)) {
                            String col = rs.getString("COLUMN_NAME");
                            if (col != null && !col.trim().isEmpty()) {
                                columnSet.add(col.trim());
                            }
                        }
                    }
                } catch (Exception ignored) {}
            };

            // 1. Specific schema query
            try (ResultSet rs = metaData.getColumns(null, schema, escapedTableName, "%")) {
                processor.accept(rs);
            }

            // 2. If nothing found and schema was non-null, try fallback with schema = null
            if (columnSet.isEmpty() && schema != null) {
                try (ResultSet rs = metaData.getColumns(null, null, escapedTableName, "%")) {
                    processor.accept(rs);
                }
            }

            // 3. Fallback uppercase
            if (columnSet.isEmpty()) {
                String upper = rawTable.toUpperCase();
                if (escape != null && !escape.isEmpty()) upper = upper.replace("_", escape + "_").replace("%", escape + "%");
                try (ResultSet rs = metaData.getColumns(null, schema, upper, "%")) {
                    processor.accept(rs);
                }
                if (columnSet.isEmpty() && schema != null) {
                    try (ResultSet rs = metaData.getColumns(null, null, upper, "%")) {
                        processor.accept(rs);
                    }
                }
            }

            // 4. Fallback lowercase
            if (columnSet.isEmpty()) {
                String lower = rawTable.toLowerCase();
                if (escape != null && !escape.isEmpty()) lower = lower.replace("_", escape + "_").replace("%", escape + "%");
                try (ResultSet rs = metaData.getColumns(null, schema, lower, "%")) {
                    processor.accept(rs);
                }
                if (columnSet.isEmpty() && schema != null) {
                    try (ResultSet rs = metaData.getColumns(null, null, lower, "%")) {
                        processor.accept(rs);
                    }
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }

        List<String> columns = new ArrayList<>(columnSet);
        columnCache.put(tableName, columns);
        return columns;
    }

    public static class ColumnDefinition {
        public String name;
        public int dataType;
        public String typeName;
        public int size;
        public int decimalDigits;
        public boolean isNullable;
        public boolean isPrimaryKey;
        public boolean isAutoIncrement;
        public String remarks;
        public String foreignKeyRef;

        public String getFriendlyType() {
            if (typeName != null) {
                String t = typeName.toLowerCase();
                if (t.contains("int")) return "Integer";
                if (t.contains("char") || t.contains("text")) return "String";
                if (t.contains("numeric") || t.contains("decimal")) return "Decimal";
                if (t.contains("bool")) return "Boolean";
                if (t.contains("date")) return "Date";
                if (t.contains("time")) return "DateTime";
                if (t.contains("uuid")) return "UUID";
            }
            return typeName != null ? typeName : "Object";
        }
    }

    public List<ColumnDefinition> getDetailedColumns(String tableName) {
        List<ColumnDefinition> list = new ArrayList<>();
        if (connection == null || tableName == null) return list;

        String schema = null;
        String rawTable = tableName;
        if (tableName.contains(".")) {
            String[] parts = tableName.split("\\.", 2);
            schema = parts[0];
            rawTable = parts[1];
        }

        try {
            DatabaseMetaData metaData = connection.getMetaData();
            List<String> pks = getPrimaryKeys(tableName);
            Map<String, String[]> fks = getForeignKeys(tableName);

            String escape = metaData.getSearchStringEscape();
            String escapedTableName = rawTable;
            if (escape != null && !escape.isEmpty()) {
                escapedTableName = escapedTableName.replace("_", escape + "_").replace("%", escape + "%");
            }

            final String finalRawTable = rawTable;
            Set<String> seenCols = new HashSet<>();
            java.util.function.Consumer<ResultSet> processor = (rs) -> {
                try {
                    while (rs.next()) {
                        String tblName = rs.getString("TABLE_NAME");
                        if (finalRawTable.equalsIgnoreCase(tblName)) {
                            String colName = rs.getString("COLUMN_NAME");
                            if (colName == null || colName.trim().isEmpty() || !seenCols.add(colName.trim().toLowerCase())) {
                                continue;
                            }
                            ColumnDefinition cd = new ColumnDefinition();
                            cd.name = colName.trim();
                            cd.dataType = rs.getInt("DATA_TYPE");
                            cd.typeName = rs.getString("TYPE_NAME");
                            cd.size = rs.getInt("COLUMN_SIZE");
                            cd.decimalDigits = rs.getInt("DECIMAL_DIGITS");
                            cd.isNullable = rs.getInt("NULLABLE") != DatabaseMetaData.columnNoNulls;
                            try {
                                String autoInc = rs.getString("IS_AUTOINCREMENT");
                                cd.isAutoIncrement = "YES".equalsIgnoreCase(autoInc);
                            } catch (Exception ignored) {}
                            try {
                                cd.remarks = rs.getString("REMARKS");
                            } catch (Exception ignored) {}

                            for (String pk : pks) {
                                if (pk.equalsIgnoreCase(cd.name)) {
                                    cd.isPrimaryKey = true;
                                    break;
                                }
                            }

                            for (Map.Entry<String, String[]> fkEntry : fks.entrySet()) {
                                if (fkEntry.getKey().equalsIgnoreCase(cd.name)) {
                                    String[] ref = fkEntry.getValue();
                                    cd.foreignKeyRef = ref[0] + "." + ref[1];
                                    break;
                                }
                            }

                            list.add(cd);
                        }
                    }
                } catch (Exception e) {}
            };

            // 1. Standard search
            try (ResultSet rs = metaData.getColumns(null, schema, escapedTableName, "%")) {
                processor.accept(rs);
            }

            // 2. Fallback uppercase
            if (list.isEmpty()) {
                String upper = rawTable.toUpperCase();
                if (escape != null && !escape.isEmpty()) upper = upper.replace("_", escape + "_").replace("%", escape + "%");
                try (ResultSet rs = metaData.getColumns(null, schema, upper, "%")) {
                    processor.accept(rs);
                }
            }

            // 3. Fallback lowercase
            if (list.isEmpty()) {
                String lower = rawTable.toLowerCase();
                if (escape != null && !escape.isEmpty()) lower = lower.replace("_", escape + "_").replace("%", escape + "%");
                try (ResultSet rs = metaData.getColumns(null, schema, lower, "%")) {
                    processor.accept(rs);
                }
            }

            // 4. Fallback SQLite via PRAGMA table_info
            if (list.isEmpty() && isSQLite()) {
                try (Statement stmt = connection.createStatement();
                     ResultSet rs = stmt.executeQuery("PRAGMA table_info(" + quoteTableName(tableName) + ")")) {
                    while (rs.next()) {
                        ColumnDefinition cd = new ColumnDefinition();
                        cd.name = rs.getString("name");
                        cd.typeName = rs.getString("type");
                        cd.isPrimaryKey = rs.getInt("pk") > 0;
                        cd.isNullable = rs.getInt("notnull") == 0;
                        list.add(cd);
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return list;
    }

    public void learnJoin(String tableA, String colA, String tableB, String colB) {
        if (tableA == null || colA == null || tableB == null || colB == null) return;
        
        // Strip schema just to be safe for matching
        String cleanA = tableA.contains(".") ? tableA.split("\\.")[1] : tableA;
        String cleanB = tableB.contains(".") ? tableB.split("\\.")[1] : tableB;
        
        String key1 = cleanA + ":" + cleanB;
        String val1 = colA + ":" + colB;
        String key2 = cleanB + ":" + cleanA;
        String val2 = colB + ":" + colA;
        
        learnedJoins.setProperty(key1, val1);
        learnedJoins.setProperty(key2, val2);
        
        try (FileOutputStream out = new FileOutputStream(learnedJoinsFile)) {
            learnedJoins.store(out, "Auto-learned Foreign Key Joins");
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public String[] getLearnedJoin(String tableA, String tableB) {
        if (tableA == null || tableB == null) return null;
        String cleanA = tableA.contains(".") ? tableA.split("\\.")[1] : tableA;
        String cleanB = tableB.contains(".") ? tableB.split("\\.")[1] : tableB;
        
        String key = cleanA + ":" + cleanB;
        String val = learnedJoins.getProperty(key);
        if (val != null) {
            String[] parts = val.split(":");
            if (parts.length == 2) {
                return new String[]{parts[0], parts[1]};
            }
        }
        return null;
    }

    public String[] getForeignKeyMatch(String tableA, String tableB) {
        if (connection == null || tableA == null || tableB == null) return null;
        String nameA = tableA.contains(".") ? tableA.split("\\.")[1] : tableA;
        String nameB = tableB.contains(".") ? tableB.split("\\.")[1] : tableB;

        // 1. Check if tableA has a foreign key pointing to tableB (uses fkCache)
        java.util.Map<String, String[]> fksA = getForeignKeys(tableA);
        for (java.util.Map.Entry<String, String[]> entry : fksA.entrySet()) {
            String fkColumn = entry.getKey();
            String[] pkInfo = entry.getValue();
            if (pkInfo != null && pkInfo.length >= 2 && nameB.equalsIgnoreCase(pkInfo[0])) {
                return new String[]{tableA + "." + fkColumn, tableB + "." + pkInfo[1]};
            }
        }

        // 2. Check if tableB has a foreign key pointing to tableA (uses fkCache)
        java.util.Map<String, String[]> fksB = getForeignKeys(tableB);
        for (java.util.Map.Entry<String, String[]> entry : fksB.entrySet()) {
            String fkColumn = entry.getKey();
            String[] pkInfo = entry.getValue();
            if (pkInfo != null && pkInfo.length >= 2 && nameA.equalsIgnoreCase(pkInfo[0])) {
                return new String[]{tableA + "." + pkInfo[1], tableB + "." + fkColumn};
            }
        }

        return null; // No formal foreign key found
    }

    public String[] getHeuristicMatch(String tableA, String tableB) {
        List<String> colsA = getColumnNames(tableA);
        List<String> colsB = getColumnNames(tableB);
        
        String cleanA = tableA.contains(".") ? tableA.split("\\.")[1] : tableA;
        String cleanB = tableB.contains(".") ? tableB.split("\\.")[1] : tableB;
        
        // 1. Check if tableA has 'tableB_id' and tableB has 'id'
        if (colsA.contains(cleanB + "_id") && colsB.contains("id")) {
            return new String[]{tableA + "." + cleanB + "_id", tableB + ".id"};
        }
        
        // 2. Check if tableB has 'tableA_id' and tableA has 'id'
        if (colsB.contains(cleanA + "_id") && colsA.contains("id")) {
            return new String[]{tableA + ".id", tableB + "." + cleanA + "_id"};
        }
        
        // 3. Check for matching exact column names (excluding standard 'id', 'created_at', etc)
        for (String colA : colsA) {
            if (colA.equalsIgnoreCase("id") || colA.equalsIgnoreCase("created_at") || colA.equalsIgnoreCase("updated_at")) continue;
            if (colsB.contains(colA)) {
                return new String[]{tableA + "." + colA, tableB + "." + colA};
            }
        }
        
        return null;
    }

    public com.dbtool.core.dialect.DatabaseDialect resolveDialect() {
        com.dbtool.core.dialect.DialectRegistry reg = com.dbtool.core.dialect.DialectRegistry.getInstance();
        if (isPostgres()) return reg.getDialect(com.dbtool.core.dialect.DialectType.POSTGRESQL);
        if (isMySQL()) return reg.getDialect(com.dbtool.core.dialect.DialectType.MYSQL);
        if (isSQLite()) return reg.getDialect(com.dbtool.core.dialect.DialectType.SQLITE);
        if (isAccess()) return reg.getDialect(com.dbtool.core.dialect.DialectType.ACCESS);
        if (isH2()) return reg.getDialect(com.dbtool.core.dialect.DialectType.H2);
        return reg.getDialect(com.dbtool.core.dialect.DialectType.GENERIC);
    }

    private String quoteIfNecessary(String identifier) {
        return resolveDialect().quoteIdentifier(identifier);
    }

    public String quoteTableName(String tableName) {
        if (tableName == null) return "";
        if (tableName.contains("(") || tableName.contains(")")) {
            return tableName;
        }
        if (tableName.contains(".")) {
            String[] parts = tableName.split("\\.", 2);
            return quoteIfNecessary(parts[0]) + "." + quoteIfNecessary(parts[1]);
        }
        return quoteIfNecessary(tableName);
    }

    public String quoteColumnName(String fullColumnName) {
        if (fullColumnName == null) return "";
        // Do not wrap functions/expressions like COUNT(*), SUM(col), AVG(col), etc. in quotes
        if (fullColumnName.equals("*") || fullColumnName.contains("(") || fullColumnName.contains(")")) {
            return fullColumnName;
        }
        String[] parts = fullColumnName.split("\\.");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            sb.append(quoteIfNecessary(parts[i]));
            if (i < parts.length - 1) {
                sb.append(".");
            }
        }
        return sb.toString();
    }

    public void executeUpdateForTable(String tableName, String query, java.util.List<String> paramColumns, java.util.List<Object> params) throws java.sql.SQLException {
        if (connection == null) throw new java.sql.SQLException("Not connected to a database.");
        ensureConnectionValid();

        Map<String, ColumnDefinition> colDefs = tableName != null ? getColumnDefinitionMap(tableName) : java.util.Collections.emptyMap();
        long start = System.currentTimeMillis();
        boolean success = false;
        int updatedRows = 0;
        String errMsg = null;
        try (java.sql.PreparedStatement pstmt = connection.prepareStatement(query)) {
            bindUpdateParams(pstmt, paramColumns, params, colDefs);
            updatedRows = pstmt.executeUpdate();
            com.dbtool.util.AppUsageTracker.recordRowsMutated(Math.max(1, updatedRows));
            success = true;
            lastValidCheckMs = System.currentTimeMillis();
        } catch (java.sql.SQLException e) {
            errMsg = e.getMessage();
            String msg = errMsg != null ? errMsg.toLowerCase() : "";
            if (msg.contains("closed") || msg.contains("i/o") || msg.contains("broken pipe") || msg.contains("timeout") || msg.contains("connection")) {
                try {
                    autoReconnect();
                    try (java.sql.PreparedStatement pstmt2 = connection.prepareStatement(query)) {
                        bindUpdateParams(pstmt2, paramColumns, params, colDefs);
                        updatedRows = pstmt2.executeUpdate();
                        com.dbtool.util.AppUsageTracker.recordRowsMutated(Math.max(1, updatedRows));
                        success = true;
                        errMsg = null;
                        lastValidCheckMs = System.currentTimeMillis();
                    }
                } catch (Exception ex) {
                    throw e;
                }
            } else {
                throw e;
            }
        } finally {
            long dur = System.currentTimeMillis() - start;
            com.dbtool.util.QueryLogger.log(query, dur, success);
            com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                    new com.dbtool.core.events.QueryExecutedEvent(query, dur, updatedRows, success, errMsg));
        }
    }

    private void bindUpdateParams(java.sql.PreparedStatement pstmt, java.util.List<String> paramColumns,
                                  java.util.List<Object> params, Map<String, ColumnDefinition> colDefs) throws java.sql.SQLException {
        for (int i = 0; i < params.size(); i++) {
            String colName = (paramColumns != null && i < paramColumns.size()) ? paramColumns.get(i) : null;
            ColumnDefinition colDef = (colName != null && colDefs != null) ? colDefs.get(colName.toLowerCase()) : null;
            if (colDef != null) {
                bindTypedParameter(pstmt, i + 1, params.get(i), colDef);
            } else {
                pstmt.setObject(i + 1, params.get(i));
            }
        }
    }

    public void executeUpdate(String query, java.util.List<Object> params) throws java.sql.SQLException {
        executeUpdateForTable(null, query, null, params);
    }

    public int executeUpdate(String query) throws java.sql.SQLException {
        if (connection == null) throw new java.sql.SQLException("Not connected to a database.");
        ensureConnectionValid();

        long start = System.currentTimeMillis();
        boolean success = false;
        try (java.sql.Statement stmt = connection.createStatement()) {
            int count = stmt.executeUpdate(query);
            com.dbtool.util.AppUsageTracker.recordRowsMutated(Math.max(0, count));
            success = true;
            lastValidCheckMs = System.currentTimeMillis();
            return count;
        } catch (java.sql.SQLException e) {
            String msg = e.getMessage().toLowerCase();
            if (msg.contains("closed") || msg.contains("i/o") || msg.contains("broken pipe") || msg.contains("timeout") || msg.contains("connection")) {
                try {
                    autoReconnect();
                    try (java.sql.Statement stmt2 = connection.createStatement()) {
                        int count = stmt2.executeUpdate(query);
                        com.dbtool.util.AppUsageTracker.recordRowsMutated(Math.max(0, count));
                        success = true;
                        lastValidCheckMs = System.currentTimeMillis();
                        return count;
                    }
                } catch (Exception ex) {
                    throw e;
                }
            } else {
                throw e;
            }
        } finally {
            com.dbtool.util.QueryLogger.log(query, System.currentTimeMillis() - start, success);
        }
    }

    public java.util.Map<String, String[]> getForeignKeys(String table) {
        if (connection == null || table == null) return new java.util.HashMap<>();
        if (fkCache.containsKey(table)) {
            return fkCache.get(table);
        }
        java.util.Map<String, String[]> fkMap = new java.util.HashMap<>();
        try {
            java.sql.DatabaseMetaData metaData = connection.getMetaData();
            String schema = null;
            String name = table;
            if (table.contains(".")) {
                schema = table.split("\\.")[0];
                name = table.split("\\.")[1];
            }
            try (java.sql.ResultSet rs = metaData.getImportedKeys(null, schema, name)) {
                while (rs.next()) {
                    String fkCol = rs.getString("FKCOLUMN_NAME");
                    String pkTable = rs.getString("PKTABLE_NAME");
                    String pkCol = rs.getString("PKCOLUMN_NAME");
                    fkMap.put(fkCol, new String[]{pkTable, pkCol});
                }
            }
        } catch (java.sql.SQLException e) {
            e.printStackTrace();
        }
        fkCache.put(table, fkMap);
        return fkMap;
    }

    public DefaultTableModel executeQuery(String query) throws java.sql.SQLException {
        if (sessionPool == null && connection == null) throw new java.sql.SQLException("Not connected to a database.");
        if (sessionPool == null) ensureConnectionValid();

        long start = System.currentTimeMillis();
        boolean success = false;
        int rowCount = 0;
        String errMsg = null;
        try (Connection borrowed = borrowConnection();
             java.sql.Statement stmt = borrowed.createStatement();
             java.sql.ResultSet rs = stmt.executeQuery(query)) {
            DefaultTableModel model = buildTableModel(rs);
            rowCount = model.getRowCount();
            com.dbtool.util.AppUsageTracker.recordRowsFetched(rowCount);
            success = true;
            lastValidCheckMs = System.currentTimeMillis();
            return model;
        } catch (java.sql.SQLException e) {
            errMsg = e.getMessage();
            String msg = errMsg != null ? errMsg.toLowerCase() : "";
            if (msg.contains("closed") || msg.contains("i/o") || msg.contains("broken pipe") || msg.contains("timeout") || msg.contains("connection")) {
                try {
                    autoReconnect();
                    try (Connection borrowed2 = borrowConnection();
                         java.sql.Statement stmt2 = borrowed2.createStatement();
                         java.sql.ResultSet rs2 = stmt2.executeQuery(query)) {
                        DefaultTableModel model = buildTableModel(rs2);
                        rowCount = model.getRowCount();
                        com.dbtool.util.AppUsageTracker.recordRowsFetched(rowCount);
                        success = true;
                        errMsg = null;
                        lastValidCheckMs = System.currentTimeMillis();
                        return model;
                    }
                } catch (Exception ex) {
                    throw e; // throw original
                }
            } else {
                throw e;
            }
        } finally {
            long elapsed = System.currentTimeMillis() - start;
            com.dbtool.util.QueryLogger.log(query, elapsed, success);
            com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                    new com.dbtool.core.events.QueryExecutedEvent(query, elapsed, rowCount, success, errMsg));
        }
    }

    public DefaultTableModel executeSearch(String tableName, String keyword, String cols, int limit) throws SQLException {
        if (connection == null) throw new SQLException("Not connected to a database.");
        ensureConnectionValid();

        List<String> columns = getColumnNames(tableName);
        if (columns.isEmpty()) return new DefaultTableModel();

        StringBuilder query = new StringBuilder("SELECT ").append(cols).append(" FROM ").append(quoteTableName(tableName)).append(" WHERE ");
        for (int i = 0; i < columns.size(); i++) {
            // Cast to text to allow LIKE searching on non-text columns in Postgres
            query.append("CAST(").append(quoteColumnName(columns.get(i))).append(" AS TEXT) LIKE ? ");
            if (i < columns.size() - 1) {
                query.append(" OR ");
            }
        }
        query.append(" LIMIT ").append(limit);

        long start = System.currentTimeMillis();
        boolean success = false;
        try (PreparedStatement pstmt = connection.prepareStatement(query.toString())) {
            String searchPattern = "%" + keyword + "%";
            for (int i = 0; i < columns.size(); i++) {
                pstmt.setString(i + 1, searchPattern);
            }
            try (ResultSet rs = pstmt.executeQuery()) {
                DefaultTableModel model = buildTableModel(rs);
                com.dbtool.util.AppUsageTracker.recordRowsFetched(model.getRowCount());
                success = true;
                return model;
            }
        } catch (SQLException e) {
            String msg = e.getMessage().toLowerCase();
            if (msg.contains("closed") || msg.contains("i/o") || msg.contains("broken pipe") || msg.contains("timeout") || msg.contains("connection")) {
                try {
                    autoReconnect();
                    try (PreparedStatement pstmt2 = connection.prepareStatement(query.toString())) {
                        String searchPattern = "%" + keyword + "%";
                        for (int i = 0; i < columns.size(); i++) {
                            pstmt2.setString(i + 1, searchPattern);
                        }
                        try (ResultSet rs2 = pstmt2.executeQuery()) {
                            DefaultTableModel model = buildTableModel(rs2);
                            com.dbtool.util.AppUsageTracker.recordRowsFetched(model.getRowCount());
                            success = true;
                            return model;
                        }
                    }
                } catch (Exception ex) {
                    throw e;
                }
            } else {
                throw e;
            }
        } finally {
            com.dbtool.util.QueryLogger.log("SEARCH " + tableName + " FOR " + keyword, System.currentTimeMillis() - start, success);
        }
    }

    private com.dbtool.util.TypedTableModel buildTableModel(ResultSet rs) throws SQLException {
        ResultSetMetaData metaData = rs.getMetaData();
        Vector<String> columnNames = new Vector<>();
        int columnCount = metaData.getColumnCount();
        String[] columnTypes = new String[columnCount];
        for (int column = 1; column <= columnCount; column++) {
            columnNames.add(metaData.getColumnName(column));
            columnTypes[column - 1] = metaData.getColumnTypeName(column);
        }
        Vector<Vector<Object>> data = new Vector<>();
        while (rs.next()) {
            Vector<Object> vector = new Vector<>();
            for (int columnIndex = 1; columnIndex <= columnCount; columnIndex++) {
                vector.add(rs.getObject(columnIndex));
            }
            data.add(vector);
        }
        return new com.dbtool.util.TypedTableModel(data, columnNames, columnTypes);
    }

    /**
     * Opens a keyset/paged {@link com.dbtool.ui.VirtualResultTableModel} backed by a bounded
     * sliding-window cache ({@link com.dbtool.core.query.PagedResultWindow}) keeping at most ~2,000 rows in memory.
     */
    public com.dbtool.ui.VirtualResultTableModel createVirtualQueryModel(String baseQuery, int pageSize) throws SQLException {
        if (sessionPool == null && connection == null) {
            throw new SQLException("Not connected to a database.");
        }
        com.dbtool.core.dialect.DatabaseDialect dialect = resolveDialect();
        String cleanQuery = baseQuery != null ? baseQuery.trim() : "";
        if (cleanQuery.endsWith(";")) {
            cleanQuery = cleanQuery.substring(0, cleanQuery.length() - 1).trim();
        }
        final String effectiveQuery = cleanQuery;

        int totalRows = 0;
        List<String> colNames = new ArrayList<>();
        String[] colTypes = new String[0];

        try (Connection borrowed = borrowConnection(); Statement st = borrowed.createStatement()) {
            try (ResultSet countRs = st.executeQuery(dialect.buildCountQuery(effectiveQuery))) {
                if (countRs.next()) {
                    totalRows = Math.max(0, countRs.getInt(1));
                }
            }
            String metaSql = dialect.buildPagingQuery(effectiveQuery, 0, 1);
            try (ResultSet metaRs = st.executeQuery(metaSql)) {
                ResultSetMetaData md = metaRs.getMetaData();
                int count = md.getColumnCount();
                colTypes = new String[count];
                for (int c = 1; c <= count; c++) {
                    colNames.add(md.getColumnLabel(c));
                    colTypes[c - 1] = md.getColumnTypeName(c);
                }
            }
        }

        final int colCount = colNames.size();
        com.dbtool.core.query.PagedResultWindow window = new com.dbtool.core.query.PagedResultWindow(
                colNames,
                totalRows,
                pageSize,
                com.dbtool.core.query.PagedResultWindow.DEFAULT_MAX_CACHED_ROWS,
                (offset, limit) -> {
                    String pageSql = dialect.buildPagingQuery(effectiveQuery, offset, limit);
                    List<com.dbtool.core.query.RowData> rows = new ArrayList<>();
                    try (Connection borrowed = borrowConnection(); Statement st = borrowed.createStatement()) {
                        try { st.setFetchSize(limit); } catch (SQLException ignored) {}
                        try (ResultSet rs = st.executeQuery(pageSql)) {
                            while (rs.next()) {
                                Object[] vals = new Object[colCount];
                                for (int c = 1; c <= colCount; c++) {
                                    vals[c - 1] = rs.getObject(c);
                                }
                                rows.add(new com.dbtool.core.query.RowData(vals));
                            }
                        }
                    }
                    return rows;
                }
        );
        return new com.dbtool.ui.VirtualResultTableModel(window, colTypes);
    }
    private void ensureProfilesMigratedToV2() {
        if (com.dbtool.util.CryptoUtil.isConfigDirOverriddenForTesting()) {
            return;
        }
        java.nio.file.Path v1Db = getSaveFile("saved_connections.properties").toPath();
        java.nio.file.Path v1Ssh = getSaveFile("saved_ssh_connections.properties").toPath();
        com.dbtool.core.config.ProfileStoreV2.migrateLegacyIfNeeded(v1Db, v1Ssh, com.dbtool.util.CryptoUtil.getConfigDir());
    }

    public void saveConnectionProfile(String profileName, String host, String port, String user, String pass, String dbName) {
        saveConnectionProfile(profileName, null, host, port, user, pass, dbName, com.dbtool.core.model.SslMode.PREFER);
    }

    public void saveConnectionProfile(String profileName, String type, String host, String port, String user, String pass, String dbName, com.dbtool.core.model.SslMode sslMode) {
        ensureProfilesMigratedToV2();
        com.dbtool.core.config.ProfileStoreV2.saveDbProfile(profileName, type, host, port, user, pass, dbName, sslMode);
    }

    public void deleteConnectionProfile(String profileName) {
        ensureProfilesMigratedToV2();
        com.dbtool.core.config.ProfileStoreV2.deleteDbProfile(profileName);
    }

    public java.util.Properties getSavedConnections() {
        ensureProfilesMigratedToV2();
        return com.dbtool.core.config.ProfileStoreV2.exportDbProfilesAsProperties();
    }

    /**
     * Looks up a saved password from the encrypted ProfileStoreV2 vault by connection coordinates
     * so session recovery never needs to store plaintext passwords on disk.
     */
    public String resolveSavedPassword(String type, String host, String port, String dbName, String user) {
        try {
            java.util.Properties props = getSavedConnections();
            java.util.Set<String> names = new java.util.HashSet<>();
            for (String key : props.stringPropertyNames()) {
                int dot = key.indexOf('.');
                if (dot > 0) names.add(key.substring(0, dot));
            }
            String userFallbackPass = null;
            String hostFallbackPass = null;
            for (String name : names) {
                String pHost = props.getProperty(name + ".host", "");
                String pPort = props.getProperty(name + ".port", "");
                String pDb = props.getProperty(name + ".db", "");
                String pUser = props.getProperty(name + ".user", "");
                String pType = props.getProperty(name + ".type", "");
                String pPass = props.getProperty(name + ".pass");
                if (pPass == null) continue;

                boolean hostMatch = (host == null || host.equalsIgnoreCase(pHost));
                boolean portMatch = (port == null || port.isEmpty() || pPort.isEmpty() || port.equals(pPort));
                boolean typeMatch = (type == null || pType.isEmpty() || pType.toUpperCase().contains(type.toUpperCase()));
                if (!hostMatch || !portMatch || !typeMatch) continue;

                boolean dbMatch = (dbName == null || dbName.isEmpty() || dbName.equalsIgnoreCase(pDb));
                boolean userMatch = (user == null || user.isEmpty() || user.equals(pUser));

                if (dbMatch && userMatch) {
                    return pPass;
                }
                if (userMatch && userFallbackPass == null) {
                    userFallbackPass = pPass;
                }
                if (hostFallbackPass == null) {
                    hostFallbackPass = pPass;
                }
            }
            if (userFallbackPass != null) return userFallbackPass;
            if (hostFallbackPass != null) return hostFallbackPass;
        } catch (Exception ignored) {}
        return null;
    }

    public void saveSshProfile(String profileName, String host, String port, String user, String pass) {
        ensureProfilesMigratedToV2();
        com.dbtool.core.config.ProfileStoreV2.saveSshProfile(profileName, host, port, user, pass, "");
    }

    public java.util.Properties getSavedSshProfiles() {
        ensureProfilesMigratedToV2();
        return com.dbtool.core.config.ProfileStoreV2.exportSshProfilesAsProperties();
    }

    // =========================================================================
    // Tier 1: Recursive Foreign Key Dependency & Cascade Deletion Engine
    // =========================================================================

    public static class ExportedForeignKey {
        public String fkName;
        public String childSchema;
        public String childTable;
        public List<String> childColumns = new ArrayList<>();
        public String parentSchema;
        public String parentTable;
        public List<String> parentColumns = new ArrayList<>();

        @Override
        public String toString() {
            return childTable + "(" + String.join(", ", childColumns) + ") -> " + parentTable + "(" + String.join(", ", parentColumns) + ")";
        }
    }

    public static class CascadeRowNode {
        public String tableName;
        public Map<String, Object> keyValues = new LinkedHashMap<>();
        public Map<String, Object> allRowValues = new LinkedHashMap<>();
        public String relationReason;
        public List<CascadeRowNode> children = new ArrayList<>();
        public int depth = 0;

        public String getDisplayLabel() {
            StringBuilder sb = new StringBuilder();
            sb.append(tableName).append(" (");
            if (!keyValues.isEmpty()) {
                boolean first = true;
                for (Map.Entry<String, Object> e : keyValues.entrySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append(e.getKey()).append("=").append(e.getValue());
                }
            } else {
                sb.append("Row");
            }
            sb.append(")");
            return sb.toString();
        }
    }

    public static class PreparedDelete {
        public String tableName;
        public String sql;
        public List<Object> params;
        public String previewSql;

        public PreparedDelete(String tableName, String sql, List<Object> params, String previewSql) {
            this.tableName = tableName;
            this.sql = sql;
            this.params = params;
            this.previewSql = previewSql;
        }
    }

    public static class CascadePlan {
        public String rootTable;
        public List<CascadeRowNode> rootNodes = new ArrayList<>();
        public int totalRows = 0;
        public Map<String, Integer> tableCounts = new LinkedHashMap<>();
        public List<PreparedDelete> executableDeletes = new ArrayList<>();
        public String fullScript = "";
    }

    public static class PreparedUpdate {
        public String tableName;
        public String sql;
        public List<Object> params;
        public List<ColumnDefinition> paramColumnDefs;
        public String previewSql;
        public String targetColumn;
        public Object oldValue;
        public Object newValue;
        public String relationReason;

        public PreparedUpdate(String tableName, String sql, List<Object> params, String previewSql,
                              String targetColumn, Object oldValue, Object newValue, String relationReason) {
            this(tableName, sql, params, null, previewSql, targetColumn, oldValue, newValue, relationReason);
        }

        public PreparedUpdate(String tableName, String sql, List<Object> params, List<ColumnDefinition> paramColumnDefs,
                              String previewSql, String targetColumn, Object oldValue, Object newValue, String relationReason) {
            this.tableName = tableName;
            this.sql = sql;
            this.params = params;
            this.paramColumnDefs = paramColumnDefs;
            this.previewSql = previewSql;
            this.targetColumn = targetColumn;
            this.oldValue = oldValue;
            this.newValue = newValue;
            this.relationReason = relationReason;
        }
    }

    public static class CascadeUpdateRowNode {
        public String tableName;
        public Map<String, Object> keyValues = new LinkedHashMap<>();
        public Map<String, Object> allRowValues = new LinkedHashMap<>();
        public String relationReason;
        public String updateColumn;
        public Object oldValue;
        public Object newValue;
        public Map<String, Object> columnUpdates = new LinkedHashMap<>();
        public Map<String, Object> oldValues = new LinkedHashMap<>();
        public boolean isIncluded = true;
        public List<CascadeUpdateRowNode> children = new ArrayList<>();
        public int depth = 0;

        public String getDisplayLabel() {
            StringBuilder sb = new StringBuilder();
            sb.append(tableName).append(" (");
            if (!keyValues.isEmpty()) {
                boolean first = true;
                for (Map.Entry<String, Object> e : keyValues.entrySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append(e.getKey()).append("=").append(e.getValue());
                }
            } else {
                sb.append("Row");
            }
            sb.append(")");
            if (!columnUpdates.isEmpty()) {
                sb.append(" ➔ ");
                boolean firstCol = true;
                for (Map.Entry<String, Object> e : columnUpdates.entrySet()) {
                    if (!firstCol) sb.append(", ");
                    firstCol = false;
                    Object oldV = oldValues.containsKey(e.getKey()) ? oldValues.get(e.getKey()) : oldValue;
                    Object newV = e.getValue();
                    sb.append(e.getKey()).append(": '")
                      .append(oldV != null ? oldV : "<NULL>").append("' ➔ '")
                      .append(newV != null ? newV : "<NULL>").append("'");
                }
            } else if (updateColumn != null) {
                sb.append(" ➔ ").append(updateColumn).append(": '")
                  .append(oldValue != null ? oldValue : "<NULL>").append("' ➔ '")
                  .append(newValue != null ? newValue : "<NULL>").append("'");
            } else {
                sb.append(" (No direct column update)");
            }
            return sb.toString();
        }
    }

    public static class CascadeUpdateTableMapping {
        public String tableName;
        public String linkRelationship;
        public String targetColumn;
        public Object newValue;
        public Map<String, Object> columnUpdates = new LinkedHashMap<>();
        public int affectedRowCount = 0;
        public boolean isIncluded = true;
        public List<String> availableColumns = new ArrayList<>();

        public CascadeUpdateTableMapping(String tableName, String linkRelationship, String targetColumn,
                                         Object newValue, List<String> availableColumns) {
            this.tableName = tableName;
            this.linkRelationship = linkRelationship;
            this.targetColumn = targetColumn;
            this.newValue = newValue;
            if (targetColumn != null && !targetColumn.trim().isEmpty()) {
                this.columnUpdates.put(targetColumn, newValue);
            }
            this.availableColumns = availableColumns != null ? availableColumns : new ArrayList<>();
        }
    }

    public static class CascadeUpdatePlan {
        public String rootTable;
        public List<Map<String, Object>> rootTargetRows = new ArrayList<>();
        public Map<String, Object> fieldUpdates = new LinkedHashMap<>();
        public List<CascadeUpdateRowNode> rootNodes = new ArrayList<>();
        public int totalRows = 0;
        public Map<String, Integer> tableCounts = new LinkedHashMap<>();
        public Map<String, CascadeUpdateTableMapping> tableMappings = new LinkedHashMap<>();
        public List<PreparedUpdate> executableUpdates = new ArrayList<>();
        public String fullScript = "";
        public boolean isKeyCascade = false;
        public boolean truncated = false;
        public String truncationReason = null;
        public boolean cancelled = false;
    }

    private class CascadeTraceContext {
        static final int MAX_DEPTH = 4;
        static final int MAX_TOTAL_NODES = 1500;
        static final int MAX_ROWS_PER_QUERY = 500;

        final Map<String, List<ExportedForeignKey>> exportedFksCache = new HashMap<>();
        final Map<String, Map<String, ColumnDefinition>> colDefMapCache = new HashMap<>();
        final Map<String, List<String>> primaryKeysCache = new HashMap<>();
        final Map<String, List<String>> columnNamesCache = new HashMap<>();
        final Map<String, Boolean> branchHasMatchCache = new HashMap<>();
        final java.util.concurrent.atomic.AtomicBoolean cancelFlag;
        int discoveredNodes = 0;

        CascadeTraceContext(java.util.concurrent.atomic.AtomicBoolean cancelFlag) {
            this.cancelFlag = cancelFlag;
        }

        boolean isCancelled() {
            return cancelFlag != null && cancelFlag.get();
        }

        List<ExportedForeignKey> getExportedFks(String table) {
            if (table == null) return Collections.emptyList();
            return exportedFksCache.computeIfAbsent(table.toLowerCase(), k -> getExportedForeignKeys(table));
        }

        Map<String, ColumnDefinition> getColDefs(String table) {
            if (table == null) return Collections.emptyMap();
            return colDefMapCache.computeIfAbsent(table.toLowerCase(), k -> getColumnDefinitionMap(table));
        }

        List<String> getPks(String table) {
            if (table == null) return Collections.emptyList();
            return primaryKeysCache.computeIfAbsent(table.toLowerCase(), k -> getPrimaryKeys(table));
        }

        List<String> getCols(String table) {
            if (table == null) return Collections.emptyList();
            return columnNamesCache.computeIfAbsent(table.toLowerCase(), k -> getColumnNames(table));
        }
    }

    public List<ExportedForeignKey> getExportedForeignKeys(String parentTable) {
        List<ExportedForeignKey> result = new ArrayList<>();
        if (connection == null || parentTable == null) return result;

        String rawTable = parentTable;
        String schema = null;
        if (parentTable.contains(".")) {
            String[] parts = parentTable.split("\\.", 2);
            schema = parts[0];
            rawTable = parts[1];
        }

        try {
            DatabaseMetaData meta = connection.getMetaData();
            Map<String, ExportedForeignKey> fkMap = new LinkedHashMap<>();

            java.util.function.Consumer<ResultSet> collector = (rs) -> {
                try {
                    while (rs.next()) {
                        String fkTableSchem = rs.getString("FKTABLE_SCHEM");
                        String fkTableName = rs.getString("FKTABLE_NAME");
                        String fkCol = rs.getString("FKCOLUMN_NAME");
                        String pkCol = rs.getString("PKCOLUMN_NAME");
                        String fkName = rs.getString("FK_NAME");

                        String childFullTable = (fkTableSchem != null && !fkTableSchem.equalsIgnoreCase("public") && !fkTableSchem.isEmpty())
                                ? fkTableSchem + "." + fkTableName
                                : fkTableName;

                        String key = childFullTable + "::" + (fkName != null ? fkName : "fk_" + childFullTable);
                        ExportedForeignKey efk = fkMap.computeIfAbsent(key, k -> {
                            ExportedForeignKey obj = new ExportedForeignKey();
                            obj.fkName = fkName;
                            obj.childSchema = fkTableSchem;
                            obj.childTable = childFullTable;
                            obj.parentTable = parentTable;
                            return obj;
                        });
                        if (!efk.childColumns.contains(fkCol)) {
                            efk.childColumns.add(fkCol);
                            efk.parentColumns.add(pkCol);
                        }
                    }
                } catch (Exception e) {}
            };

            // 1. Try with schema
            if (schema != null) {
                try (ResultSet rs = meta.getExportedKeys(null, schema, rawTable)) {
                    collector.accept(rs);
                }
            }

            // 2. Try without schema
            if (fkMap.isEmpty()) {
                try (ResultSet rs = meta.getExportedKeys(null, null, rawTable)) {
                    collector.accept(rs);
                }
            }

            // 3. Try uppercase
            if (fkMap.isEmpty()) {
                try (ResultSet rs = meta.getExportedKeys(null, null, rawTable.toUpperCase())) {
                    collector.accept(rs);
                }
            }

            // 4. Try lowercase
            if (fkMap.isEmpty()) {
                try (ResultSet rs = meta.getExportedKeys(null, null, rawTable.toLowerCase())) {
                    collector.accept(rs);
                }
            }

            // 5. Fallback for SQLite via PRAGMA foreign_key_list
            if (fkMap.isEmpty() && isSQLite()) {
                List<String> allTables = getTableNames();
                for (String t : allTables) {
                    try (Statement stmt = connection.createStatement();
                         ResultSet rs = stmt.executeQuery("PRAGMA foreign_key_list(" + quoteTableName(t) + ")")) {
                        while (rs.next()) {
                            String targetTbl = rs.getString("table");
                            if (targetTbl != null && targetTbl.equalsIgnoreCase(rawTable)) {
                                String fkId = rs.getString("id");
                                String fromCol = rs.getString("from");
                                String toCol = rs.getString("to");
                                String key = t + "::fk_" + fkId;
                                ExportedForeignKey efk = fkMap.computeIfAbsent(key, k -> {
                                    ExportedForeignKey obj = new ExportedForeignKey();
                                    obj.fkName = "fk_" + t + "_" + fkId;
                                    obj.childTable = t;
                                    obj.parentTable = parentTable;
                                    return obj;
                                });
                                efk.childColumns.add(fromCol);
                                efk.parentColumns.add(toCol);
                            }
                        }
                    } catch (Exception ex) {}
                }
            }

            result.addAll(fkMap.values());
        } catch (Exception e) {
            e.printStackTrace();
        }
        return result;
    }

    public CascadePlan buildCascadePlan(String rootTable, List<Map<String, Object>> targetRows) {
        CascadePlan plan = new CascadePlan();
        plan.rootTable = rootTable;
        if (connection == null || rootTable == null || targetRows == null || targetRows.isEmpty()) {
            return plan;
        }

        Set<String> visitedRows = new HashSet<>();
        CascadeTraceContext ctx = new CascadeTraceContext(null);
        List<String> rootPks = ctx.getPks(rootTable);

        for (Map<String, Object> targetRow : targetRows) {
            CascadeRowNode rootNode = new CascadeRowNode();
            rootNode.tableName = rootTable;
            rootNode.allRowValues.putAll(targetRow);
            rootNode.depth = 0;
            rootNode.relationReason = "Target record to delete";

            // Extract PK values if available, else all values
            if (!rootPks.isEmpty()) {
                for (String pk : rootPks) {
                    for (Map.Entry<String, Object> entry : targetRow.entrySet()) {
                        String clean = entry.getKey().contains(".") ? entry.getKey().split("\\.", 2)[1] : entry.getKey();
                        if (clean.equalsIgnoreCase(pk)) {
                            rootNode.keyValues.put(pk, entry.getValue());
                            break;
                        }
                    }
                }
            }
            if (rootNode.keyValues.isEmpty()) {
                rootNode.keyValues.putAll(targetRow);
            }

            String fingerprint = rootTable + "::" + rootNode.keyValues.toString();
            visitedRows.add(fingerprint);
            plan.rootNodes.add(rootNode);

            // Recursively discover referencing child rows
            inspectChildDependencies(rootNode, visitedRows, 1, ctx);
        }

        // Collect in bottom-up (reverse topological) order:
        // Children must be deleted BEFORE parents.
        List<CascadeRowNode> deletionOrder = new ArrayList<>();
        Set<String> collectedRows = new HashSet<>();
        for (CascadeRowNode root : plan.rootNodes) {
            collectBottomUpNodes(root, deletionOrder, collectedRows);
        }

        plan.totalRows = deletionOrder.size();
        for (CascadeRowNode node : deletionOrder) {
            plan.tableCounts.put(node.tableName, plan.tableCounts.getOrDefault(node.tableName, 0) + 1);
        }

        // Build executable prepared deletes and readable preview script
        StringBuilder script = new StringBuilder();
        script.append("-- ==========================================================\n");
        script.append("-- SchemaSync Safe Cascade Deletion Transaction Script\n");
        script.append("-- Generated: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append("\n");
        script.append("-- Total Records Affected: ").append(plan.totalRows).append(" across ").append(plan.tableCounts.size()).append(" table(s)\n");
        script.append("-- Root Target Table: ").append(rootTable).append("\n");
        script.append("-- Execution Order: Strict Reverse-Dependency (Children First)\n");
        script.append("-- ==========================================================\n\n");

        if (isPostgres() || isSQLite()) {
            script.append("BEGIN TRANSACTION;\n\n");
        } else if (isMySQL()) {
            script.append("START TRANSACTION;\n\n");
        }

        int step = 1;
        for (CascadeRowNode node : deletionOrder) {
            StringBuilder sql = new StringBuilder("DELETE FROM ").append(quoteTableName(node.tableName)).append(" WHERE ");
            StringBuilder preview = new StringBuilder("DELETE FROM ").append(quoteTableName(node.tableName)).append(" WHERE ");
            List<Object> params = new ArrayList<>();

            boolean first = true;
            for (Map.Entry<String, Object> entry : node.keyValues.entrySet()) {
                if (!first) {
                    sql.append(" AND ");
                    preview.append(" AND ");
                }
                first = false;
                sql.append(quoteColumnName(entry.getKey()));
                preview.append(quoteColumnName(entry.getKey()));

                Object val = entry.getValue();
                if (val == null) {
                    sql.append(" IS NULL");
                    preview.append(" IS NULL");
                } else {
                    sql.append(" = ?");
                    params.add(val);
                    if (val instanceof Number) {
                        preview.append(" = ").append(val);
                    } else {
                        preview.append(" = '").append(val.toString().replace("'", "''")).append("'");
                    }
                }
            }
            sql.append(";");
            preview.append(";");

            script.append("-- Step ").append(step++).append(": ").append(node.relationReason).append("\n");
            script.append(preview.toString()).append("\n\n");

            plan.executableDeletes.add(new PreparedDelete(node.tableName, sql.toString().replace(";", ""), params, preview.toString()));
        }

        script.append("COMMIT;\n");
        plan.fullScript = script.toString();

        return plan;
    }

    private void inspectChildDependencies(CascadeRowNode parentNode, Set<String> visitedRows, int depth, CascadeTraceContext ctx) {
        if (depth > 10 || visitedRows.size() >= CascadeTraceContext.MAX_TOTAL_NODES) return; // Guard against pathological depth/fanout
        List<ExportedForeignKey> exportedFks = ctx.getExportedFks(parentNode.tableName);

        for (ExportedForeignKey efk : exportedFks) {
            boolean matchable = true;
            List<Object> matchParams = new ArrayList<>();
            StringBuilder where = new StringBuilder();

            for (int i = 0; i < efk.parentColumns.size(); i++) {
                String parentCol = efk.parentColumns.get(i);
                String childCol = efk.childColumns.get(i);

                Object parentVal = null;
                for (Map.Entry<String, Object> e : parentNode.allRowValues.entrySet()) {
                    String cleanKey = e.getKey().contains(".") ? e.getKey().split("\\.", 2)[1] : e.getKey();
                    if (cleanKey.equalsIgnoreCase(parentCol)) {
                        parentVal = e.getValue();
                        break;
                    }
                }
                if (parentVal == null) {
                    matchable = false;
                    break;
                }

                if (i > 0) where.append(" AND ");
                where.append(quoteColumnName(childCol)).append(" = ?");
                matchParams.add(parentVal);
            }

            if (!matchable || matchParams.isEmpty()) continue;

            String query = "SELECT * FROM " + quoteTableName(efk.childTable) + " WHERE " + where.toString();
            Map<String, ColumnDefinition> childColDefMap = ctx.getColDefs(efk.childTable);
            try (PreparedStatement pstmt = connection.prepareStatement(query)) {
                pstmt.setMaxRows(CascadeTraceContext.MAX_ROWS_PER_QUERY);
                for (int p = 0; p < matchParams.size(); p++) {
                    String fkCol = p < efk.childColumns.size() ? efk.childColumns.get(p) : null;
                    ColumnDefinition cd = fkCol != null ? childColDefMap.get(fkCol.toLowerCase()) : null;
                    bindTypedParameter(pstmt, p + 1, matchParams.get(p), cd);
                }
                try (ResultSet rs = pstmt.executeQuery()) {
                    ResultSetMetaData md = rs.getMetaData();
                    int colCount = md.getColumnCount();
                    List<String> childPks = ctx.getPks(efk.childTable);

                    while (rs.next() && visitedRows.size() < CascadeTraceContext.MAX_TOTAL_NODES) {
                        CascadeRowNode childNode = new CascadeRowNode();
                        childNode.tableName = efk.childTable;
                        childNode.depth = depth;
                        childNode.relationReason = "Referenced by " + efk.childTable + "(" + String.join(", ", efk.childColumns) + ") -> " + parentNode.tableName;

                        for (int c = 1; c <= colCount; c++) {
                            String colName = md.getColumnName(c);
                            Object colVal = rs.getObject(c);
                            childNode.allRowValues.put(colName, colVal);
                        }

                        if (!childPks.isEmpty()) {
                            for (String pk : childPks) {
                                for (Map.Entry<String, Object> entry : childNode.allRowValues.entrySet()) {
                                    if (entry.getKey().equalsIgnoreCase(pk)) {
                                        childNode.keyValues.put(pk, entry.getValue());
                                        break;
                                    }
                                }
                            }
                        }
                        if (childNode.keyValues.isEmpty()) {
                            childNode.keyValues.putAll(childNode.allRowValues);
                        }

                        String fingerprint = childNode.tableName + "::" + childNode.keyValues.toString();
                        if (!visitedRows.contains(fingerprint)) {
                            visitedRows.add(fingerprint);
                            parentNode.children.add(childNode);
                            // Recurse to find grandchildren
                            inspectChildDependencies(childNode, visitedRows, depth + 1, ctx);
                        }
                    }
                }
            } catch (Exception ex) {
                // If child query fails, skip gracefully
            }
        }
    }

    private void collectBottomUpNodes(CascadeRowNode node, List<CascadeRowNode> list, Set<String> collected) {
        for (CascadeRowNode child : node.children) {
            collectBottomUpNodes(child, list, collected);
        }
        String fingerprint = node.tableName + "::" + node.keyValues.toString();
        if (!collected.contains(fingerprint)) {
            collected.add(fingerprint);
            list.add(node);
        }
    }

    public void executeCascadePlan(CascadePlan plan) throws SQLException {
        if (connection == null) throw new SQLException("Not connected to a database.");
        boolean origAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            for (PreparedDelete pd : plan.executableDeletes) {
                try (PreparedStatement pstmt = connection.prepareStatement(pd.sql)) {
                    for (int i = 0; i < pd.params.size(); i++) {
                        pstmt.setObject(i + 1, pd.params.get(i));
                    }
                    pstmt.executeUpdate();
                }
            }
            connection.commit();
        } catch (SQLException ex) {
            connection.rollback();
            throw ex;
        } finally {
            try {
                connection.setAutoCommit(origAutoCommit);
            } catch (Exception e) {}
        }
    }

    public CascadeUpdatePlan buildCascadeUpdatePlan(String rootTable,
                                                    List<Map<String, Object>> targetRows,
                                                    Map<String, Object> fieldUpdates) {
        return buildCascadeUpdatePlan(rootTable, targetRows, fieldUpdates, null, null, null, true, null);
    }

    public CascadeUpdatePlan buildCascadeUpdatePlan(String rootTable,
                                                    List<Map<String, Object>> targetRows,
                                                    Map<String, Object> fieldUpdates,
                                                    Map<String, String> tableColumnOverrides,
                                                    Map<String, Object> tableValueOverrides,
                                                    Set<String> excludedTables) {
        return buildCascadeUpdatePlan(rootTable, targetRows, fieldUpdates, tableColumnOverrides, tableValueOverrides, excludedTables, true, null);
    }

    public CascadeUpdatePlan buildCascadeUpdatePlan(String rootTable,
                                                    List<Map<String, Object>> targetRows,
                                                    Map<String, Object> fieldUpdates,
                                                    Map<String, String> tableColumnOverrides,
                                                    Map<String, Object> tableValueOverrides,
                                                    Set<String> excludedTables,
                                                    boolean traceForeignKeys,
                                                    java.util.concurrent.atomic.AtomicBoolean cancelFlag) {
        CascadeUpdatePlan plan = new CascadeUpdatePlan();
        plan.rootTable = rootTable;
        if (connection == null || rootTable == null || targetRows == null || targetRows.isEmpty()
                || fieldUpdates == null || fieldUpdates.isEmpty()) {
            return plan;
        }

        CascadeTraceContext ctx = new CascadeTraceContext(cancelFlag);

        plan.rootTargetRows.addAll(targetRows);
        plan.fieldUpdates.putAll(fieldUpdates);

        // Detect if key cascade (updating PK)
        List<String> rootPks = ctx.getPks(rootTable);
        for (String pk : rootPks) {
            for (String updatedCol : fieldUpdates.keySet()) {
                if (pk.equalsIgnoreCase(updatedCol)) {
                    plan.isKeyCascade = true;
                    break;
                }
            }
            if (plan.isKeyCascade) break;
        }

        // Initialize root mapping (supports single or multiple column updates)
        String rootUpdateCol = fieldUpdates.keySet().iterator().next();
        Object rootNewVal = fieldUpdates.get(rootUpdateCol);
        List<String> rootCols = ctx.getCols(rootTable);
        CascadeUpdateTableMapping rootMapping = new CascadeUpdateTableMapping(
                rootTable,
                "🎯 Root Target Table",
                rootUpdateCol,
                rootNewVal,
                rootCols
        );
        rootMapping.columnUpdates.clear();
        rootMapping.columnUpdates.putAll(fieldUpdates);
        rootMapping.affectedRowCount = targetRows.size();
        plan.tableMappings.put(rootTable, rootMapping);

        Set<String> visitedRows = new HashSet<>();

        for (Map<String, Object> targetRow : targetRows) {
            if (ctx.isCancelled()) {
                plan.cancelled = true;
                break;
            }
            CascadeUpdateRowNode rootNode = new CascadeUpdateRowNode();
            rootNode.tableName = rootTable;
            rootNode.allRowValues.putAll(targetRow);
            rootNode.depth = 0;
            rootNode.relationReason = "🎯 Target root record";
            rootNode.updateColumn = rootUpdateCol;
            rootNode.oldValue = findRowValueIgnoreCase(targetRow, rootUpdateCol);
            rootNode.newValue = rootNewVal;
            for (Map.Entry<String, Object> fu : fieldUpdates.entrySet()) {
                rootNode.columnUpdates.put(fu.getKey(), fu.getValue());
                rootNode.oldValues.put(fu.getKey(), findRowValueIgnoreCase(targetRow, fu.getKey()));
            }

            if (!rootPks.isEmpty()) {
                for (String pk : rootPks) {
                    for (Map.Entry<String, Object> entry : targetRow.entrySet()) {
                        String clean = entry.getKey().contains(".") ? entry.getKey().split("\\.", 2)[1] : entry.getKey();
                        if (clean.equalsIgnoreCase(pk)) {
                            rootNode.keyValues.put(pk, entry.getValue());
                            break;
                        }
                    }
                }
            }
            if (rootNode.keyValues.isEmpty()) {
                rootNode.keyValues.putAll(targetRow);
            }

            String fingerprint = rootTable + "::" + rootNode.keyValues.toString();
            visitedRows.add(fingerprint);
            plan.rootNodes.add(rootNode);
            ctx.discoveredNodes++;

            // Trace downstream referencing child rows only (never fan out via parent lookup tables to unrelated siblings)
            if (traceForeignKeys) {
                inspectChildUpdateDependencies(rootNode, visitedRows, 1, plan, tableColumnOverrides, tableValueOverrides, excludedTables, ctx);
            }
        }

        regenerateCascadeUpdateScript(plan, ctx.colDefMapCache);
        return plan;
    }

    /**
     * Fast schema-only check: determines whether {@code tableName} or any downstream child table
     * (within {@link CascadeTraceContext#MAX_DEPTH}) contains at least one column matching {@code plan.fieldUpdates}.
     * Avoids executing expensive SELECT queries against giant audit/log/history tables that have no matching columns.
     */
    private boolean branchHasMatchingUpdate(String tableName,
                                            ExportedForeignKey incomingFk,
                                            int depth,
                                            CascadeUpdatePlan plan,
                                            Map<String, String> tableColumnOverrides,
                                            Map<String, Object> tableValueOverrides,
                                            Set<String> activePath,
                                            CascadeTraceContext ctx) {
        if (tableName == null || depth > CascadeTraceContext.MAX_DEPTH) return false;
        String lower = tableName.toLowerCase();
        String cacheKey = lower + "@" + (incomingFk != null && incomingFk.fkName != null ? incomingFk.fkName : "");
        Boolean cached = ctx.branchHasMatchCache.get(cacheKey);
        if (cached != null) return cached;

        if (!activePath.add(lower)) return false;
        try {
            List<String> cols = ctx.getCols(tableName);
            Map<String, Object> directMatches = resolveChildColumnUpdates(
                    tableName, cols, incomingFk, plan, tableColumnOverrides, tableValueOverrides);
            if (!directMatches.isEmpty()) {
                ctx.branchHasMatchCache.put(cacheKey, true);
                return true;
            }
            if (depth < CascadeTraceContext.MAX_DEPTH) {
                for (ExportedForeignKey childFk : ctx.getExportedFks(tableName)) {
                    if (ctx.isCancelled()) break;
                    if (branchHasMatchingUpdate(childFk.childTable, childFk, depth + 1, plan,
                            tableColumnOverrides, tableValueOverrides, activePath, ctx)) {
                        ctx.branchHasMatchCache.put(cacheKey, true);
                        return true;
                    }
                }
            }
            ctx.branchHasMatchCache.put(cacheKey, false);
            return false;
        } finally {
            activePath.remove(lower);
        }
    }

    private void inspectChildUpdateDependencies(CascadeUpdateRowNode parentNode,
                                                Set<String> visitedRows,
                                                int depth,
                                                CascadeUpdatePlan plan,
                                                Map<String, String> tableColumnOverrides,
                                                Map<String, Object> tableValueOverrides,
                                                Set<String> excludedTables,
                                                CascadeTraceContext ctx) {
        if (depth > CascadeTraceContext.MAX_DEPTH) return;
        if (ctx.isCancelled()) {
            plan.cancelled = true;
            return;
        }
        if (ctx.discoveredNodes >= CascadeTraceContext.MAX_TOTAL_NODES) {
            plan.truncated = true;
            plan.truncationReason = "Reached safety limit of " + CascadeTraceContext.MAX_TOTAL_NODES + " linked records.";
            return;
        }

        List<ExportedForeignKey> exportedFks = ctx.getExportedFks(parentNode.tableName);

        for (ExportedForeignKey efk : exportedFks) {
            if (ctx.isCancelled()) {
                plan.cancelled = true;
                return;
            }
            if (ctx.discoveredNodes >= CascadeTraceContext.MAX_TOTAL_NODES) {
                plan.truncated = true;
                plan.truncationReason = "Reached safety limit of " + CascadeTraceContext.MAX_TOTAL_NODES + " linked records.";
                return;
            }

            String childTable = efk.childTable;
            boolean isExcluded = (excludedTables != null && excludedTables.contains(childTable));

            // Schema-level pruning: skip querying tables whose entire FK branch has no matching columns to update
            if (!branchHasMatchingUpdate(childTable, efk, depth, plan, tableColumnOverrides, tableValueOverrides, new HashSet<>(), ctx)) {
                continue;
            }

            // Match parent values with parent columns
            List<Object> matchParams = new ArrayList<>();
            StringBuilder where = new StringBuilder();
            boolean matchable = true;

            for (int i = 0; i < efk.parentColumns.size(); i++) {
                String parentCol = efk.parentColumns.get(i);
                String childCol = efk.childColumns.get(i);

                Object parentVal = findRowValueIgnoreCase(parentNode.allRowValues, parentCol);
                if (parentVal == null) {
                    matchable = false;
                    break;
                }
                if (i > 0) where.append(" AND ");
                where.append(quoteColumnName(childCol)).append(" = ?");
                matchParams.add(parentVal);
            }

            if (!matchable || matchParams.isEmpty()) continue;

            String query = "SELECT * FROM " + quoteTableName(childTable) + " WHERE " + where.toString();
            Map<String, ColumnDefinition> childColDefMap = ctx.getColDefs(childTable);
            List<String> childPks = ctx.getPks(childTable);
            List<String> childColNames = ctx.getCols(childTable);

            // Determine target columns and new values for this child table (supports multi-column cascade)
            Map<String, Object> resolvedChildUpdates = resolveChildColumnUpdates(
                    childTable, childColNames, efk, plan, tableColumnOverrides, tableValueOverrides);
            String targetCol = resolvedChildUpdates.isEmpty() ? null : resolvedChildUpdates.keySet().iterator().next();
            Object childNewVal = targetCol != null ? resolvedChildUpdates.get(targetCol) : null;

            try (PreparedStatement pstmt = connection.prepareStatement(query)) {
                int remainingBudget = Math.max(1, CascadeTraceContext.MAX_TOTAL_NODES - ctx.discoveredNodes);
                pstmt.setMaxRows(Math.min(CascadeTraceContext.MAX_ROWS_PER_QUERY, remainingBudget));
                for (int p = 0; p < matchParams.size(); p++) {
                    String fkCol = p < efk.childColumns.size() ? efk.childColumns.get(p) : null;
                    ColumnDefinition cd = fkCol != null ? childColDefMap.get(fkCol.toLowerCase()) : null;
                    bindTypedParameter(pstmt, p + 1, matchParams.get(p), cd);
                }
                try (ResultSet rs = pstmt.executeQuery()) {
                    ResultSetMetaData md = rs.getMetaData();
                    int colCount = md.getColumnCount();
                    boolean foundAnyRow = false;

                    while (rs.next()) {
                        if (ctx.isCancelled()) {
                            plan.cancelled = true;
                            return;
                        }
                        if (ctx.discoveredNodes >= CascadeTraceContext.MAX_TOTAL_NODES) {
                            plan.truncated = true;
                            plan.truncationReason = "Reached safety limit of " + CascadeTraceContext.MAX_TOTAL_NODES + " linked records.";
                            return;
                        }

                        if (!foundAnyRow) {
                            foundAnyRow = true;
                            // Ensure table mapping exists only when at least one linked child row matches
                            CascadeUpdateTableMapping mapping = plan.tableMappings.computeIfAbsent(childTable, tbl -> {
                                String rel = "🔗 " + childTable + "(" + String.join(", ", efk.childColumns) + ") ➔ "
                                        + parentNode.tableName + "(" + String.join(", ", efk.parentColumns) + ")";
                                CascadeUpdateTableMapping m = new CascadeUpdateTableMapping(tbl, rel, targetCol, childNewVal, childColNames);
                                m.columnUpdates.clear();
                                m.columnUpdates.putAll(resolvedChildUpdates);
                                if (isExcluded) {
                                    m.isIncluded = false;
                                }
                                return m;
                            });
                            if (isExcluded) {
                                mapping.isIncluded = false;
                            }
                        }

                        CascadeUpdateRowNode childNode = new CascadeUpdateRowNode();
                        childNode.tableName = childTable;
                        childNode.depth = depth;
                        childNode.relationReason = "Referenced by " + childTable + "(" + String.join(", ", efk.childColumns) + ") ➔ " + parentNode.tableName;

                        for (int c = 1; c <= colCount; c++) {
                            String cName = md.getColumnName(c);
                            childNode.allRowValues.put(cName, rs.getObject(c));
                        }

                        // Extract primary keys for exact row targeting
                        if (!childPks.isEmpty()) {
                            for (String pk : childPks) {
                                for (Map.Entry<String, Object> e : childNode.allRowValues.entrySet()) {
                                    if (e.getKey().equalsIgnoreCase(pk)) {
                                        childNode.keyValues.put(pk, e.getValue());
                                        break;
                                    }
                                }
                            }
                        }
                        if (childNode.keyValues.isEmpty()) {
                            childNode.keyValues.putAll(childNode.allRowValues);
                        }

                        // Set update parameters for this node (single & multi-column)
                        if (!resolvedChildUpdates.isEmpty()) {
                            for (Map.Entry<String, Object> cu : resolvedChildUpdates.entrySet()) {
                                childNode.columnUpdates.put(cu.getKey(), cu.getValue());
                                childNode.oldValues.put(cu.getKey(), findRowValueIgnoreCase(childNode.allRowValues, cu.getKey()));
                            }
                            childNode.updateColumn = targetCol;
                            childNode.oldValue = findRowValueIgnoreCase(childNode.allRowValues, targetCol);
                            childNode.newValue = childNewVal;
                        }

                        String fingerprint = childTable + "::" + childNode.keyValues.toString();
                        if (!visitedRows.contains(fingerprint)) {
                            visitedRows.add(fingerprint);
                            parentNode.children.add(childNode);
                            ctx.discoveredNodes++;
                            inspectChildUpdateDependencies(childNode, visitedRows, depth + 1, plan, tableColumnOverrides, tableValueOverrides, excludedTables, ctx);
                        }
                    }
                }
            } catch (Exception ex) {
                // Skip gracefully if table query fails
            }
        }
    }

    private Map<String, Object> resolveChildColumnUpdates(String tableName,
                                                          List<String> tableCols,
                                                          ExportedForeignKey efk,
                                                          CascadeUpdatePlan plan,
                                                          Map<String, String> tableColumnOverrides,
                                                          Map<String, Object> tableValueOverrides) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        if (tableColumnOverrides != null && tableColumnOverrides.containsKey(tableName)) {
            String override = tableColumnOverrides.get(tableName);
            if ("__SKIP__".equalsIgnoreCase(override) || override == null || override.trim().isEmpty()) {
                return resolved;
            }
            Object val = resolveChildNewValue(tableName, override, plan, tableValueOverrides);
            resolved.put(override, val);
            return resolved;
        }

        for (Map.Entry<String, Object> fu : plan.fieldUpdates.entrySet()) {
            String rootCol = fu.getKey();
            Object rootVal = fu.getValue();
            String matchedCol = matchSingleChildColumn(rootCol, tableCols, efk, plan.isKeyCascade);
            if (matchedCol != null) {
                Object val = (tableValueOverrides != null && tableValueOverrides.containsKey(tableName) && resolved.isEmpty())
                        ? tableValueOverrides.get(tableName)
                        : rootVal;
                resolved.put(matchedCol, val);
            }
        }
        return resolved;
    }

    private String matchSingleChildColumn(String rootCol, List<String> tableCols, ExportedForeignKey efk, boolean isKeyCascade) {
        if (rootCol == null || tableCols == null) return null;

        // If key cascade and this root column is one of the FK parent columns, map to its corresponding child FK column
        if (isKeyCascade && efk != null && efk.parentColumns != null && efk.childColumns != null) {
            for (int i = 0; i < efk.parentColumns.size() && i < efk.childColumns.size(); i++) {
                if (rootCol.equalsIgnoreCase(efk.parentColumns.get(i))) {
                    return efk.childColumns.get(i);
                }
            }
        }

        // 1. Exact match (case-insensitive)
        for (String col : tableCols) {
            if (col.equalsIgnoreCase(rootCol)) {
                return col;
            }
        }

        // 2. Suffix match: e.g. customer_first_name, user_first_name, billing_first_name
        String rootLower = rootCol.toLowerCase();
        for (String col : tableCols) {
            String lower = col.toLowerCase();
            if (lower.endsWith("_" + rootLower) || lower.endsWith(rootLower)) {
                return col;
            }
        }

        return null;
    }

    private Object resolveChildNewValue(String tableName, String targetCol, CascadeUpdatePlan plan, Map<String, Object> tableValueOverrides) {
        if (tableValueOverrides != null && tableValueOverrides.containsKey(tableName)) {
            return tableValueOverrides.get(tableName);
        }
        if (targetCol == null) return null;
        if (plan.fieldUpdates.containsKey(targetCol)) {
            return plan.fieldUpdates.get(targetCol);
        }
        return !plan.fieldUpdates.isEmpty() ? plan.fieldUpdates.values().iterator().next() : null;
    }

    public void regenerateCascadeUpdateScript(CascadeUpdatePlan plan) {
        regenerateCascadeUpdateScript(plan, null);
    }

    private void regenerateCascadeUpdateScript(CascadeUpdatePlan plan,
                                               Map<String, Map<String, ColumnDefinition>> preloadedColDefs) {
        plan.executableUpdates.clear();
        plan.tableCounts.clear();

        List<CascadeUpdateRowNode> allNodes = new ArrayList<>();
        collectAllUpdateNodes(plan.rootNodes, allNodes);

        List<CascadeUpdateRowNode> activeNodes = new ArrayList<>();
        for (CascadeUpdateTableMapping m : plan.tableMappings.values()) {
            m.affectedRowCount = 0;
        }
        for (CascadeUpdateRowNode node : allNodes) {
            CascadeUpdateTableMapping mapping = plan.tableMappings.get(node.tableName);
            Map<String, Object> effectiveUpdates = new LinkedHashMap<>();
            if (mapping != null && mapping.isIncluded) {
                if (mapping.columnUpdates != null && !mapping.columnUpdates.isEmpty()) {
                    for (Map.Entry<String, Object> cu : mapping.columnUpdates.entrySet()) {
                        if (cu.getKey() != null && !cu.getKey().trim().isEmpty()) {
                            effectiveUpdates.put(cu.getKey().trim(), cu.getValue());
                        }
                    }
                } else if (mapping.targetColumn != null && !mapping.targetColumn.trim().isEmpty()) {
                    effectiveUpdates.put(mapping.targetColumn.trim(), mapping.newValue);
                }
            }

            if (!effectiveUpdates.isEmpty()) {
                node.columnUpdates.clear();
                node.columnUpdates.putAll(effectiveUpdates);
                node.oldValues.clear();
                for (String colKey : effectiveUpdates.keySet()) {
                    node.oldValues.put(colKey, findRowValueIgnoreCase(node.allRowValues, colKey));
                }
                String firstCol = effectiveUpdates.keySet().iterator().next();
                node.updateColumn = firstCol;
                node.newValue = effectiveUpdates.get(firstCol);
                node.oldValue = node.oldValues.get(firstCol);
                node.isIncluded = true;
                activeNodes.add(node);
                int updatedCount = plan.tableCounts.getOrDefault(node.tableName, 0) + 1;
                plan.tableCounts.put(node.tableName, updatedCount);
                mapping.affectedRowCount = updatedCount;
            } else {
                node.columnUpdates.clear();
                node.oldValues.clear();
                node.updateColumn = null;
                node.isIncluded = false;
            }
        }

        plan.totalRows = activeNodes.size();

        StringBuilder script = new StringBuilder();
        script.append("-- ==========================================================\n");
        script.append("-- SchemaSync Safe Multi-Table Cascade Update Transaction Script\n");
        script.append("-- Generated: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date())).append("\n");
        script.append("-- Total Records Affected: ").append(plan.totalRows).append(" across ").append(plan.tableCounts.size()).append(" table(s)\n");
        script.append("-- Root Target Table: ").append(plan.rootTable).append("\n");
        script.append("-- Cascade Mode: ").append(plan.isKeyCascade ? "Primary Key / Foreign Key Reference Cascade" : "Multi-Table Linked Attribute Cascade").append("\n");
        script.append("-- ==========================================================\n\n");

        if (isPostgres()) {
            script.append("BEGIN TRANSACTION;\n");
            script.append("SET CONSTRAINTS ALL DEFERRED;\n\n");
        } else if (isMySQL()) {
            script.append("START TRANSACTION;\n");
            script.append("SET FOREIGN_KEY_CHECKS = 0;\n\n");
        } else if (isSQLite()) {
            script.append("PRAGMA foreign_keys = OFF;\n");
            script.append("BEGIN TRANSACTION;\n\n");
        } else if (isH2()) {
            script.append("SET REFERENTIAL_INTEGRITY FALSE;\n\n");
        } else {
            script.append("BEGIN TRANSACTION;\n\n");
        }

        Map<String, Map<String, ColumnDefinition>> tableColDefsCache = preloadedColDefs != null
                ? preloadedColDefs
                : new HashMap<>();

        int step = 1;
        for (CascadeUpdateRowNode node : activeNodes) {
            Map<String, ColumnDefinition> colDefMap = tableColDefsCache.computeIfAbsent(
                    node.tableName.toLowerCase(), k -> getColumnDefinitionMap(node.tableName));

            StringBuilder sql = new StringBuilder("UPDATE ").append(quoteTableName(node.tableName)).append(" SET ");
            StringBuilder preview = new StringBuilder("UPDATE ").append(quoteTableName(node.tableName)).append(" SET ");
            List<Object> params = new ArrayList<>();
            List<ColumnDefinition> paramColDefs = new ArrayList<>();
            StringBuilder stepDesc = new StringBuilder();

            Map<String, Object> updatesToApply = !node.columnUpdates.isEmpty()
                    ? node.columnUpdates
                    : Collections.singletonMap(node.updateColumn, node.newValue);

            Object primaryTypedVal = null;
            boolean firstSet = true;
            for (Map.Entry<String, Object> setEntry : updatesToApply.entrySet()) {
                String colName = setEntry.getKey();
                ColumnDefinition updateColDef = colName != null ? colDefMap.get(colName.toLowerCase()) : null;
                Object typedNewVal = coerceValueForColumn(setEntry.getValue(), updateColDef);
                if (firstSet) {
                    primaryTypedVal = typedNewVal;
                } else {
                    sql.append(", ");
                    preview.append(", ");
                    stepDesc.append(", ");
                }
                firstSet = false;

                sql.append(quoteColumnName(colName)).append(" = ?");
                preview.append(quoteColumnName(colName)).append(" = ");
                appendFormattedSqlLiteral(preview, typedNewVal);
                params.add(typedNewVal);
                paramColDefs.add(updateColDef);

                Object oldV = node.oldValues.containsKey(colName) ? node.oldValues.get(colName) : node.oldValue;
                stepDesc.append(colName).append(" ('").append(oldV != null ? oldV : "<NULL>")
                        .append("' ➔ '").append(typedNewVal != null ? typedNewVal : "<NULL>").append("')");
            }

            sql.append(" WHERE ");
            preview.append(" WHERE ");

            boolean first = true;
            for (Map.Entry<String, Object> entry : node.keyValues.entrySet()) {
                if (!first) {
                    sql.append(" AND ");
                    preview.append(" AND ");
                }
                first = false;
                sql.append(quoteColumnName(entry.getKey()));
                preview.append(quoteColumnName(entry.getKey()));

                ColumnDefinition keyColDef = colDefMap.get(entry.getKey().toLowerCase());
                Object val = coerceValueForColumn(entry.getValue(), keyColDef);
                if (val == null) {
                    sql.append(" IS NULL");
                    preview.append(" IS NULL");
                } else {
                    sql.append(" = ?");
                    params.add(val);
                    paramColDefs.add(keyColDef);
                    preview.append(" = ");
                    appendFormattedSqlLiteral(preview, val);
                }
            }
            sql.append(";");
            preview.append(";");

            script.append("-- Step ").append(step++).append(": [").append(node.tableName).append("] ")
                  .append(stepDesc).append("\n");
            script.append("-- ").append(node.relationReason).append("\n");
            script.append(preview.toString()).append("\n\n");

            plan.executableUpdates.add(new PreparedUpdate(
                    node.tableName,
                    sql.toString().replace(";", ""),
                    params,
                    paramColDefs,
                    preview.toString(),
                    node.updateColumn,
                    node.oldValue,
                    primaryTypedVal,
                    node.relationReason
            ));
        }

        if (isMySQL()) {
            script.append("SET FOREIGN_KEY_CHECKS = 1;\n");
        } else if (isSQLite()) {
            script.append("PRAGMA foreign_keys = ON;\n");
        } else if (isH2()) {
            script.append("SET REFERENTIAL_INTEGRITY TRUE;\n");
        }

        script.append("COMMIT;\n");
        plan.fullScript = script.toString();
    }

    private void collectAllUpdateNodes(List<CascadeUpdateRowNode> nodes, List<CascadeUpdateRowNode> out) {
        for (CascadeUpdateRowNode node : nodes) {
            out.add(node);
            collectAllUpdateNodes(node.children, out);
        }
    }

    private void appendFormattedSqlLiteral(StringBuilder sb, Object val) {
        if (val == null) {
            sb.append("NULL");
        } else if (val instanceof Number || val instanceof Boolean) {
            sb.append(val);
        } else {
            sb.append("'").append(val.toString().replace("'", "''")).append("'");
        }
    }

    public void executeCascadeUpdatePlan(CascadeUpdatePlan plan) throws SQLException {
        executeCascadeUpdatePlan(plan, false);
    }

    public void executeCascadeUpdatePlan(CascadeUpdatePlan plan, boolean bypassForeignKeys) throws SQLException {
        if (connection == null) throw new SQLException("Not connected to a database.");
        boolean origAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);

        Statement stmt = null;
        boolean fkChecksDisabled = false;
        int totalUpdated = 0;
        try {
            stmt = connection.createStatement();
            if (isPostgres()) {
                try { stmt.execute("SET CONSTRAINTS ALL DEFERRED;"); } catch (Exception ignored) {}
                if (bypassForeignKeys) {
                    stmt.execute("SET LOCAL session_replication_role = 'replica';");
                    fkChecksDisabled = true;
                }
            } else if (bypassForeignKeys) {
                if (isMySQL()) {
                    stmt.execute("SET FOREIGN_KEY_CHECKS = 0;");
                    fkChecksDisabled = true;
                } else if (isSQLite()) {
                    stmt.execute("PRAGMA foreign_keys = OFF;");
                    fkChecksDisabled = true;
                } else if (isH2()) {
                    stmt.execute("SET REFERENTIAL_INTEGRITY FALSE;");
                    fkChecksDisabled = true;
                }
            }

            for (PreparedUpdate pu : plan.executableUpdates) {
                try (PreparedStatement pstmt = connection.prepareStatement(pu.sql)) {
                    for (int i = 0; i < pu.params.size(); i++) {
                        ColumnDefinition colDef = (pu.paramColumnDefs != null && i < pu.paramColumnDefs.size())
                                ? pu.paramColumnDefs.get(i) : null;
                        bindTypedParameter(pstmt, i + 1, pu.params.get(i), colDef);
                    }
                    int count = pstmt.executeUpdate();
                    totalUpdated += count;
                }
            }

            connection.commit();
            com.dbtool.util.AppUsageTracker.recordRowsMutated(Math.max(1, totalUpdated));
        } catch (SQLException ex) {
            try {
                connection.rollback();
            } catch (Exception ignored) {}
            throw ex;
        } finally {
            if (fkChecksDisabled && stmt != null) {
                try {
                    if (isMySQL()) {
                        stmt.execute("SET FOREIGN_KEY_CHECKS = 1;");
                    } else if (isSQLite()) {
                        stmt.execute("PRAGMA foreign_keys = ON;");
                    } else if (isH2()) {
                        stmt.execute("SET REFERENTIAL_INTEGRITY TRUE;");
                    }
                } catch (Exception ignored) {}
            }
            if (stmt != null) {
                try { stmt.close(); } catch (Exception ignored) {}
            }
            try {
                connection.setAutoCommit(origAutoCommit);
            } catch (Exception ignored) {}
        }
    }

    private static Object findRowValueIgnoreCase(Map<String, Object> rowValues, String colName) {
        if (rowValues == null || colName == null) return null;
        if (rowValues.containsKey(colName)) return rowValues.get(colName);
        for (Map.Entry<String, Object> e : rowValues.entrySet()) {
            String key = e.getKey();
            if (key == null) continue;
            String clean = key.contains(".") ? key.split("\\.", 2)[1] : key;
            if (clean.equalsIgnoreCase(colName)) {
                return e.getValue();
            }
        }
        return null;
    }

    private Map<String, ColumnDefinition> getColumnDefinitionMap(String tableName) {
        Map<String, ColumnDefinition> map = new HashMap<>();
        if (tableName == null) return map;
        try {
            List<ColumnDefinition> defs = getDetailedColumns(tableName);
            for (ColumnDefinition cd : defs) {
                if (cd != null && cd.name != null) {
                    map.put(cd.name.toLowerCase(), cd);
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    /**
     * Converts a raw UI/table value (typically a String from a JTextField) into the exact Java/JDBC type
     * expected by the target database column so strict-typed engines like PostgreSQL never reject updates
     * with "column is of type integer/boolean/date/numeric/uuid but expression is of type character varying".
     */
    public static Object coerceValueForColumn(Object value, ColumnDefinition colDef) {
        if (value == null) return null;
        if (colDef == null) return value;

        String typeName = colDef.typeName != null ? colDef.typeName.toLowerCase().trim() : "";
        int sqlType = colDef.dataType;

        if (value instanceof String) {
            String raw = (String) value;
            String trimmed = raw.trim();
            if (trimmed.equalsIgnoreCase("<NULL>")) return null;

            boolean isTextType = sqlType == Types.VARCHAR || sqlType == Types.CHAR || sqlType == Types.LONGVARCHAR
                    || sqlType == Types.NVARCHAR || sqlType == Types.NCHAR || sqlType == Types.CLOB
                    || typeName.contains("char") || typeName.contains("text") || typeName.equals("citext");
            if (isTextType) {
                return raw;
            }

            // Empty string on non-text column -> NULL
            if (trimmed.isEmpty() || trimmed.equalsIgnoreCase("null")) {
                return null;
            }

            try {
                // Integer / SmallInt / TinyInt
                if (sqlType == Types.INTEGER || sqlType == Types.SMALLINT || sqlType == Types.TINYINT
                        || typeName.equals("int") || typeName.equals("int2") || typeName.equals("int4")
                        || typeName.equals("integer") || typeName.equals("smallint") || typeName.equals("tinyint")
                        || typeName.equals("serial") || typeName.equals("smallserial")) {
                    long parsed = Long.parseLong(trimmed);
                    if (parsed >= Integer.MIN_VALUE && parsed <= Integer.MAX_VALUE) {
                        return (int) parsed;
                    }
                    return parsed;
                }
                // BigInt
                if (sqlType == Types.BIGINT || typeName.equals("int8") || typeName.equals("bigint") || typeName.equals("bigserial")) {
                    return Long.parseLong(trimmed);
                }
                // Numeric / Decimal / Money
                if (sqlType == Types.NUMERIC || sqlType == Types.DECIMAL
                        || typeName.contains("numeric") || typeName.contains("decimal") || typeName.equals("money")) {
                    return new java.math.BigDecimal(trimmed);
                }
                // Float / Double / Real
                if (sqlType == Types.DOUBLE || sqlType == Types.FLOAT || sqlType == Types.REAL
                        || typeName.contains("float") || typeName.contains("double") || typeName.equals("real")) {
                    return Double.parseDouble(trimmed);
                }
                // Boolean
                if (sqlType == Types.BOOLEAN || sqlType == Types.BIT || typeName.startsWith("bool")) {
                    if (trimmed.equalsIgnoreCase("true") || trimmed.equals("1") || trimmed.equalsIgnoreCase("t") || trimmed.equalsIgnoreCase("yes")) {
                        return Boolean.TRUE;
                    }
                    if (trimmed.equalsIgnoreCase("false") || trimmed.equals("0") || trimmed.equalsIgnoreCase("f") || trimmed.equalsIgnoreCase("no")) {
                        return Boolean.FALSE;
                    }
                }
                // Date
                if (sqlType == Types.DATE || typeName.equals("date")) {
                    String datePart = trimmed.length() >= 10 ? trimmed.substring(0, 10) : trimmed;
                    return java.sql.Date.valueOf(datePart);
                }
                // Time
                if (sqlType == Types.TIME || typeName.equals("time")) {
                    return java.sql.Time.valueOf(trimmed);
                }
                // Timestamp
                if (sqlType == Types.TIMESTAMP || sqlType == Types.TIMESTAMP_WITH_TIMEZONE || typeName.startsWith("timestamp")) {
                    String normalized = trimmed.replace('T', ' ');
                    if (normalized.endsWith("Z")) normalized = normalized.substring(0, normalized.length() - 1);
                    if (normalized.length() == 10) normalized += " 00:00:00";
                    else if (normalized.length() == 16) normalized += ":00";
                    return java.sql.Timestamp.valueOf(normalized);
                }
                // UUID
                if (typeName.equals("uuid")) {
                    return java.util.UUID.fromString(trimmed);
                }
            } catch (Exception ignored) {
                // Fall back to original string if parsing fails so DB returns a clear diagnostic error
            }
        }
        return value;
    }

    /**
     * Binds a parameter onto a PreparedStatement with full JDBC type awareness for PostgreSQL & all supported RDBMS.
     */
    public void bindTypedParameter(PreparedStatement pstmt, int paramIdx, Object value, ColumnDefinition colDef) throws SQLException {
        Object coerced = coerceValueForColumn(value, colDef);
        if (coerced == null) {
            int sqlType = (colDef != null && colDef.dataType != 0) ? colDef.dataType : Types.NULL;
            pstmt.setNull(paramIdx, sqlType);
            return;
        }
        if (coerced instanceof Integer) {
            pstmt.setInt(paramIdx, (Integer) coerced);
        } else if (coerced instanceof Long) {
            pstmt.setLong(paramIdx, (Long) coerced);
        } else if (coerced instanceof Short) {
            pstmt.setShort(paramIdx, (Short) coerced);
        } else if (coerced instanceof java.math.BigDecimal) {
            pstmt.setBigDecimal(paramIdx, (java.math.BigDecimal) coerced);
        } else if (coerced instanceof Double) {
            pstmt.setDouble(paramIdx, (Double) coerced);
        } else if (coerced instanceof Float) {
            pstmt.setFloat(paramIdx, (Float) coerced);
        } else if (coerced instanceof Boolean) {
            pstmt.setBoolean(paramIdx, (Boolean) coerced);
        } else if (coerced instanceof java.sql.Date) {
            pstmt.setDate(paramIdx, (java.sql.Date) coerced);
        } else if (coerced instanceof java.sql.Time) {
            pstmt.setTime(paramIdx, (java.sql.Time) coerced);
        } else if (coerced instanceof java.sql.Timestamp) {
            pstmt.setTimestamp(paramIdx, (java.sql.Timestamp) coerced);
        } else if (coerced instanceof String && colDef != null && isPostgres()) {
            String tn = colDef.typeName != null ? colDef.typeName.toLowerCase() : "";
            if (tn.equals("json") || tn.equals("jsonb") || tn.equals("uuid") || tn.equals("inet") || tn.equals("cidr")
                    || colDef.dataType == Types.OTHER) {
                pstmt.setObject(paramIdx, coerced, Types.OTHER);
                return;
            }
            pstmt.setString(paramIdx, (String) coerced);
        } else {
            pstmt.setObject(paramIdx, coerced);
        }
    }

    /**
     * Checks whether a column in the given table has a date or timestamp type.
     */
    public boolean isDateColumn(String tableName, String columnName) {
        if (tableName == null || columnName == null || connection == null) return false;
        Map<String, ColumnDefinition> defs = getColumnDefinitionMap(tableName);
        ColumnDefinition cd = defs.get(columnName.toLowerCase());
        return cd != null && isDateType(cd.dataType, cd.typeName);
    }

    /**
     * Returns true when the JDBC SQL type or database type name represents a date/timestamp value.
     */
    public static boolean isDateType(int sqlType, String typeName) {
        if (sqlType == Types.DATE || sqlType == Types.TIMESTAMP || sqlType == Types.TIMESTAMP_WITH_TIMEZONE) {
            return true;
        }
        if (typeName != null) {
            String tn = typeName.toLowerCase(java.util.Locale.ROOT).trim();
            return tn.contains("date") || tn.contains("timestamp");
        }
        return false;
    }
}

