# SchemaSync Changelog & Version History

**Current Version:** 2.4.51  
**Author:** NSENGIYUMVA Christophe  
*Copyright © 2026 NSENGIYUMVA Christophe. All rights reserved.*

---

## [v2.4.51] - 2026-12-30

### Fixed
- **1-Click Update SHA-256 Verification:** Fixed a race condition in the GitHub Actions release pipeline where parallel OS runners overwrote `SHA256SUMS.txt` and shared JARs out of order, causing `SHA-256 verification failed` during 1-Click Update. All platform assets are now staged and hashed together in a single `publish-release` job.

---

## [v2.4.50] - 2026-12-30

### Fixed
- **ER Diagram Layout Crash:** Fixed `Index -99999999 out of bounds` errors in `ErDiagramPanel` when JGraphX `mxHierarchicalLayout` encounters self-referencing foreign keys, cycles, or disconnected tables by adding automatic fallback to organic and non-overlapping grid layouts.

---

## [v2.4.49] - 2026-12-30

### Added
- **Password Reveal Toggle on Restore Prompt:** Added a show/hide eye toggle button and automatic input focus to the `Database Password Required` reconnection dialog during workspace restore.

---

## [v2.4.48] - 2026-12-30

### Fixed
- **Crash Recovery Ping & Database Reconnection:** Added a TCP reachability ping before reconnecting to PostgreSQL or MySQL during workspace restore, with clear unreachable/VPN error messages, tiered saved-password lookup across databases on the same server, an interactive password prompt fallback when no saved password exists, and proper `SessionManager` activation so the top connection badge updates immediately.
- **Recovery Dialog Layout:** Fixed the collapsed SQL Query Preview box height and improved `Restore Workspace` button contrast in dark mode.

---

## [v2.4.47] - 2026-12-30

### Added
- **Copy Column Name in Field Grid:** Added right-click context menu actions on column headers (`Copy Column Name` and `Copy All Column Names`) and grid cells (`Copy Column Name`) across Browse & Search, Visual Join Builder, SQL Editor results, and Table Compare.

---

## [v2.4.46] - 2026-12-30

### Fixed
- **Visual Join Grid Inline Update on Joined Tables:** Fixed `column does not exist` errors when updating bare (unprefixed) columns in multi-table Visual Join results (such as PostgreSQL queries returning columns from multiple joined tables). Added `resolveColumnTarget(...)` and strict per-table `WHERE` column filtering in `UpdatableTable.setValueAt` and `VisualJoinTabPanel.extractRowsForTable`.

---

## [v2.4.45] - 2026-12-30

### Added & Fixed
- **Visual Join Builder Column Update:** Added an `Update Column` toolbar button and right-click context menu (`Update Column...` and `Cascade Update Column...`) to the Visual Join result grid so you can update any base or joined table column across selected or all loaded rows, with `Set NULL` and optional Cascade Update support.
- **Alias-Aware Inline Grid Editing:** Updated `UpdatableTable` in Visual Join Builder to resolve table aliases and match the primary key belonging to the edited column's table/alias when double-clicking cells inline.

---

## [v2.4.44] - 2026-12-22

### Improved
- **SQL Editor Query History Minimized by Default:** Collapsed the right-hand Query History sidebar by default on startup so the SQL Editor has more workspace, while keeping it toggleable via the sidebar button.
- **SQL Editor Results Pane Minimize Toggle:** Minimized the bottom results pane by default on startup and added a `Results` / `Minimize` toggle button next to `Close All Tables`. Running a query automatically expands the results pane, and closing all result tabs re-minimizes it.

---

## [v2.4.43] - 2026-12-18

### Performance
- **Faster VPN & Remote Database Connections:** Enabled `java.net.preferIPv4Stack=true` at startup to eliminate IPv6 DNS/socket fallback stalls over IPv4 VPNs.
- **Non-Blocking Workspace Activation:** Moved full-database column and foreign key cache preloading (`preloadAllColumns` and `preloadAllForeignKeys`) to an asynchronous background task so the workspace opens immediately once table names are loaded.
- **Single-Query PostgreSQL Metadata Loading:** Replaced slow multi-round-trip `DatabaseMetaData` scans on PostgreSQL with single-query `information_schema` and `pg_constraint` lookups (excluding system schemas), and scoped non-PostgreSQL metadata preloading to the active schema.

---

## [v2.4.42] - 2026-12-18

### Security & Data Safety
- **Cascade Update FK Bypass Toggle & Safe Cleanup:** Added a `Bypass FK Checks` toggle in the Cascade Update dialog and ensured foreign key checks (MySQL, SQLite, H2) are always re-enabled in a `finally` block even when an update fails and rolls back. PostgreSQL `session_replication_role` permission errors are no longer swallowed silently.
- **SQL Injection & Dialect Quoting Hardening:** Quoted parent table lookups in Cascade Update, escaped inner quotes in `SqlQueryAnalyzer` parameter binding and `WherePanel` literals, validated integer-only advisory lock keys and quoted `LISTEN`/`NOTIFY` channels in Data Operations (including MySQL backtick support), and escaped primary keys and identifiers in core diff/migration generators.
- **Removed Plaintext Passwords from Session Recovery:** Stopped writing `pass` into `session_autosave.json`, resolved saved credentials from the encrypted `ProfileStoreV2` vault on restore, and scrubbed legacy `pass` fields from recovery files on startup.
- **Auto-Updater Fail-Closed Manifest Check:** Removed the interactive unsigned-release bypass prompt when `SHA256SUMS` is missing and added CI manifest signing support in the release workflow.
- **Removed Hardcoded Admin Scanner:** Removed the off-domain `NetworkScannerPanel` and its hardcoded `"admin"` password prompt.

### Performance, Concurrency & Stability
- **SQLite / MS Access Lock Contention Fix:** Added non-locking proxy support for embedded databases in `SessionPoolManager` so background workers no longer time out waiting 30s on `embeddedLock`.
- **Resource Leak Fixes:** Closed `ResultSet`s in `getTableNames()`, wrapped SQL dump import streams in `try-with-resources`, closed diagnostic statements in Browse & Search, cancelled SSH `metricsTimer` on disconnect with synchronized SFTP access and cancelled SCP cleanup, and eliminated per-save virtual thread executor and `WorkspaceEventBus` leaks in the SQL Editor.
- **Off-EDT UI Responsiveness:** Moved `buildCascadePlan`, Cascade Update parent lookups, and `DataCompareTabPanel` unified diff computation off the Swing EDT, and capped `buildCascadePlan` recursion/row limits.

### Architecture & Maintainability
- **Typed DML Coercion & NULL Handling:** Added `executeUpdateForTable` with automatic JDBC type coercion for table cell edits, Browse & Search inserts/updates (preserving empty strings `""` distinct from `<NULL>`), and Row Inspector updates.
- **Multi-Session Cache Isolation & Cleanup:** Fixed `SqlEditorPanel` schema-modification callbacks to clear the target `DatabaseManager` cache, and removed unused icon generators and scratch test files.

---

## [v2.4.41] - 2026-12-17

### Added & Fixed
- **Visual Join Builder Table & Column Aliases:** Added optional `AS [alias]` fields on Base Table and JOIN clauses so self-joins (joining the same table multiple times, e.g., `adsys_niveau_agence` as `a` and `g`) work cleanly without duplicate table errors. When a table is joined multiple times without explicit aliases, unique aliases are auto-assigned.
- **Visual Join Project Compatibility:** Added `@JsonIgnoreProperties(ignoreUnknown = true)` to `VisualJoinState`, `JoinState`, and `JoinConditionState`, and added support for `AS` column aliases in `SELECT` and alias resolution in `ON`, `WHERE`, and `ORDER BY` clauses.

---

## [v2.4.40] - 2026-12-10

### Added & Improved
- **Two-Field BETWEEN Filter:** Selecting `BETWEEN` in Browse & Search or Visual Join Builder WHERE clauses now displays two separate input fields (`From` and `To` separated by `AND`) instead of a single text box, and automatically formats numeric, date, and string bounds when generating SQL.
- **Automatic Calendar Date Picker for Date Columns:** Selecting a `DATE`, `DATETIME`, or `TIMESTAMP` column in a WHERE clause automatically converts the value field(s) into date fields with an inline calendar popup (including month/year navigation, Today, and Clear shortcuts).

---

## [v2.4.39] - 2026-12-10

### Fixed
- **Cascade Update Foreign Key Constraint Handling:** Fixed foreign key violation errors (`SQLState 23503`) during Cascade Update when setting a column to a value not present in its parent table. When a foreign key constraint fails, the dialog now offers two recovery options:
  - **Pick Valid Value from Parent Table:** Opens a modal picker listing existing parent table rows so you can select a valid key, populate the new value field, and re-analyze automatically.
  - **Force Update (Bypass FK):** Re-runs the cascade update using PostgreSQL `SET LOCAL session_replication_role = 'replica'` inside the transaction when an override is explicitly desired.

---

## [v2.4.38] - 2026-12-09
### Fast SCP File Upload Streaming

#### SSH / SFTP File Manager
- **Fast SCP Streaming Primary:** Added raw SCP upload streaming (`scp -t`) in 256 KB chunks to eliminate per-chunk SFTP ACK round-trips and unlock multi-MB/s upload speeds over LAN/VPN.
- **Pipelined SFTP Fallback:** Updated the SFTP fallback to `channel.put(InputStream, ...)` so `setBulkRequests(64)` pipelining is used whenever SCP is unavailable on the server.

---

## [v2.4.37] - 2026-12-09
### High-Speed SFTP Uploads and Live Transfer Speed Readout

#### SSH / SFTP File Manager
- **High-Throughput SFTP Streaming:** Enabled `setBulkRequests(64)` pipelining, 256 KB buffered upload streaming, hardware-accelerated `aes128-gcm@openssh.com` / `aes256-gcm@openssh.com` cipher preference, and disabled redundant SSH compression for faster uploads.
- **Live Speed Readout:** Added real-time `MB/s` transfer speed alongside percentage and MB progress in the SFTP transfer bar.

---

## [v2.4.36] - 2026-12-09
### SFTP Upload and Download Progress Bar

#### SSH / SFTP File Manager
- **Transfer Progress Bar:** Added a live progress bar at the bottom of the SSH file browser showing the active file name, percentage (0%-100%), transferred vs. total MB, and a cancel button to abort uploads or downloads mid-transfer.

---

## [v2.4.35] - 2026-12-09
### SFTP Upload Reliability and ProGuard Profile Fix

#### SSH / SFTP File Manager
- **Fixed SFTP Pipe Closed Error:** Dedicated `ChannelSftp` instances are now opened for uploads and downloads with automatic single-retry recovery if the pipe drops, preventing concurrent directory-browsing packet corruption.
- **Keep-Alive and Auto-Reconnect:** Enabled `ServerAliveInterval` (15s) on SSH sessions and synchronized `ensureSftpChannel()` recovery in directory listing.

#### Build and Obfuscation
- **Fixed Profiles Dialog Under ProGuard:** Preserved `com.dbtool.core.config.**`, `com.dbtool.core.model.**`, and Jackson-serialized snapshot/history classes in [proguard.pro](schemasync-ui/proguard.pro), fixing `UnrecognizedPropertyException` when opening Profiles.
- **Prevented Double-Obfuscation and Secured Delta Patches:** Separated `maven-shade-plugin` output to `SchemaSync-shaded.jar` before ProGuard, and updated `SchemaSync-patch.jar` to package ProGuard-obfuscated classes.

---

## [v2.4.34] - 2026-12-08
### Row Numbering in Browse and Search

#### Browse and Search
- **Row Number Header:** Added a 1-based row-numbering column (`1, 2, 3, ...`) to the Browse & Search data table via `TableRowUtilities.addRowNumbers(...)`, matching Visual Join Builder and SQL Editor.

---

## [v2.4.33] - 2026-12-08
### ProGuard Bytecode Obfuscation for Distribution Builds

#### Build and Security
- **ProGuard Bytecode Obfuscation:** Integrated ProGuard 7.5.0 into the Maven package pipeline before Launch4j and `jpackage`, obfuscating internal `com.dbtool.*` classes, methods, and fields and stripping debug metadata (`SourceFile`, `LineNumberTable`, `LocalVariableTable`) across `SchemaSync.jar`, `SchemaSync.exe`, and native installers.
- **Runtime Preservation:** Configured [proguard.pro](schemasync-ui/proguard.pro) keep-rules for `Main`, enums, `Serializable` types, Jackson-serialized models/configs, and third-party libraries.

---

## [v2.4.32] - 2026-12-08
### SQL File Save/Open Tabs, Global Tab Shortcuts, and Unsaved Changes Protection

#### SQL Editor File Workflow
- **Save and Open SQL Files as Tabs:** Added **Open .sql** (`Ctrl+O`), **Save .sql** (`Ctrl+S`), and **Save As...** (`Ctrl+Shift+S`) using the native OS file dialog, with per-tab file path tracking and `*` dirty indicators.
- **Default SQL Scripts Folder:** Automatically resolves `OneDrive/Documents/SchemaSync SQL` (or `Documents/SchemaSync SQL` if OneDrive is absent) as the default open/save location.
- **Drag and Drop Support:** Dropping `.sql` or `.txt` files onto the SQL Editor opens them directly in new tabs, focusing an existing tab if the same file is already open.
- **Recent SQL Files Menu:** Added **Recent .sql** dropdown in the toolbar to quickly reopen up to 15 recently opened or saved `.sql` files.
- **Toolbar Cleanup:** Removed the redundant internal Save Query, saved-queries dropdown, and Load Query controls.

#### Global Keyboard Shortcuts and Tab Safety
- **New Sub-Tab (`Ctrl+N`):** Works across Browse & Search, Visual Join Builder, Data Operations, SQL Editor, and SSH Terminal.
- **Close Active Sub-Tab (`Ctrl+W`):** Prompts with a Yes/No confirmation dialog before closing tabs across all multi-tab workspaces, and prompts **Save / Don't Save / Cancel** when closing modified SQL tabs.

---

## [v2.4.31] - 2026-12-05
### Data Operations Sub-Tabs, Startup Defaults, and SQL Editor Tab Controls

#### Data Operations
- **Multi-Tab Workspace:** Wrapped Data Operations in a multi-tab container with **New Operation** and **Close All** controls, matching Browse & Search and Visual Join Builder.
- **Dry-Run & Safety Guardrails:** Added Preview Rows dry-run modal, Transaction Sandbox banner with Commit/Rollback, destructive operation confirmations, multi-condition WHERE builder, guided column INSERT/UPSERT, searchable pickers, categorized DML/DDL/Admin pills, and searchable query history.

#### Dashboard Telemetry & Live Charts
- **Live Workload & Execution Throughput Chart:** Wired the main spline chart and telemetry cards (`Peak / Max`, `Today / Avg`, `95th Percentile`, `Query Error Rate`) to live `AppUsageTracker` and database storage metrics across `24h`, `7d`, `30d`, and `12m`.
- **Five Additional Live Charts:** Added Query Mix Donut, Latency Distribution Histogram, Hottest Queried Tables, 12-Week Daily Activity Heatmap, and Live Engine Cache Hit & Session Health Gauge.

#### SQL Editor & Startup Sub-Tab Defaults
- **Closed Sub-Tabs on Startup:** Data Operations, SQL Editor, and SSH Terminal now start with all sub-tabs closed by default.
- **Result Table & Tab Closing:** Added **Close Table** and **Close All Tables** buttons for result tabs, allowed closing all SQL scratchpad tabs, and added Yes/No confirmation prompts when closing all SQL or result tabs.

---

## [v2.4.28] - 2026-12-04
### Green-First Connection Sorting in Connection Profile Manager

