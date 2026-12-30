# SchemaSync

**Enterprise Database Synchronization, Schema Engineering & Query Workbench**

[![Version](https://img.shields.io/badge/version-2.4.51-blue.svg)](https://github.com/Ygtopher/SchemaSync-/releases/tag/v2.4.51)
[![Java](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://adoptium.net/)
[![Build](https://img.shields.io/badge/Maven-3--Module%20Reactor-green.svg)](pom.xml)
[![License](https://img.shields.io/badge/License-MIT-lightgrey.svg)](LICENSE)

**Author:** NSENGIYUMVA Christophe  
*Copyright (c) 2026 NSENGIYUMVA Christophe. All rights reserved.*

---

SchemaSync is a high-performance, Java 21 desktop and CLI platform for **PostgreSQL, MySQL, SQLite, MS Access, and H2**. Built on a 3-module reactor (`schemasync-core`, `schemasync-cli`, `schemasync-ui`), it combines a 100% headless synchronization engine with an IDE-grade multi-connection workbench featuring live telemetry, visual join and DML builders, schema drift detection, encrypted credential management, and an integrated SSH/SFTP client.

---

## Table of Contents

1. [Architecture](#architecture)
2. [Core Capabilities](#core-capabilities)
3. [Documentation Suite](#documentation-suite)
4. [Technology Stack](#technology-stack)
5. [Building from Source](#building-from-source)
6. [Installation & Usage](#installation--usage)
7. [Author & License](#author--license)

---

## Architecture

SchemaSync separates business logic from presentation using a strict 3-module Maven reactor:

| Module | Role | Key Responsibilities |
| :--- | :--- | :--- |
| **`schemasync-core`** | Headless Engine | Zero Swing/AWT dependencies. HikariCP connection pooling, 2-phase chunked & canonical SHA-256 diffing, schema snapshots, ServiceLoader SPI dialects, Vault V2 encryption, and ECDSA release verification. |
| **`schemasync-cli`** | Automation CLI | Picocli-powered headless runner (`diff`, `drift-check`, `export`) for CI/CD pipelines and scheduled jobs. |
| **`schemasync-ui`** | Desktop IDE | FlatLaf + MigLayout workbench with multi-connection workspaces, detachable windows, virtualized data grids, visual builders, ER diagrams, and SSH/SFTP terminal. |

---

## Core Capabilities

### Multi-Connection Workspaces & Session Recovery
- **Concurrent Connections & Detachable Windows:** Connect to multiple PostgreSQL, MySQL, SQLite, MS Access, or H2 databases simultaneously in one window, or tear off any session into an independent floating IDE window and re-attach it with zero workspace loss.
- **Database Auto-Discovery (`DatabasePickerDialog`):** Connect to PostgreSQL or MySQL with host and credentials alone; SchemaSync queries accessible catalogs automatically with fuzzy search and 1-click selection.
- **Crash Recovery & Reachability Ping (`RecoveryDialog`):** Auto-saves workspace snapshots (open tabs, SQL buffers, join builders, compare queries). On restore, performs a TCP reachability ping, resolves saved credentials across databases on the same server, or prompts with a revealable password input.
- **Universal Tab Shortcuts:** `Ctrl+N` opens a new tab across Browse & Search, Visual Join Builder, Data Operations, and SQL Editor; `Ctrl+W` closes tabs with confirmation safeguards; right-click tabs to rename.

### Querying, Visual Builders & Data Grids
- **Smart SQL Editor (`SqlEditorPanel`):** Multi-tab scratchpads with `.sql` file open/save (`Ctrl+S`), `Ctrl+Space` alias-aware autocomplete, `:param` / `${param}` variable prompts, static query linter, `SELECT *` expansion, dry-run DML previews, and collapsible Query History with pinned favorites.
- **Visual Join Builder (`VisualJoinTabPanel`):** Construct multi-table `JOIN`, `WHERE`, `GROUP BY`, `HAVING`, `ORDER BY`, and window-function queries visually. Supports inline cell editing and bulk `Update Column...` / `Cascade Update Column...` across joined tables with alias-aware primary key resolution.
- **Browse & Search (`BrowseTabPanel`):** 100-row chunked pagination, numbered row headers, `BETWEEN` date-range pickers with calendar popups for date/timestamp columns, side-by-side Row Inspector Drawer (`Ctrl+S`), and `Ctrl+K` Command Palette quick navigation.
- **Semantic Data Grids:** Displays `NULL` badges, color-coded booleans, `PK`/`FK` header indicators, live selection telemetry (`Rows`, `Cells`, `Nulls`, `Sum`, `Avg`, `Min`, `Max`), and right-click column-header/cell actions (`Copy Column Name`, `Copy All Column Names`, `Copy Row as SQL INSERT/UPDATE/DELETE`, `JSON`, `Markdown`, `CSV`).

### Safe Data Operations & Schema Engineering
- **Multi-Table Cascade Update & Delete Studio:** Traces parent/child foreign-key dependencies in a visual tree and executes multi-table updates or deletes inside atomic rollback transactions, with configurable FK check controls.
- **Data Operations Workbench:** Guided multi-tab builders for `UPDATE`, `UPDATE + JOIN`, `DELETE`, `INSERT / UPSERT`, `ALTER TABLE`, `CREATE INDEX`, `TRUNCATE`, `VACUUM`, and advisory locks.
- **Schema Snapshots, Drift & Migrations:** Capture `.schema.json` baselines, detect schema drift, and generate reversible `UP` / `DOWN` DDL migration scripts with transactional dry-run validation.
- **Interactive ER Diagram (`ErDiagramPanel`):** Zoomable, pannable table cards (`[PK]`, `[FK]`, column types) with Hierarchical, Organic, Circular, and Compact Tree layouts, automatic non-overlapping fallback for cyclic/self-referencing schemas, PNG export, and Mermaid ERD export.
- **ORM Code Gen, Importer & Mock Data:** Generate models for Spring Boot JPA, Java Records, Prisma, Drizzle, SQLAlchemy, Pydantic v2, and .NET EF Core; import `.csv`/`.xlsx` via drag-and-drop; generate FK-valid synthetic test data.
- **Dual DB & Table Compare:** Compare schemas and data side-by-side across two tables or run a single unified SQL query across all connected databases simultaneously.

### Telemetry, Security & Server Operations
- **Mission Control Dashboard (`DashboardPanel`):** Smooth spline throughput charts, radial schema health score, latency percentiles (`Avg`, `P50`, `P95`, `Max`), storage distribution, and 1-click JVM heap optimization.
- **Security & Credential Vault (`ProfileStoreV2`):** AES-256-GCM encryption with PBKDF2-HMAC-SHA256 (100,000 rounds), OS Keyring integration, optional Master Password lock, PII Data Masking Studio, and `.schemasync.vault` team export/import.
- **Integrated SSH Terminal & SFTP (`SshSessionPanel`):** Built-in SSH shell with native file explorer integration, high-throughput SFTP transfers, and live upload progress bar.
- **Protected Distribution & 1-Click Updates:** ProGuard bytecode obfuscation, Inno Setup Windows installer, native Linux `.deb`/`.rpm` and macOS `.dmg` packages, and ECDSA/SHA-256 verified in-app updates.

---

## Documentation Suite

Detailed guides and references are maintained in [`docs/`](docs/README.md):

- [Codebase, Module & Function Map](docs/codebase-map.md)
- [Architecture & Design](docs/architecture.md)
- [Comprehensive Features](docs/features.md)
- [Supported Databases](docs/supported-databases.md)
- [Security & Cryptography](docs/security.md)
- [CLI & Configuration Guide](docs/api-and-cli.md)
- [Installation & Packaging](docs/installation-and-packaging.md)
- [Technology Stack & Integration](docs/tech-stack-integration.md)
- [Troubleshooting & FAQ](docs/troubleshooting.md)
- [Changelog & Version History](docs/changelog.md)

---

## Technology Stack

- **Runtime & Build:** Java 21 LTS (Virtual Threads, Records), Maven 3.8+, ProGuard 7.5.0, Launch4j, Inno Setup 6
- **Database & Connection Pooling:** HikariCP 5.1.0, PostgreSQL JDBC 42.7.2, MySQL Connector/J 8.3.0, SQLite JDBC 3.45.2.0, UCanAccess / Jackcess 5.0.1, H2 2.2.224, JSqlParser 4.6
- **Desktop UI & Visualization:** FlatLaf 3.4, MigLayout 11.3, RSyntaxTextArea 3.4.0, JGraphX, JNA 5.14.0
- **CLI, Export & Remote Ops:** Picocli 4.7.6, Apache POI OOXML 5.2.5, OpenPDF 1.3.30, JSch 0.2.16, JediTerm

---

## Building from Source

**Prerequisites:** Java 21+ JDK and Maven 3.8+.

```bash
git clone https://github.com/Ygtopher/SchemaSync-.git
cd SchemaSync-
```

1. **Build all modules and run tests:**
   ```bash
   mvn clean package
   ```
   Outputs:
   - `release/SchemaSync.jar` (obfuscated UI Fat JAR)
   - `release/schemasync-cli.jar` (headless CLI Fat JAR)
   - `release/SchemaSync.exe` (Windows executable)

2. **Build native self-contained app-image (`jpackage`):**
   ```bash
   mvn clean package -Pjpackage -DskipTests
   ```
   Outputs to `release/jpackage/SchemaSync/`.

3. **Build Windows Installer (requires Inno Setup 6):**
   ```powershell
   ISCC.exe /DMyAppVersion=2.4.51 installer.iss
   ```
   Outputs `release/SchemaSync-Setup.exe`.

---

## Installation & Usage

### Windows
- **Installer:** Run `SchemaSync-Setup-v2.4.51.exe` (or `SchemaSync-Setup.exe`) from [GitHub Releases](https://github.com/Ygtopher/SchemaSync-/releases) or `release/`.
- **Portable:** Run `release/SchemaSync.exe` or `release/jpackage/SchemaSync/SchemaSync.exe`.

### Linux
- **Ubuntu / Debian:**
  ```bash
  sudo apt install ./schemasync_2.4.51_all.deb
  ```
- **Fedora / RHEL:**
  ```bash
  sudo dnf install ./schemasync-2.4.51-1.fc44.noarch.rpm
  ```
- Launch via `schemasync` or from your desktop application menu.

### Cross-Platform JAR
```bash
java -jar release/SchemaSync.jar
```

### Headless CLI (`schemasync-cli.jar`)
```bash
# Schema diff between two databases
java -jar release/schemasync-cli.jar diff \
  --source "jdbc:postgresql://localhost:5432/db1" \
  --target "jdbc:postgresql://localhost:5432/db2"

# CI/CD schema drift check
java -jar release/schemasync-cli.jar drift-check \
  --source "prod_db" \
  --target "staging_db" \
  --fail-on-drift

# Headless data export
java -jar release/schemasync-cli.jar export \
  --source "prod_db" \
  --table employees \
  --format csv \
  --output employees.csv
```

---

## Author & License

- **Created & Developed by:** NSENGIYUMVA Christophe
- **License:** MIT License
- **Copyright:** (c) 2026 NSENGIYUMVA Christophe. All rights reserved.
