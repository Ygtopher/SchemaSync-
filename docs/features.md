# SchemaSync Comprehensive Feature Guide

**Version:** 2.4.24  
**Author:** NSENGIYUMVA Christophe  
*Copyright © 2026 NSENGIYUMVA Christophe. All rights reserved.*

---

## 0. Multi-Connection Database Workspaces & Detachable Floating Windows (`SessionManager`, `SessionTabBar`, `Main`)
The premier multi-session workflow system enabling concurrent database administration across isolated environments:
* **Concurrent Database Sessions (`SessionManager`, `DatabaseSession`):**
  * Connect to multiple databases (PostgreSQL, MySQL, SQLite, MS Access, H2) simultaneously in a single application process.
  * Complete state isolation: each session encapsulates an independent `DatabaseManager`, HikariCP connection pool, catalog metadata cache, and query history.
  * Instant session switching: seamlessly switch between databases via the session tab bar with zero delay or connection drops.
* **Modern Horizontal Session Tab Bar (`SessionTabBar`):**
  * Positioned directly below the top header for instant visibility and workspace access.
  * Engine-specific brand logos and real-time status dots (`🟢 Connected`, `⚪ Disconnected`).
  * Per-tab actions: 1-click `↗ Detach` into an independent window, and `✕ Close` session with graceful connection teardown.
  * Primary `+ Connect` action button to establish new concurrent database connections.
* **Detachable Floating Database Workspaces (`Main`):**
  * Tear off any active database session into a standalone top-level window for multi-monitor desktop environments.
  * Dual-mode architecture: detached frames operate as full-featured IDE workbenches with independent tabs, menus, and query scopes.
  * Prominent `[ ↗ Detached ]` status badge and active connection coordinates displayed in the header.
  * 1-Click Re-attach: `[ ↙ Re-attach to Main ]` returns the workspace tab to the primary coordinator window seamlessly.
  * Full lifecycle safety: closing a detached window cleanly returns the session to the main window or disconnects without data loss.

---

## 0.1 PostgreSQL & MySQL Database Auto-Discovery & Zero-Name Instant Connect (`DatabasePickerDialog`, `ConnectionUtil`)
Streamlined connection workflow eliminating the need to guess or memorize database names:
* **Server-Wide Catalog Auto-Discovery:** Connect using only Host, Port, Username, and Password. Automatically queries the server system catalog (`pg_database` with `has_database_privilege(current_user, datname, 'CONNECT')` on PostgreSQL, or `SHOW DATABASES;` on MySQL).
* **Searchable Database Picker Dialog (`DatabasePickerDialog`):** Interactive modal dialog with real-time text filtering, vector engine icons, maintenance database badges (`postgres (maintenance)`), and active selection markers (`★ current`).
* **Instant Double-Click & Keyboard Triggers:** Press Enter or double-click any discovered database to select and connect.
* **Seamless Connection Profile Integration (`ConnectionManagerDialog`):** Editable combobox with `[ ↻ Fetch DBs ]` action button and placeholder `(Optional) Leave blank to pick from all databases`. Leaving database name blank automatically discovers databases upon clicking **Connect**.

---

## 0.2 Zero-Freeze Query Execution, High-Throughput Asynchronous Architecture & Interactive Query Cancellation (`SqlEditorPanel`, `StatementCancellationMonitor`)
High-performance responsiveness enhancements eliminating UI freezes, unresponsiveness, and lockups:
* **Interactive Query Cancellation:** Red **"⏹ Cancel"** button beside the status progress bar allowing instant abort of running queries via JDBC statement cancellation (`stmt.cancel()`).
* **Execution State Locks:** Disables Run, Run All, and Explain buttons during query execution to prevent duplicate queries on busy connections.
* **Asynchronous Persistence & In-Memory Caching:** All query history and application usage files (`query_history.txt`, `query_history_meta.json`, `app_usage_stats.json`) are cached in memory and serialized asynchronously on background daemon executors.
* **Visibility-Guarded Dashboard Metrics:** Eliminates hidden background table scans (`SELECT COUNT(*)`) by updating metrics only when the Dashboard tab is visible (`isShowing()`) via high-speed catalog views (`pg_class`, `information_schema.tables`).
* **Embedded Database Lock Prevention:** Pinned sessions in SQLite and MS Access reuse the active pooled connection to eliminate `SQLITE_BUSY` file contention.
* **Result Set Protection:** Result sets capped at 5,000 rows by default (`stmt.setMaxRows(5000)`) to protect UI memory and table rendering.