#### 🟢 Online-First Sorting (`ConnectionManagerDialog`)
- **Green (`ONLINE`) IP groups first:** IP/Host groups with at least one `ONLINE` database automatically sort to the top of the Connection Profile Manager tree (ordered naturally by IPv4 within each tier), followed by checking/unverified groups, with all-`OFFLINE` (red) IP groups at the bottom.
- **Green (`ONLINE`) child profiles first:** Inside each expanded IP group, `ONLINE` (green) databases sort before `OFFLINE` (red) ones.
- **Live re-sort during Ping:** As `⚡ Ping All`, per-host ping, or single-profile checks finish, `ONLINE` entries immediately float to the top without losing your expanded groups or selection.

#### 🧪 Tests
- Extended `ConnectionManagerSearchTest` to verify that `ONLINE` (green) IP groups and child profiles sort ahead of `OFFLINE` (red) ones.

---



## [v2.4.27] - 2026-12-04
### Connection Profile Manager Classified by IP Address (Collapsed by Default)

#### 🌐 IP-Grouped Connection Profile Manager (`ConnectionManagerDialog`)
- **Classified by IP Address / Host:** Saved profiles in the Connection Profile Manager are now grouped into collapsible host/IP folders (e.g., `localhost (3)`, `192.168.0.33 (6)`, `192.168.0.88 (3)`) with aggregate status indicators (green if any is online, amber while pinging, red if all are offline).
- **Collapsed by Default:** All IP groups start minimized/collapsed for a clean overview, automatically expand matching groups while searching, and return to collapsed when the search is cleared.
- **Natural IPv4 Sorting:** IPv4 addresses sort numerically by octet (`10.20.10.208` → `192.168.0.33` → `192.168.0.108`) rather than lexicographically.
- **Per-Host Context Menu & Clean Footer:** Right-click any IP group to **⚡ Ping All on `<IP>`**, **📂 Expand All**, or **📁 Collapse All**. Moved the profile/status count summary onto its own row below `+`, `-`, `⚡ Ping All`, and `🛡️ Vault` so labels never overlap.

#### 🧪 Tests
- Extended `ConnectionManagerSearchTest` to verify IP-address grouping, default collapsed state, search auto-expansion/collapse restoration, and natural IPv4 octet sorting.

---



## [v2.4.26] - 2026-12-03
### Minimized Sidebar & Global Query Log by Default + Native Explorer Backdrop Picker

#### 🗂️ Cleaner Default Workspace Layout (`Main`)
- **Left Schema / Workspaces sidebar minimized by default:** Both main startup and detached database windows (`↗`) now initialize `mainSplit` at `dividerLocation = 0` (`isSidebarMinimized() == true`), giving maximum workspace width out of the box. Toggle anytime with `☰` or `Ctrl+B`.
- **Global Query Log minimized by default:** Both main startup and detached database windows now start with `isQueryLogMinimized = true` (`queryLogPanel.setMinimizedUI(true)`), keeping the bottom query log collapsed until expanded via `▲` or `📜 Log`.

#### 🖼️ Native OS Explorer Backdrop Image Picker (`WallpaperChooser`, `ThemeManager`)
- **`🖼️ Choose Custom Backdrop Image...` now uses the native OS Explorer (`java.awt.FileDialog`):** Opens Windows Explorer / macOS Finder / Linux native picker directly in your previous wallpaper folder or `Pictures`, giving you instant OS thumbnails, **`Ctrl + Mouse Wheel`** icon/folder resizing, **Large / Extra Large Icons**, and **Preview Pane** with zero Java decoding lag.

#### 🧪 Tests
- Updated `SessionWorkspaceIsolationTest` to verify that both fresh `Main` windows and detached windows start with 0 open Browse tabs, a minimized left sidebar, and a minimized Global Query Log.

---



## [v2.4.25] - 2026-12-03
### Fast Theme Switching, Clean Alt+Tab Repaint & Empty Browse/Join Startup

#### ⚡ Faster Theme Switching (`ThemeManager`)
- **Skipped redundant FlatLaf reinstalls:** `UIManager.setLookAndFeel(new FlatMacDarkLaf() / FlatMacLightLaf())` now runs only when Dark ↔ Light flips or when leaving a Glass theme (`lastInstalledLafDark` / `lastAppliedGlassOverrides`), making Dark → Dark and Light → Light switches noticeably faster.
- **Asynchronous preference writes:** Theme, zoom, and opacity changes persist via a background daemon thread (`savePreferencesAsync()`) instead of blocking the EDT on disk I/O.
- **Non-blocking repaints:** Removed synchronous `RepaintManager.paintDirtyRegions()` and `revalidate()` calls during theme switches so Swing coalesces repaints smoothly on the EDT.

#### 🪟 Alt+Tab & Empty Browse/Join Startup (`Main`, `MultiTabContainer`)
- **Clean Alt+Tab window switching:** Added lightweight `windowActivated` and `windowGainedFocus` listeners in `Main` to schedule a coalesced `ThemeManager.repaintAllVisibleWindows()`, eliminating blank/partial-frame glitches when Alt+Tabbing back to SchemaSync.
- **Browse & Join closed by default on startup:** Added `MultiTabContainer(..., openInitialTab)` and initialized `createBrowseTabContainer()` and `createJoinTabContainer()` with `openInitialTab = false`, starting SchemaSync with 0 open Browse or Join tabs until you open one (`+ New Browse`, `+ New Join`, or double-clicking a table).

---



## [v2.4.24] - 2026-12-03
### Windows D3D/DirectDraw Blank-Screen & Minimize/Restore Repaint Fix

#### 🪟 Eliminated Blank/Half-Painted Screen on Theme Switch & Minimize/Restore (`Main`, `WindowsDwmBackdrop`, `ThemeManager`)
- **Resolved Java2D Direct3D / DirectDraw swapchain loss on Windows:** Set `sun.java2d.d3d=false` and `sun.java2d.noddraw=true` at startup in `Main.main(...)` so Windows never drops Swing's offscreen backbuffer during live Look-and-Feel switches, `WS_EX_LAYERED` transparency toggles, or minimize/restore transitions.
- **Removed conflicting `dwmapi.dll` calls (`WindowsDwmBackdrop`):** Removed `DWMWA_SYSTEMBACKDROP_TYPE`, `DWMWA_USE_IMMERSIVE_DARK_MODE`, and Win32 `RedrawWindow(..., RDW_ERASE)` calls that conflicted with FlatLaf's `FlatNativeWindowBorder` `WndProc` on decorated `JFrame`s.
- **Instant Minimize/Restore & Theme Repaint Flushing (`Main`, `ThemeManager`):** Added `windowDeiconified`, `windowActivated`, and `WindowStateListener` hooks in `Main` paired with `ThemeManager.repaintAllVisibleWindows()` (`RepaintManager.markCompletelyDirty(...)` + `paintDirtyRegions()`) so the entire UI (sidebar, tabs, Dashboard, and tables) repaints instantaneously in one pass.

---



## [v2.4.23] - 2026-12-03
### Instant Theme Switching, Zero-Lag Font Caching & Windows Layered Redraw Fix

#### ⚡ Instant Theme Switching (`ThemeManager`, `DashboardPanel`)
- **Removed duplicate UI tree rebuild:** `FlatLaf.updateUI()` already updates all Swing windows once, eliminating the redundant second `SwingUtilities.updateComponentTreeUI(window)` pass across the entire application.
- **Zero-lag composite font caching:** Replaced the ~1,400-key `UIManager.getDefaults()` scan in `applyFontScaling()` with a cached `COMPOSITE_FONT_CACHE` applied directly to `PRIMARY_FONT_KEYS`, preserving OS emoji/symbol fallbacks without repeated font table lookups.
- **No disk I/O during theme switches:** `DashboardPanel.applyThemeColors()` now updates insights, storage meters, and recent query timeline rows in-place via `refreshDynamicThemeTree(...)` instead of re-reading `QueryHistory.load()` from disk and rebuilding panels.
- **Deferred popup-menu switching:** `Theme ▾` menu item actions now run via `SwingUtilities.invokeLater(...)` so the popup closes immediately before applying the new theme.

#### 🖼️ Asynchronous Wallpaper Blur & Windows Redraw Fix (`FrostedBackdropManager`, `WindowsDwmBackdrop`, `GlassSurfacePainter`)
- **Non-blocking EDT painting:** `FrostedBackdropManager` now loads and Gaussian-blurs wallpapers on a dedicated background daemon thread (`SchemaSync-FrostedBackdropLoader`) using a fast `384×216` blur buffer, while `GlassSurfacePainter` uses non-blocking `getSharpBackdropIfReady(...)` / `getBlurredBackdropIfReady(...)` getters.
- **Eliminated half-painted blank screens on Windows:** `WindowsDwmBackdrop` now caches per-window native state (`LAST_APPLIED_STATE`) and issues `SetWindowPos(..., SWP_FRAMECHANGED)` + `RedrawWindow(..., RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_FRAME)` whenever `WS_EX_LAYERED` or DWM attributes change, paired with `RepaintManager.markCompletelyDirty(...)` in `ThemeManager.repaintAllVisibleWindows()`.

---



## [v2.4.22] - 2026-12-03
### Transparent Frosted Glass Themes (Dark & Light), Remembered Themes & Light-Theme Fixes

#### 🪟 New: Transparent Frosted Glass (Dark & Light)
- **Two new themes** in `🎨 Theme ▾ → ✨ Glass & Frosted Effects`: **🪟 Transparent Frosted Glass (Dark)** and **🪟 Transparent Frosted Glass (Light)**.
- **See-through window:** on Windows, SchemaSync can now be partly transparent so you can see your desktop and other windows behind it. Window snapping and resizing keep working normally.
- **New submenu `🪟 Transparency & Glass Backdrop`:**
  - **See-Through Window Opacity:** 75% / 82% / 88% (default) / 94% / 100%.
  - **🌌 Frosted Wallpaper Blur Backdrop:** shows a blurred image behind the header, status bar and Dashboard cards and chart, while text and tables stay sharp.
  - **🖼️ Choose Custom Backdrop Image...** (PNG, JPG, BMP, WEBP) and **🖥️ Use Desktop Wallpaper / Scenic (Auto)**.
- **Backdrop image source, in order:** your custom image → your current Windows desktop wallpaper → a built-in scene (starry night mountains for Dark, alpine sky for Light).
- Picking an opacity below 100% or a custom image while on a normal theme switches you to the matching Transparent Frosted Glass theme.

#### 💾 Themes Are Remembered After Restart
- Your theme, interface zoom, window opacity, backdrop on/off and custom image are saved and applied automatically the next time you open SchemaSync.
- On Windows 11, the dark/light title bar and backdrop are applied as soon as the window opens.

#### 🎨 Light Theme Fixes
- **Dashboard in every light theme:** the overview header, KPI cards, insights, storage meters, launchpad tiles, recent queries and the throughput chart (filter buttons and the 4 metric cards) now switch to light surfaces instead of staying dark.
- **No more white panels in dark themes:** switching from a Light Glass theme to a dark theme (or from a Dark Glass theme to a light one) no longer leaves white panels, buttons, sidebar or tabs behind.
- Custom panels now update after the rest of the interface refreshes, so their theme colours are no longer overwritten.

#### 🧪 Tests
- New `ThemeManagerTest` cases cover: switching between Glass and standard themes without leftover colours, theme and zoom surviving a restart, the Dashboard staying light in all four light themes, and Transparent Frosted Glass opacity, custom image, blur and saved settings.

---

## [v2.4.21] - 2026-12-03
### Frosted Glass & Liquid Glass Themes (Dark & Light) + Windows 11 DWM Backdrop Sync

#### ✨ New Visual Themes: Frosted Glass & Liquid Glass (`ThemeManager`, `GlassSurfacePainter`, `WindowsDwmBackdrop`)
* **4 New Glassmorphism Theme Presets** grouped under **`✨ Glass & Frosted Effects`** in the **`🎨 Theme ▾`** dropdown menu:
  * **❄️ Frosted Glass (Dark):** Diffused matte dark slate-ice surfaces, ambient radial frost glow, subtle cached crystalline micro-grain texture, milky 1px frosted borders, and arctic cyan accents.
  * **❄️ Frosted Glass (Light):** Airy milky arctic-pearl frosted surfaces, diffused frost micro-grain, crisp frosted hairline rims, and glacier blue accents.
  * **💎 Liquid Glass (Dark):** Deep obsidian-sapphire crystal gradient, glossy upper-half specular reflection band, luminous cyan glass-edge highlights, and crisp high-contrast typography.
  * **💎 Liquid Glass (Light):** Bright reflective crystal-sky glass, luminous top-half sheen, sharp specular white rims, and crisp light readability.
* **High-FPS Procedural Glass Surface Renderer (`GlassSurfacePainter`):**
  * Uses cached 64×64 frost micro-grain `TexturePaint` and specular `GradientPaint` layers (zero per-frame allocations) across the **App Header Bar** (`Main`), **Database Session Pills** (`SessionTabBar`), **Bottom Status Bar** (`StatusBar`), and **Dashboard Health Dial** (`DashboardPanel`).
  * Applies cohesive FlatLaf glass surface overrides (`Panel`, `Button`, `PopupMenu`, `TabbedPane`, `ComboBox`, `Tree`, `ScrollBar`, `TableHeader`) with softer `12px` rounded geometry (`Button.arc = 12`).
* **Native Windows 11 DWM Backdrop Integration (`WindowsDwmBackdrop`):**
  * Uses JNA `dwmapi.dll` (`DwmSetWindowAttribute`) on Windows 11 to apply native **Acrylic** backdrop styling for Frosted Glass, **Mica** backdrop styling for Liquid Glass, and synchronized Dark/Light immersive titlebars—while gracefully no-oping on Windows 10, Linux, macOS, and headless CI.
* **Automated Verification (`ThemeManagerTest`):**
  * Added `testFrostedAndLiquidGlassThemesDarkAndLight` verifying all 4 presets, dark/light polarity, glass style flags, `12px` rounded geometry, and offscreen `GlassSurfacePainter` rendering.

---

## [v2.4.20] - 2026-12-03
### Right-Click Tab Renaming Across All Workspaces

#### ✨ New Feature: Rename Open Tabs (`MultiTabContainer`, `SqlEditorPanel`, `DualDatabaseComparePanel`, `SshTerminalPanel`, `Main`)
* **Browse & Search / Visual Join Builder (`MultiTabContainer`):**
  * Added **`✏️ Rename Tab...`** and **`↺ Reset Tab Name`** to the right-click context menu on every tab header (`Browse 1`, `Join 1`, etc.), allowing you to label open tabs with clear names (e.g., `Clients (ad_cli)`, `Gicumbi Loans`) for instant identification.
  * `↺ Reset Tab Name` is automatically enabled whenever a tab has a custom title and cleanly restores its default label (`Browse 1`, `Join 1`, etc.).
* **SQL Editor Scratchpad Tabs (`SqlEditorPanel`):**
  * Added a right-click context menu with **`✏️ Rename Tab...`** (and `Close Tab` when multiple scratchpads are open) on every SQL scratchpad tab (`Query 1`, `Query 2`, ...).
* **Dual DB Compare & SSH Terminals (`DualDatabaseComparePanel`, `SshTerminalPanel`):**
  * Added **`✏️ Rename Tab...`** to the right-click context menu on Data Comparison tabs (`Compare Session 1`, ...) and SSH Terminal tabs (`Terminal 1`, ...).
* **Preserved Across Multi-Database Switching, Detach (`↗`) & Re-Attach (`↙`):**
  * Extended `WorkspaceTransferState` (`browseTabTitles`, `joinTabTitles`, plus `SqlScratchpadState.titles`) so all custom tab names survive switching database tabs, detaching into standalone windows, and re-attaching back to the main window.
