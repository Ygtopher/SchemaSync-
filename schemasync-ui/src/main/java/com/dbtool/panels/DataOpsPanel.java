package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.ui.components.SearchableComboBox;
import com.dbtool.ui.components.WrapLayout;
import com.dbtool.util.ThemeManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/**
 * Data Operations Panel — Categorized DML/DDL/Admin command studio with:
 * - Categorized operation pill bar + dialect-aware Postgres/MySQL/SQLite guards
 * - Searchable table & column pickers
 * - Multi-condition WHERE builder & multi-column SET builder
 * - Smart FK auto-join for UPDATE + JOIN
 * - Guided column form & raw batch VALUES for INSERT / UPSERT
 * - Dry-Run Affected Rows preview (COUNT + LIMIT 50 table)
 * - Transaction Sandbox banner (Auto-Commit OFF / Commit / Rollback)
 * - Destructive action guardrails (table-name verification for TRUNCATE / DROP / full DELETE)
 * - Syntax-highlighted RSyntaxTextArea with Edit SQL toggle & Open in SQL Editor
 * - Searchable & re-loadable Query History
 */
public class DataOpsPanel extends JPanel {

    private DatabaseManager dbManager;
    private Consumer<String> onOpenInSqlEditor;

    public void setDbManager(DatabaseManager dbManager) {
        this.dbManager = dbManager;
        refreshTables();
    }

    public DatabaseManager getDbManager() {
        return dbManager;
    }

    public void setOnOpenInSqlEditor(Consumer<String> callback) {
        this.onOpenInSqlEditor = callback;
    }

    // ── Operation / table selectors (operationCb preserved for test/reflection compatibility) ──
    private static final String[] OPERATIONS = {
        "UPDATE", "UPDATE + JOIN", "DELETE", "ALTER TABLE", "TRUNCATE", "CREATE INDEX",
        "INSERT / UPSERT", "REFRESH MATERIALIZED VIEW", "VACUUM / ANALYZE",
        "TRANSACTION ISOLATION", "ADVISORY LOCK", "LISTEN / NOTIFY"
    };
    private static final Set<String> PG_ONLY_OPS = Set.of(
        "REFRESH MATERIALIZED VIEW", "VACUUM / ANALYZE", "ADVISORY LOCK", "LISTEN / NOTIFY"
    );

    private final JComboBox<String> operationCb = new JComboBox<>(OPERATIONS);
    private final Map<String, JToggleButton> opPillButtons = new LinkedHashMap<>();
    private final ButtonGroup opPillGroup = new ButtonGroup();

    private final SearchableComboBox<String> mainTableCb = new SearchableComboBox<>();
    private final SearchableComboBox<String> juJoinCb    = new SearchableComboBox<>();

    // ── Shared SET rows (for UPDATE and UPDATE+JOIN) ──────────────────
    private final JPanel       juSetRowsCtr = new JPanel();
    private final List<SetRow> juSetRows    = new ArrayList<>();

    // ── Shared Multi-Condition WHERE rows (UPDATE, UPDATE+JOIN, DELETE) ──
    private final JPanel         whereSection   = new JPanel(new BorderLayout(4, 0));
    private final JPanel         whereRowsCtr   = new JPanel();
    private final List<WhereRow> whereRows      = new ArrayList<>();

    // ── UPDATE + JOIN ─────────────────────────────────────────────────
    private final JComboBox<String>          juTypeCb   = new JComboBox<>(new String[]{"JOIN", "INNER JOIN", "LEFT JOIN", "CROSS APPLY", "LATERAL"});
    private final SearchableComboBox<String> juOnMainCb = new SearchableComboBox<>();
    private final SearchableComboBox<String> juOnJoinCb = new SearchableComboBox<>();

    // ── ALTER TABLE ───────────────────────────────────────────────────
    private final JComboBox<String>          alterOpCb       = new JComboBox<>(new String[]{
        "Add Column", "Rename Column", "Drop Column", "Rename Table", "Change Column Type"
    });
    private final SearchableComboBox<String> alterOldColCb   = new SearchableComboBox<>();
    private final JTextField                 alterNewNameFld = new JTextField(16);
    private final JTextField                 alterTypeFld    = new JTextField(12);

    // ── CREATE INDEX ──────────────────────────────────────────────────
    private final JTextField                 indexNameFld    = new JTextField(14);
    private final SearchableComboBox<String> indexColCb      = new SearchableComboBox<>();
    private final JCheckBox                  indexUniqueCb   = new JCheckBox("UNIQUE");
    private final JComboBox<String>          indexTypeCb     = new JComboBox<>(new String[]{
        "BTREE (Default)", "GIN (Full-Text/JSONB)", "BRIN (Large Time-Series)", "HASH", "GiST", "SP-GiST"
    });
    private final JTextField                 indexIncludeFld = new JTextField(12);
    private final JTextField                 indexWhereFld   = new JTextField(16);

    // ── INSERT / UPSERT ───────────────────────────────────────────────
    private final JToggleButton              guidedInsertToggle  = new JToggleButton("📋 Guided Columns", true);
    private final JPanel                     guidedInsertCtr     = new JPanel();
    private final List<InsertColRow>         guidedInsertRows    = new ArrayList<>();
    private final JPanel                     rawInsertPanel      = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    private final JTextField                 upsertValuesFld     = new JTextField("(1, 'Sample', 100)", 24);
    private final SearchableComboBox<String> upsertConflictColCb = new SearchableComboBox<>();
    private final JComboBox<String>          upsertActionCb      = new JComboBox<>(new String[]{
        "DO UPDATE (Upsert)", "DO NOTHING", "ON DUPLICATE KEY UPDATE (MySQL)"
    });
    private final JTextField                 upsertSetFld        = new JTextField("updated_at = NOW()", 20);

    // ── REFRESH MATERIALIZED VIEW ─────────────────────────────────────
    private final JTextField matViewNameFld        = new JTextField(16);
    private final JCheckBox  matViewConcurrentlyCb = new JCheckBox("CONCURRENTLY");
    private final JCheckBox  matViewWithDataCb     = new JCheckBox("WITH DATA", true);

    // ── VACUUM / ANALYZE ──────────────────────────────────────────────
    private final JComboBox<String> vacuumModeCb  = new JComboBox<>(new String[]{
        "VACUUM", "VACUUM ANALYZE", "VACUUM FULL", "VACUUM (FREEZE, VERBOSE)", "ANALYZE"
    });
    private final JComboBox<String> vacuumScopeCb = new JComboBox<>(new String[]{
        "Selected Table", "Entire Database"
    });

    // ── TRANSACTION ISOLATION ─────────────────────────────────────────
    private final JComboBox<String> isolationLevelCb  = new JComboBox<>(new String[]{
        "READ COMMITTED (Default)", "REPEATABLE READ", "SERIALIZABLE", "READ UNCOMMITTED"
    });
    private final JComboBox<String> isolationAccessCb = new JComboBox<>(new String[]{
        "READ WRITE", "READ ONLY"
    });
    private final JComboBox<String> isolationScopeCb  = new JComboBox<>(new String[]{
        "TRANSACTION", "SESSION"
    });

    // ── ADVISORY LOCK ─────────────────────────────────────────────────
    private final JComboBox<String> advisoryFuncCb = new JComboBox<>(new String[]{
        "pg_advisory_lock", "pg_try_advisory_lock", "pg_advisory_unlock", "pg_advisory_xact_lock", "pg_try_advisory_xact_lock"
    });
    private final JTextField advisoryKeyFld = new JTextField("42", 10);

    // ── LISTEN / NOTIFY ───────────────────────────────────────────────
    private final JComboBox<String> pubsubOpCb       = new JComboBox<>(new String[]{
        "NOTIFY", "LISTEN", "UNLISTEN", "UNLISTEN *"
    });
    private final JTextField pubsubChanFld    = new JTextField("orders_changed", 14);
    private final JTextField pubsubPayloadFld = new JTextField("order 123 updated", 16);

    // ── Syntax-Highlighted SQL Preview & Edit Toggle ──────────────────
    private final RSyntaxTextArea sqlPreview = new RSyntaxTextArea(6, 80);
    private final JToggleButton   editSqlCb  = new JToggleButton("✏️ Edit SQL");

    // ── Transaction Sandbox Banner ────────────────────────────────────
    private final JPanel    txBanner       = new JPanel(new BorderLayout(8, 0));
    private final JLabel    txBannerLbl    = new JLabel();
    private final JCheckBox autoCommitCb   = new JCheckBox("Auto-Commit", true);
    private final JButton   commitBtn      = new JButton("✅ Commit");
    private final JButton   rollbackBtn    = new JButton("↩️ Rollback");
    private int uncommittedRowsAffected = 0;