---

## 1. Executive Telemetry, Live Health & Application Usage Dashboard (`🏠 Dashboard`)
The primary overview panel providing real-time infrastructure intelligence and persistent application usage analytics across **12 Telemetry Cards** and a **Categorized Usage Breakdown Table** (available both offline and when connected to a database):
* **Application Usage & Activity Statistics (`AppUsageTracker`):**
  * **🚀 Sessions & Activity Streak:** Tracks total application launches, live current-session uptime, cumulative usage time, active usage days, and consecutive-day streak (`🔥 Xd`).
  * **📈 Query Volume & Daily Trend:** Tracks all-time and session SQL queries, daily volume (`Today`, `Yesterday`, `Last 7 Days`), and query success vs. error rates (`%`).
  * **⏱️ Latency Percentiles, Slow Queries & Row Volume:** Tracks average, median (`P50`), 95th-percentile (`P95`), and peak (`Max`) query latencies (`ms`), slow query counts (`> 500 ms` & `> 1s` with slowest query tooltip), and cumulative **Rows Read vs. Rows Mutated**.
  * **📊 SQL Workload & Hot Tables:** Automatic statement classification (`SELECT / DQL`, `DML`, `DDL`, `EXPLAIN`) plus automatic SQL table extraction to rank the **🔥 Most Queried Tables**.
  * **🛡️ Safety & Linter Governance:** Tracks unfiltered destructive `UPDATE`/`DELETE` queries intercepted or previewed via Dry-Run, static SQL linter issues detected & auto-fixes applied, PII rows masked in Data Masking Studio, and Schema Drift snapshots/migrations generated.
  * **🔄 Data Movement & CodeGen:** Tracks DB connections opened, exports performed, CSV/Excel rows imported, synthetic mock rows generated, Dual DB comparisons run, and ORM entity models generated.
  * **🗄️ Deep Schema Quality & Column Type Distribution:** Tracks Populated vs. Empty tables, Missing Primary Keys, Orphan/Isolated tables, In-Memory Metadata Cache counts (`Tables | Columns | FKs`), Live JVM Heap RAM (`Used / Max MB` with 1-click **⚡ Optimize Memory (GC)**), and Column Data-Type Distribution (`Text/VARCHAR`, `Numeric`, `Date/Time`, `Boolean`, `JSON/Binary`).
  * **🔖 Workbench & Library Stats:** Live counts of Saved Queries, Query History entries (`⭐ Pinned`), Most Used Workbench Tool, Most Used DB Engine, an interactive **Category Filter** (`All Categories`, `🛠️ Workbench Tools`, `🔥 Hot Queried Tables`, `⚡ SQL Workload`, `📅 Daily Activity (7d)`, `🛡️ Safety & Data Movement`, `🗄️ DB Engines & Column Types`), and a 1-click **🧹 Reset Usage Stats** button.
* **Engine & Connection Telemetry:** Displays connected RDBMS type, host, port, active database catalog, authenticated user, and real-time millisecond ping latency.
* **Proportional Table Storage Meters:** Visual bars illustrating table sizes and disk allocation for the Top 10 largest tables.
* **Catalog Inventory Metrics:** Total count of user tables, foreign keys, secondary indexes, and total rows across the entire database.
* **1-Click Executive Launchpad:** Instant shortcut buttons to the Index Advisor, ER Diagram, Schema Drift Studio, Data Masking, Credential Vault, and Mock Data Generator.

---

## 2. Multi-Tab Browse & Search Studio (`Browse & Search`)
A high-productivity data exploration workbench featuring:
* **Multi-Tab Workspace (`MultiTabContainer`):** Open multiple tables simultaneously in independent sub-tabs.
* **Deduplicated Column Checkbox Selector:** Select specific columns to view via an interactive checkbox dialog without loading redundant column headers or building duplicate `SELECT` clauses.
* **Dynamic WHERE Filter Builder:** Add multiple filter rows with operators (`=`, `!=`, `>`, `<`, `LIKE`, `ILIKE`, `IN`, `IS NULL`, `BETWEEN`).
* **Advanced SQL Clauses:**
  * **ORDER BY:** Multiple columns with ASC/DESC direction.
  * **GROUP BY & HAVING:** Real-time aggregation clauses (`COUNT`, `SUM`, `AVG`, `MIN`, `MAX`).
  * **WINDOW FUNCTIONS:** `ROW_NUMBER()`, `RANK()`, `DENSE_RANK()` over custom partitions.
  * **Concurrency Locking:** Add `FOR UPDATE`, `FOR UPDATE SKIP LOCKED`, or `FOR SHARE` clauses.
  * **Table Sampling:** Inspect large tables using `TABLESAMPLE BERNOULLI` or `SYSTEM` percentages.