* **Automated Test Coverage (`SessionWorkspaceIsolationTest`):**
  * Verified custom Browse & SQL scratchpad tab renaming, reset-to-default, and full round-trip title preservation across Detach & Re-attach.

---

## [v2.4.19] - 2026-12-03
### Confirmation Safeguards on All "Close All" Buttons & Full Data Cleanup on Database Disconnect

#### 🛡️ Safety & UX Safeguard: Confirm Before "Close All" (`MultiTabContainer`, `DualDatabaseComparePanel`, `SshTerminalPanel`, `SqlEditorPanel`)
* **Accidental-Click Protection:** Added a **Confirm Close All** (`Yes / No` warning dialog showing the exact number of open tabs) to every **`✕ Close All`** button and **`Close All Tabs`** right-click context menu item across:
  * **Browse & Search** & **Visual Join Builder** (`MultiTabContainer.confirmAndClearAllTabs`) — programmatic restores (`clearAllTabs`) remain silent.
  * **Dual DB Compare** (`DualDatabaseComparePanel.confirmAndCloseAllDataCompareTabs`).
  * **SSH / Server Terminals** (`SshTerminalPanel`).
  * **SQL Editor Result Tabs** (`SqlEditorPanel`).

#### 🧹 Security & Clean-State Fix: Clear All Displayed Data on Disconnect (`Main`, `BrowseTabPanel`, `VisualJoinTabPanel`, `SqlEditorPanel`)
* **Root Cause Fixed:** Disconnecting from the last open database previously cleared the header status pill and Schema tree, but left stale database rows, columns, and row-count labels visible in the **Browse & Search** table, **Visual Join Builder** grid, and **SQL Editor** result tabs.
* **Complete UI Data Wipe (`clearMainWindowDisconnectedUI`):**
  * **`BrowseTabPanel.clearData()`:** Empties `browseTable` (`new DefaultTableModel()`), clears the row-count label (`(200+ rows)`), clears table selection, `WHERE`/`ORDER BY`/`GROUP BY`/`HAVING`/`AGGREGATE`/`WINDOW` clauses, and resets pagination state.
  * **Async Fetch Race Protection (`clearGeneration`):** Guards `BrowseTabPanel.fetchBrowseData()` so any late in-flight background query completing after disconnect is discarded and can never repopulate the cleared table.
  * **`VisualJoinTabPanel.clearData()` & `SqlEditorPanel.clearResults()`:** Empties join results/clauses and closes all executed SQL result tabs cleanly.
  * Triggered consistently across `disconnectDatabase()`, `closeSession()`, and `detachSession()` whenever no attached sessions remain in the main window.

#### 🔧 CI Maintenance & Automated Tests (`ci.yml`, `SessionWorkspaceIsolationTest`)
* Upgraded `actions/checkout` and `actions/setup-java` to `v5` in `.github/workflows/ci.yml` to resolve Node.js 20 / `setup-java v4` deprecation warnings.
* Added `testDisconnectClearsBrowseTableDataAndFilters` verifying that disconnecting clears all rows, columns, and active `WHERE` filters from the Browse table.

---

## [v2.4.18] - 2026-12-03
### Bidirectional Workspace State Preservation When Detaching & Re-Attaching Database Windows

#### ✨ Bug Fix & Enhancement: Zero-Loss Detach (`↗`) & Re-Attach (`↙ Re-attach to Main`) (`Main`, `SessionManager`, `SqlEditorPanel`, `BrowseTabPanel`)
* **Root Cause Fixed:** Previously, clicking **`↗`** to detach a database session into an independent floating window created a fresh `Main` window with blank Browse, Visual Join, and SQL Editor panels (and loaded the stale global disk draft), resetting any active query or search filters you had before detaching. Clicking **`↙ Re-attach to Main`** similarly discarded edits made inside the detached window.
* **Bidirectional `WorkspaceTransferState` Transfer:**
  * **On Detach (`Main → Detached Window`):** Captures the target session's complete live workspace state—all open **SQL Editor** scratchpad tabs, SQL text, caret position, and max-rows limit (`SqlScratchpadState`), all **Browse & Search** tabs (selected table, `WHERE` / `ORDER BY` filters, selected columns, `Distinct`, `LIMIT`, and active sub-tab), all **Visual Join Builder** tabs, **Compare Queries** SQL, and the active main tab—and restores them immediately in the detached window (re-executing filtered Browse/Join queries cleanly).
  * **On Re-Attach (`Detached Window → Main`):** Captures all edits made inside the detached window prior to closing it and applies them directly back into that session's workspace in the main window.
  * **Clean Main Window Handoff:** Detaching the currently active session in `Main` now automatically activates another attached database tab (when available) instead of leaving `Main` pointing at the detached session.
  * **Non-Destructive Browse State Restore:** Guarded `BrowseTabPanel.restoreBrowseState(...)` with `suppressTableChangeReset` so the table and all `WHERE`/`ORDER BY` filters are restored completely before loading data.

#### ✅ Automated Test Coverage (`SessionWorkspaceIsolationTest`)
* Added `testDetachAndReattachPreservesSqlQueriesAndBrowseFilters` verifying full round-trip preservation of SQL queries, selected table, and `WHERE` filters across both **Detach** and **Re-attach**.

---

## [v2.4.17] - 2026-12-03
### Per-Session Live Workspace Preservation Across Multi-Database Tabs

#### ✨ Bug Fix & Architecture Upgrade: Isolated Per-Database Workspaces (`Main`, `SqlEditorPanel`, `SessionManager`)
* **Root Cause Fixed:** Previously, all open database tabs in the top session bar (e.g., `acb_gicumbi` and `Sandbox (In-Memory)`) shared a single `Browse & Search` container, a single `Visual Join Builder` container, and a single `SQL Editor` panel. Connecting to a second database and switching back triggered `populateTablesUI()` → `refreshTables()`, which cleared the previous database's selected table, `WHERE` filters, SQL queries, and loaded result grids.
* **Live Per-Session `SessionWorkspace` Swapping:**
  * Each connected `DatabaseSession` now maintains its own independent live **`Browse & Search`** sub-tabs (table selection, `WHERE` / `ORDER BY` / `GROUP BY` / `HAVING` / column filters, and already-loaded result rows), **`Visual Join Builder`** sub-tabs, **`SQL Editor`** scratchpads (queries + executed result grids), and active main tab index.
  * Switching between open database tabs restores each session's exact live workspace in **0ms** without wiping or resetting any query, filter, or result grid.
  * The first connected session adopts any initial draft query typed before connecting; additional database connections start with a clean SQL editor so they never overwrite another session's queries.
  * Closing a database session cleanly disposes its workspace resources (`disposeSessionResources`) to prevent memory or connection leaks, and re-attaching a detached window automatically reactivates that session's workspace.

#### 🛡️ Non-Destructive Table Refreshes & Session-Safe Async Fetches (`BrowseTabPanel`, `VisualJoinTabPanel`)
* **Preserved Filters on Metadata Refresh:** Guarded `BrowseTabPanel.refreshTables()` and `VisualJoinTabPanel.refreshTables()` with `suppressTableChangeReset` / `suppressBaseTableReset` so refreshing table lists (e.g., after DDL or seeding) no longer fires the dropdown change listener and clears active `WHERE` filters or selected columns.
* **Session-Safe Background Fetches:** Captured the active session's `DatabaseManager` before submitting async `BrowseTabPanel.fetchBrowseData()` queries so an in-flight search started on one database can never execute against another database after a rapid tab switch.

#### ✅ Automated Test Coverage (`SessionWorkspaceIsolationTest`)
* Added `SessionWorkspaceIsolationTest` verifying full `DB #1 → DB #2 → DB #1 → DB #2` session switching preserves SQL Editor queries, Browse & Search table selection, `WHERE` filters, and non-destructive `refreshTables()` behavior.

---

## [v2.4.16] - 2026-12-03
### Fixed Infinite Loading Hang in Cascade Update Studio, Schema Pruning & Non-Blocking Background Trace

#### 🚀 Critical Performance & Stability Fix: Cascade Update Trace Engine (`DatabaseManager`)
* **Eliminated Parent-Lookup Graph Explosion:** Previously, clicking **OK** on a single selected row (e.g., 1 client in `ad_cli`) walked **up** to shared parent lookup tables (such as branch/agency, country, or language tables) and recursively fanned out into **all sibling records across the entire database** up to depth 10—causing an indefinite hang on large production databases. Cascade tracing now strictly propagates **downstream** through child foreign keys referencing the target row(s), never pulling in unrelated sibling rows via shared parent lookups.
* **Schema-Level Branch Pruning (`branchHasMatchingUpdate`):** Before executing any `SELECT * FROM <child>` query, the engine checks at the schema metadata level whether the child table—or any downstream descendant within `MAX_DEPTH`—contains at least one column matching the requested update(s). Giant unrelated audit, history, or transaction tables (e.g., `ad_his`, `audit_log`) are skipped instantly without loading a single row.
* **Per-Trace Metadata Cache (`CascadeTraceContext`):** Caches `getExportedForeignKeys`, `getDetailedColumns`, `getPrimaryKeys`, and `getColumnNames` once per distinct table during a trace, eliminating hundreds of redundant JDBC `DatabaseMetaData` round-trips.
* **Bounded Safety Limits & Cooperative Cancellation:** Added hard safety guardrails (`MAX_DEPTH = 4`, `MAX_ROWS_PER_QUERY = 500`, `MAX_TOTAL_NODES = 1500`) with a clear truncation notice when a huge dataset hits the cap, plus instant `AtomicBoolean` cancellation support.

#### ⚡ Non-Blocking UI & Instant Single-Row Mode (`BrowseTabPanel`, `CascadeUpdateDialog`)
* **Background `SwingWorker` Tracing with Cancel Button:** `CascadeUpdateDialog` now opens immediately instead of freezing the UI thread, displaying a live progress banner with a **`✕ Cancel Trace`** button while tracing runs asynchronously in the background.
* **Single-Table / Selected-Row-Only Toggle:** Added a **`Trace linked child tables via foreign keys`** checkbox in both the **`⚡ Configure Multi-Table Cascade Update`** dialog and the Studio toolbar. Unchecking it bypasses all foreign-key queries for an instant update targeting only the selected row(s) in the active table.

#### ✅ Automated Test Coverage (`CascadeUpdateTest`)
* Added `testCascadeUpdateDoesNotFanOutToParentLookupSiblingsOrUnrelatedTables` verifying 100 sibling rows under a shared parent lookup table (`ad_agc`), schema-level pruning of unrelated child tables (`ad_his`), and single-table mode (`traceForeignKeys = false`).

---

## [v2.4.15] - 2026-12-03
### Searchable Column Picker & Multi-Column Cascade Update Studio

#### ✨ New Features: Searchable Column Selection & Multi-Column Cascading (`BrowseTabPanel`, `CascadeUpdateDialog`, `RowInspectorDrawer`, `DatabaseManager`)
* **Searchable Column Picker (`SearchableComboBox`):**
  * Replaced the plain column dropdown in the **`⚡ Configure Multi-Table Cascade Update`** dialog with a live-filtering **`SearchableComboBox`**, allowing you to type any substring to locate columns immediately in wide tables (or click to browse the full dropdown).
  * Also upgraded both **Root Table** and **Field to Update** dropdowns inside **`CascadeUpdateDialog`** to `SearchableComboBox`.
* **Multi-Column Cascade Updates (`+ Add Another Column` / `+ Add Column`):**
  * Added a **`+ Add Another Column`** button (with per-row **`✕`** remove buttons, smart next-unused-column defaults, auto-populated current values, and duplicate/invalid column validation) in the **`⚡ Configure Multi-Table Cascade Update`** modal so you can cascade multiple columns simultaneously in a single atomic transaction.
  * Added a **`+ Add Column`** button and interactive removable **`⚡ col = val`** chips strip directly inside the **Multi-Table Cascade Update Studio** to add or remove columns and re-analyze linked records live.
  * Upgraded **Row Inspector Drawer** (`RowInspectorDrawer.openCascadeUpdateFromDrawer`) so all modified columns—not just the last edited field—are forwarded into Cascade Update.
* **Atomic Multi-Column Engine & Preview (`DatabaseManager`):**
  * Extended `CascadeUpdateRowNode` and `CascadeUpdateTableMapping` with `columnUpdates` maps so every requested column is independently matched across referencing child and parent tables (exact match, suffix match, and FK key cascade).
  * Generates a single atomic, strictly-typed `UPDATE <table> SET col1 = ?, col2 = ?, ... WHERE ...` statement per affected row with full PostgreSQL JDBC type coercion across mixed column types (`integer`, `bigint`, `numeric`, `boolean`, `date`, `timestamp`, `uuid`, `varchar`, `NULL`).
  * Highlights all updated columns (`⚡`) in the **Selected Record Column Details** grid, **Relational Dependency Tree**, **Column & Table Mapping Configurator**, and **Affected Tables Breakdown**.
* **Automated Test Coverage (`CascadeUpdateTest`):**
  * Added `testMultiColumnCascadeUpdateUpdatesAllMatchingColumnsAcrossLinkedTables` verifying a 3-column mixed-type (`integer` + `varchar`) cascade update across 3 foreign-key-linked tables (`ad_cli` → `ad_cpt`, `ad_dcr`).

---

## [v2.4.14] - 2026-12-03
### Fixed Multi-Table Cascade Update PostgreSQL Strict Type Coercion & Clipped Studio Toolbar

#### 🛠️ Critical Bug Fix: PostgreSQL Strict Type Coercion in Cascade Update & Delete (`DatabaseManager`)
* **Root Cause Fixed:** Updating a non-text column (such as an `integer`, `bigint`, `numeric`, `boolean`, `date`, `timestamp`, or `uuid` column) in the **Multi-Table Cascade Update Studio** previously bound raw `JTextField` input strings via `PreparedStatement.setObject(index, stringValue)`. On strictly-typed databases like **PostgreSQL**, this failed and rolled back the transaction with errors such as:
  `ERREUR: la colonne « n_guichet » est de type integer mais l'expression est de type character varying`.
  The same raw binding also caused silent foreign-key lookup mismatches when tracing linked child/parent tables with stringified table cell values.
* **Schema-Aware Typed Coercion & Binding (`coerceValueForColumn`, `bindTypedParameter`):**
  * Automatically inspects target column metadata (`getDetailedColumns`) to coerce string inputs into exact Java/JDBC types before binding: `INTEGER` / `SMALLINT` / `TINYINT` / `serial`, `BIGINT` / `int8`, `NUMERIC` / `DECIMAL` / `money` (`BigDecimal`), `DOUBLE` / `FLOAT` / `REAL`, `BOOLEAN` / `BIT`, `DATE`, `TIME`, `TIMESTAMP` / `TIMESTAMPTZ`, `UUID`, and PostgreSQL `json` / `jsonb` / `inet` / `cidr` (`Types.OTHER`).
  * Treats empty strings, `"null"`, or `"<NULL>"` on non-text columns as typed SQL `NULL` (`PreparedStatement.setNull(idx, sqlType)`), while preserving text columns verbatim.
  * Applied typed parameter binding across `regenerateCascadeUpdateScript`, `executeCascadeUpdatePlan`, `inspectChildUpdateDependencies`, `inspectParentUpdateDependencies`, and Cascade Delete (`inspectChildDependencies`).
  * Generated SQL preview scripts now render coerced numeric and boolean values cleanly unquoted (e.g., `SET "n_guichet" = 17` instead of `'17'`).
  * Added case-insensitive & schema-prefix-safe column lookup (`findRowValueIgnoreCase`) and accurate `affectedRowCount` updates for every linked child table in the **Column & Table Mapping Configurator** tab.

