# SchemaSync

[![CI](https://github.com/Ygtopher/SchemaSync-/actions/workflows/ci.yml/badge.svg)](https://github.com/Ygtopher/SchemaSync-/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/Ygtopher/SchemaSync-)](https://github.com/Ygtopher/SchemaSync-/releases/latest)
[![Java](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://adoptium.net/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

SchemaSync is a desktop app and command-line tool for comparing, querying, and managing **PostgreSQL, MySQL, SQLite, MS Access, and H2** databases. It detects schema drift, generates migration scripts, and includes a visual query builder.

<p align="center">
  <img src="docs/images/browse-search-demo.gif" alt="SchemaSync Browse and Search demo: selecting a table, running a query, and inspecting rows in a form" width="880" />
</p>

<details>
<summary>More screenshots: Data grid, telemetry dashboard & detached session window</summary>
<p align="center">
  <img src="docs/images/browse-tables.png" alt="SchemaSync Browse and Search data table grid" width="820" />
</p>
<p align="center">
  <img src="docs/images/dashboard-workspace.png" alt="SchemaSync multi-connection workspace and telemetry dashboard" width="820" />
</p>
<p align="center">
  <img src="docs/images/detached-window.png" alt="SchemaSync detached session window" width="820" />
</p>
</details>

---

## Quick Start

### 1. Download and Run
Download the latest release for your OS from [GitHub Releases](https://github.com/Ygtopher/SchemaSync-/releases/latest):

- **Windows (no Java needed):** Extract `SchemaSync-windows-x64.zip` and run `SchemaSync.exe`.
- **Windows Executable / Installer (requires Java 21+):** Run `SchemaSync.exe` or `SchemaSync-Setup.exe`.
- **macOS / Linux / Cross-platform (requires Java 21+):** Run `java -jar SchemaSync.jar` for the desktop app, or `java -jar schemasync-cli.jar` for the CLI.

### 2. Connect to a Database
- Click **+ Connect** to enter a PostgreSQL/MySQL host and credentials (leave the database name blank to pick from discovered databases), or open a local SQLite / MS Access file.
- To try the UI without an external server, click **Sandbox** in the top bar to load an in-memory H2 sample database.

### 3. Run Your First Schema Diff & Sync
- **In the desktop app:** Open **Table Compare** or **Dual DB Compare** to diff two tables or databases side-by-side, inspect **Schema Snapshots** for drift, generate `UP`/`DOWN` migration DDL, and dry-run or apply changes inside a transaction.
- **In the CLI:** Compare two schemas and print migration DDL (with `prod_db` as `--source` and `staging_db` as `--target`, `--ddl` prints `ALTER TABLE` statements to update `prod_db` to match `staging_db`):
  ```bash
  java -jar schemasync-cli.jar diff \
    --source "jdbc:postgresql://localhost:5432/prod_db"    --source-user postgres --source-pass "$SOURCE_DB_PASS" \
    --target "jdbc:postgresql://localhost:5432/staging_db" --target-user postgres --target-pass "$TARGET_DB_PASS" \
    --ddl
  ```
  > **Security note:** Avoid literal passwords in commands so they don't end up in shell history or CI logs; keep in mind that command-line arguments can still be visible in the OS process list while the command runs.

---

## Highlights

- **Multi-Connection Workspaces:** Connect to several databases at once in tabbed workspaces or detach any session into a separate window.
- **Visual Join & DML Builders:** Build multi-table `JOIN`, `WHERE`, `GROUP BY`, `HAVING`, and window-function queries visually; edit cells inline or run bulk/cascade updates with foreign-key tracing.
- **Schema Diff, Drift & Migrations:** Compare live schemas or `.schema.json` snapshots, detect drift, and generate forward (`UP`) and rollback (`DOWN`) DDL scripts with transactional dry-run testing.
- **SQL Editor & Data Grid:** Multi-tab `.sql` scratchpads (`Ctrl+S` / `Ctrl+N` / `Ctrl+W`), alias-aware `Ctrl+Space` autocomplete, parameterized variables, query linter, `BETWEEN` date pickers, and right-click header/cell copy (`Copy Column Name`, `INSERT`, `UPDATE`, `JSON`, `Markdown`, `CSV`).
- **Crash Recovery:** Automatically snapshots open tabs and queries; on restore, pings the target host over TCP before reconnecting and prompts for credentials if none are saved.
- **ER Diagrams & Code Generation:** Interactive table relationship diagrams (Hierarchical, Organic, Circular, Tree, plus automatic grid fallback) with PNG/Mermaid export, alongside model generators for JPA, Java Records, Prisma, Drizzle, SQLAlchemy, Pydantic, and EF Core.
- **Integrated SSH / SFTP & Vault:** Built-in SSH terminal and SFTP file browser with upload progress, plus AES-256-GCM encrypted connection profiles backed by the OS keyring.

For the full list of tools and details, see [docs/features.md](docs/features.md).

---

## Architecture

SchemaSync is organized as a 3-module Maven reactor:

| Module | Purpose |
| :--- | :--- |
| `schemasync-core` | Headless engine (zero Swing/AWT dependencies): HikariCP pooling, chunked SHA-256 diffing, schema snapshots, SQL dialect SPI, and AES-256-GCM vault. |
| `schemasync-cli` | Picocli command-line runner (`diff`, `drift-check`, `export`) for scripts and CI/CD pipelines. |
| `schemasync-ui` | Desktop workbench built with FlatLaf, MigLayout, RSyntaxTextArea, JGraphX, and JSch/JediTerm. |

---

## CLI Usage

The CLI (`schemasync-cli.jar`) takes standard JDBC URLs and explicit credential flags so it can run statelessly in CI/CD without relying on GUI profiles (see [Quick Start](#3-run-your-first-schema-diff--sync) for `diff --ddl`):

```bash
# 1. Fail a CI build (exit code 2) if schema drift is detected
java -jar schemasync-cli.jar drift-check \
  --source "jdbc:postgresql://localhost:5432/prod_db"     --source-user postgres --source-pass "$SOURCE_DB_PASS" \
  --target "jdbc:postgresql://localhost:5432/expected_db" --target-user postgres --target-pass "$TARGET_DB_PASS"

# 2. Export a query result to CSV, JSON, Markdown, XLSX, or SQL
java -jar schemasync-cli.jar export \
  --url "jdbc:postgresql://localhost:5432/prod_db" --user postgres --pass "$DB_PASS" \
  --query "SELECT * FROM employees" \
  --format csv \
  --out employees.csv
```

See [docs/api-and-cli.md](docs/api-and-cli.md) for all flags and options.

---

## Runtime Requirements & Installation

| Package | Java 21 Required? | Notes |
| :--- | :--- | :--- |
| `SchemaSync-windows-x64.zip` | No (bundled) | Self-contained `jpackage` app image for Windows. |
| `SchemaSync-Setup.exe` / `SchemaSync.exe` | Yes | Windows Inno Setup installer and launcher. |
| `SchemaSync.jar` / `schemasync-cli.jar` | Yes | Cross-platform (Windows, macOS, Linux): `java -jar SchemaSync.jar` |
| `schemasync_<version>_all.deb` | Yes | Built via `-Pjpackage`: `sudo apt install ./schemasync_<version>_all.deb` |
| `schemasync-<version>.noarch.rpm` | Yes | Built via `-Pjpackage`: `sudo dnf install ./schemasync-<version>.noarch.rpm` |
| `SchemaSync-<version>.dmg` | No (bundled) | macOS app image built from source via `mvn clean package -Pjpackage`. |

---

## Building from Source

Requires **Java 21+** and **Maven 3.8+**:

```bash
git clone https://github.com/Ygtopher/SchemaSync-.git
cd SchemaSync-

# Build all modules and run tests
mvn clean package

# Build self-contained native app-image (optional)
mvn clean package -Pjpackage -DskipTests
```

Packaged outputs are written to `release/`.

---

## Documentation

Further documentation is available in [`docs/`](docs/README.md):

- [Features Guide](docs/features.md)
- [Architecture & Design](docs/architecture.md)
- [Supported Databases](docs/supported-databases.md)
- [CLI & Configuration](docs/api-and-cli.md)
- [Security & Cryptography](docs/security.md)
- [Installation & Packaging](docs/installation-and-packaging.md)
- [Troubleshooting & FAQ](docs/troubleshooting.md)
- [Changelog](docs/changelog.md)

---

## Contributing

Contributions are welcome:

1. Fork the repository and create a feature branch (`git checkout -b feat/my-change`).
2. Run `mvn test` to verify existing tests pass and add tests for new behavior.
3. Open a pull request describing what changed and why.

---

## Author & License

Created by **NSENGIYUMVA Christophe**.  
Released under the [MIT License](LICENSE).