* **Inline Table Editing:** Double-click any cell to edit data directly with automatic `UPDATE ... WHERE pk = ?` execution.
* **Safe Row Re-Insertion (`Copy Row as SQL INSERT`):** Right-click any selected row to copy clean SQL `INSERT` statements with primary key / identity / auto-increment columns automatically excluded, preventing duplicate key violations when duplicating records or transferring test data. Also provides a dedicated option to include primary keys if needed.

---

## 3. Visual Join Builder & Bidirectional SQL Parser (`Visual Join Builder`)
Construct complex relational queries visually without typing raw SQL:
* **Base Table & Dynamic Joins:** Select an initial table, then add multiple joined tables with `INNER JOIN`, `LEFT JOIN`, `RIGHT JOIN`, `FULL OUTER JOIN`, or `CROSS JOIN`.
* **Smart Auto-Discovered Join Conditions:** SchemaSync automatically inspects foreign key relationships and pre-fills `ON` clauses (`users.id = orders.user_id`).
* **Bidirectional JSqlParser Engine:** 
  * As you build the visual tree, valid SQL updates in real-time.
  * Click **"Load from SQL"** to paste any raw `SELECT ... JOIN` query, and SchemaSync parses it back into visual dropdowns and condition rows.
* **Exporting:** 1-click **"Copy SQL"** or run immediately with results rendered in a virtualized JTable.

---

## 4. Interactive ER Diagram & Architecture Visualizer (`ER Diagram`)
A high-performance visual schema design and relationship canvas:
* **Interactive Canvas:** Zoom, pan, and drag table cards rendered with `JGraphX`.
* **Rich Table Cards:** Visual display of column names, data types, `[PK]` badges, `[FK]` indicators, and referenced target tables.
* **Automatic Layout Algorithms:** Toggle between **Hierarchical Tree**, **Organic / Force-Directed**, or **Circular** layouts.
* **Export Options:**
  * **High-Resolution PNG:** Export the entire diagram canvas to high-DPI image files.
  * **Mermaid.js Markdown:** Generate standard Mermaid `erDiagram` syntax for GitHub READMEs and team documentation.

---

## 5. Schema Drift & Migration Studio (`📐 Schema Drift`)
Safely track and automate database schema evolution across environments:
* **Portable Snapshots (`.schema.json`):** Save complete structural definitions of your database schema.
* **Live Drift Comparison:** Compare the current live database against a saved snapshot or compare two distinct databases to detect added, modified, or dropped tables, columns, constraints, and indexes.
* **Reversible Migration Generation:**
  * **UP Script (Forward Migration):** Generates atomic `CREATE TABLE`, `ALTER TABLE ADD COLUMN`, `ADD CONSTRAINT` scripts.
  * **DOWN Script (Rollback):** Generates the exact inverse statements (`DROP TABLE`, `ALTER TABLE DROP COLUMN`) to undo changes cleanly.
* **Dry-Run Validation:** Execute the generated migration inside an isolated transaction that tests every DDL statement against live data before issuing an automatic rollback, verifying validity without modifying production schemas.

---

## 6. Database Performance & Index Advisor (`⚡ Index Advisor`)
Proactively optimizes database query performance and storage efficiency:
* **🔴 Unindexed Foreign Keys:** Scans for foreign keys lacking a corresponding secondary index, preventing full-table sequential scans during multi-table `JOIN` operations and eliminating row locks during parent table deletions.
* **🟡 Redundant Composite Indexes:** Identifies secondary indexes that are left-prefix duplicates of existing composite indexes, saving disk storage and buffer pool memory.
* **🟣 Missing Primary Keys:** Identifies tables lacking primary keys that risk duplicate rows and replication failures.
* **🔵 High-Cardinality Search Candidates:** Recommends indexing candidate search columns frequently targeted in `WHERE` clauses.
* **1-Click Execution & DDL Export:** Review generated `CREATE INDEX CONCURRENTLY` or standard index scripts and execute them with a single click.

---