#### 🎨 UI & Usability Fixes in Cascade Update Studio (`CascadeUpdateDialog`)
* **Clipped Control Bar Fixed (`WrapLayout`):** Replaced `FlowLayout` with `WrapLayout` on the top control bar so the **`New Value:`** input field and **`⚡ Analyze & Trace Linked Records`** button wrap cleanly onto a second visible row instead of clipping behind the main tabs.
* **Re-Analyze with Selected Records Fixed:** Clicking **`⚡ Analyze & Trace Linked Records`** (or pressing `Enter` in `New Value:`) while **`Target / Filter`** displays `N selected record(s)` now reuses the selected rows cleanly instead of attempting to execute an invalid `WHERE N selected record(s)` SQL query.

#### ✅ Automated Test Coverage (`CascadeUpdateTest`)
* Added comprehensive unit tests verifying strict PostgreSQL type coercion across `int4`, `int8`, `numeric`, `bool`, `date`, `timestamp`, `uuid`, `varchar`, and `NULL` / `<NULL>` values.
* Added an end-to-end PostgreSQL-mode integration test verifying multi-table `INTEGER` cascade updates (`ad_cli` → `ad_cpt`), unquoted SQL preview generation, accurate child mapping counts, and `NULL` clearing.

---

## [v2.4.13] - 2026-12-02
### Copy Row as SQL DELETE in Table & SQL Editor Context Menus

#### ✨ New Feature: Copy Row as SQL DELETE (`SqlInsertGenerator`, `Main`, `SqlEditorPanel`)
* **Context Menu Action:** Added **`Copy Row as SQL DELETE`** directly beneath **`Copy Row as SQL UPDATE`** in the right-click context menu of both the **Browse & Search** data grid and **SQL Editor** result grids.
* **Primary-Key Targeted `DELETE` Generation (`SqlInsertGenerator.generateDeleteStatements`):**
  * Automatically resolves single and composite primary keys via live schema metadata (with `id` heuristic fallback) to generate clean `DELETE FROM <table> WHERE <pk> = '<val>';` statements.
  * Supports multi-row selection (generating one clean `DELETE` statement per selected row).
  * **Safe No-PK Fallback:** For tables without a primary key, matches all columns belonging to that table in the `WHERE` clause so the generated `DELETE` statement targets only the exact selected row.
  * Properly handles `NULL` values (`IS NULL`), single-quote escaping (`''`), dialect identifier quoting, and filters out columns from unrelated joined tables.
* **Automated Unit Tests (`SqlInsertGeneratorTest`):** Added test coverage for single-row, multi-row, no-PK fallback, `NULL` / quote escaping, and joined-table column filtering.

---

## [v2.4.12] - 2026-12-02
### Fixed Export XLSX in SQL Editor, Table Browser & Visual Join Builder (`commons-compress` 1.25.0 Fix)

#### 🛠️ Critical Bug Fix: Export XLSX (`pom.xml`, `ExportUtil`, `SqlEditorPanel`)
* **Root Cause Fixed:** `org.redline-rpm:redline:1.2.10` in `schemasync-ui` transitively downgraded `org.apache.commons:commons-compress` from `1.25.0` (required by Apache POI `5.2.5`) to `1.21`. At runtime, `SXSSFWorkbook.write()` threw `java.lang.NoSuchMethodError: ZipArchiveOutputStream.putArchiveEntry(ZipArchiveEntry)`—which was not caught by `catch (Exception)`, causing the **Export XLSX** button in SQL Editor, Browse & Search, and Visual Join Builder to silently fail after choosing a save file.
* **Dependency Pinning & 1-Click Patch Upgrade:**
  * Pinned `org.apache.commons:commons-compress:1.25.0` in root `pom.xml` `<dependencyManagement>` and excluded the outdated transitive `1.21` from `redline`.
  * Bundled `org/apache/commons/compress/**` (1.25.0) into `SchemaSync-patch.jar` so existing installations upgrading via **1-Click Instant Patch & Restart** immediately receive the fixed `commons-compress` classes without requiring a full reinstall.
* **Hardened Excel & Query Result Exporting (`ExportUtil`, `ExcelExporter`, `SqlEditorPanel`):**
  * Automatically appends `.xlsx` / `.csv` extension when omitted in the Save dialog.
  * Preserves native Excel numeric and boolean cell types, safely truncates cell text exceeding Excel's 32,767-character limit (preventing crashes on large JSON/TEXT columns), and properly disposes temporary SXSSF streaming files.
  * Displays clear feedback when clicking Export without an active query result grid and catches `Throwable` so errors are never silently swallowed.
* **Automated Verification (`ExportUtilTest`):** Added unit test coverage verifying end-to-end `.xlsx` generation and read-back with Apache POI `XSSFWorkbook`, plus shaded JAR & delta-patch runtime verification.

---

## [v2.4.11] - 2026-12-01
### Single-Object Live Refresh (`⟳ Refresh` / `F5`) in Schema Dependencies Editor

#### ✨ New Feature: Refresh Currently Open Function, Procedure, View, Trigger, or Table (`DependencyGraphPanel`)
* **`⟳ Refresh` Button & `F5` Shortcut:** Added a dedicated **`⟳ Refresh`** button (and **`F5`** keyboard shortcut) to both the inline Schema Dependencies editor and the detached **Pop-out Editor** dialog so you can instantly reload the currently open object directly from the live database without re-scanning the entire schema.
* **Dialect-Aware Single-Object Loader (`fetchLatestDefinitionFromDb`):**
  * **PostgreSQL:** Surgically re-queries `pg_proc` using `pg_get_functiondef(p.oid)` (including overloaded signature matching via `pg_get_function_identity_arguments(p.oid)` and legacy pre-PG11 fallback) and guarantees a trailing `;`.
  * **MySQL:** Re-fetches fresh definitions via `SHOW CREATE FUNCTION` / `SHOW CREATE PROCEDURE`.
  * **Views, Triggers & Tables:** Re-queries `INFORMATION_SCHEMA.VIEWS` / `TRIGGERS`, SQLite `sqlite_master` fallbacks, and live JDBC `DatabaseMetaData.getColumns` for updated table schemas.
* **Unsaved-Edit Protection & Caret Preservation:**
  * Prompts before discarding unsaved local edits if you've modified the open file, while reloading in 1 click with zero prompt when unmodified.
  * Preserves your cursor position, refreshes active `Ctrl+F` search highlights, and updates dynamic table dependency mappings automatically.
* **Unit Tests (`DependencyGraphPanelTest`):** Added automated test coverage verifying live refresh after external view recreation and external `ALTER TABLE` column additions.

---

## [v2.4.10] - 2026-12-01
### Complete Function & Routine DDL Normalization (`;`) & Overloaded PostgreSQL Function Support

#### ✨ Schema Dependencies & Routine Editor Improvements (`DependencyGraphPanel`)
* **Terminating Semicolon (`;`) Guaranteed on Extracted DDL (`ensureTrailingSemicolon`):**
  * **Root Cause Fixed:** PostgreSQL's `pg_get_functiondef(p.oid)` (as well as MySQL `SHOW CREATE FUNCTION` / `SHOW CREATE PROCEDURE` and `INFORMATION_SCHEMA.VIEWS`) omits the statement-terminating semicolon `;` at the end of the returned definition (e.g. ending at `$function$` instead of `$function$;`).
  * **Consistent Complete DDL:** All extracted stored functions, stored procedures, views, and triggers are now normalized to end cleanly with `;` without duplicating existing semicolons or altering placeholder comments—making every script immediately ready to edit, save, or copy into migration files.
* **Overloaded PostgreSQL Function & Procedure Disambiguation:**
  * Queries `pg_get_function_identity_arguments(p.oid)` so overloaded PostgreSQL routines sharing the same name with different parameter signatures (e.g. `my_func(integer)` and `my_func(text)`) are each preserved in the dependency tree instead of overwriting one another.
* **Unit Tests (`DependencyGraphPanelTest`):** Added test coverage validating PostgreSQL `$function$;` semicolon normalization, idempotency, and placeholder comment handling.

---

## [v2.4.9] - 2026-12-01
### Critical Auto-Updater Fix: Complete Delta Patch Packaging & Clean Windows Relaunch

#### 🛠️ Critical Bug Fixes
* **Fixed App Failing to Relaunch After 1-Click Delta Patch (`schemasync-ui/pom.xml`, `UpdateChecker`):**
  * **Root Cause:** `SchemaSync-patch.jar` was previously copied from `original-SchemaSync.jar` (which only included `schemasync-ui` classes and omitted `schemasync-core`). When `UpdateChecker.applyDeltaPatch()` replaced all `com/dbtool/**` entries in the installed `SchemaSync.jar` / `SchemaSync.exe`, it stripped out `schemasync-core`, causing `javaw.exe` to fail on restart with `NoClassDefFoundError: com/dbtool/core/export/ExportProgressMonitor`.
  * **Complete Multi-Module Patch Packaging:** Replaced the copy task in `schemasync-ui/pom.xml` with a dedicated `<jar>` assembly combining both `schemasync-ui/target/classes` and `schemasync-core/target/classes` (including `META-INF/services` dialect SPI registrations and application resources) into a complete ~1.7 MB `SchemaSync-patch.jar`.
  * **Incomplete Patch Safety Guard:** Hardened `UpdateChecker.applyDeltaPatch()` to verify that any downloaded patch JAR contains both `com/dbtool/Main.class` and `com/dbtool/core/` classes before applying—automatically falling back to the full `SchemaSync.jar` if an incomplete patch is ever encountered.
* **Fixed `"The batch file cannot be found."` & Open Terminal After Update on Windows (`UpdateChecker`):**
  * **Root Cause:** Generated Windows updater scripts (`instant_update_restart.bat`, `update_and_restart.bat`) ended with `del "%~f0" >nul 2>&1` and were spawned via `start "" /min <bat>` without `cmd.exe /c`, causing `cmd.exe` to print `The batch file cannot be found.` and remain open at `C:\Program Files\SchemaSync>`.
  * **Clean Self-Deletion & Auto-Close Console:** Upgraded all Windows update batch scripts to move working directory to `%TEMP%`, invoke the updater via `cmd.exe /c start "SchemaSync Updater" /min cmd.exe /c "<batch>"`, delete temporary staged binaries after swap, and exit cleanly via `(goto) 2>nul & del /f /q "%~f0" & exit /b 0`.
* **Regression Tests (`UpdateCheckerTest`):** Added automated unit tests validating that `applyDeltaPatch()` preserves `schemasync-core` classes, rejects UI-only patches missing `com/dbtool/core/`, and generates clean Windows self-deleting batch scripts with temp cleanup.

> **Upgrade Note for v2.4.7 / v2.4.8 Users:** If a previous delta patch prevented SchemaSync from opening, simply run the **v2.4.9** `SchemaSync-Setup.exe` (or replace `SchemaSync.jar`) once to restore the full binary. All future 1-Click Instant Patch updates from v2.4.9 onward will patch cleanly and relaunch automatically without any terminal window errors.

---

## [v2.4.8] - 2026-12-01
### Inline Ctrl+F Find Bar in Schema Dependencies & Detailed Automated Release Notes

#### 🔍 New Feature: Inline Ctrl+F Search inside Selected Functions, Views, Procedures, Triggers & Tables (`EditorFindBar`, `DependencyGraphPanel`)
* **Instant Ctrl+F Activation Everywhere in Schema Dependencies:** Pressing **Ctrl+F** (or **Cmd+F** on macOS) — whether focused in the dependency tree on the left or inside the SQL editor on the right — immediately opens a sleek inline Find Bar docked above the definition editor (or focuses the top object filter if no object is selected yet). Also accessible via the new **`🔍 Find`** toolbar button.
* **Live Highlight-All & Match Counter:** Highlights every occurrence in the currently selected function/definition in real time using `RSyntaxTextArea`'s `SearchEngine` and displays an accurate live match counter (e.g. `2 / 7` or `No matches`).
* **Fast Keyboard Navigation & Wrap-Around:**
  * **Enter / F3** (`▼`) jumps to the next match and wraps seamlessly back to the top at the end of long functions.
  * **Shift+Enter / Shift+F3** (`▲`) jumps to the previous match with wrap-around.
  * **Esc** (`✕`) closes the Find Bar, clears search highlights, and returns keyboard focus directly to the SQL editor.
* **Smart Search Options:**
  * **`Aa` Match Case** toggle for case-sensitive identifier search.
  * **`.*` Regex** toggle with graceful `Bad regex` validation feedback for pattern-based searches.
  * **Selection Auto-Fill:** Highlighting text in a function and pressing **Ctrl+F** automatically pre-populates the search box with your selection.
  * **Live Sync Across Object Switches:** Keeping the Find Bar open while clicking different functions, views, or procedures in the tree automatically re-runs the search and updates match counts for the newly selected object.
* **Pop-out Editor Parity:** The detached modal **Pop-out Editor** dialog now includes the exact same **Ctrl+F** Find Bar and **`🔍 Find`** button.

#### 📝 Release Engineering & Auto-Updater Improvements
* **Detailed GitHub & In-App Release Notes (`.github/workflows/release.yml`):** Release pipelines now automatically extract the full detailed version changelog section from `docs/changelog.md` and publish it as the GitHub Release body (eliminating bare/duplicated `Full Changelog:` compare links in the in-app update dialog).
* **Automated Test Coverage (`DependencyGraphPanelTest`):** Added unit tests covering `Ctrl+F` opening, live match counting, Next/Previous wrap-around navigation, Match Case, Regex & invalid regex safety, selection auto-fill, and live refresh on object switch.

---

## [v2.4.7] - 2026-11-30
### Stored Functions Viewer, Routine Hierarchy & Interactive DDL Editor in Schema Dependencies Tab
* **Dedicated Stored Functions & Routines Classification (`DependencyGraphPanel`):**
  * **Categorical Distinction:** Separated routine extraction into distinct `Functions (N)` and `Procedures (N)` hierarchy nodes in the Schema Dependencies tree, replacing the generic routine dump.
  * **Dialect-Aware Routine Extraction:**
    * **PostgreSQL:** Queries `pg_proc` utilizing `pg_get_functiondef(p.oid)` and `p.prokind` (`'f'` vs `'p'`) to extract 100% executable `CREATE OR REPLACE FUNCTION ...` DDL complete with parameter modes, return types, language, and body. Includes legacy fallback for pre-PG11.
    * **MySQL:** Queries `INFORMATION_SCHEMA.ROUTINES` by `ROUTINE_TYPE` and executes `SHOW CREATE FUNCTION` / `SHOW CREATE PROCEDURE` for full definition extraction.
    * **ANSI SQL / Generic:** Extracts `ROUTINE_TYPE` ('FUNCTION' vs 'PROCEDURE') from `INFORMATION_SCHEMA.ROUTINES` and falls back cleanly to JDBC `DatabaseMetaData.getFunctions()` and `DatabaseMetaData.getProcedures()`.
  * **Relational Function Dependencies:** Implemented bidirectional table dependency tracking (`functionDependencies` and `tableUsedByFunctions`), mapping functions referencing tables and tables utilized by functions with word-boundary regex detection.
  * **Trigger Routine Enrichment:** Enhanced trigger definitions to automatically detect and inline the underlying PL/pgSQL function bodies invoked via `EXECUTE FUNCTION` / `EXECUTE PROCEDURE`.