    // ── Query History (with live search filter) ───────────────────────
    private static class HistoryEntry {
        final String timestamp;
        final String sql;
        HistoryEntry(String timestamp, String sql) {
            this.timestamp = timestamp;
            this.sql = sql;
        }
        String displayText() {
            return "[" + timestamp + "]  " + sql.replaceAll("\\s+", " ").trim();
        }
    }
    private final List<HistoryEntry>       allHistory     = new ArrayList<>();
    private final List<HistoryEntry>       visibleHistory = new ArrayList<>();
    private final DefaultListModel<String> historyModel   = new DefaultListModel<>();
    private final JList<String>            historyJList   = new JList<>(historyModel);
    private final JTextField               historySearchFld = new JTextField();

    // ── Status & Layout ───────────────────────────────────────────────
    private final JLabel     statusLbl  = new JLabel("Connect to a database to use this panel.");
    private final CardLayout cardLayout = new CardLayout() {
        @Override
        public Dimension preferredLayoutSize(Container parent) {
            synchronized (parent.getTreeLock()) {
                for (Component comp : parent.getComponents()) {
                    if (comp.isVisible()) {
                        Dimension d = comp.getPreferredSize();
                        Insets in = parent.getInsets();
                        return new Dimension(d.width + in.left + in.right, d.height + in.top + in.bottom);
                    }
                }
            }
            return super.preferredLayoutSize(parent);
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return preferredLayoutSize(parent);
        }
    };
    private final JPanel     cardPanel  = new JPanel(cardLayout);
    private final JPanel     setSection = new JPanel(new BorderLayout(4, 0));
    private JButton          dryRunBtn;

    public DataOpsPanel(DatabaseManager dbManager) {
        this.dbManager = dbManager;
        setLayout(new BorderLayout(0, 0));

        // Wire listeners BEFORE building UI
        operationCb.addActionListener(e -> onOperationChanged());
        mainTableCb.addActionListener(e -> refreshMainTableColumns());
        alterOpCb.addActionListener(e -> refreshAlterFields());
        juJoinCb.addActionListener(e -> {
            refreshCols((String) juJoinCb.getSelectedItem(), juOnJoinCb);
            autoSuggestJoinColumns();
            refreshWhereRowCols();
        });

        juSetRowsCtr.setLayout(new BoxLayout(juSetRowsCtr, BoxLayout.Y_AXIS));
        whereRowsCtr.setLayout(new BoxLayout(whereRowsCtr, BoxLayout.Y_AXIS));
        guidedInsertCtr.setLayout(new BoxLayout(guidedInsertCtr, BoxLayout.Y_AXIS));

        configureSqlPreviewEditor();

        // Assemble north stack (compact, hugs content with no dead vertical gap)
        JPanel north = new JPanel();
        north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
        north.setBorder(new EmptyBorder(4, 8, 4, 8));
        north.add(buildCategorizedOpsBar()); // Categorized DML/DDL/Admin pills + Target Table
        north.add(Box.createVerticalStrut(4));
        buildCardPanel();
        cardPanel.setBorder(new EmptyBorder(2, 0, 4, 0));
        north.add(cardPanel);                // Per-operation controls
        buildSetSection();
        north.add(setSection);               // SET rows (UPDATE & UPDATE+JOIN)
        buildWhereSection();
        north.add(whereSection);             // Multi-condition WHERE rows (UPDATE, UPDATE+JOIN, DELETE)
        north.add(buildTxSandboxBanner());   // Live Transaction Sandbox banner
        north.add(Box.createVerticalStrut(4));
        north.add(buildRunToolbar());        // Dry-Run Preview / Run / Copy / Open in SQL Editor / Commit / Rollback

        add(north, BorderLayout.NORTH);

        // Center: SQL Preview above, Searchable History below
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setBorder(new TitledBorder("Generated SQL"));
        RTextScrollPane previewScroll = new RTextScrollPane(sqlPreview);
        previewScroll.setLineNumbersEnabled(true);
        previewPanel.add(previewScroll, BorderLayout.CENTER);

        JSplitPane centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, previewPanel, buildHistoryPanel());
        centerSplit.setResizeWeight(0.45);
        centerSplit.setDividerSize(6);
        centerSplit.setBorder(new EmptyBorder(2, 8, 2, 8));
        add(centerSplit, BorderLayout.CENTER);

        statusLbl.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        add(statusLbl, BorderLayout.SOUTH);

        ThemeManager.addThemeChangeListener(isDark -> applySqlPreviewTheme());

        refreshAlterFields();
        addSetRow();
        addWhereRow();
        onOperationChanged();