## 7. Sensitive Data Masking & Anonymization Studio (`🔒 Data Masking`)
GDPR and HIPAA-compliant data sanitization workbench:
* **Smart PII Detection:** Automatically detects Personally Identifiable Information based on column names and sample data patterns (Emails, Phone Numbers, Social Security Numbers, Real Names, Credit Card Numbers, Salaries).
* **Configurable Masking Strategies:**
  * **Email Masking:** `j***e@domain.com`
  * **Phone Masking:** `***-***-1234`
  * **Credit Card Masking:** `****-****-****-5678`
  * **Full Redaction:** `[CONFIDENTIAL]`
  * **Synthetic Pseudonymization:** Replaces real names with realistic fictional identities.
* **Dual-Grid Live Preview:** Side-by-side comparison of original raw data versus masked output.
* **Sanitized Export:** Export masked datasets to CSV, Excel (`.xlsx`), or sanitized SQL `INSERT` statements for developer environments.

---

## 8. Enterprise AES-256-GCM Encrypted Credential Vault (`🛡️ Vault`)
* **Military-Grade Encryption:** Protects stored database connection credentials using **AES-256 in Galois/Counter Mode (GCM)** with **PBKDF2-HMAC-SHA256** key derivation (100,000 rounds).
* **Zero-Knowledge Master Password:** Cryptographic keys are derived on-the-fly and never written to disk in plain text.
* **Auto-Lock Timeout:** Automatically locks the in-memory vault after periods of user inactivity.
* **Encrypted Team Export:** Export and import encrypted `.schemasync.vault` bundles with password protection for secure developer onboarding.

---

## 9. Query Profiler & Latency Bottleneck Analyzer (`⏱️ Profiler`)
* **Real-Time Latency Tracking:** Logs execution durations down to the millisecond.
* **Color-Coded Bottleneck Alerts:**
  * Green: `< 100 ms` (Fast)
  * Yellow: `100 ms – 500 ms` (Warning)
  * Red: `> 500 ms` (Critical bottleneck)
* **1-Click EXPLAIN & EXPLAIN ANALYZE:** Automatically generates execution plans detailing sequential scans, index scans, hash joins, and cost distributions.

---

## 10. Instant ORM & Entity Code Generator
Select any table to generate production-ready backend code:
* **Spring Boot JPA (`@Entity`):** Complete Java class with `@Id`, `@GeneratedValue`, `@Column`, getters, and setters.
* **Java Records (Java 17/21):** Immutable modern Java data carriers.
* **TypeScript Prisma Schema:** `model TableName { id Int @id ... }`
* **TypeScript Drizzle ORM:** `export const users = pgTable('users', ...)`
* **Python SQLAlchemy:** Declarative models with typed columns.
* **Python Pydantic (v2):** Strongly typed data validation schemas.
* **C# .NET EF Core:** Entity Framework Core class models.

---

## 11. Synthetic Realistic Mock Data Generator
* Generate between **10 and 10,000 realistic records** for testing.
* Generates realistic First Names, Last Names, Emails, Phone Numbers, Dates, Monetary Balances, and UUIDs.
* **Referential Foreign-Key Sampling:** When populating child tables, the generator automatically queries existing parent primary keys to ensure all foreign keys are valid, completely preventing foreign key constraint violations.

---

## 12. Recursive Foreign Key Dependency Inspector & Safe Cascade Delete
* **Visual Relationship Hierarchy:** Inspect all child, grandchild, and descendant tables referencing a target table.
* **Ordered Deletion Plan:** Computes the reverse-topological order of tables required to safely delete records without constraint errors.
* **Single-Transaction Cascade:** Executes the cascade delete inside an atomic transaction with immediate rollback on error.

---

## 13. Global OmniSearch (`Ctrl+Shift+F`)
* Universal spotlight search across all tables and text columns simultaneously.
* Asynchronous streaming search with real-time match counter.
* Click any search result to immediately navigate to the matching record in the Table Browser.

---

## 14. Interactive Visual Data Charting
* Transform table data and query results into high-contrast visual charts:
  * **Bar Charts:** Categorical comparison across groups.
  * **Line / Trend Charts:** Time-series and sequential data.
  * **Donut / Pie Charts:** Distribution and proportion metrics.
* 1-click **Export to PNG** or **Copy Chart to Clipboard**.

---

## 15. SSH Terminal & Remote SFTP Client (`SSH / Server`)
* Integrated SSH terminal powered by `JSch` for direct database server management.
* Supports password and private key authentication (`RSA`, `ECDSA`, `Ed25519`).
* Built-in SFTP file transfer workbench to upload SQL dumps or download remote backups.

---