* **Interactive Code Inspector & Routine Editor (`DependencyGraphPanel`):**
  * **Responsive Split View Architecture:** Converted `DependencyGraphPanel` into a continuous `JSplitPane` (tree on left, code inspector and editor on right).
  * **Syntax-Highlighted Editor:** Powered by `RSyntaxTextArea` and `RTextScrollPane` with SQL syntax highlighting, line numbers, code folding, and caret positioning.
  * **Live Save & Apply DDL Engine (Ctrl+S):** Directly executes edited `CREATE OR REPLACE` DDL against the live database connection, updating cached definitions and presenting inline status feedback (green for success, red banner with line-numbered error diagnostics on syntax failure).
  * **Action Controls:** Added `💾 Save & Apply`, `🔄 Revert`, `📋 Copy DDL`, and `⛶ Pop-out Editor` for detached modal editing with expanded screen real estate.
* **Release & Auto-Update Integrity:**
  * Added comprehensive `SHA256SUMS` entries for both standard and versioned executable names (`SchemaSync.exe`, `SchemaSync-v2.4.7.exe`, `SchemaSync-Setup.exe`, `SchemaSync-Setup-v2.4.7.exe`) ensuring seamless 1-click update verification across all client versions.

---

## [v2.4.6] - 2026-11-25
### Self-Healing Windows UAC Elevation Auto-Updater & Cascade Update Dynamic Query Engine
* **Self-Healing Windows UAC Elevation Auto-Updater (`UpdateChecker`):**
  * **Root Cause Fixed:** When SchemaSync is installed in protected system directories such as `C:\Program Files\SchemaSync\`, Windows standard non-elevated user processes have read-only access. In previous builds, the background replacement script (`instant_update_restart.bat` / `update_and_restart.bat`) attempted `copy /y "%staged%" "%target%"` which silently failed with `Access is denied` (errorlevel 1), exhausted retry attempts, and restarted the old binary without updating.
  * **Pre-Flight Write Permission Verification:** Added explicit pre-flight write testing on all target installation directories.
  * **Automatic UAC Elevation:** If target directories require elevated privileges, the update script instantly triggers PowerShell `Start-Process cmd.exe -ArgumentList '/c ""%~f0""' -Verb RunAs` to self-elevate via standard Windows User Account Control (UAC).
  * **Unrestricted Binary Detection (`resolveLocalPatchableBinaries`):** Removed premature `.canWrite()` checks that previously skipped `SchemaSync.exe` in protected directories, allowing both JAR and native EXE binaries to be patched elevated simultaneously.
  * **Global Directory Fallback Discovery:** Added automatic detection for standard installation paths (`%ProgramFiles%\SchemaSync` and `%ProgramFiles(x86)%\SchemaSync`) alongside `%LOCALAPPDATA%`.
* **Inno Setup Installer Administrative Privileges (`installer.iss`):**
  * Configured `PrivilegesRequired=admin` for `SchemaSync-Setup.exe`.
  * Guarantees that installation and manual updates cleanly target `C:\Program Files\SchemaSync`, updating system shortcuts in `C:\Users\Public\Desktop` and `C:\ProgramData\Microsoft\Windows\Start Menu\Programs` without redirecting to user AppData.
* **Cascade Update Dynamic Query & Multi-Dialect Portability (`CascadeUpdateDialog`):**
  * **Dynamic User Filter Resolution:** When an explicit filter or record ID is entered into `filterField`, the dialog re-queries the database immediately rather than falling back to stale pre-selected rows.
  * **Smart Condition Parsing:** Automatically detects raw numeric IDs (e.g. `1` $\to$ `<primary_key> = 1`), handles conditions with or without `WHERE` keyword, and enforces safe bounding with JDBC `stmt.setMaxRows(1000)`.
  * **Universal Cross-Dialect Portability:** Removed hardcoded `" LIMIT 10"` which caused SQL syntax exceptions on database engines that do not support the `LIMIT` keyword (e.g. MS Access, SQL Server).

---

## [v2.4.5] - 2026-11-25
### Multi-Table Cascade Update Studio & Relational Constraint Propagation
* **Multi-Table Cascade Update Engine (`DatabaseManager`):**
  * Implemented an enterprise-grade multi-table relational cascade update engine supporting single-ID, multiple-ID, and composite-key targeting across databases.
  * Recursively discovers all child, grandchild, and related tables referencing target records via foreign key constraints (`getExportedForeignKeys`) and reverse lookups (`getForeignKeys`).
  * Intelligent column mapping: automatically detects matching attribute columns (e.g. `first_name` $\to$ `first_name` exact match, or `customer_first_name`, `user_first_name` suffix matches) in referencing tables.
  * Atomic transactional execution (`executeCascadeUpdatePlan`): wraps all multi-table update statements into a single atomic transaction with dialect-specific referential integrity deferral (`PRAGMA foreign_keys = OFF;` for SQLite, `SET CONSTRAINTS ALL DEFERRED;` for PostgreSQL, `SET FOREIGN_KEY_CHECKS = 0;` for MySQL, `SET REFERENTIAL_INTEGRITY FALSE;` for H2) and automatic rollback on failure.
* **Interactive Cascade Update Studio Dialog (`CascadeUpdateDialog`):**
  * Four dedicated analysis and configuration tabs:
    * **Linked Dependency Tree & Field Diffs:** Visual hierarchical tree of target records and all affected child/parent records with side-by-side Before $\to$ After column inspection highlighted in green.
    * **Column & Table Mapping Configurator:** Interactive table mapping grid with checkable table inclusion, column target dropdowns, and live SQL plan recalculation.
    * **Generated SQL Script:** Syntax-highlighted transactional SQL review with RSyntaxTextArea and one-click clipboard copy.
    * **Affected Tables Breakdown:** Summary table with record counts, target columns, and relational paths.
* **Integrated UI Entry Points:**
  * Added `⚡ Cascade Update` to `BrowseTabPanel` toolbar.
  * Added `⚡ Cascade Update Linked Records...` to `BrowseTabPanel` right-click row context menu.
  * Added `⚡ Cascade...` to `RowInspectorDrawer`.
  * Added `⚡ Multi-Table Cascade Update Studio` to Main application menu (`⋮ More ▾`), Command Palette (<kbd>Ctrl+K</kbd>), and global shortcut (<kbd>Ctrl+Shift+U</kbd>).
* **Automated Unit Tests (`CascadeUpdateTest`):**
  * Added comprehensive JUnit 5 test suite verifying dependency graph discovery, exact and suffix column matching, atomic multi-table execution, table exclusion, and multi-row batch cascade updates.

---

## [v2.4.4] - 2026-11-17
### Responsive Header Bar Layout & Collision-Free Window Resize Architecture
* **Enterprise Responsive Header Bar (`ResponsiveHeaderBarLayout`):**
  * Replaced Swing's standard `BorderLayout(14, 0)` on the application header bar with a dedicated custom `ResponsiveHeaderBarLayout` implementing `LayoutManager2`.
  * **Root Cause Fixed:** When window width was reduced (e.g. 960px half-screen split snap on 1080p, or 850px minimum width), `BorderLayout` computed negative width for the center region (`right - left < 0`). Coupled with `FlowLayout(FlowLayout.CENTER)`, the search pill calculated a negative horizontal offset `(cW - pillW) / 2`, shifting the Quick Jump pill up to 135px leftward directly over the session tab pill (`[O No Database Connected]`) and colliding with the action buttons on the right.
  * **Zero-Overlap Invariant:** East action buttons remain cleanly anchored to the right edge. West brand/session tabs are strictly bounded by `eastX - hgap`. The center region receives non-negative boundaries and is placed in true horizontal center whenever space permits.
  * **Smooth Responsive Hiding & Compression:** When available horizontal space between West and East drops below `minCenterWidth` (110px), the Quick Jump pill is cleanly hidden (`setVisible(false)` and `setBounds(0,0,0,0)`), completely eliminating overlap across all small display resolutions down to the window's minimum width.
  * **Keyboard & Menu Accessibility Maintained:** Quick Jump / Command Palette remains 100% accessible at all times via global keyboard shortcuts (<kbd>Ctrl+K</kbd>, <kbd>Ctrl+P</kbd>) and via a new dedicated item inside the `⋮ More ▾` menu.
  * **Dynamic Component Adaptation (`ResponsiveAdapter`):** Integrated a callback that dynamically compacts East toolbar action buttons (`+ Connect` $\to$ `+`, `⚡ Sandbox` $\to$ `⚡`, `Profiles ▾` $\to$ `Profiles`, and version badge visibility) as window width scales between 1400px, 1120px, 960px, and below.
* **Header Bar Layout Unit Tests (`ResponsiveHeaderBarLayoutTest`):**
  * Added automated JUnit 5 test suite validating layout behavior at 1400px (wide/centered), 1080px (compact/clamped), 850px (narrow/hidden with 0px overlap), 600px (extreme narrow), and responsive adapter callback execution.
* **Synchronized In-App Delta Release Pipeline:**
  * Rebuilt universal binaries (`SchemaSync.jar`, `SchemaSync-patch.jar`, `SchemaSync.exe`, `.deb`, `.rpm`, `SHA256SUMS.txt`) to deliver the responsive layout update instantly to all installed applications.

---

## [v2.4.3] - 2026-11-16
### Configurable SQL Editor Limits, Table Browser Enter-Key Limits & Table Header Render Stability
* **Configurable SQL Editor Query Limits (`SqlEditorPanel`):**
  * Removed the arbitrary hardcoded `stmt.setMaxRows(5000);` limit in SQL query execution.
  * Added a dedicated, user-configurable **`Limit:`** selector directly on the SQL Editor toolbar adjacent to the **Run** and **Run All** buttons.
  * Provided presets: `No Limit (∞)` (default, translates to JDBC `stmt.setMaxRows(0)`), `50,000`, `10,000`, `5,000`, `1,000`, and `100,000`.
  * Fully editable combo box allowing custom numeric limits to be typed directly (e.g. `2500`).
  * Dynamic result tab titles and execution status bar messages indicating `[Capped at X rows]` only when a configured limit is actively hit.
* **Table Browser Limit Field Fixes (`BrowseTabPanel`):**
  * Attached an <kbd>Enter</kbd> key `ActionListener` to the `limitField` to immediately execute data reload on enter.
  * Added placeholder text (`All / ∞`) and informative tooltips explaining row limits.
  * Removed clamp of limits under 100 so user-specified limits (e.g. 50, 500) are honored directly.
  * Added a live row count indicator on the toolbar (`(50 rows, Limit: 50)` / `(1,000+ rows)`).
* **Table Header Compound Border & Zoom Drift Fix (`SmartTableCellRenderer`):**
  * Diagnosed and fixed the table "zooming in" bug when clicking Run Query multiple times.
  * Swing's `DefaultTableCellHeaderRenderer` is a shared singleton `JLabel` across all table headers in FlatLaf/Swing. Repeated calls to `BorderFactory.createCompoundBorder` mutated the singleton's border on each render cycle, compounding padding by $+6\text{px}$ on every run and inflating column widths up to $550\text{px}$.
  * Memoized the original base border via a client property (`SchemaSync.baseHeaderBorder`) on the header component, ensuring header padding is completely idempotent.
  * Added an unwrapper loop in `SmartTableCellRenderer.install()` to prevent stacking nested wrapper renderers.
  * Added regression unit test verifying $0\text{px}$ drift across 50 render cycles.
* **Instant In-Place Delta Auto-Update Pipeline (`UpdateChecker`, `.github/workflows/release.yml`):**
  * Updated release pipeline to include `SchemaSync-patch.jar` (~1.3MB delta unshaded patch) and Linux packages in release assets.
  * Enables installed instances of SchemaSync to automatically download lightweight delta patches and perform instant in-place binary updates without re-downloading the entire installer.

---

## [v2.4.2] - 2026-11-16
### Restored 100-Row Chunked Pagination & Infinite Scrolling Across Data Grids
* **Data Browser Chunked Pagination (`BrowseTabPanel`):**
  * Fully restored the high-performance **"show first 100 rows and fetch more as you scroll"** infinite scrolling pattern in the Data Browser.
  * Replaced blocking virtual model creation and whole-table `SELECT COUNT(*)` queries with lean, incremental `LIMIT 100 OFFSET offset` paging.
  * Added smooth `AdjustmentListener` scroll detection that loads the next 100 rows seamlessly into the table model when near the bottom.
  * Added `browseHasMore` end-of-data detection to prevent superfluous database queries once the table's records have been fully loaded.
* **SQL Editor Result Chunking & Infinite Scroll (`SqlEditorPanel`):**
  * When executing queries that return large result sets, the first 100 rows are rendered into the `TypedTableModel` immediately, allowing the result tab and table to appear in under 5ms with zero UI freeze.
  * Table column adjustments (`SmartTableColumnAdjuster`) and table sorters run instantaneously without having to calculate widths across thousands of cells on the EDT.
  * Implemented smooth infinite scrolling: as the user scrolls down the results table, the next 100 rows are appended dynamically.
  * Added a `⚡ Load All (N)` button in the result bar for instant 1-click loading of all pre-fetched rows.
  * Integrated instant regex/text filtering that automatically expands the full pre-fetched dataset so searches never miss records.
* **Automated Regression Test Suite:**
  * Added unit test coverage in `SqlEditorPanelTest` verifying 100-row chunked rendering, infinite scroll row appending, and the Load All action.
  * Maintained 100% test pass rate across all 154 unit and integration tests.

---

## [v2.4.1] - 2026-11-16
### Zero-Freeze Query Execution, High-Throughput Asynchronous Architecture & Interactive Query Cancellation
* **Zero-Freeze Query Engine (`SqlEditorPanel`, `StatementCancellationMonitor`):**
  * Eliminated all UI freezes, lockups, and unresponsiveness during query execution and general UI interaction.
  * Added an interactive **"⏹ Cancel"** button right beside the query execution progress bar, enabling instant abort of long-running or stuck queries via `Statement.cancel()`.
  * Implemented query execution state locks (`setExecutingState(true)`), disabling the Run, Run All, and Explain buttons during active execution to prevent accidental duplicate queries.
  * Protected UI memory and table rendering with bounded result set fetches (`stmt.setMaxRows(5000)`).
  * Hardened connection health verification before query execution to fast-fail on closed or stale connections.
* **Non-Blocking Asynchronous Persistence & In-Memory Caching (`QueryHistory`, `AppUsageTracker`):**
  * Added thread-safe in-memory caching (`cachedHistory`, `cachedMetaMap`, `UsageStatsData`) to eliminate repeated disk reads during UI navigation.
  * Offloaded query history saves (`query_history.txt`), metadata writes (`query_history_meta.json`), and application usage stats (`app_usage_stats.json`) to background daemon single-threaded executors off the Swing Event Dispatch Thread (EDT).
  * Debounced SQL Editor draft auto-persistence (`sql_editor_draft.sql`) onto virtual background threads.
  * Added synchronous execution safeguards in test mode to guarantee 100% test reliability and clean Windows file-lock handling.
* **Intelligent & Visibility-Guarded Dashboard Metrics (`DashboardPanel`):**
  * Statistics auto-refresh is now strictly guarded to run only when the Dashboard tab is visible on screen (`isShowing()`).
  * Replaced sequential per-table `SELECT COUNT(*)` loops and repeated `DatabaseMetaData` calls with single-query high-speed catalog views (`pg_class` for PostgreSQL, `information_schema.tables` for MySQL).
  * Added strict 1-second query timeouts to row count estimators and an `AtomicBoolean` reentrancy guard to prevent stacked concurrent background refreshes.
* **Embedded Database Lock Prevention (`SessionPoolManager`):**
  * For file-based, lock-sensitive database engines (SQLite and MS Access), pinned sessions now reuse the active leased connection from the connection pool instead of attempting to open competing unpooled connections that caused `SQLITE_BUSY` file locks.
* **Non-Blocking UI Initialization & Connection Badges (`NetworkScannerPanel`, `Main`):**
  * Network scanner local subnet IP discovery runs asynchronously in background daemon tasks rather than blocking EDT startup.
  * Connection pill badge updates on the EDT use cached connection properties instead of executing multiple blocking JDBC calls.
  * Added in-memory profile caching in `ProfileStoreV2` to eliminate redundant disk serialization during connection searches.

---

## [v2.4.0] - 2026-11-16
### PostgreSQL & MySQL Database Auto-Discovery & Zero-Name Instant Connection
* **Server-Wide Catalog Auto-Discovery (`ConnectionUtil`, `DatabaseManager`):**
  * Connect to PostgreSQL or MySQL servers specifying only Host, Port, Username, and Password without needing to manually know or type the database name.
  * Multi-candidate catalog connection fallback for PostgreSQL: connects via default maintenance catalogs (`postgres`, `template1`, or current user identity).
  * System catalog queries filtered by user permissions: executes `SELECT datname FROM pg_database WHERE datistemplate = false AND has_database_privilege(current_user, datname, 'CONNECT') ORDER BY datname;` with automatic fallback to unfiltered query if permissions restrict privilege functions.
  * MySQL/MariaDB database discovery executing `SHOW DATABASES;` at the server root.
  * Fast-fail on authentication failure or connection timeout without blocking UI threads.
* **Modern Database Picker Dialog (`DatabasePickerDialog`):**
  * Interactive modal dialog with real-time instant search and fuzzy filtering (`JTextField` with `DocumentListener`).
  * Custom list renderer with vector database icons, maintenance catalog tags (`postgres (maintenance)`), and current active selection markers (`★ current`).
  * Instant double-click to connect and keyboard shortcuts (`Enter` to select & connect, `Escape` to cancel).
  * Static helper `DatabasePickerDialog.showPicker(...)` returning the selected database string.
* **Ergonomic Connection Profile Manager (`ConnectionManagerDialog`):**
  * Replaced static text field with editable `dbNameCombo` (`JComboBox<String>`) featuring placeholder `(Optional) Leave blank to pick from all databases`.
  * Dedicated **`[ ↻ Fetch DBs ]`** action button to discover and load all available databases into the dropdown.
  * **Zero-Name Instant Connect Flow:** Leaving Database Name blank and clicking **Connect** (or pressing `Enter` on password) automatically queries the server catalog, opens the visual picker, and connects upon selection.
  * **Catalog Verification in Test Connection:** Testing a connection with an empty database name tests the server catalog and populates the database dropdown with discovered schemas.
  * Ergonomic keyboard navigation traversing `Host -> Port -> Username -> Password -> Connect` on `Enter`.

---

## [v2.3.0] - 2026-11-13
### Multi-Connection Database Workspaces & Detachable Floating Windows
* **Multi-Connection Database Session Management (`SessionManager`, `DatabaseSession`):**
  * Concurrent multi-database architecture: manage multiple active database connections concurrently within a single application instance without needing to launch separate OS processes.
  * Full session isolation: each session maintains an independent `DatabaseManager`, HikariCP connection pool, schema metadata cache, and transaction state.
  * Thread-safe session lifecycle: unified event model with `SessionListener` for session additions, activations, detachments, re-attachments, and removals.
* **Modern Workspace Session Tab Bar (`SessionTabBar`):**
  * Chrome/DataGrip-inspired horizontal session tab strip situated directly beneath the header bar.
  * Engine-specific vector badge and live status indicator dot (`🟢 Connected`, `⚪ Disconnected`).
  * Per-session action buttons: 1-click `↗ Detach` into an independent floating window and `✕ Close` session with connection cleanup.
  * Global `+ Connect` action button to open new database connections into new concurrent workspace tabs.
* **Detachable Floating Database Workspaces (`Main`):**
  * Tear off any database tab into an independent top-level floating window for true multi-monitor workflows.
  * Full standalone workbench: each detached window provides complete access to all 13 workspace tabs (`Dashboard`, `SQL Editor`, `Schema Browser`, `Data Operations`, `ER Diagram`, etc.) scoped exclusively to that database.
  * Detached identity badge: header displays a prominent `[ ↗ Detached ]` badge and active connection coordinates.
  * 1-Click Re-attach (`[ ↙ Re-attach to Main ]`): instantly merges the detached workspace back into the main coordinator window.
  * Safe window lifecycle: closing a detached window cleanly returns the session to the main window with zero data or state loss.
* **Vector Icons & UI Enhancements:**
  * Added procedural vector icons `DETACH` (`↗`) and `ATTACH` (`↙`) to `UiIconFactory`.
  * Dynamic panel binding: `SchemaPanel`, `SqlEditorPanel`, `DashboardPanel`, `TableComparePanel`, `DualDatabaseComparePanel`, `ScriptBuilderPanel`, and `DataOpsPanel` updated to seamlessly switch active `DatabaseManager` instances.
  * Automated testing suite: comprehensive unit and visual integration tests (`DatabaseSessionTest`, `SessionManagerTest`, `SessionTabBarTest`, `MultiConnectionWindowRenderTest`).

---

## [v2.2.0] - 2026-11-13
### Complete Dashboard Remake & Smooth Spline Area Chart Component
* **All-New Mission Control Dashboard Architecture (`DashboardPanel`):**
  * Eliminated legacy 12 cramped text-heavy telemetry cards and static table layout.
  * **Live Identity Hero Banner**: Live database engine emblem, database name, connection status pill (`🟢 Live (Read / Write)`), host, port, active user, live ping badge (`⚡ 11 ms`), and interactive **Radial Schema Health Score Dial (`94 / 100`)**.
  * **4 Primary High-Impact KPI Cards**: Catalog Inventory (`48 Tables, 12 Views`), Storage Footprint (`1.42 GB, ~650k Rows`), Query Latency (`14.2 ms Avg, 99.8% Success`), and Pool & Governance (`3 / 10 Active, Safe DML Guard ON`).
  * **Actionable Schema & Performance Insights**: Real-time diagnostic recommendations detecting missing Primary Keys and unindexed foreign keys with 1-click execution shortcuts (`[ Review PKs ]`, `[ Add Index ]`).
  * **Visual Table Storage Footprint**: Top 5 largest tables displayed with proportional gradient progress meters, row count estimates, storage percentages, and double-click navigation into Browse tab.
  * **Executive Studio Launchpad**: 6 modern quick-action tiles with procedural vector icons (`OmniSearch`, `ER Diagram`, `Dual DB Compare`, `Schema Drift`, `Data Masking`, `Mock Data Gen`).
  * **Recent Query Execution Activity**: Live timeline stream displaying recent queries with execution duration badges (`12 ms`), status checkmarks, timestamps, and formatted SQL previews.
* **Smooth Spline Gradient Area Chart Component (`SplineAreaChartPanel`):**
  * Built a custom, pure Java 2D smooth spline area chart component with Catmull-Rom cubic bezier curve interpolation (no jagged lines).
  * Smooth vertical gradient fill (`GradientPaint`) fading down to 0% opacity at baseline, matching modern Cloud Console aesthetics.
  * Multi-metric switcher: Toggle between `Query Volume (Throughput)`, `Avg Latency (ms)`, and `Storage Growth`.
  * Time range filters: Quick toggles for `24h`, `7d`, `30d`, and `12m` timeline.
  * Interactive hover crosshair: Dynamic dashed vertical marker, glowing beacon dot, and floating tooltip showing exact timestamp and metric values.
  * Summary telemetry cards: Peak throughput, lowest latency, 99th percentile, and query error rate.

---

## [v2.2.0] - 2026-11-13
### Visual Design Overhaul ("Best Look Ever") & Modern Developer Experience
* **Procedural High-DPI Vector Icon Suite (`UiIconFactory`):**
  * Built a 100% pure Java 2D vector procedural icon rendering engine producing razor-sharp, anti-aliased icons at any screen resolution or UI scale factor.
  * Vector icons for all 13 workspace tabs (`Dashboard`, `Browse & Search`, `Visual Join Builder`, `Data Operations`, `SQL Editor`, `Activity Monitor`, `Schema Dependencies`, `ER Diagram`, `Script Builder`, `Compare Queries`, `Dual DB Compare`, `SSH / Server`, `AI Assistant`), plus actions (`RUN`, `STOP`, `CONNECT`, `DISCONNECT`, `DATABASE`, `TABLE`, `REFRESH`, `LOCK`, `CHIP_RAM`, `CHART`, etc.).
* **Unified App Header Bar (`Main`):**
  * Replaced legacy top button wraps with a clean 3-section header bar:
    * **West:** Sidebar toggle (`☰`, `Ctrl+B`), high-res app emblem, bold `SchemaSync` brand title, `v2.2.0` badge, and interactive **Connection Status Pill** (`🟢 Engine / Database` with 1-click disconnect `✕`).
    * **Center:** Spotlight Command Search bar (`[ Ctrl K ]`) for rapid table and workbench navigation.
    * **East:** Primary CTA button (`+ Connect`), `Profiles ▾`, `⚡ Sandbox`, `🧰 Studios ▾`, `🎨 Theme ▾`, and `⋮ More ▾` dropdowns.
* **DataGrip / VS Code-Grade Interactive Status Bar (`StatusBar`):**
  * **Left:** Live Engine pill (`🟢 PostgreSQL 17 / my_db` or `⚪ Offline`), Ping latency badge (`⚡ 12 ms` colored green/amber/red), Schema indicator, and Auto-Commit toggle pill (`Auto-Commit: ON` / `MANUAL`).
  * **Center:** Real-time task progress bar and status message label.
  * **Right:** Auto-Save status button (`💾 Auto-Saved`), JVM Heap RAM monitor (`RAM: 142/512 MB` with 1-click Garbage Collection optimization), UI scale zoom indicator (`🔍 100%`), and Query Log drawer toggle (`📜 Log: 0`).
* **New Tokyo Night & Dracula Studio Themes (`ThemeManager`):**
  * Added **`TOKYO_NIGHT`** ("🌃 Tokyo Night") and **`DRACULA`** ("🧛 Dracula Studio") dark themes.
  * Global UI curve styling (`Component.arc=8`, `Button.arc=8`, `TextComponent.arc=8`) and custom window decorations (`JFrame.setDefaultLookAndFeelDecorated(true)`).
* **Glassmorphic Notification Toasts (`NotificationToast`):**
  * Non-intrusive floating toasts docking smoothly at the bottom-right for connection status, clipboard operations, and memory optimizations, replacing disruptive modal dialog popups.
* **Refined Query & Table Toolbars:**
  * Replaced plain text pipe separators (`" | "`) with subtle vertical dividers (`ThemeManager.createToolbarSeparator()`).
  * Styled run and execute buttons with procedural vector play icons and theme-adaptive success green across `BrowseTabPanel`, `VisualJoinTabPanel`, `SqlEditorPanel`, `TableComparePanel`, and `DashboardPanel`.

---

## [v2.0.0] - 2026-11-12
### Major Architecture & Platform Redesign
* **3-Module Maven Reactor Split:**
  * Re-architected SchemaSync from a monolithic structure into a clean, decoupled 3-module reactor:
    * `schemasync-core`: 100% headless engine (zero `javax.swing.*` or `java.awt.*` imports) containing models, crypto, connection management, SQL parsers, diff engines, and SPIs.
    * `schemasync-cli`: Standalone, headless command-line utility powered by Picocli 4.7.6 (`diff`, `drift-check`, `export`) suitable for CI/CD pipelines.
    * `schemasync-ui`: Rich desktop GUI powered by FlatLaf 3.4, MigLayout 11.3, and docking panels.
* **Java 21 LTS Modernization & Virtual Threads:**
  * Bumped `<source>`, `<target>`, and `<release>` across all modules to Java 21 LTS.
  * Replaced heavyweight ThreadPools with `Executors.newVirtualThreadPerTaskExecutor()` in `TaskCoordinator` for high-concurrency database I/O.
  * Modernized data models to Java 21 `record`s (`QueryExecutionMetric`, `DataTypeInfo`, `ConnectionChangedEvent`, `SchemaInvalidatedEvent`, `QueryExecutedEvent`, `TableMutatedEvent`).
* **High-Throughput Connection Pooling (HikariCP 5.1.0):**
  * Added `SessionPoolManager` delivering high-performance HikariCP connection pools for server databases (PostgreSQL, MySQL).
  * Implemented synchronized lease locks for file-based engines (SQLite, MS Access) preventing file corruption while allowing multi-threaded UI access.
  * Provided dual borrowing semantics: `borrowConnection()` for short pooled queries and `openPinnedSession()` for transaction-controlled workbenches.
* **2-Phase Chunked & Canonical SHA-256 Hash Diff Engine:**
  * Added `CanonicalValueNormalizer`, `CompositeKey`, and 256-bit `RowHasher` producing deterministic cryptographic row fingerprints.
  * Built `ChunkedDataComparator` computing chunk-level Merkle hashes across keyspaces to instantly identify matching blocks and isolate dirty row ranges without full-table memory loading.
  * Implemented `PagedResultWindow` (bounded 2,000-row LRU window) and `VirtualResultTableModel` for streaming keyset pagination.
* **Pluggable Database Dialect & Custom JDBC Driver SPIs:**
  * Extended `DatabaseDialect` interface with standard implementations (`PostgreSqlDialect`, `MySqlDialect`, `SqliteDialect`) loaded via Java's `ServiceLoader`.
  * Implemented `DriverClassLoaderManager` and `DriverShim` for dynamic, on-the-fly loading of external JDBC drivers without restarting.
  * Added interactive `DriverManagerDialog` with connection testing and dynamic registry updates.
* **Pluggable Multi-Provider AI SQL Assistant:**
  * Implemented `LlmProvider` SPI with out-of-the-box providers: Ollama (local private LLM), Google Gemini, OpenAI, Anthropic Claude, and OpenRouter.
  * Added `AiKeyVault` for secure, encrypted API key storage.
  * Added `SchemaContextBuilder` enforcing schema-only privacy (never sends table data or rows to external LLM providers).
* **Enterprise Security Vault V2 & Cryptographic Update Verification:**
  * Upgraded `SecretStore` with OS Keyring integration: Windows DPAPI via JNA, macOS Keychain via `/usr/bin/security`, and Linux Secret Service via `secret-tool`.
  * Added AES-256-GCM authenticated encryption with fail-closed decryption semantics in `CryptoUtil` and `ProfileStoreV2`.
  * Added `ReleaseVerifier` with SHA-256 checksum validation and ECDSA P-256 digital signature verification on GitHub Release artifacts.
* **Responsive Layout Modernization (MigLayout 11.3):**
  * Migrated toolbar and compare card layouts in `DualDatabaseComparePanel` and `DataCompareTabPanel` to fluid, responsive MigLayout constraints.
* **Binary Untracking & Automated CI/CD Release Pipeline:**
  * Untracked legacy release binary blobs from Git history and updated `.gitignore`.
  * Added automated cross-platform GitHub Actions release pipeline (`.github/workflows/release.yml`) producing native `jpackage` app-images, Windows executables, Ubuntu `.deb`, and Fedora `.rpm` packages.

---

## [v1.8.4] - 2026-11-06
### Added & Improved
* **Eliminated Massive Vertical Gaps in Data Diff Configuration Toolbar (`DataCompareTabPanel`):**
  * Re-architected `quickTableContainer` layout into a compact `BorderLayout`: database selector row (`rowDbAndTable`) and clauses toolbar (`tbClauses`) are tightly stacked in `quickTableTopRows` (`BoxLayout.Y_AXIS`) docked at `BorderLayout.NORTH`.
  * Positioned dynamic query clauses (`clausesScrollPane`) in `BorderLayout.CENTER`, eliminating empty voids and expanding only when query clauses are active.
  * Re-configured `dataCompareSplit` with `setResizeWeight(0.0)` so window resizing and maximization allocates 100% of vertical expansion to diff tables and comparison results rather than stretching toolbar gaps.
  * Added dynamic split divider positioning (`updateConfigDivider()`): automatically adjusts divider height between `112px` (compact Quick Table mode), `235px` (when clauses are added), and `260px` (SQL editor modes).
* **Fixed Database Connection Card Button Clipping & Overlapping (`DualDatabaseComparePanel`):**
  * Updated connection card dimensions to `460px × 82px` with zero-margin tight padding (`FlowLayout(FlowLayout.LEFT, 2, 0)`), ensuring all 6 database action buttons (`App DB`, `Sandbox`, `Postgres...`, `Snapshot...`, `Disconnect`, and `✕`) sit comfortably on a single line without wrapping, overlapping, or clipping the card border.
  * Upgraded `dbCardsContainer` to `FlowLayout(FlowLayout.LEFT, 8, 2)` and increased `dbCardsScrollPane` preferred height to `92px` to prevent unexpected wrapping and provide smooth horizontal scrolling across N databases.

---

## [v1.8.3] - 2026-11-06
### Added & Improved
* **PostgreSQL Dollar-Quoting (`$$ ... $$` & `$tag$ ... $tag$`) Support in Multi-Statement Execution (`DataCompareTabPanel`):**
  * Enhanced statement splitting (`splitSqlStatements`) to natively preserve PostgreSQL dollar-quoted function bodies, procedural blocks, and triggers. Semicolons inside procedural logic (e.g., custom fuzzy matching `CREATE OR REPLACE FUNCTION ... AS $$ ... $$;`) are preserved without premature splitting.
* **Intelligent Dynamic Key Column Auto-Resolution in Custom SQL Diff (`DataCompareTabPanel`):**
  * Custom comparison queries now dynamically resolve identifier key columns (`#`, `AccountNumber`, `id`, or first common column) directly from query result sets and aliases.
  * Eliminates the requirement to pre-select a physical table column when running arbitrary custom SQL, seamlessly displaying cell-level diffs or switching to the side-by-side view.