        // Lazy-load on first show
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                if (dbManager != null && dbManager.connection != null) refreshTables();
            }
        });
    }

    private void configureSqlPreviewEditor() {
        sqlPreview.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        sqlPreview.setCodeFoldingEnabled(false);
        sqlPreview.setAntiAliasingEnabled(true);
        sqlPreview.setEditable(false);
        sqlPreview.setFont(ThemeManager.getMonospaceFont(Font.PLAIN, 12));
        applySqlPreviewTheme();
    }

    private void applySqlPreviewTheme() {
        boolean dark = ThemeManager.isDarkMode();
        sqlPreview.setBackground(dark ? new Color(20, 24, 34) : Color.WHITE);
        sqlPreview.setForeground(dark ? new Color(226, 232, 240) : new Color(15, 23, 42));
        sqlPreview.setCurrentLineHighlightColor(dark ? new Color(30, 41, 59) : new Color(241, 245, 249));
        sqlPreview.setSelectionColor(dark ? new Color(51, 65, 85) : new Color(191, 219, 254));
        sqlPreview.setCaretColor(dark ? Color.WHITE : Color.BLACK);
        updateOpPillColors();
    }

    // ── Categorized Operation Pill Bar + Target Table ─────────────────

    private JPanel buildCategorizedOpsBar() {
        JPanel outer = new JPanel(new BorderLayout(10, 4));
        outer.setBorder(new EmptyBorder(2, 0, 4, 0));

        JPanel pillsWrap = new JPanel(new WrapLayout(FlowLayout.LEFT, 6, 4));
        addCategoryPills(pillsWrap, "DML", new String[]{"UPDATE", "UPDATE + JOIN", "DELETE", "INSERT / UPSERT"});
        pillsWrap.add(Box.createHorizontalStrut(4));
        pillsWrap.add(ThemeManager.createToolbarSeparator());
        pillsWrap.add(Box.createHorizontalStrut(4));
        addCategoryPills(pillsWrap, "DDL", new String[]{"ALTER TABLE", "CREATE INDEX", "TRUNCATE"});
        pillsWrap.add(Box.createHorizontalStrut(4));
        pillsWrap.add(ThemeManager.createToolbarSeparator());
        pillsWrap.add(Box.createHorizontalStrut(4));
        addCategoryPills(pillsWrap, "Admin", new String[]{"REFRESH MATERIALIZED VIEW", "VACUUM / ANALYZE", "TRANSACTION ISOLATION", "ADVISORY LOCK", "LISTEN / NOTIFY"});

        JPanel tableBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        JLabel tblLbl = new JLabel("Target Table:");
        tblLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 11.5f));
        mainTableCb.setPreferredSize(new Dimension(220, 28));
        tableBar.add(tblLbl);
        tableBar.add(mainTableCb);

        outer.add(pillsWrap, BorderLayout.CENTER);
        outer.add(tableBar, BorderLayout.EAST);
        return outer;
    }

    private void addCategoryPills(JPanel container, String catLabel, String[] ops) {
        JLabel cat = new JLabel(catLabel + ":");
        cat.setFont(ThemeManager.getUiFont(Font.BOLD, 11f));
        cat.setForeground(ThemeManager.getMutedTextColor());
        container.add(cat);

        for (String op : ops) {
            JToggleButton pill = new JToggleButton(formatShortOpLabel(op));
            pill.putClientProperty("JButton.buttonType", "roundRect");
            pill.setFont(ThemeManager.getUiFont(Font.PLAIN, 11.5f));
            pill.setMargin(new Insets(3, 10, 3, 10));
            pill.setFocusPainted(false);
            pill.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            pill.setToolTipText(op);
            pill.addActionListener(e -> operationCb.setSelectedItem(op));
            opPillGroup.add(pill);
            opPillButtons.put(op, pill);
            container.add(pill);
        }
    }

    private static String formatShortOpLabel(String op) {
        switch (op) {
            case "REFRESH MATERIALIZED VIEW": return "Refresh MatView";
            case "TRANSACTION ISOLATION": return "Isolation";
            case "VACUUM / ANALYZE": return "Vacuum";
            case "ADVISORY LOCK": return "Advisory Lock";
            case "LISTEN / NOTIFY": return "Listen/Notify";
            case "INSERT / UPSERT": return "Insert / Upsert";
            case "ALTER TABLE": return "Alter Table";
            case "CREATE INDEX": return "Create Index";
            case "UPDATE + JOIN": return "Update + Join";
            case "UPDATE": return "Update";
            case "DELETE": return "Delete";
            case "TRUNCATE": return "Truncate";
            default: return op;
        }
    }

    private void updateOpPillColors() {
        String activeOp = (String) operationCb.getSelectedItem();
        Color accent = ThemeManager.getAccentColor();
        Color idleBg = UIManager.getColor("Button.background");
        for (Map.Entry<String, JToggleButton> entry : opPillButtons.entrySet()) {
            JToggleButton btn = entry.getValue();
            boolean active = entry.getKey().equals(activeOp);
            btn.setSelected(active);
            if (active) {
                btn.setBackground(accent);
                btn.setForeground(Color.WHITE);
                btn.setFont(ThemeManager.getUiFont(Font.BOLD, 11.5f));
            } else {
                btn.setBackground(idleBg);
                btn.setForeground(ThemeManager.getTextColor());
                btn.setFont(ThemeManager.getUiFont(Font.PLAIN, 11.5f));
            }
        }
    }

    // ── Per-Operation Cards ───────────────────────────────────────────

    private void buildCardPanel() {
        // UPDATE (uses shared setSection + whereSection)
        JToolBar tbU = tb();
        tbU.add(new JLabel(" Configure SET columns and WHERE conditions below, then Preview Affected Rows or Run."));
        cardPanel.add(tbU, "UPDATE");

        // UPDATE + JOIN
        JToolBar tbJ = tb();
        tbJ.add(juTypeCb);
        juJoinCb.setPreferredSize(new Dimension(170, 26));
        tbJ.add(juJoinCb);
        tbJ.add(new JLabel(" ON target."));
        juOnMainCb.setPreferredSize(new Dimension(140, 26));
        tbJ.add(juOnMainCb);
        tbJ.add(new JLabel(" = join."));
        juOnJoinCb.setPreferredSize(new Dimension(140, 26));
        tbJ.add(juOnJoinCb);
        cardPanel.add(tbJ, "UPDATE + JOIN");

        // DELETE (uses shared whereSection)
        JToolBar tbD = tb();
        tbD.add(new JLabel("<html><font color='#f59e0b'><b>Tip:</b></font> Add WHERE conditions below to target specific rows (empty WHERE requires confirmation).</html>"));
        cardPanel.add(tbD, "DELETE");

        // ALTER TABLE
        JPanel tbAPanel = new JPanel();
        tbAPanel.setLayout(new BoxLayout(tbAPanel, BoxLayout.Y_AXIS));
        JToolBar tbA1 = tb();
        tbA1.add(new JLabel(" Operation: ")); tbA1.add(alterOpCb);
        tbA1.addSeparator();
        tbA1.add(new JLabel("Column: "));
        alterOldColCb.setPreferredSize(new Dimension(160, 26));
        tbA1.add(alterOldColCb);
        JToolBar tbA2 = tb();
        tbA2.add(new JLabel(" New Name: "));  tbA2.add(alterNewNameFld);
        tbA2.addSeparator();
        tbA2.add(new JLabel("Data Type: ")); tbA2.add(alterTypeFld);
        alterTypeFld.setToolTipText("e.g. VARCHAR(255), INTEGER, TEXT, BOOLEAN");
        tbAPanel.add(tbA1);
        tbAPanel.add(tbA2);
        cardPanel.add(tbAPanel, "ALTER TABLE");

        // TRUNCATE
        JToolBar tbT = tb();
        tbT.add(new JLabel("<html><font color='#ef4444'><b>⚠ Danger:</b> TRUNCATE permanently deletes ALL rows from the selected table (table-name confirmation required).</font></html>"));
        cardPanel.add(tbT, "TRUNCATE");

        // CREATE INDEX
        JPanel tbIPanel = new JPanel();
        tbIPanel.setLayout(new BoxLayout(tbIPanel, BoxLayout.Y_AXIS));
        JToolBar tbI1 = tb();
        tbI1.add(new JLabel(" Index Name: ")); tbI1.add(indexNameFld);
        tbI1.addSeparator();
        tbI1.add(new JLabel("Column: "));
        indexColCb.setPreferredSize(new Dimension(150, 26));
        tbI1.add(indexColCb);
        tbI1.add(indexUniqueCb);
        tbI1.addSeparator();
        tbI1.add(new JLabel("Method: "));      tbI1.add(indexTypeCb);

        JToolBar tbI2 = tb();
        tbI2.add(new JLabel(" Covering INCLUDE: ")); tbI2.add(indexIncludeFld);
        indexIncludeFld.setToolTipText("Covering payload columns (e.g. total_amount, order_date)");
        tbI2.addSeparator();
        tbI2.add(new JLabel(" Partial WHERE: "));    tbI2.add(indexWhereFld);
        indexWhereFld.setToolTipText("Predicate for partial index (e.g. status = 'open' or active = true)");
        tbIPanel.add(tbI1);
        tbIPanel.add(tbI2);
        cardPanel.add(tbIPanel, "CREATE INDEX");

        // INSERT / UPSERT (Guided Column Form + Raw VALUES toggle)
        JPanel tbUpPanel = new JPanel(new BorderLayout(4, 4));
        JToolBar tbUpTop = tb();
        guidedInsertToggle.setFocusPainted(false);
        guidedInsertToggle.setToolTipText("Toggle between guided per-column inputs and raw VALUES(...) tuple input");
        tbUpTop.add(guidedInsertToggle);
        tbUpTop.addSeparator();
        tbUpTop.add(new JLabel("On Conflict Key: "));
        upsertConflictColCb.setPreferredSize(new Dimension(140, 26));
        tbUpTop.add(upsertConflictColCb);
        tbUpTop.add(new JLabel(" Action: ")); tbUpTop.add(upsertActionCb);
        tbUpTop.add(new JLabel(" DO UPDATE SET: ")); tbUpTop.add(upsertSetFld);
        upsertSetFld.setToolTipText("e.g. salary = EXCLUDED.salary, updated_at = NOW()");

        rawInsertPanel.add(new JLabel("VALUES:"));
        upsertValuesFld.setToolTipText("e.g. (1, 'Alice', 100000) or multi-row: (1, 'A'), (2, 'B')");
        rawInsertPanel.add(upsertValuesFld);
        rawInsertPanel.setVisible(false);

        JScrollPane guidedScroll = new JScrollPane(guidedInsertCtr);
        guidedScroll.setPreferredSize(new Dimension(600, 95));
        guidedScroll.setBorder(BorderFactory.createEmptyBorder());
        guidedScroll.getVerticalScrollBar().setUnitIncrement(12);

        JPanel insertBody = new JPanel(new CardLayout() {
            @Override
            public Dimension preferredLayoutSize(Container parent) {
                synchronized (parent.getTreeLock()) {
                    for (Component comp : parent.getComponents()) {
                        if (comp.isVisible()) {
                            Dimension d = comp.getPreferredSize();
                            Insets in = parent.getInsets();
                            return new Dimension(d.width + in.left + in.right, d.height + in.top + in.bottom);
                        }
                    }
                }
                return super.preferredLayoutSize(parent);
            }
        });
        insertBody.add(guidedScroll, "GUIDED");
        insertBody.add(rawInsertPanel, "RAW");
        guidedInsertToggle.addActionListener(e -> {
            boolean guided = guidedInsertToggle.isSelected();
            guidedInsertToggle.setText(guided ? "📋 Guided Columns" : "⌨️ Raw VALUES");
            ((CardLayout) insertBody.getLayout()).show(insertBody, guided ? "GUIDED" : "RAW");
        });

        tbUpPanel.add(tbUpTop, BorderLayout.NORTH);
        tbUpPanel.add(insertBody, BorderLayout.CENTER);
        cardPanel.add(tbUpPanel, "INSERT / UPSERT");

        // REFRESH MATERIALIZED VIEW
        JToolBar tbM = tb();
        tbM.add(new JLabel(" View Name: ")); tbM.add(matViewNameFld);
        tbM.add(matViewConcurrentlyCb);
        tbM.add(matViewWithDataCb);
        cardPanel.add(tbM, "REFRESH MATERIALIZED VIEW");

        // VACUUM / ANALYZE
        JToolBar tbV = tb();
        tbV.add(new JLabel(" Operation: ")); tbV.add(vacuumModeCb);
        tbV.addSeparator();
        tbV.add(new JLabel("Target Scope: ")); tbV.add(vacuumScopeCb);
        cardPanel.add(tbV, "VACUUM / ANALYZE");

        // TRANSACTION ISOLATION
        JToolBar tbIso = tb();
        tbIso.add(new JLabel(" Scope: ")); tbIso.add(isolationScopeCb);
        tbIso.addSeparator();
        tbIso.add(new JLabel("Isolation Level: ")); tbIso.add(isolationLevelCb);
        tbIso.addSeparator();
        tbIso.add(new JLabel("Access Mode: ")); tbIso.add(isolationAccessCb);
        cardPanel.add(tbIso, "TRANSACTION ISOLATION");

        // ADVISORY LOCK
        JToolBar tbAdv = tb();
        tbAdv.add(new JLabel(" Function: ")); tbAdv.add(advisoryFuncCb);
        tbAdv.addSeparator();
        tbAdv.add(new JLabel("Lock Key (64-bit int): ")); tbAdv.add(advisoryKeyFld);
        cardPanel.add(tbAdv, "ADVISORY LOCK");

        // LISTEN / NOTIFY
        JToolBar tbPub = tb();
        tbPub.add(new JLabel(" Operation: ")); tbPub.add(pubsubOpCb);
        tbPub.addSeparator();
        tbPub.add(new JLabel("Channel: ")); tbPub.add(pubsubChanFld);
        tbPub.addSeparator();
        tbPub.add(new JLabel("Payload: ")); tbPub.add(pubsubPayloadFld);
        cardPanel.add(tbPub, "LISTEN / NOTIFY");
    }

    private void buildSetSection() {
        setSection.setBorder(BorderFactory.createCompoundBorder(
                new TitledBorder("SET — columns to update"),
                new EmptyBorder(2, 4, 4, 4)
        ));
        JScrollPane scroll = new JScrollPane(juSetRowsCtr);
        scroll.setPreferredSize(new Dimension(600, 68));
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        JButton addBtn = new JButton("+ Add Column");
        addBtn.addActionListener(e -> addSetRow());
        JPanel eastWrap = new JPanel(new BorderLayout());
        eastWrap.setBorder(new EmptyBorder(2, 6, 0, 2));
        eastWrap.add(addBtn, BorderLayout.NORTH);
        setSection.add(scroll, BorderLayout.CENTER);
        setSection.add(eastWrap, BorderLayout.EAST);
        setSection.setMaximumSize(new Dimension(Integer.MAX_VALUE, 108));
        setSection.setVisible(false);
    }

    private void buildWhereSection() {
        whereSection.setBorder(BorderFactory.createCompoundBorder(
                new TitledBorder("WHERE — target row conditions (AND)"),
                new EmptyBorder(2, 4, 4, 4)
        ));
        JScrollPane scroll = new JScrollPane(whereRowsCtr);
        scroll.setPreferredSize(new Dimension(600, 68));
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
        JButton addBtn = new JButton("+ Add Condition");
        addBtn.addActionListener(e -> addWhereRow());
        JPanel eastWrap = new JPanel(new BorderLayout());
        eastWrap.setBorder(new EmptyBorder(2, 6, 0, 2));
        eastWrap.add(addBtn, BorderLayout.NORTH);
        whereSection.add(scroll, BorderLayout.CENTER);
        whereSection.add(eastWrap, BorderLayout.EAST);
        whereSection.setMaximumSize(new Dimension(Integer.MAX_VALUE, 108));
        whereSection.setVisible(false);
    }

    private JPanel buildTxSandboxBanner() {
        txBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(245, 158, 11, 140), 1),
                new EmptyBorder(4, 10, 4, 10)
        ));
        txBanner.setBackground(new Color(245, 158, 11, 28));
        txBannerLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 11.5f));
        txBannerLbl.setForeground(new Color(217, 119, 6));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);
        JButton bannerCommit = new JButton("✅ Commit Changes");
        bannerCommit.addActionListener(e -> commitTransaction());
        JButton bannerRollback = new JButton("↩️ Rollback Changes");
        bannerRollback.addActionListener(e -> rollbackTransaction());
        btns.add(bannerCommit);
        btns.add(bannerRollback);

        txBanner.add(txBannerLbl, BorderLayout.WEST);
        txBanner.add(btns, BorderLayout.EAST);
        txBanner.setVisible(false);
        return txBanner;
    }

    private void updateTxBanner() {
        boolean show = !autoCommitCb.isSelected() && uncommittedRowsAffected > 0;
        if (show) {
            txBannerLbl.setText("⚠️ Uncommitted Transaction Sandbox — " + uncommittedRowsAffected + " row(s) modified (not yet permanent)");
        }
        txBanner.setVisible(show);
        revalidate();
        repaint();
    }

    private JToolBar buildRunToolbar() {
        JToolBar tb = tb();
        JButton previewBtn = new JButton("Generate SQL");
        dryRunBtn = new JButton("👁️ Preview Rows");
        dryRunBtn.setToolTipText("Dry-run: preview exact row count and up to 50 matching rows before executing");
        JButton runBtn     = colorBtn(" ▶ Run ", new Color(37, 99, 235));
        JButton copyBtn    = new JButton("Copy SQL");
        JButton openSqlBtn = new JButton("↗ Open in SQL Editor");
        openSqlBtn.setToolTipText("Load this SQL into the main SQL Editor tab");

        commitBtn.setEnabled(false);
        rollbackBtn.setEnabled(false);

        editSqlCb.setToolTipText("Allow manual editing of the Generated SQL before running");
        editSqlCb.addActionListener(e -> sqlPreview.setEditable(editSqlCb.isSelected()));

        autoCommitCb.addActionListener(e -> {
            boolean ac = autoCommitCb.isSelected();
            try { if (dbManager != null && dbManager.connection != null) dbManager.connection.setAutoCommit(ac); } catch (Exception ignored) {}
            commitBtn.setEnabled(!ac);
            rollbackBtn.setEnabled(!ac);
            if (ac) uncommittedRowsAffected = 0;
            updateTxBanner();
        });
        commitBtn.addActionListener(e -> commitTransaction());
        rollbackBtn.addActionListener(e -> rollbackTransaction());

        previewBtn.addActionListener(e -> { String s = buildSql(); if (s != null) sqlPreview.setText(s); });
        dryRunBtn.addActionListener(e -> previewAffectedRows());
        runBtn.addActionListener(e -> {
            String s = editSqlCb.isSelected() ? sqlPreview.getText().trim() : buildSql();
            if (s != null && !s.isEmpty()) {
                sqlPreview.setText(s);
                runSql(s);
            }
        });
        copyBtn.addActionListener(e -> {
            String txt = sqlPreview.getText().trim();
            if (!txt.isEmpty()) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(txt), null);
                setStatus("SQL copied to clipboard.", true);
            }
        });
        openSqlBtn.addActionListener(e -> {
            String txt = sqlPreview.getText().trim();
            if (txt.isEmpty()) {
                String built = buildSql();
                if (built != null) {
                    sqlPreview.setText(built);
                    txt = built;
                }
            }
            if (!txt.isEmpty() && onOpenInSqlEditor != null) {
                onOpenInSqlEditor.accept(txt);
            }
        });

        JButton templatesBtn = new JButton("📝 SQL Templates ▾");
        templatesBtn.addActionListener(e -> {
            JPopupMenu menu = new JPopupMenu();
            com.dbtool.util.SqlSnippetsLibrary.populatePopupMenu(menu, sql -> {
                sqlPreview.setText(sql);
                setStatus("Template loaded into editor.", true);
            });
            menu.show(templatesBtn, 0, templatesBtn.getHeight());
        });

        JButton cheatSheetBtn = new JButton("💡 Cheat Sheet");
        cheatSheetBtn.addActionListener(e -> new com.dbtool.panels.SqlMasteryReferenceDialog(
                SwingUtilities.getWindowAncestor(this), sql -> {
                    sqlPreview.setText(sql);
                    setStatus("Template loaded into editor.", true);
                }).setVisible(true));

        tb.add(previewBtn);
        tb.add(dryRunBtn);
        tb.add(runBtn);
        tb.add(editSqlCb);
        tb.add(copyBtn);
        tb.add(openSqlBtn);
        tb.addSeparator();
        tb.add(templatesBtn);
        tb.add(cheatSheetBtn);
        tb.addSeparator();
        tb.add(autoCommitCb);
        tb.add(commitBtn);
        tb.add(rollbackBtn);
        return tb;
    }

    private void commitTransaction() {
        try {
            if (dbManager == null || dbManager.connection == null) return;
            dbManager.connection.commit();
            uncommittedRowsAffected = 0;
            updateTxBanner();
            setStatus("Transaction committed.", true);
        } catch (Exception ex) {
            setStatus("Commit error: " + ex.getMessage(), false);
        }
    }

    private void rollbackTransaction() {
        try {
            if (dbManager == null || dbManager.connection == null) return;
            dbManager.connection.rollback();
            uncommittedRowsAffected = 0;
            updateTxBanner();
            setStatus("Transaction rolled back — no changes persisted.", true);
        } catch (Exception ex) {
            setStatus("Rollback error: " + ex.getMessage(), false);
        }
    }

    private JPanel buildHistoryPanel() {
        JPanel p = new JPanel(new BorderLayout(4, 4));
        p.setBorder(new TitledBorder("Query History"));

        // Search bar at top of history
        JPanel searchBar = new JPanel(new BorderLayout(6, 0));
        searchBar.setBorder(new EmptyBorder(2, 4, 2, 4));
        historySearchFld.putClientProperty("JTextField.placeholderText", "Search executed SQL history...");
        historySearchFld.putClientProperty("JTextField.showClearButton", true);
        historySearchFld.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refreshHistoryFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { refreshHistoryFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { refreshHistoryFilter(); }
        });
        searchBar.add(new JLabel("🔍"), BorderLayout.WEST);
        searchBar.add(historySearchFld, BorderLayout.CENTER);
        p.add(searchBar, BorderLayout.NORTH);

        historyJList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyJList.setFont(ThemeManager.getMonospaceFont(Font.PLAIN, 12));

        JPopupMenu popup = new JPopupMenu();
        JMenuItem menuLoad  = new JMenuItem("Load into Editor");
        JMenuItem menuCopy  = new JMenuItem("Copy SQL");
        JMenuItem menuReRun = new JMenuItem("Re-run");
        popup.add(menuLoad);
        popup.add(menuCopy);
        popup.add(menuReRun);
        historyJList.setComponentPopupMenu(popup);

        JToolBar tb = tb();
        JButton loadBtn   = new JButton("Load into Editor");
        JButton copySql   = new JButton("Copy SQL");
        JButton reRun     = new JButton("Re-run");
        JButton exportCsv = new JButton("Export CSV");
        JButton clear     = new JButton("Clear");

        Runnable loadAct = () -> {
            int i = historyJList.getSelectedIndex();
            if (i < 0 || i >= visibleHistory.size()) return;
            sqlPreview.setText(visibleHistory.get(i).sql);
            setStatus("Loaded SQL from history.", true);
        };
        Runnable copyAct = () -> {
            int i = historyJList.getSelectedIndex();
            if (i < 0 || i >= visibleHistory.size()) return;
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(visibleHistory.get(i).sql), null);
            setStatus("SQL copied.", true);
        };
        Runnable reRunAct = () -> {
            int i = historyJList.getSelectedIndex();
            if (i >= 0 && i < visibleHistory.size()) runSql(visibleHistory.get(i).sql);
        };

        loadBtn.addActionListener(e -> loadAct.run());
        menuLoad.addActionListener(e -> loadAct.run());
        copySql.addActionListener(e -> copyAct.run());
        menuCopy.addActionListener(e -> copyAct.run());
        reRun.addActionListener(e -> reRunAct.run());
        menuReRun.addActionListener(e -> reRunAct.run());
        historyJList.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) loadAct.run();
            }
        });
        exportCsv.addActionListener(e -> {
            if (allHistory.isEmpty()) { setStatus("History is empty.", false); return; }
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File("query_history.csv"));
            if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            try (PrintWriter pw = new PrintWriter(new FileWriter(fc.getSelectedFile()))) {
                pw.println("\"Timestamp\",\"SQL\"");
                for (HistoryEntry he : allHistory) {
                    pw.printf("\"[%s]\",\"%s\"%n", he.timestamp, he.sql.replace("\"", "\"\""));
                }
                setStatus("History exported.", true);
            } catch (Exception ex) {
                setStatus("Export failed: " + ex.getMessage(), false);
            }
        });
        clear.addActionListener(e -> {
            allHistory.clear();
            refreshHistoryFilter();
            setStatus("History cleared.", true);
        });

        tb.add(loadBtn);
        tb.add(copySql);
        tb.add(reRun);
        tb.add(exportCsv);
        tb.add(clear);

        p.add(new JScrollPane(historyJList), BorderLayout.CENTER);
        p.add(tb, BorderLayout.SOUTH);
        return p;
    }

    private void refreshHistoryFilter() {
        String q = historySearchFld.getText().trim().toLowerCase();
        visibleHistory.clear();
        historyModel.clear();
        for (HistoryEntry he : allHistory) {
            if (q.isEmpty() || he.sql.toLowerCase().contains(q) || he.timestamp.contains(q)) {
                visibleHistory.add(he);
                historyModel.addElement(he.displayText());
            }
        }
    }

    // ── Event handlers ────────────────────────────────────────────────

    private void onOperationChanged() {
        String op = (String) operationCb.getSelectedItem();
        if (op == null) return;
        cardLayout.show(cardPanel, op);
        setSection.setVisible("UPDATE".equals(op) || "UPDATE + JOIN".equals(op));
        whereSection.setVisible("UPDATE".equals(op) || "UPDATE + JOIN".equals(op) || "DELETE".equals(op));
        boolean tableRequired = !"TRANSACTION ISOLATION".equals(op) && !"ADVISORY LOCK".equals(op) && !"LISTEN / NOTIFY".equals(op);
        mainTableCb.setEnabled(tableRequired);
        if (dryRunBtn != null) {
            dryRunBtn.setEnabled("UPDATE".equals(op) || "UPDATE + JOIN".equals(op) || "DELETE".equals(op) || "TRUNCATE".equals(op));
        }
        updateOpPillColors();
        refreshMainTableColumns();
        revalidate();
        repaint();
    }

    @SuppressWarnings("unchecked")
    private void refreshMainTableColumns() {
        String tbl = (String) mainTableCb.getSelectedItem();
        if (tbl == null || tbl.isBlank() || dbManager == null || dbManager.connection == null) {
            for (JComboBox<String> cb : new JComboBox[]{alterOldColCb, indexColCb, juOnMainCb, upsertConflictColCb}) {
                cb.removeAllItems();
            }
            for (SetRow sr : juSetRows) sr.colCb.removeAllItems();
            refreshWhereRowCols();
            rebuildGuidedInsertRows(null, Collections.emptyList());
            return;
        }

        List<String> cols = dbManager.getColumnNames(tbl);
        refreshCols(cols, alterOldColCb);
        refreshCols(cols, indexColCb);
        refreshCols(cols, juOnMainCb);
        refreshCols(cols, upsertConflictColCb);

        for (SetRow sr : juSetRows) {
            refreshCols(cols, sr.colCb);
        }
        refreshWhereRowCols();
        rebuildGuidedInsertRows(tbl, cols);
        autoSuggestJoinColumns();
    }

    private void refreshWhereRowCols() {
        String op = (String) operationCb.getSelectedItem();
        String mainTbl = (String) mainTableCb.getSelectedItem();
        String joinTbl = (String) juJoinCb.getSelectedItem();
        boolean isJoin = "UPDATE + JOIN".equals(op);

        List<String> mainCols = (mainTbl != null && dbManager != null && dbManager.connection != null)
                ? dbManager.getColumnNames(mainTbl) : Collections.emptyList();
        List<String> joinCols = (isJoin && joinTbl != null && dbManager != null && dbManager.connection != null)
                ? dbManager.getColumnNames(joinTbl) : Collections.emptyList();

        for (WhereRow wr : whereRows) {
            wr.setTableScopeVisible(isJoin, mainTbl, joinTbl);
            if (isJoin && joinTbl != null && joinTbl.equals(wr.tableCb.getSelectedItem())) {
                refreshCols(joinCols, wr.colCb);
            } else {
                refreshCols(mainCols, wr.colCb);
            }
        }
    }

    private void autoSuggestJoinColumns() {
        if (dbManager == null || dbManager.connection == null) return;
        String mainTbl = (String) mainTableCb.getSelectedItem();
        String joinTbl = (String) juJoinCb.getSelectedItem();
        if (mainTbl == null || joinTbl == null || mainTbl.equals(joinTbl)) return;
        try {
            String[] match = dbManager.getForeignKeyMatch(mainTbl, joinTbl);
            if (match != null && match.length == 2) {
                String cMain = match[0].contains(".") ? match[0].substring(match[0].lastIndexOf('.') + 1) : match[0];
                String cJoin = match[1].contains(".") ? match[1].substring(match[1].lastIndexOf('.') + 1) : match[1];
                juOnMainCb.setSelectedItem(cMain);
                juOnJoinCb.setSelectedItem(cJoin);
            }
        } catch (Exception ignored) {}
    }

    private void rebuildGuidedInsertRows(String tbl, List<String> cols) {
        guidedInsertRows.clear();
        guidedInsertCtr.removeAll();
        if (cols != null) {
            Map<String, String> colTypes = fetchColumnTypes(tbl);
            for (String col : cols) {
                InsertColRow row = new InsertColRow(col, colTypes.getOrDefault(col, ""));
                guidedInsertRows.add(row);
                guidedInsertCtr.add(row);
            }
        }
        guidedInsertCtr.revalidate();
        guidedInsertCtr.repaint();
    }

    private Map<String, String> fetchColumnTypes(String tbl) {
        Map<String, String> map = new HashMap<>();
        if (tbl == null || dbManager == null || dbManager.connection == null) return map;
        try {
            String rawTable = tbl.contains(".") ? tbl.substring(tbl.indexOf('.') + 1) : tbl;
            try (ResultSet rs = dbManager.connection.getMetaData().getColumns(null, null, rawTable, null)) {
                while (rs.next()) {
                    map.put(rs.getString("COLUMN_NAME"), rs.getString("TYPE_NAME"));
                }
            }
        } catch (Exception ignored) {}
        return map;
    }

    private void refreshAlterFields() {
        if (alterOpCb.getSelectedItem() == null) return;
        String op = (String) alterOpCb.getSelectedItem();
        alterOldColCb.setEnabled(!op.equals("Add Column") && !op.equals("Rename Table"));
        alterNewNameFld.setEnabled(!op.equals("Drop Column") && !op.equals("Change Column Type"));
        alterTypeFld.setEnabled(op.equals("Add Column") || op.equals("Change Column Type"));
    }

    // ── Public refresh & Dialect awareness ────────────────────────────

    @SuppressWarnings("unchecked")
    public void refreshTables() {
        if (dbManager == null || dbManager.connection == null) {
            for (JComboBox<String> cb : new JComboBox[]{mainTableCb, juJoinCb, alterOldColCb, indexColCb, juOnMainCb, juOnJoinCb, upsertConflictColCb}) {
                cb.removeAllItems();
            }
            guidedInsertRows.clear();
            guidedInsertCtr.removeAll();
            updateDialectCapabilities();
            setStatus("Disconnected.", false);
            return;
        }
        List<String> tables = dbManager.getTableNames();
        mainTableCb.setAllItems(tables);
        juJoinCb.setAllItems(tables);
        updateDialectCapabilities();
        refreshMainTableColumns();
        juOnJoinCb.removeAllItems();
        setStatus("Ready — " + tables.size() + " tables loaded.", true);
    }

    private void updateDialectCapabilities() {
        String dbType = dbManager != null ? dbManager.getDatabaseType() : "";
        boolean isPgOrUnknown = dbType == null || dbType.isBlank() || dbType.toLowerCase().contains("postgres");
        for (String pgOp : PG_ONLY_OPS) {
            JToggleButton btn = opPillButtons.get(pgOp);
            if (btn != null) {
                btn.setEnabled(isPgOrUnknown);
                btn.setToolTipText(isPgOrUnknown ? pgOp : pgOp + " (PostgreSQL only)");
            }
        }
        matViewConcurrentlyCb.setEnabled(isPgOrUnknown);
    }

    // ── SQL builder ───────────────────────────────────────────────────

    private String buildWhereClause(String qualifyTable) {
        List<String> parts = new ArrayList<>();
        for (WhereRow wr : whereRows) {
            String clause = wr.toSql(qualifyTable);
            if (clause != null) parts.add(clause);
        }
        return String.join(" AND ", parts);
    }

    private String buildSql() {
        String op  = (String) operationCb.getSelectedItem();
        String tbl = (String) mainTableCb.getSelectedItem();
        boolean tableRequired = !"TRANSACTION ISOLATION".equals(op) && !"ADVISORY LOCK".equals(op) && !"LISTEN / NOTIFY".equals(op);
        if (tableRequired && tbl == null) { setStatus("Select a table.", false); return null; }

        switch (op) {
            case "UPDATE": {
                StringBuilder set = new StringBuilder();
                boolean first = true;
                for (SetRow sr : juSetRows) {
                    String col = (String) sr.colCb.getSelectedItem();
                    String val = sr.valFld.getText().trim();
                    if (col == null || val.isEmpty()) continue;
                    if (!first) set.append(", ");
                    set.append(q(col)).append(" = ").append(formatValueLiteral(val));
                    first = false;
                }
                if (first) { setStatus("Fill in at least one SET column value.", false); return null; }

                String where = buildWhereClause(null);
                String sql = "UPDATE " + q(tbl) + " SET " + set;
                if (!where.isEmpty()) {
                    sql += " WHERE " + where;
                }
                return sql;
            }
            case "UPDATE + JOIN": {
                String joinTbl = (String) juJoinCb.getSelectedItem();
                String onMain  = (String) juOnMainCb.getSelectedItem();
                String onJoin  = (String) juOnJoinCb.getSelectedItem();
                if (joinTbl == null || onMain == null || onJoin == null) {
                    setStatus("Fill in JOIN table and ON columns.", false); return null;
                }
                StringBuilder set = new StringBuilder();
                boolean first = true;
                for (SetRow sr : juSetRows) {
                    String col = (String) sr.colCb.getSelectedItem();
                    String val = sr.valFld.getText().trim();
                    if (col == null || val.isEmpty()) continue;
                    if (!first) set.append(",\n    ");
                    set.append(q(col)).append(" = ").append(formatValueLiteral(val));
                    first = false;
                }
                if (first) { setStatus("Fill in at least one SET column value.", false); return null; }
                StringBuilder sql = new StringBuilder("UPDATE " + q(tbl) + "\nSET " + set);
                sql.append("\nFROM ").append(q(joinTbl));
                sql.append("\nWHERE ").append(q(tbl)).append(".").append(q(onMain))
                   .append(" = ").append(q(joinTbl)).append(".").append(q(onJoin));
                String extraWhere = buildWhereClause(tbl);
                if (!extraWhere.isEmpty()) {
                    sql.append("\n  AND ").append(extraWhere);
                }
                return sql.toString();
            }
            case "DELETE": {
                String where = buildWhereClause(null);
                if (where.isEmpty()) {
                    return "DELETE FROM " + q(tbl);
                }
                return "DELETE FROM " + q(tbl) + " WHERE " + where;
            }
            case "ALTER TABLE": {
                String altOp   = (String) alterOpCb.getSelectedItem();
                String oldCol  = (String) alterOldColCb.getSelectedItem();
                String newName = alterNewNameFld.getText().trim();
                String type    = alterTypeFld.getText().trim();
                switch (altOp) {
                    case "Add Column":
                        if (newName.isEmpty() || type.isEmpty()) { setStatus("Enter column name and data type.", false); return null; }
                        return "ALTER TABLE " + q(tbl) + " ADD COLUMN " + q(newName) + " " + type;
                    case "Rename Column":
                        if (oldCol == null || newName.isEmpty()) { setStatus("Select column and enter new name.", false); return null; }
                        return "ALTER TABLE " + q(tbl) + " RENAME COLUMN " + q(oldCol) + " TO " + q(newName);
                    case "Drop Column":
                        if (oldCol == null) { setStatus("Select a column to drop.", false); return null; }
                        return "ALTER TABLE " + q(tbl) + " DROP COLUMN " + q(oldCol);
                    case "Rename Table":
                        if (newName.isEmpty()) { setStatus("Enter new table name.", false); return null; }
                        return "ALTER TABLE " + q(tbl) + " RENAME TO " + q(newName);
                    case "Change Column Type":
                        if (oldCol == null || type.isEmpty()) { setStatus("Select column and enter new type.", false); return null; }
                        return "ALTER TABLE " + q(tbl) + " ALTER COLUMN " + q(oldCol) + " TYPE " + type;
                    default: return null;
                }
            }
            case "TRUNCATE":
                return "TRUNCATE TABLE " + q(tbl);
            case "CREATE INDEX": {
                String name = indexNameFld.getText().trim();
                String col  = (String) indexColCb.getSelectedItem();
                if (name.isEmpty() || col == null) { setStatus("Fill in index name and select column.", false); return null; }
                StringBuilder sb = new StringBuilder("CREATE ");
                if (indexUniqueCb.isSelected()) sb.append("UNIQUE ");
                sb.append("INDEX ").append(q(name)).append(" ON ").append(q(tbl));
                String idxType = (String) indexTypeCb.getSelectedItem();
                if (idxType != null && !idxType.startsWith("BTREE")) {
                    sb.append(" USING ").append(idxType.split(" ")[0]);
                }
                sb.append(" (").append(q(col)).append(")");
                String inc = indexIncludeFld.getText().trim();
                if (!inc.isEmpty()) {
                    if (!inc.startsWith("(") && !inc.endsWith(")")) inc = "(" + inc + ")";
                    sb.append(" INCLUDE ").append(inc);
                }
                String whr = indexWhereFld.getText().trim();
                if (!whr.isEmpty()) {
                    if (!whr.toUpperCase().startsWith("WHERE ")) sb.append(" WHERE ");
                    else sb.append(" ");
                    sb.append(whr);
                }
                return sb.toString();
            }
            case "INSERT / UPSERT": {
                StringBuilder sb = new StringBuilder();
                if (guidedInsertToggle.isSelected() && !guidedInsertRows.isEmpty()) {
                    List<String> colNames = new ArrayList<>();
                    List<String> colVals  = new ArrayList<>();
                    for (InsertColRow r : guidedInsertRows) {
                        String v = r.valFld.getText().trim();
                        if (v.isEmpty()) continue;
                        colNames.add(q(r.colName));
                        colVals.add(formatValueLiteral(v));
                    }
                    if (colNames.isEmpty()) {
                        setStatus("Enter at least one column value (or switch to Raw VALUES).", false);
                        return null;
                    }
                    sb.append("INSERT INTO ").append(q(tbl))
                      .append(" (").append(String.join(", ", colNames)).append(")\nVALUES (")
                      .append(String.join(", ", colVals)).append(")");
                } else {
                    String vals = upsertValuesFld.getText().trim();
                    if (vals.isEmpty()) { setStatus("Enter VALUES to insert.", false); return null; }
                    if (!vals.startsWith("(")) vals = "(" + vals + ")";
                    sb.append("INSERT INTO ").append(q(tbl)).append(" VALUES ").append(vals);
                }
                String conflictCol = (String) upsertConflictColCb.getSelectedItem();
                String action = (String) upsertActionCb.getSelectedItem();
                if (action != null && action.startsWith("DO UPDATE")) {
                    String setClause = upsertSetFld.getText().trim();
                    if (setClause.isEmpty()) setClause = "updated_at = NOW()";
                    sb.append("\nON CONFLICT (").append(conflictCol != null ? q(conflictCol) : "id").append(") DO UPDATE SET ").append(setClause);
                } else if (action != null && action.startsWith("DO NOTHING")) {
                    sb.append("\nON CONFLICT (").append(conflictCol != null ? q(conflictCol) : "id").append(") DO NOTHING");
                } else if (action != null && action.startsWith("ON DUPLICATE")) {
                    String setClause = upsertSetFld.getText().trim();
                    sb.append("\nON DUPLICATE KEY UPDATE ").append(setClause.isEmpty() ? "updated_at = NOW()" : setClause);
                }
                return sb.toString();
            }
            case "REFRESH MATERIALIZED VIEW": {
                String vName = matViewNameFld.getText().trim();
                if (vName.isEmpty()) vName = tbl;
                if (vName == null || vName.isEmpty()) { setStatus("Enter materialized view name.", false); return null; }
                StringBuilder sb = new StringBuilder("REFRESH MATERIALIZED VIEW ");
                if (matViewConcurrentlyCb.isSelected()) sb.append("CONCURRENTLY ");
                sb.append(q(vName));
                if (!matViewWithDataCb.isSelected()) sb.append(" WITH NO DATA");
                return sb.toString();
            }
            case "VACUUM / ANALYZE": {
                String mode = (String) vacuumModeCb.getSelectedItem();
                String scope = (String) vacuumScopeCb.getSelectedItem();
                StringBuilder sb = new StringBuilder(mode != null ? mode : "VACUUM");
                if ("Selected Table".equals(scope) && tbl != null) {
                    sb.append(" ").append(q(tbl));
                }
                return sb.toString();
            }
            case "TRANSACTION ISOLATION": {
                String lvl = (String) isolationLevelCb.getSelectedItem();
                if (lvl != null && lvl.contains(" ")) lvl = lvl.substring(0, lvl.indexOf(" "));
                String access = (String) isolationAccessCb.getSelectedItem();
                String scope = (String) isolationScopeCb.getSelectedItem();
                if ("SESSION".equals(scope)) {
                    return "SET SESSION CHARACTERISTICS AS TRANSACTION ISOLATION LEVEL " + lvl + " " + access + ";";
                } else {
                    return "SET TRANSACTION ISOLATION LEVEL " + lvl + " " + access + ";";
                }
            }
            case "ADVISORY LOCK": {
                String func = (String) advisoryFuncCb.getSelectedItem();
                String key = advisoryKeyFld.getText().trim();
                if (key.isEmpty()) key = "42";
                if (!key.matches("-?\\d+(,\\s*-?\\d+)?")) {
                    setStatus("Advisory lock key must be an integer (or two comma-separated integers).", false);
                    return null;
                }
                return "SELECT " + func + "(" + key + ");";
            }
            case "LISTEN / NOTIFY": {
                String pop = (String) pubsubOpCb.getSelectedItem();
                String ch = pubsubChanFld.getText().trim();
                if (ch.isEmpty()) ch = "events";
                String quotedCh = q(ch);
                if ("NOTIFY".equals(pop)) {
                    String p = pubsubPayloadFld.getText().trim();
                    return "NOTIFY " + quotedCh + ", '" + p.replace("'", "''") + "';";
                } else if ("LISTEN".equals(pop)) {
                    return "LISTEN " + quotedCh + ";";
                } else if ("UNLISTEN".equals(pop)) {
                    return "UNLISTEN " + quotedCh + ";";
                } else {
                    return "UNLISTEN *;";
                }
            }
            default: return null;
        }
    }

    // ── Dry-Run Affected Rows Preview ─────────────────────────────────

    private void previewAffectedRows() {
        if (dbManager == null || dbManager.connection == null) {
            setStatus("Connect to a database first.", false);
            return;
        }
        String op = (String) operationCb.getSelectedItem();
        String tbl = (String) mainTableCb.getSelectedItem();
        if (tbl == null) {
            setStatus("Select a target table.", false);
            return;
        }

        final String countSql;
        final String sampleSql;
        if ("TRUNCATE".equals(op)) {
            countSql = "SELECT COUNT(*) FROM " + q(tbl);
            sampleSql = "SELECT * FROM " + q(tbl) + " LIMIT 50";
        } else if ("UPDATE + JOIN".equals(op)) {
            String joinTbl = (String) juJoinCb.getSelectedItem();
            String onMain = (String) juOnMainCb.getSelectedItem();
            String onJoin = (String) juOnJoinCb.getSelectedItem();
            if (joinTbl == null || onMain == null || onJoin == null) {
                setStatus("Fill in JOIN table and ON columns.", false);
                return;
            }
            String extraWhere = buildWhereClause(tbl);
            String whereTail = q(tbl) + "." + q(onMain) + " = " + q(joinTbl) + "." + q(onJoin)
                    + (extraWhere.isEmpty() ? "" : " AND " + extraWhere);
            countSql = "SELECT COUNT(*) FROM " + q(tbl) + " JOIN " + q(joinTbl) + " ON " + whereTail;
            sampleSql = "SELECT " + q(tbl) + ".* FROM " + q(tbl) + " JOIN " + q(joinTbl) + " ON " + whereTail + " LIMIT 50";
        } else {
            String where = buildWhereClause(null);
            String whereClause = where.isEmpty() ? "" : " WHERE " + where;
            countSql = "SELECT COUNT(*) FROM " + q(tbl) + whereClause;
            sampleSql = "SELECT * FROM " + q(tbl) + whereClause + " LIMIT 50";
        }

        setStatus("Running dry-run preview...", true);
        new Thread(() -> {
            try (Statement st = dbManager.connection.createStatement()) {
                long totalCount = 0;
                try (ResultSet crs = st.executeQuery(countSql)) {
                    if (crs.next()) totalCount = crs.getLong(1);
                }
                DefaultTableModel model = new DefaultTableModel();
                try (ResultSet srs = st.executeQuery(sampleSql)) {
                    ResultSetMetaData meta = srs.getMetaData();
                    int cols = meta.getColumnCount();
                    for (int i = 1; i <= cols; i++) model.addColumn(meta.getColumnLabel(i));
                    while (srs.next()) {
                        Object[] row = new Object[cols];
                        for (int i = 1; i <= cols; i++) row[i - 1] = srs.getObject(i);
                        model.addRow(row);
                    }
                }
                final long finalCount = totalCount;
                SwingUtilities.invokeLater(() -> {
                    setStatus("Dry-run: " + finalCount + " row(s) would be affected.", true);
                    showPreviewDialog(op, tbl, finalCount, model);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setStatus("Dry-run error: " + ex.getMessage(), false);
                    JOptionPane.showMessageDialog(DataOpsPanel.this, ex.getMessage(), "Dry-Run Preview Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }).start();
    }

    private void showPreviewDialog(String op, String tbl, long totalCount, DefaultTableModel model) {
        JDialog dlg = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Dry-Run Preview — " + op + " on " + tbl, Dialog.ModalityType.APPLICATION_MODAL);
        dlg.setSize(820, 440);
        dlg.setLocationRelativeTo(this);
        dlg.setLayout(new BorderLayout(8, 8));

        JLabel banner = new JLabel("  👁️ " + totalCount + " row(s) match your criteria (showing up to 50 sample rows):");
        banner.setFont(ThemeManager.getUiFont(Font.BOLD, 12.5f));
        banner.setBorder(new EmptyBorder(8, 8, 4, 8));
        dlg.add(banner, BorderLayout.NORTH);

        JTable table = new JTable(model);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        dlg.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton closeBtn = new JButton("Close");
        closeBtn.addActionListener(e -> dlg.dispose());
        south.add(closeBtn);
        dlg.add(south, BorderLayout.SOUTH);

        dlg.setVisible(true);
    }

    // ── SQL Execution with Destructive Guardrails ─────────────────────

    private boolean confirmDestructiveAction(String sql) {
        String upper = sql.trim().toUpperCase();
        String tbl = (String) mainTableCb.getSelectedItem();
        boolean needsTypeCheck = upper.startsWith("TRUNCATE ")
                || (upper.startsWith("DELETE ") && !upper.contains(" WHERE "))
                || (upper.startsWith("ALTER TABLE ") && upper.contains(" DROP COLUMN "));

        if (needsTypeCheck && tbl != null && !tbl.isBlank()) {
            String typed = JOptionPane.showInputDialog(
                    this,
                    "⚠ DESTRUCTIVE OPERATION!\n\nSQL:\n" + sql + "\n\nType the table name '" + tbl + "' to confirm:",
                    "Confirm Destructive Operation",
                    JOptionPane.WARNING_MESSAGE
            );
            return typed != null && typed.trim().equals(tbl);
        }

        if (upper.startsWith("UPDATE ") && !upper.contains(" WHERE ")) {
            int ans = JOptionPane.showConfirmDialog(
                    this,
                    "⚠ WARNING: This UPDATE has NO WHERE clause and will modify EVERY row in '" + tbl + "'!\n\n" + sql + "\n\nProceed?",
                    "Confirm Full-Table Update",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            return ans == JOptionPane.YES_OPTION;
        }

        int confirm = JOptionPane.showConfirmDialog(this,
                "SQL to execute:\n\n" + sql + "\n\nProceed?",
                "Confirm Execution", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        return confirm == JOptionPane.YES_OPTION;
    }

    private void runSql(String sql) {
        if (dbManager == null || dbManager.connection == null) { setStatus("Not connected.", false); return; }
        if (!confirmDestructiveAction(sql)) return;

        setStatus("Executing SQL...", true);
        new Thread(() -> {
            try {
                int rows = dbManager.executeUpdate(sql);
                SwingUtilities.invokeLater(() -> {
                    if (!autoCommitCb.isSelected()) {
                        uncommittedRowsAffected += Math.max(0, rows);
                        updateTxBanner();
                    }
                    setStatus("Done — " + rows + " row(s) affected.", true);
                    String ts = new SimpleDateFormat("HH:mm:ss").format(new Date());
                    allHistory.add(0, new HistoryEntry(ts, sql));
                    refreshHistoryFilter();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    setStatus("Error: " + ex.getMessage(), false);
                    JOptionPane.showMessageDialog(DataOpsPanel.this, ex.getMessage(), "SQL Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }).start();
    }

    // ── Helpers ───────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private void refreshCols(List<String> cols, JComboBox<String> target) {
        Object prev = target.getSelectedItem();
        if (target instanceof SearchableComboBox) {
            ((SearchableComboBox<String>) target).setAllItems(cols);
        } else {
            target.removeAllItems();
            for (String col : cols) target.addItem(col);
        }
        if (prev != null && cols.contains(prev.toString())) {
            target.setSelectedItem(prev);
        }
    }

    private void refreshCols(String table, JComboBox<String> target) {
        if (table == null || dbManager == null || dbManager.connection == null) return;
        refreshCols(dbManager.getColumnNames(table), target);
    }

    private void addSetRow() {
        SetRow row = new SetRow();
        juSetRows.add(row);
        juSetRowsCtr.add(row);
        juSetRowsCtr.revalidate();
        juSetRowsCtr.repaint();
    }

    private void addWhereRow() {
        WhereRow row = new WhereRow();
        whereRows.add(row);
        whereRowsCtr.add(row);
        refreshWhereRowCols();
        whereRowsCtr.revalidate();
        whereRowsCtr.repaint();
    }

    private String formatValueLiteral(String val) {
        if (val.equalsIgnoreCase("NULL") || val.equalsIgnoreCase("DEFAULT")
                || val.equalsIgnoreCase("NOW()") || val.equalsIgnoreCase("CURRENT_TIMESTAMP")
                || val.equalsIgnoreCase("TRUE") || val.equalsIgnoreCase("FALSE")) {
            return val.toUpperCase();
        }
        return "'" + val.replace("'", "''") + "'";
    }

    private void setStatus(String msg, boolean ok) {
        statusLbl.setText(msg);
        statusLbl.setForeground(ok ? ThemeManager.getSuccessColor() : ThemeManager.getDangerColor());
    }

    private static final Set<String> SQL_KEYWORDS = new HashSet<>(Arrays.asList(
        "user", "order", "group", "select", "where", "from", "table", "update", "delete", "insert", "into", "values", "set", "limit", "offset", "all", "any", "as", "asc", "desc", "between", "case", "cast", "check", "column", "constraint", "create", "cross", "current_date", "current_time", "current_timestamp", "current_user", "default", "distinct", "drop", "else", "end", "except", "false", "for", "foreign", "full", "grant", "having", "in", "inner", "intersect", "is", "join", "left", "like", "natural", "not", "null", "on", "or", "outer", "primary", "references", "right", "then", "to", "true", "union", "unique", "using", "when", "with"
    ));

    private String q(String name) {
        if (name == null) return "";
        if (name.matches("^[a-z_][a-z0-9_]*$") && !SQL_KEYWORDS.contains(name)) {
            return name;
        }
        if (dbManager != null && dbManager.isMySQL()) {
            return "`" + name.replace("`", "``") + "`";
        }
        return "\"" + name.replace("\"", "\"\"") + "\"";
    }

    private JToolBar tb() {
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        tb.setLayout(new WrapLayout(FlowLayout.LEFT, 5, 3));
        return tb;
    }

    private JButton colorBtn(String label, Color bg) {
        JButton b = new JButton(label);
        b.setBackground(bg);
        b.setForeground(Color.WHITE);
        b.setOpaque(true);
        return b;
    }

    // ── Inner Row Classes ─────────────────────────────────────────────

    private class SetRow extends JPanel {
        final SearchableComboBox<String> colCb  = new SearchableComboBox<>();
        final JTextField                 valFld = new JTextField(16);

        SetRow() {
            setLayout(new WrapLayout(FlowLayout.LEFT, 4, 1));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            colCb.setPreferredSize(new Dimension(160, 24));

            String tbl = (String) mainTableCb.getSelectedItem();
            if (tbl != null && !tbl.isBlank() && dbManager != null && dbManager.connection != null) {
                colCb.setAllItems(dbManager.getColumnNames(tbl));
            }

            JButton removeBtn = new JButton("✕");
            removeBtn.setPreferredSize(new Dimension(26, 22));
            removeBtn.addActionListener(e -> {
                juSetRows.remove(this);
                juSetRowsCtr.remove(this);
                juSetRowsCtr.revalidate();
                juSetRowsCtr.repaint();
            });

            add(new JLabel("SET "));
            add(colCb);
            add(new JLabel(" = "));
            add(valFld);
            add(removeBtn);
        }
    }

    private class WhereRow extends JPanel {
        final SearchableComboBox<String> tableCb = new SearchableComboBox<>();
        final SearchableComboBox<String> colCb   = new SearchableComboBox<>();
        final JComboBox<String>          opCb    = new JComboBox<>(new String[]{
            "=", "!=", ">", "<", ">=", "<=", "LIKE", "ILIKE", "IN (...)", "IS NULL", "IS NOT NULL"
        });
        final JTextField                 valFld  = new JTextField(14);

        WhereRow() {
            setLayout(new WrapLayout(FlowLayout.LEFT, 4, 1));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
            tableCb.setPreferredSize(new Dimension(130, 24));
            colCb.setPreferredSize(new Dimension(160, 24));
            tableCb.setVisible(false);
            tableCb.addActionListener(e -> {
                String t = (String) tableCb.getSelectedItem();
                if (t != null) refreshCols(t, colCb);
            });
            opCb.addActionListener(e -> {
                String op = (String) opCb.getSelectedItem();
                valFld.setEnabled(!"IS NULL".equals(op) && !"IS NOT NULL".equals(op));
            });

            JButton removeBtn = new JButton("✕");
            removeBtn.setPreferredSize(new Dimension(26, 22));
            removeBtn.addActionListener(e -> {
                whereRows.remove(this);
                whereRowsCtr.remove(this);
                whereRowsCtr.revalidate();
                whereRowsCtr.repaint();
            });

            add(tableCb);
            add(colCb);
            add(opCb);
            add(valFld);
            add(removeBtn);
        }

        void setTableScopeVisible(boolean show, String mainTbl, String joinTbl) {
            tableCb.setVisible(show);
            if (show) {
                Object prev = tableCb.getSelectedItem();
                List<String> tbls = new ArrayList<>();
                if (mainTbl != null && !mainTbl.isBlank()) tbls.add(mainTbl);
                if (joinTbl != null && !joinTbl.isBlank()) tbls.add(joinTbl);
                tableCb.setAllItems(tbls);
                if (prev != null && tbls.contains(prev.toString())) {
                    tableCb.setSelectedItem(prev);
                }
            }
        }

        String toSql(String defaultTable) {
            String col = (String) colCb.getSelectedItem();
            String op  = (String) opCb.getSelectedItem();
            if (col == null || op == null) return null;
            String colRef = q(col);
            if (tableCb.isVisible() && tableCb.getSelectedItem() != null) {
                colRef = q((String) tableCb.getSelectedItem()) + "." + colRef;
            } else if (defaultTable != null) {
                colRef = q(defaultTable) + "." + colRef;
            }
            if ("IS NULL".equals(op) || "IS NOT NULL".equals(op)) {
                return colRef + " " + op;
            }
            String v = valFld.getText().trim();
            if (v.isEmpty()) return null;
            if ("IN (...)".equals(op)) {
                if (!v.startsWith("(")) v = "(" + v + ")";
                return colRef + " IN " + v;
            }
            return colRef + " " + op + " " + formatValueLiteral(v);
        }
    }

    private static class InsertColRow extends JPanel {
        final String     colName;
        final JTextField valFld = new JTextField(18);

        InsertColRow(String colName, String colType) {
            this.colName = colName;
            setLayout(new FlowLayout(FlowLayout.LEFT, 6, 1));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
            JLabel lbl = new JLabel(colType != null && !colType.isBlank() ? (colName + " (" + colType + "):") : (colName + ":"));
            lbl.setPreferredSize(new Dimension(210, 20));
            valFld.putClientProperty("JTextField.placeholderText", "Leave blank to skip / DEFAULT, or NULL");
            add(lbl);
            add(valFld);
        }
    }
}