## 16. Multi-Database & Multi-Table Compare Studio (`Dual DB Compare`)
An advanced cross-database and multi-table comparison environment supporting 2, 3, or more databases concurrently:
* **Dynamic Database Pool (DB A, B, C, D...):** Connect multiple databases (Postgres, SQLite, Sandbox, App connection) simultaneously in a single workspace.
* **Structural Schema Diff:** Detects missing tables, modified columns, type discrepancies, altered default values, and nullable drift between Source and Target databases, generating reversible migration DDL scripts.
* **Multi-Tab Data Comparison Sessions:** Open multiple concurrent comparison tabs to inspect distinct tables or queries side-by-side.
* **Three Flexible Data Comparison Modes:**
  1. **Quick Table Match:** Interactive visual table dropdowns, auto-matching corresponding tables, column selection dialog, and full visual SQL clause builders (`WHERE`, `JOIN`, `ORDER BY`, `GROUP BY`, `HAVING`, `WINDOW`, `TABLESAMPLE`, `FOR UPDATE`).
  2. **Unified SQL Query Mode (Affect All Databases):**
     * **Write ONE Query for All DBs:** Write a single query that executes concurrently across all target databases without manual duplication.
     * **SELECT Comparison:** Queries all databases simultaneously, auto-detects primary/key columns, and computes side-by-side and unified cell-level diffs highlighting Identical, Modified, Source-only, and Target-only records.
     * **Multi-Database DML / DDL Execution:** Run statements (`UPDATE`, `INSERT`, `DELETE`, `CREATE`, `ALTER`, `DROP`) that affect all selected databases in parallel. Includes confirmation safeguards, transaction-safe multi-statement script execution, and automatic catalog cache invalidation.
     * **⚡ Execution Results & Audit Log Tab:** Dedicated execution audit table tracking per-database execution status (`🟢 Success` / `🔴 Failed`), rows affected, duration in milliseconds, and error diagnostics.
  3. **Custom SQL Query Mode:** Independent SQL editors (`Query A` and `Query B`) with full SQL syntax highlighting, code folding, and line numbers for comparing differing queries between databases.
* **One-Click Export:** Export unified diff tables or multi-database execution audit logs directly to CSV or formatted PDF documents.

---

## 17. 2-Phase Chunked Data Diff Engine (`ChunkedDataComparator`)
A high-throughput, memory-bounded comparison engine engineered for multi-million row datasets:
* **Phase 1 (Chunk Fingerprinting):** Divides key spaces into discrete chunks (e.g., 5,000 keys) and computes 256-bit SHA-256 Merkle hashes using `RowHasher` and `CanonicalValueNormalizer`. If chunk hashes match, the entire range is verified identical without fetching column payloads.
* **Phase 2 (Dirty Range Resolution):** Only mismatched chunks are loaded into memory for row-level divergence analysis, dramatically slashing network I/O and query latency.
* **Virtual Keyset Pagination:** Powered by `PagedResultWindow` and `VirtualResultTableModel`, keeping maximum memory utilization capped regardless of table size.

---

## 18. Pluggable Multi-Provider AI SQL Assistant (`AiAssistantTab`)
An extensible, security-first generative AI SQL assistant:
* **Multiple LLM Providers:** Integrated support for **Ollama** (100% private, local LLMs like Qwen 2.5 Coder, Llama 3.1, DeepSeek-R1), **Google Gemini**, **OpenAI (GPT-4o)**, **Anthropic Claude**, and **OpenRouter** via the pluggable `LlmProvider` SPI.
* **Schema-Only Privacy (`SchemaContextBuilder`):** Only table schemas, column names, and data types are used to construct generation prompts; table rows, sensitive data, and credentials are never transmitted to external APIs.
* **Secure API Key Management (`AiKeyVault`):** Encrypted local storage of model credentials and per-provider selections.

---

## 19. Headless CLI Tooling (`schemasync-cli`)
Automate database diffing, drift checks, and data exports directly in shell scripts and CI/CD pipelines:
* **`diff`:** Compares schemas between two connection profiles or JDBC URLs and outputs structured JSON or formatted diffs.
* **`drift-check`:** Compares schema against a baseline snapshot and exits with code `1` on drift (ideal for PR gates).
* **`export`:** Headless extraction of tables to CSV, JSON, or SQL INSERT statements.

---

## 20. Dynamic JDBC Driver Manager (`DriverManagerDialog`)
* Load external JDBC driver `.jar` files dynamically at runtime without restarting SchemaSync.
* Isolated class loading via `DriverClassLoaderManager` and `DriverShim` preventing classpath conflicts.
* Built-in connection testing and dynamic registry persistence.