---

## [v1.8.2] - 2026-11-06
### Added & Improved
* **Dual Database Compare Advanced Feature Suite (`DualDatabaseComparePanel`, `DataCompareTabPanel`, `DataReconciliationDialog`, `DualDbReportExporter`):**
  * **⇄ Quick Swap Source ↔ Target:** Added 1-click bidirectional swapping of Source and Target database connections and selected tables in both Schema Diff and Live Data Diff tabs.
  * **Dynamic Live Counter Badges:** Added live quantitative counters to filter buttons (`All (N)`, `Differences (N)`, `Modified (N)`, `Identical (N)`) in both Schema and Data diff views.
  * **Direct Schema-to-Data Diff Jump:** Added double-click listener and right-click context menu on schema diff table rows to instantly switch to the Data Diff tab and configure the selected table for comparison.
  * **Safe Transactional Data Reconciliation Dialog (`DataReconciliationDialog`):** Interactive modal dialog previewing SQL dry-run statements (`INSERT`, `UPDATE`, `DELETE`) with syntax highlighting, file export, and atomic execution inside an isolated transaction (`setAutoCommit(false)` with automated rollback on error).
  * **Side-by-Side Visual DDL Split Viewer:** Added tabbed DDL inspector displaying both the Target Migration DDL script and side-by-side source vs target `CREATE TABLE` DDL definitions.
  * **Cross-Engine Smart Type Normalization (`SchemaComparator`):** Intelligent type equivalence matching across database engines (`INT4` ↔ `INTEGER`, `BIGINT` ↔ `INT8`, `VARCHAR(255)` ↔ `TEXT`, `BOOLEAN` ↔ `TINYINT(1)`, `TIMESTAMPTZ` ↔ `TIMESTAMP WITH TIME ZONE`, `DOUBLE PRECISION` ↔ `FLOAT8`).
  * **Interactive HTML & Markdown Audit Report Exporter (`DualDbReportExporter`):** Generates self-contained, publication-ready executive comparison audit reports with summary metric cards, colored status badges, column drift tables, and target migration scripts.
  * **Offline Schema Snapshot Support in Dual DB Compare:** Added `Load Snapshot (.json)...` option to compare live databases directly against saved offline schema snapshots without requiring an active database server.
* **Persistent Minimized Query Log State (`Main`):**
  * Fixed window resize and maximize listeners to strictly preserve the minimized state of the Global Query Log without un-minimizing during app layout adjustments.
* **Smart Content-Based Column Auto-Sizing & Theme Grid Lines:**
  * Auto-adjusts column widths based on exact content and header length (with icon padding and monospace metric calculation) to eliminate column clipping and prevent squished columns in Visual Join Builder and Browse & Search tables.

---

## [v1.8.1] - 2026-11-06
### Added & Improved
* **Comprehensive Workspace Session Snapshot Restore & Recovery (`SessionRecoveryManager`, `RecoveryDialog`, `Main`):**
  * Added **`♻️ Restore Latest Autosaved Snapshot...`**, **`📂 Load Snapshot from File...`**, **`💾 Export Current Snapshot to File...`**, and **`📜 Recent / Archived Snapshots ▾`** directly to the Auto-Save toolbar indicator button and **Command Palette (`Ctrl+K`)**.
  * Upgraded `RecoveryDialog` with interactive manual restore mode showing recoverable work summaries, connected databases, browse tabs, visual join tabs, and query draft previews.
  * Re-architected `restoreSessionSnapshot(...)` with asynchronous sequencing: database connections are re-established on a background worker thread, columns and foreign keys are preloaded in bulk, UI tables are populated, and Browse & Visual Join tabs automatically execute queries and render data grids upon restoration.
  * Added full connection restoration support for all database engines: **SQLite** (`.db`, `.sqlite`, `.sqlite3`), **MS Access** (`.accdb`, `.mdb`), **MySQL / MariaDB**, **PostgreSQL**, and in-memory **H2 Sandbox**.
  * Added `SessionRecoveryManager.listArchivedSnapshots()`, `loadSnapshotFromFile()`, and `saveSnapshotToFile()` with unit test coverage.
* **Schema Drift Snapshot Studio Offline Comparison & Null-Safety (`SchemaDriftDialog`, `SchemaComparator`):**
  * Removed database connection restriction so `SchemaDriftDialog` can be opened at any time.
  * Added offline file-to-file comparison mode: compare **Saved Baseline Snapshot (.schema.json)** against a **Saved Target Snapshot (.schema.json)** without requiring a live database connection.
  * Added **`📂 Load Target Snapshot (.json)`**, **`⇄ Swap Baseline ↔ Target`**, and **`📜 Inspect Tables`** to view schema definitions, tables, and column metadata directly from saved snapshot JSON files.
  * Hardened `SchemaComparator` against `null` types, missing column names, and unexpected metadata to prevent `NullPointerException` during comparison.

---

## [v1.8.0] - 2026-11-06
### Added & Improved
* **Intelligent Content-Based Column Width Auto-Sizing (`SmartTableColumnAdjuster`, `UpdatableTable`, `Main`):**
  * Added `SmartTableColumnAdjuster` to calculate optimal column widths dynamically from cell content lengths and header titles (including `🔑` PK / `🔗` FK icons and sort arrows).
  * Automatically sets `AUTO_RESIZE_OFF` with smooth horizontal scrolling when total column width exceeds the viewport, preventing the "barcode sliver" column squishing in `Visual Join Builder` and data truncation (`2090...`, `GITWA...`) in `Browse & Search`.
  * Added interactive double-click auto-fit on header separators, allowing users to auto-fit individual columns instantly.
  * Added dedicated **`[⚡ Auto-Fit]`** toolbar buttons in both **Browse & Search** and **Visual Join Builder**, and an **`⚡ Auto-Fit All Columns to Content`** action to table context menus.
  * Integrated automatic column width adjustment across `SQL Editor`, `Dual Database Compare`, `Table Compare`, and `Activity Monitor`.
* **Crisp Table Grid & Header Theme Matching (`ThemeManager`, `TableRowUtilities`):**
  * Added preset-specific grid line colors: clean, visible Slate 300 (`#cbd5e1`) for **Solar Daylight (Light Mode)** and coordinated navy slate for all Dark Mode presets (**Midnight Blue**, **Emerald Studio**, **Obsidian Slate**, **Cyber Amethyst**).
  * Explicitly synchronized `setShowGrid(true)`, horizontal/vertical grid lines, cell spacing, and row header borders across live tables and scroll viewports.
* **High-Contrast Data Visibility & Semantic Badges (`SmartTableCellRenderer`):**
  * Tuned cell text foreground to deep Slate 900 (`#0f172a`) in Light Mode and crisp Slate 100 (`#f1f5f9`) in Dark Mode for maximum legibility.
  * Redesigned `NULL` badges with high-contrast text (`#475569` bold on `#f1f5f9` with `#cbd5e1` border in Light Mode, WCAG > 4.8:1 contrast).
  * Enhanced monospaced numeric formatting, boolean badges (`● true` / `○ false`), and date/timestamp highlighting.

---

## [v1.7.9] - 2026-11-06
### Added & Improved
* **Fixed-Width Semantic Clause Badges & Aligned Grid Columns (`ClauseBadgeFactory`, `Main`, `DataCompareTabPanel`):**
  * Added `ClauseBadgeFactory` with theme-aware `96px × 26px` semantic clause badges (`🔗 JOIN`, `↳ ON`, `↳ AND`, `➕ TABLE`, `🔍 WHERE`, `↕ ORDER`, `📂 GROUP`, `🎯 HAVING`, `∑ AGG`, `🪟 OVER`) that adapt automatically to both Dark Mode and Solar Daylight (Light Mode).
  * Standardized fixed column widths across all stacked clause rows (`PREFIX_WIDTH = 96`, `TABLE_WIDTH = 148`, `DOT_WIDTH = 18`, `COLUMN_WIDTH = 168`, `OPERATOR_WIDTH = 94`, `VALUE_WIDTH = 165`) in **Visual Join Builder**, **Browse & Search**, **Subquery Clauses Builder**, and **Dual DB Compare** so table, column, operator, and value inputs align in a clean vertical grid.
  * Fixed `WherePanel` value input visibility when restoring saved session tabs (`restoreWhereState` / `updateInControlsLayout`) so `=` and comparison conditions always display their value text box, and automatically promote the second `WHERE` / `HAVING` row to display the semantic `🔍 WHERE` / `🎯 HAVING` badge when the first row is removed.
  * Unified `ORDER BY` rows into the main clause scroll container in **Visual Join Builder**.

---

## [v1.7.8] - 2026-11-06
### Fixed & Improved
* **Close Every Tab Including the Last Tab Across All Modules (`MultiTabContainer`, `DualDatabaseComparePanel`, `SshTerminalPanel`, `SqlEditorPanel`, `Main`):**
  * Removed restrictions blocking closing the final tab (`Browse 1`, `Join 1`, `Compare Session 1`, `Terminal 1`) so every tab in every module can be closed freely via its `✕` button, middle-click, or right-click menu.
  * Added **`✕ Close All`** toolbar buttons and right-click context menus (**`Close Tab`**, **`Close Other Tabs`**, **`Close All Tabs`**) across **Browse & Search**, **Visual Join Builder**, **Dual DB Compare**, **SSH / Server**, and **SQL Editor Result Tabs**, plus clean empty-state views and automatic tab creation when selecting a table after closing all tabs.
* **Light Mode (`☀️ Solar Daylight`) Data Grid & Viewport Sync (`ThemeManager`, `SmartTableCellRenderer`, `TableRowUtilities`):**
  * Wrapped all `Table.*`, `TableHeader.*`, `Viewport.*`, and `ScrollPane.*` defaults in `ColorUIResource` and added recursive `ThemeManager.syncComponentTreeThemeColors(...)` so `JTable` grids, row number gutters, and scroll viewports immediately switch to crisp white/light-zebra colors in Light Mode.
* **Composite Font Emoji/Symbol Fallback & Release Notes Encoding Sanitizer (`ThemeManager`, `UpdateChecker`):**
  * Preserved OS composite font fallback chains (`FontUtils.getCompositeFont`) during UI scaling and custom button font creation so all emojis and geometric symbols render cleanly on Windows.
  * Added `UpdateChecker.repairMojibake(...)` and `UpdateChecker.formatReleaseNotesForDisplay(...)` to automatically repair UTF-8/Windows-1252 encoding artifacts and format Markdown in the In-App Update Dialog.

---

## [v1.7.7] - 2026-11-05
### Added & Improved
* **TablePlus / DataGrip-Style Modern IDE UI Suite (`ThemeManager`, `SmartTableCellRenderer`, `CommandPaletteDialog`, `RowInspectorDrawer`, `Main`):**
  * **⚡ Command Palette & Quick Table Switcher (`Ctrl+K` / `Ctrl+P`):** Instant multi-token Spotlight search across all database tables, workbench tabs, studio dialogs, theme presets, and interface zoom levels.
  * **📊 Smart Semantic Data Grid Rendering (`SmartTableCellRenderer`):** Renders `NULL` values as rounded italic pill badges, booleans (`true`/`false`) as colored status pills, numbers right-aligned in monospace font, `🔑 PK` / `🔗 FK` icons in column headers, `26px` comfortable row height, zebra row striping, and smooth mouse-hover row highlighting.
  * **📐 Side-by-Side Row Inspector & Quick Editor Drawer (`RowInspectorDrawer`):** Toggleable right-hand sidebar in `Browse & Search` that inspects any clicked row with live column filtering, `NULL` toggles, 1-click field copy, and parameterized `Ctrl+S` in-place saving.
  * **🎛️ Compact Grid Mode & Streamlined Top Header:** Added a 1-click **`▲ Compact Grid`** toggle with live active clause badges (`WHERE (N) | ORDER (N) | JOIN (N)`) in `Browse & Search` and `Visual Join Builder`, plus a grouped **`🧰 Studios & Tools ▾`** menu and **`🎨 Theme ▾`** selector (**Midnight Blue**, **Emerald Studio**, **Obsidian Slate**, **Cyber Amethyst**, **Solar Daylight**, and **90%–125% UI Zoom**).

---

## [v1.7.6] - 2026-11-05
### Added & Improved
* **3-in-1 Instant Update Engine (`UpdateChecker`, `Main`):**
  * **49× Smaller Delta Patch (`SchemaSync-patch.jar`, ~1.17 MB):** Publishes a lightweight classes-only delta JAR alongside the full installer, downloading in under 1 second and patching only `com/dbtool/` classes inside the existing `SchemaSync.jar` or `SchemaSync.exe` while preserving 55 MB of cached third-party libraries.
  * **Silent Background Pre-Download & Staging (`✨ Update Ready — Restart`):** Automatically stages updates in `~/.schemasync/updates/staged/` in the background and illuminates a 1-click **✨ Update Ready (vX.Y.Z) — Restart** toolbar badge with zero download wait.
  * **Direct Binary Swap (No Setup Wizard):** Applies staged updates directly in-place to `SchemaSync.jar` and Launch4j `SchemaSync.exe` (preserving the Windows PE executable header) and relaunches immediately.
* **Live Search Bar in All Column Selector Dialogs (`Main.BrowseTab`, `Main.VisualJoinTab`, `DataCompareTabPanel`):**
  * Added an instant **🔍 Search** filter bar with a `✕` Clear button and auto-focus to **Select Columns** (`Browse & Search`), **Select Join Columns** (`Visual Join Builder`), and **Select Columns to Compare** (`Dual DB Compare`).
  * In `Select Join Columns`, filters across all joined table tabs simultaneously, shows live match count badges on each tab (`table_name (N)`), and auto-switches to the first matching tab.
  * Made `Select All`, `Unselect All`, `Select All (Tab)`, and `Unselect All (Tab)` filter-aware (toggling only visible matching columns when a search filter is active) and added a live `Selected: X / Y` footer counter.

---

## [v1.7.5] - 2026-11-05
### Fixed & Improved
* **Resizable & Scrollable Update Row / Insert Row Dialogs (`Main.BrowseTab`):**
  * Replaced the non-resizable `JOptionPane.showConfirmDialog` with a fully resizable modal `JDialog` (`showResizableRowFormDialog`) so wide tables (30+ columns) never overflow off the bottom of the screen behind the taskbar.
  * Added smooth vertical and horizontal scrolling (`JScrollPane` with 18px mouse-wheel unit increments) and horizontally stretching `GridBagLayout` fields when resizing the dialog.
  * Added an instant **🔍 Filter columns** search bar at the top of the dialog to filter form fields by column name on the fly.
  * Pinned the **Update Row / Insert Row** (`Enter`) and **Cancel** (`Esc`) action buttons in the bottom bar so they remain permanently visible without scrolling.

---

## [v1.7.4] - 2026-10-28
### Added
* **Executive Application Usage & Telemetry Statistics Suite (`DashboardPanel`, `AppUsageTracker`):**
  * **12 Live Telemetry Cards (3×4 Grid):**
    * **🚀 Sessions & Uptime:** Total sessions launched, active usage days, consecutive-day streak (`🔥 Xd`), live session timer, and cumulative usage duration.
    * **📈 Queries Executed & Daily Volume:** All-time queries, current session count, and daily breakdown (`Today`, `Yesterday`, `Last 7 Days`).
    * **✅ Query Success Rate:** Percentage of successful executions vs. errors.
    * **⏱️ Latency & Percentiles:** Average, Median (`P50`), 95th-Percentile (`P95`), and Peak (`Max`) query execution latency (`ms`).
    * **🐢 Slow Queries & Row Volume:** Slow query counters (`>= 500 ms` & `>= 1000 ms` with slowest SQL preview tooltip) plus cumulative **Rows Read (`SELECT`) vs. Rows Mutated (`INSERT`/`UPDATE`/`DELETE`)**.
    * **📊 SQL Workload Mix:** Breakdown across `SELECT / DQL`, `DML`, `DDL`, and `EXPLAIN`.
    * **🛡️ Safety & Linter Governance:** Unfiltered destructive `UPDATE`/`DELETE` queries intercepted/previewed, static SQL linter issues detected & auto-fixes applied, PII rows masked, and Schema Drift snapshots/migrations generated.
    * **🔄 Data Movement & CodeGen:** DB connections opened, exports performed, CSV/Excel rows imported, synthetic mock rows generated, Dual-DB comparisons run, and ORM entity models generated.
    * **🔥 Most Queried Table:** Automatic SQL table extraction (`FROM`, `JOIN`, `INTO`, `UPDATE`, `TABLE`) ranking top queried tables.
    * **🏆 Most Used Tool & DB Engine:** Top workbench tool and top database engine (`PostgreSQL`, `MySQL`, `SQLite`, `MS Access`, `H2`).
    * **🔖 Saved & Pinned Library:** Saved query count, history buffer count, and `⭐ Pinned` favorites.
    * **🧠 JVM Memory & Cache Health:** Live JVM Heap RAM (`Used MB / Max MB (%)`) with 1-click **⚡ Optimize Memory (Run GC)** button.
  * **📊 Comprehensive Usage & Telemetry Breakdown Table:** Interactive **Filter Category** dropdown (`All Categories`, `🛠️ Workbench Tools`, `🔥 Hot Queried Tables`, `⚡ SQL Workload`, `📅 Daily Activity (7d)`, `🛡️ Safety & Data Movement`, `🗄️ DB Engines & Column Types`) with percentage progress bars and 1-click **🧹 Reset Usage Stats**.
  * **🗄️ Deep Schema Quality & Column Type Distribution:** Tracks Populated vs. Empty tables, Tables Missing Primary Keys, Orphan/Isolated tables (`0` incoming & outgoing FKs), In-Memory Metadata Cache counts (`Tables | Columns | FKs`), and Column Data-Type Distribution (`Text/VARCHAR`, `Numeric`, `Date/Time`, `Boolean`, `JSON/Binary/Other`).

---

## [v1.7.3] - 2026-10-27
### Added
* **Smart SQL Authoring & Editor Intelligence (`SqlEditorPanel`, `SqlFormatter`, `SqlQueryAnalyzer`):**
  * **Multi-Tab SQL Scratchpads:** Added a scratchpad tab bar (`Query 1`, `Query 2`, `+ New Tab`) inside the SQL Editor for working across multiple concurrent SQL scripts.
  * **Context-Aware SQL Autocomplete (`Ctrl+Space`):** Resolves table aliases (`FROM employees e`), suggests table-specific columns (`e.first_name`), and auto-completes Foreign Key `JOIN ... ON` conditions.
  * **Parameterized Query Variables (`:param` / `${param}`):** Automatically prompts for named variables on query run and remembers previous values while preserving PostgreSQL `::type` casts.
  * **1-Click Format (`✨ Format`, `Ctrl+Shift+F`) & `⭐ Expand *`:** Formats complex queries cleanly and expands `SELECT *` into explicit table column names.
* **Static Query Linter & Destructive DML Safety (`SqlQueryAnalyzer`):**
  * **🔍 Lint & Analyze:** Detects unfiltered `UPDATE`/`DELETE` queries, `SELECT *`, non-sargable `WHERE` functions (`UPPER(col) = ...`), leading wildcard `LIKE '%...'`, Cartesian joins, and missing `LIMIT` clauses with 1-click auto-fixes.
  * **🛡️ Dry-Run Preview & Unfiltered DML Guardrail:** Intercepts `UPDATE`/`DELETE` statements without a `WHERE` clause before execution and converts DML into safe `SELECT *` preview queries to inspect affected rows first.
* **Interactive Result Grid Power Tools (`SqlEditorPanel`, `SqlInsertGenerator`):**
  * **Instant Client-Side Filter Bar:** Live substring/regex filtering above every result tab without re-querying the database.
  * **Live Selection Statistics Footer:** Real-time calculation of `Selected Rows`, `Cells`, `Nulls`, `Numeric Count`, `Sum`, `Avg`, `Min`, and `Max` as cells/rows are highlighted.
  * **Extended Row Copying (`UPDATE`, `JSON`, `Markdown`):** Context menu in Browse, Join, and SQL Editor result tables now supports **Copy Row as SQL UPDATE**, **Copy Selected as JSON Array**, and **Copy Selected as Markdown Table** alongside **Copy Row as SQL INSERT** (omitting Primary Key by default).
* **Upgraded Query History & Favorites (`QueryHistory`):**
  * Live search filter box, `⭐ Pinned` favorites filter, execution telemetry badges (`[ms, rows]`), and context menu to Pin/Unpin or promote history items to Named Saved Queries.

---

## [v1.7.2] - 2026-10-27
### Added
* **Smart SQL INSERT Row Copying (`SqlInsertGenerator`):**
  * When using **Copy Row as SQL INSERT** on table rows in Browse, Join, or SQL Editor results, primary key / identity / auto-increment columns (e.g. `id`, `SERIAL`, `AUTO_INCREMENT`) are automatically omitted from the generated `INSERT INTO ...` statement.
  * Eliminates unique constraint violations and duplicate key errors when duplicating existing rows or copying test records.
  * Added secondary option **Copy Row as SQL INSERT (Include Primary Key)** in the context menu when explicit primary key insertion is required.

---

## [v1.7.1] - 2026-10-22
### Added
* **Dual DB Compare Unified SQL Mode ("One Query Affects All Databases"):** Added a unified query mode to `DualDatabaseComparePanel` and `DataCompareTabPanel` alongside Quick Table Match and Custom SQL Query modes:
  * Allows writing ONE SQL statement that executes simultaneously across all connected databases in the pool.
  * **SELECT Data Diff:** Concurrently queries all target databases, auto-detects primary/key columns, and displays side-by-side tables and cell-level unified diffs.
  * **Multi-DB DML/DDL Execution:** Safely executes `UPDATE`, `INSERT`, `DELETE`, `CREATE`, `ALTER`, and `DROP` statements across all databases with safety confirmation prompts, transaction-safe multi-statement script splitting, and automatic catalog cache invalidation.
  * **Execution Results & Audit Tab (`⚡ Execution Results (All DBs)`):** Dedicated results log displaying per-database status, rows affected, latency (ms), and diagnostic messages.
  * **Shortcut:** `Ctrl+Enter` directly triggers execution across all connected databases from the query editor.

---

## [v1.7.0] - 2026-10-21
### Added
* **Complete System Documentation Suite:** Added comprehensive architecture documentation in `docs/`:
  * [`docs/codebase-map.md`](codebase-map.md): Package, class, and method inventory across all modules.
  * [`docs/tech-stack-integration.md`](tech-stack-integration.md): Deep-dive into all 20+ technologies and cross-cutting synergy workflows.
  * [`docs/architecture.md`](architecture.md), [`docs/supported-databases.md`](supported-databases.md), [`docs/features.md`](features.md), [`docs/security.md`](security.md), [`docs/installation-and-packaging.md`](installation-and-packaging.md), [`docs/troubleshooting.md`](troubleshooting.md), and [`docs/api-and-cli.md`](api-and-cli.md).
* **Lightweight 54MB Setup Packaging:** Optimized Inno Setup configuration to eliminate duplicate payload embedding, cutting installer size in half while maintaining full Smart App Control compatibility.

### Fixed
* **Windows 11 Smart App Control (Error 4551):** Seamless execution via signed Adoptium Temurin `javaw.exe` runtime.
* **Column Deduplication:** Resolved multi-schema duplicate column names in browse and join checkbox selectors.
* **Installer Adoptium Auto-Download:** Switched download endpoint to official Adoptium `.msi` URL with `PrepareToInstall` pre-install check.

---

## [v1.6.9] - 2026-10-20
### Fixed
* **Column Deduplication in Selectors & Queries:** Resolved an issue where table column names were duplicated in the column selection checkbox dialog and generated duplicate column names in SQL `SELECT` / `JOIN` clauses. Added schema isolation in metadata caching and converted column collectors to deduplicated `LinkedHashSet` instances.
* **Windows 11 Smart App Control (Error 4551):** Configured the Windows installer to create shortcuts that target Microsoft-trusted, digitally signed `javaw.exe`, providing 100% compliance with Windows 11 Smart App Control while preserving the native window icon and `SchemaSync.DatabaseTool` taskbar grouping.
* **Installer Adoptium Java 21 Auto-Download:** Corrected the Adoptium API endpoint from `/binary/` to `/installer/` so setup downloads the official `.msi` package. Shifted Java detection into `PrepareToInstall` to ensure Java 21 installs before shortcuts are generated.
* **Password-Free 1-Click Update on Linux:** Enabled user-space update caching (`~/.local/share/schemasync/`) so Ubuntu (`.deb`) and Fedora (`.rpm`) users can update in 1 click without root/sudo password prompts.

---

## [v1.6.8] - 2026-10-18
### Added
* **Ubuntu Desktop Linux Support (`.deb`):** Introduced official Debian/Ubuntu `.deb` packages with automatic OpenJDK dependency management, `/usr/bin/schemasync` command-line integration, and GNOME App Grid launchers.
* **Cross-Platform Update Engine:** Unified the 1-Click Update & Restart experience across Windows and Linux.

---

## [v1.6.4] - 2026-10-14
### Added
* **Native Fedora 44 RPM Package (`.rpm`):** Added native RPM packaging installable via `dnf` with `/usr/bin/schemasync` system link.
* **Wayland Dock Icon Binding:** Resolved the generic grey icon issue on Fedora Wayland GNOME sessions via `awtAppClassName` matching and `--add-opens java.desktop/sun.awt.X11=ALL-UNNAMED`.
* **Automatic SQL Editor Session Recovery:** Added background draft debouncing to `Documents/SchemaSyncSaves/sql_editor_draft.sql`, recovering work after reboots or updates.
* **Persistent Query History:** Relocated query history to `Documents/SchemaSyncSaves/` with 100-entry capacity.

---

## [v1.5.0] - 2026-10-01
### Added
* **Sensitive Data Masking & Anonymization Studio:** Introduced GDPR and HIPAA-compliant data masking with automatic PII pattern detection (emails, phones, credit cards, names, SSNs) and sanitized SQL/CSV export.
* **Enterprise AES-256-GCM Credential Vault:** Military-grade encrypted connection storage with PBKDF2-HMAC-SHA256 key derivation, zero-knowledge master password protection, and encrypted `.schemasync.vault` team sharing.

---

## [v1.4.0] - 2026-09-24
### Added
* **Interactive ER Diagram & Architecture Visualizer:** High-contrast relationship graphing powered by `JGraphX` with Hierarchical, Organic, and Circular layouts. Added high-DPI PNG export and Mermaid.js Markdown ERD generation.
* **Database Performance & Index Advisor:** Detects unindexed foreign keys causing slow `JOIN` scans, redundant composite indexes, missing primary keys, and high-cardinality candidate search columns with 1-click execution.

---

## [v1.3.0] - 2026-09-20
### Added
* **Schema Drift & Reversible Migration Studio:** Capture portable `.schema.json` snapshots, inspect schema drift across environments, and generate atomic reversible **UP** and **DOWN** migration DDL scripts with **Dry-Run Mode** testing.
* **Instant ORM & Entity Code Generator:** Right-click any table to produce production-ready backend models for Spring Boot JPA (`@Entity`), Java Records, Prisma Schema, Drizzle ORM, SQLAlchemy, Pydantic (v2), and C# EF Core.

---

## [v1.2.0] - 2026-09-17
### Added
* **Visual Data Charting:** Interactive Bar, Line, and Donut charts with image and clipboard export.
* **Smart Drag-and-Drop CSV & Excel Importer:** Drag & drop `.csv`, `.tsv`, or `.xlsx` files with automatic column mapping, first-20-rows preview, batch inserts, and single-transaction rollback safety.
* **Synthetic Realistic Mock Data Generator:** Generate 10 to 10,000 realistic records with relational foreign-key sampling from existing parent tables.
* **Recursive FK Dependency Inspector & Safe Cascade Delete:** Interactive visual tree of child dependencies with reverse-topological deletion plans.

---

## [v1.1.0] - 2026-09-15
### Added
* **Visual Join Builder:** Multi-table relational query builder with automatic foreign-key discovery and bidirectional `JSqlParser` reverse SQL loading.
* **Query Profiler & Latency Bottleneck Analyzer:** Microsecond latency logging, bottleneck threshold warnings (`> 100ms`, `> 500ms`), and execution plan visualization (`EXPLAIN`).
* **Activity Monitor & Live PID Inspector:** Real-time database server activity tracking with 1-click backend PID query cancellation.
* **SSH Terminal & SFTP Transfer Client:** Built-in server management tab powered by `JSch`.

---

## [v1.0.0] - 2026-09-14
### Initial Release
* Multi-database connectivity for PostgreSQL, MySQL, SQLite, MS Access (.accdb), and embedded H2.
* Table Browser with custom WHERE filtering, search, and inline cell editing.
* Transaction control (Commit, Rollback, Auto-Commit toggle).
* Script Builder with psql emulation (`\set`, `\gset`, `\echo`).
* Exporting to CSV, Excel (`.xlsx`), PDF, and SQL `INSERT` statements.
