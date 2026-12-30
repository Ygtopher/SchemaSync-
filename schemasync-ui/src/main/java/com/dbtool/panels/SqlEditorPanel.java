package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.util.ExportUtil;
import com.dbtool.util.FileUtil;
import com.dbtool.util.QueryHistory;
import com.dbtool.util.SavedQueries;
import com.dbtool.util.SqlFormatter;
import com.dbtool.util.SqlInsertGenerator;
import com.dbtool.util.SqlQueryAnalyzer;
import com.dbtool.util.SqlSnippetsLibrary;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SqlEditorPanel extends JPanel {

    private static File customDraftFile = null;
    private final javax.swing.Timer draftSaveTimer = new javax.swing.Timer(600, e -> saveEditorDraft());

    private DatabaseManager dbManager;
    private final RSyntaxTextArea editor;

    public void setDbManager(DatabaseManager dbManager) {
        if (this.dbManager == dbManager) {
            return;
        }
        if (this.pinnedConnection != null) {
            try { this.pinnedConnection.close(); } catch (Exception ignored) {}
            this.pinnedConnection = null;
        }
        this.dbManager = dbManager;
    }

    public static class SqlScratchpadState {
        public final List<String> titles = new ArrayList<>();
        public final List<String> contents = new ArrayList<>();
        public int activeIndex = 0;
        public String maxRowsSelection = null;
        public int caretPosition = 0;
    }

    public SqlScratchpadState captureScratchpadState() {
        // Ensure currently edited scratchpad text is synced into scratchpadContents
        if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadContents.size()) {
            scratchpadContents.set(activeScratchpadIndex, editor.getText());
        }
        SqlScratchpadState state = new SqlScratchpadState();
        state.titles.addAll(scratchpadTitles);
        state.contents.addAll(scratchpadContents);
        state.activeIndex = activeScratchpadIndex;
        Object maxSel = maxRowsDropdown != null ? maxRowsDropdown.getSelectedItem() : null;
        state.maxRowsSelection = maxSel != null ? maxSel.toString() : null;
        state.caretPosition = editor != null ? editor.getCaretPosition() : 0;
        return state;
    }

    public void restoreScratchpadState(SqlScratchpadState state) {
        if (state == null || state.contents.isEmpty()) return;
        suppressScratchpadSync = true;
        try {
            scratchpadTitles.clear();
            scratchpadContents.clear();
            for (int i = 0; i < state.contents.size(); i++) {
                String title = i < state.titles.size() ? state.titles.get(i) : ("Query " + (i + 1));
                scratchpadTitles.add(title);
                scratchpadContents.add(state.contents.get(i) != null ? state.contents.get(i) : "");
            }
            activeScratchpadIndex = Math.max(0, Math.min(state.activeIndex, scratchpadContents.size() - 1));
            String activeText = scratchpadContents.get(activeScratchpadIndex);
            editor.setText(activeText);
            int safeCaret = Math.max(0, Math.min(state.caretPosition, activeText.length()));
            editor.setCaretPosition(safeCaret);
            if (state.maxRowsSelection != null && maxRowsDropdown != null) {
                maxRowsDropdown.setSelectedItem(state.maxRowsSelection);
            }
            rebuildScratchpadTabBar();
        } finally {
            suppressScratchpadSync = false;
        }
    }

    public void clearResults() {
        resultTabs.removeAll();
        resultTabs.revalidate();
        resultTabs.repaint();
        statusLabel.setText("Disconnected.");
        closePinnedConnectionQuietly();
    }

    public void disposeSessionResources() {
        draftSaveTimer.stop();
        draftSaveExecutor.shutdownNow();
        if (connectionChangedSub != null) {
            try { connectionChangedSub.close(); } catch (Exception ignored) {}
            connectionChangedSub = null;
        }
        closePinnedConnectionQuietly();
    }

    private AutoCloseable connectionChangedSub;
    private final java.util.concurrent.ExecutorService draftSaveExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "SqlDraftSave");
                t.setDaemon(true);
                return t;
            });

    public DatabaseManager getDbManager() {
        return dbManager;
    }
    private final JTabbedPane resultTabs = new JTabbedPane();
    private final DefaultListModel<String> historyModel = new DefaultListModel<>();
    private final JList<String> historyList = new JList<>(historyModel);
    private final JTextField historySearchField = new JTextField();
    private final JCheckBox historyPinnedOnlyCheck = new JCheckBox("⭐ Pinned");
    private final JLabel statusLabel = new JLabel("Ready.");
    private final javax.swing.JProgressBar progressBar = new javax.swing.JProgressBar();
    private final JButton cancelBtn = new JButton("⏹ Cancel");
    private JButton runBtn;
    private JButton runAllBtn;
    private JButton explainBtn;
    private final JComboBox<String> maxRowsDropdown = new JComboBox<>(new String[]{
            "No Limit (∞)", "50,000", "10,000", "5,000", "1,000", "100,000"
    });
    private java.util.function.Consumer<String> sendToVisualBuilderAction;
    private Runnable onSchemaModified;
    private volatile java.sql.Connection pinnedConnection;
    private final com.dbtool.core.query.StatementCancellationMonitor cancellationMonitor = new com.dbtool.core.query.StatementCancellationMonitor();

    // Multi-Tab SQL Scratchpads state
    private final List<String> scratchpadTitles = new ArrayList<>();
    private final List<String> scratchpadContents = new ArrayList<>();
    private final List<File> scratchpadFiles = new ArrayList<>();
    private final List<Boolean> scratchpadDirty = new ArrayList<>();
    private int activeScratchpadIndex = 0;
    private boolean suppressScratchpadSync = false;
    private final JPanel scratchpadTabBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
    private final JPanel editorCardPanel = new JPanel(new CardLayout());
    private JButton closeResultTableBtn;
    private JButton closeAllResultTabsBtn;
    private JButton toggleResultsBtn;
    private JSplitPane vertSplit;

    public void setOnSchemaModified(Runnable action) {
        this.onSchemaModified = action;
    }

    public void setSendToVisualBuilderAction(java.util.function.Consumer<String> action) {
        this.sendToVisualBuilderAction = action;
    }

    public int getEffectiveMaxRows() {
        if (maxRowsDropdown == null) return 0;
        Object sel = maxRowsDropdown.getSelectedItem();
        if (sel == null) return 0;
        String str = sel.toString().trim();
        if (str.isEmpty() || str.toLowerCase().contains("no limit") || str.contains("∞")
                || str.equalsIgnoreCase("all") || str.equalsIgnoreCase("none") || str.equals("0")) {
            return 0; // 0 = unlimited in JDBC
        }
        str = str.replaceAll("[,\\s]", "");
        try {
            int val = Integer.parseInt(str);
            return Math.max(0, val);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public void setMaxRowsValue(String val) {
        if (maxRowsDropdown != null && val != null) {
            maxRowsDropdown.setSelectedItem(val);
        }
    }

    public JComboBox<String> getMaxRowsDropdown() {
        return maxRowsDropdown;
    }

    public SqlEditorPanel(DatabaseManager dbManager) {
        this(dbManager, true, true);
    }

    public SqlEditorPanel(DatabaseManager dbManager, boolean loadSavedDraft) {
        this(dbManager, loadSavedDraft, true);
    }

    public SqlEditorPanel(DatabaseManager dbManager, boolean loadSavedDraft, boolean openInitialTab) {
        this.dbManager = dbManager;
        this.connectionChangedSub = com.dbtool.core.events.WorkspaceEventBus.shared().subscribe(
                com.dbtool.core.events.ConnectionChangedEvent.class,
                ev -> {
                    if (ev.getConnectionId() != null && this.dbManager != null && ev.getConnectionId().equals(this.dbManager.getConnectionId())) {
                        closePinnedConnectionQuietly();
                    }
                });
        setLayout(new BorderLayout());

        // SQL Editor
        editor = new RSyntaxTextArea(12, 80);
        editor.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        editor.setCodeFoldingEnabled(true);
        editor.setAntiAliasingEnabled(true);
        if (loadSavedDraft) {
            loadEditorDraft();
        }

        if (openInitialTab) {
            scratchpadTitles.add("Query 1");
            scratchpadContents.add(editor.getText());
            scratchpadFiles.add(null);
            scratchpadDirty.add(false);
            activeScratchpadIndex = 0;
        } else {
            // Start with all scratchpad sub-tabs closed by default
            activeScratchpadIndex = -1;
            editor.setText("");
        }
        rebuildScratchpadTabBar();

        RTextScrollPane editorScroll = new RTextScrollPane(editor);
        editorScroll.setLineNumbersEnabled(true);

        draftSaveTimer.setRepeats(false);
        editor.getDocument().addDocumentListener(new DocumentListener() {
            private void onChange() {
                if (!suppressScratchpadSync && activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadContents.size()) {
                    scratchpadContents.set(activeScratchpadIndex, editor.getText());
                    if (activeScratchpadIndex < scratchpadDirty.size() && !Boolean.TRUE.equals(scratchpadDirty.get(activeScratchpadIndex))) {
                        scratchpadDirty.set(activeScratchpadIndex, true);
                        rebuildScratchpadTabBar();
                    }
                }
                draftSaveTimer.restart();
            }
            @Override
            public void insertUpdate(DocumentEvent e) {
                onChange();
            }
            @Override
            public void removeUpdate(DocumentEvent e) {
                onChange();
            }
            @Override
            public void changedUpdate(DocumentEvent e) {
                onChange();
            }
        });

        // Right-click context menu integration
        JPopupMenu editorPopup = editor.getPopupMenu();
        if (editorPopup != null) {
            editorPopup.addSeparator();
            JMenuItem formatMenuItem = new JMenuItem("✨ Format & Beautify SQL (Ctrl+Shift+F)");
            formatMenuItem.addActionListener(e -> formatCurrentEditorSql());
            editorPopup.add(formatMenuItem);

            JMenuItem expandStarItem = new JMenuItem("⭐ Expand SELECT * to Columns");
            expandStarItem.addActionListener(e -> expandSelectStarInEditor());
            editorPopup.add(expandStarItem);

            JMenuItem lintMenuItem = new JMenuItem("🔍 Lint & Analyze Query...");
            lintMenuItem.addActionListener(e -> runQueryLinterDialog());
            editorPopup.add(lintMenuItem);

            JMenuItem dryRunMenuItem = new JMenuItem("🛡️ Dry-Run Preview Affected Rows");
            dryRunMenuItem.addActionListener(e -> runDryRunPreview());
            editorPopup.add(dryRunMenuItem);

            editorPopup.addSeparator();
            JMenuItem cheatSheetItem = new JMenuItem("📚 SQL Mastery Reference Library...");
            cheatSheetItem.addActionListener(e -> openMasteryCheatSheet());
            editorPopup.add(cheatSheetItem);

            JMenu templatesSubMenu = new JMenu("📝 Insert SQL Template");
            SqlSnippetsLibrary.populateSubMenu(templatesSubMenu, this::insertSnippet);
            editorPopup.add(templatesSubMenu);
        }

        resultTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        resultTabs.putClientProperty("JTabbedPane.scrollButtonsPolicy", "asNeeded");

        // Toolbar
        JPanel toolbar = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));
        runBtn = new JButton("Run");
        runBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        runBtn.setForeground(com.dbtool.util.ThemeManager.getSuccessColor());
        runBtn.setIcon(com.dbtool.ui.components.UiIconFactory.getIcon(com.dbtool.ui.components.UiIconFactory.IconType.RUN, 13));
        runBtn.setToolTipText("Run current statement or selection (Ctrl+Enter / F5)");

        runAllBtn = new JButton("Run All");
        runAllBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        runAllBtn.setForeground(com.dbtool.util.ThemeManager.getPrimaryActionColor());
        runAllBtn.setIcon(com.dbtool.ui.components.UiIconFactory.getIcon(com.dbtool.ui.components.UiIconFactory.IconType.RUN, 13));
        runAllBtn.setToolTipText("Run all statements in the editor (Ctrl+Shift+Enter)");
        explainBtn = new JButton("⚡ Explain");
        JButton dryRunBtn = new JButton("🛡️ Dry-Run");
        dryRunBtn.setToolTipText("Preview exact rows affected by an UPDATE or DELETE query without modifying data");
        dryRunBtn.addActionListener(e -> runDryRunPreview());

        JButton lintBtn = new JButton("🔍 Lint");
        lintBtn.setToolTipText("Analyze SQL query for performance anti-patterns, missing indexes, and safety risks");
        lintBtn.addActionListener(e -> runQueryLinterDialog());

        JButton formatBtn = new JButton("✨ Format");
        formatBtn.setToolTipText("Format & beautify SQL query (Ctrl+Shift+F) or expand SELECT *");
        formatBtn.addActionListener(e -> formatCurrentEditorSql());

        JButton expandStarBtn = new JButton("⭐ Expand *");
        expandStarBtn.setToolTipText("Replace SELECT * with explicit table column names");
        expandStarBtn.addActionListener(e -> expandSelectStarInEditor());

        JButton profilerBtn = new JButton("⏱️ Profiler");
        profilerBtn.setToolTipText("Open SQL Query Profiler & Latency Bottleneck Analyzer");
        profilerBtn.addActionListener(e -> new QueryProfilerDialog(SwingUtilities.getWindowAncestor(this), dbManager, this::setEditorText).setVisible(true));
        JButton toJoinBtn = new JButton("🔀 To Visual Join");
        toJoinBtn.setToolTipText("Send current query or selection to Visual Join Builder");
        toJoinBtn.addActionListener(e -> {
            String sql = getCurrentSql();
            if (sql == null || sql.trim().isEmpty()) {
                JOptionPane.showMessageDialog(this, "No query found at cursor or selected.", "Notice", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (sendToVisualBuilderAction != null) {
                sendToVisualBuilderAction.accept(sql);
            }
        });
        JButton snippetsBtn = new JButton("📝 SQL Templates ▾");
        snippetsBtn.setToolTipText("Insert SQL templates and query patterns (Core Foundations & Advanced SQL Mastery)");
        snippetsBtn.addActionListener(e -> showSnippetsMenu(snippetsBtn));

        JButton sandboxBtn = new JButton("⚡ Sandbox DB");
        sandboxBtn.setToolTipText("Load built-in in-memory sandbox with sample employees & departments data");
        sandboxBtn.addActionListener(e -> {
            try {
                dbManager.connectSandbox();
                statusLabel.setText("Sandbox Database loaded.");
                JOptionPane.showMessageDialog(this, "Sandbox Database loaded with sample employees, departments, and sales tables!", "Sandbox Ready", JOptionPane.INFORMATION_MESSAGE);
                if (onSchemaModified != null) onSchemaModified.run();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Failed to load sandbox: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        });

        JButton seedBtn = new JButton("🌱 Seed Sample Data");
        seedBtn.setToolTipText("Create & populate sample employees and departments in the active database");
        seedBtn.addActionListener(e -> {
            if (!dbManager.isConnected()) {
                JOptionPane.showMessageDialog(this, "Please connect to a database or use Sandbox DB first.", "Notice", JOptionPane.WARNING_MESSAGE);
                return;
            }
            try {
                dbManager.seedSampleSchema();
                statusLabel.setText("Sample tables created and seeded.");
                JOptionPane.showMessageDialog(this, "Sample tables (employees, departments, contractors, orders, sales, accounts) created and populated successfully!", "Success", JOptionPane.INFORMATION_MESSAGE);
                if (onSchemaModified != null) onSchemaModified.run();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Failed to seed sample tables: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
            }
        });

        JButton clearBtn = new JButton("Clear");
        JButton loadSqlFileBtn = new JButton("📂 Open .sql");
        loadSqlFileBtn.setToolTipText("Open a .sql file as a new tab (Ctrl+O)");
        JButton saveSqlFileBtn = new JButton("💾 Save .sql");
        saveSqlFileBtn.setToolTipText("Save current tab to .sql file (Ctrl+S)");
        JButton saveSqlFileAsBtn = new JButton("Save As...");
        saveSqlFileAsBtn.setToolTipText("Save current tab to a new .sql file (Ctrl+Shift+S)");
        JButton recentSqlFilesBtn = new JButton("📜 Recent .sql ▾");
        recentSqlFilesBtn.setToolTipText("Reopen recently opened or saved .sql files");
        JButton toggleHistoryBtn = new JButton("☰");
        toggleHistoryBtn.setToolTipText("Toggle Query History");
        JButton exportCsvBtn = new JButton("Export CSV");
        JButton exportXlsxBtn = new JButton("Export XLSX");
        JButton exportPdfBtn = new JButton("Export PDF");
        JButton chartBtn = new JButton("📊 Chart");
        chartBtn.setToolTipText("Visualize active query results as Bar, Line, or Donut Chart");

        JCheckBox autoCommitCheck = new JCheckBox("Auto-Commit", true);
        JButton commitBtn = new JButton("Commit");
        JButton rollbackBtn = new JButton("Rollback");
        commitBtn.setEnabled(false);
        rollbackBtn.setEnabled(false);

        autoCommitCheck.addActionListener(e -> {
            boolean ac = autoCommitCheck.isSelected();
            try {
                if (dbManager.isConnected()) {
                    resolveEditorConnection().setAutoCommit(ac);
                }
                commitBtn.setEnabled(!ac);
                rollbackBtn.setEnabled(!ac);
            } catch (Exception ex) {}
        });
        commitBtn.addActionListener(e -> {
            try {
                if (dbManager.isConnected()) {
                    resolveEditorConnection().commit();
                    statusLabel.setText("Transaction committed.");
                }
            } catch (Exception ex) {}
        });
        rollbackBtn.addActionListener(e -> {
            try {
                if (dbManager.isConnected()) {
                    resolveEditorConnection().rollback();
                    statusLabel.setText("Transaction rolled back.");
                }
            } catch (Exception ex) {}
        });

        maxRowsDropdown.setEditable(true);
        maxRowsDropdown.setPreferredSize(new Dimension(115, 26));
        maxRowsDropdown.setToolTipText("Maximum query rows to fetch (select preset or type number; 'No Limit' for unlimited)");

        toolbar.add(runBtn);
        toolbar.add(runAllBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(new JLabel(" Limit: "));
        toolbar.add(maxRowsDropdown);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(explainBtn);
        toolbar.add(dryRunBtn);
        toolbar.add(lintBtn);
        toolbar.add(profilerBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(formatBtn);
        toolbar.add(expandStarBtn);
        toolbar.add(toJoinBtn);
        toolbar.add(snippetsBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(sandboxBtn);
        toolbar.add(seedBtn);
        toolbar.add(clearBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(autoCommitCheck);
        toolbar.add(commitBtn);
        toolbar.add(rollbackBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(loadSqlFileBtn);
        toolbar.add(saveSqlFileBtn);
        toolbar.add(saveSqlFileAsBtn);
        toolbar.add(recentSqlFilesBtn);
        toolbar.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
        toolbar.add(exportCsvBtn);
        toolbar.add(exportPdfBtn);
        toolbar.add(exportXlsxBtn);
        toolbar.add(chartBtn);

        JPanel toolbarWrapper = new JPanel(new BorderLayout());
        toolbarWrapper.add(toolbar, BorderLayout.CENTER);

        JPanel rightToolbar = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        rightToolbar.add(toggleHistoryBtn);
        toolbarWrapper.add(rightToolbar, BorderLayout.EAST);

        JPanel northContainer = new JPanel(new BorderLayout());
        northContainer.add(toolbarWrapper, BorderLayout.NORTH);
        northContainer.add(scratchpadTabBar, BorderLayout.SOUTH);

        // Editor + empty placeholder card
        JPanel emptyEditorState = new JPanel(new GridBagLayout());
        JPanel emptyBox = new JPanel();
        emptyBox.setLayout(new BoxLayout(emptyBox, BoxLayout.Y_AXIS));
        emptyBox.setOpaque(false);
        JLabel emptyMsg = new JLabel("No open SQL tabs.");
        emptyMsg.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 13));
        emptyMsg.setForeground(com.dbtool.util.ThemeManager.getMutedTextColor());
        emptyMsg.setAlignmentX(Component.CENTER_ALIGNMENT);
        JButton openSqlTabBtn = new JButton("+ New SQL Tab");
        openSqlTabBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
        openSqlTabBtn.addActionListener(e -> addNewScratchpad());
        JButton openSqlFileEmptyBtn = new JButton("📂 Open .sql File (Ctrl+O)");
        openSqlFileEmptyBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
        openSqlFileEmptyBtn.addActionListener(e -> openSqlFileWithDialog());
        emptyBox.add(emptyMsg);
        emptyBox.add(Box.createVerticalStrut(8));
        emptyBox.add(openSqlTabBtn);
        emptyBox.add(Box.createVerticalStrut(6));
        emptyBox.add(openSqlFileEmptyBtn);
        emptyEditorState.add(emptyBox);

        editorCardPanel.add(editorScroll, "EDITOR");
        editorCardPanel.add(emptyEditorState, "EMPTY");
        ((CardLayout) editorCardPanel.getLayout()).show(editorCardPanel, scratchpadTitles.isEmpty() ? "EMPTY" : "EDITOR");

        installSqlFileDragAndDrop(editor);
        installSqlFileDragAndDrop(emptyEditorState);

        // Editor + toolbar top section
        JPanel topSection = new JPanel(new BorderLayout());
        topSection.add(northContainer, BorderLayout.NORTH);
        topSection.add(editorCardPanel, BorderLayout.CENTER);

        progressBar.setIndeterminate(true);
        progressBar.setVisible(false);
        cancelBtn.setVisible(false);
        cancelBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 11));
        cancelBtn.setForeground(new Color(220, 38, 38));
        cancelBtn.setToolTipText("Immediately cancel running query (Terminates JDBC statement)");
        cancelBtn.addActionListener(e -> {
            cancellationMonitor.cancel();
            statusLabel.setText("Cancelling execution...");
            cancelBtn.setEnabled(false);
        });

        closeResultTableBtn = new JButton("✕ Close Table");
        closeResultTableBtn.setMargin(new Insets(1, 7, 1, 7));
        closeResultTableBtn.setToolTipText("Close the currently active result table tab");
        closeResultTableBtn.setEnabled(false);
        closeResultTableBtn.addActionListener(e -> {
            int sel = resultTabs.getSelectedIndex();
            if (sel >= 0) {
                resultTabs.removeTabAt(sel);
                updateResultTabButtons();
            }
        });

        closeAllResultTabsBtn = new JButton("✕ Close All Tables");
        closeAllResultTabsBtn.setMargin(new Insets(1, 7, 1, 7));
        closeAllResultTabsBtn.setToolTipText("Close all result table tabs");
        closeAllResultTabsBtn.setEnabled(false);
        closeAllResultTabsBtn.addActionListener(e -> {
            if (resultTabs.getTabCount() == 0) return;
            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "Are you sure you want to close all " + resultTabs.getTabCount() + " result table tab(s)?",
                    "Confirm Close All",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (confirm == JOptionPane.YES_OPTION) {
                resultTabs.removeAll();
                updateResultTabButtons();
            }
        });

        toggleResultsBtn = new JButton("▲ Results");
        toggleResultsBtn.setMargin(new Insets(1, 7, 1, 7));
        toggleResultsBtn.setToolTipText("Show or minimize the query results pane");
        toggleResultsBtn.addActionListener(e -> setResultsMinimized(resultTabs.isVisible()));

        resultTabs.setVisible(false);
        resultTabs.addChangeListener(e -> {
            updateResultTabButtons();
            if (resultTabs.getTabCount() == 0 && resultTabs.isVisible()) {
                setResultsMinimized(true);
            }
        });

        JPanel statusLeft = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));
        statusLeft.add(statusLabel);
        statusLeft.add(progressBar);
        statusLeft.add(cancelBtn);

        JPanel statusRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        statusRight.add(closeResultTableBtn);
        statusRight.add(closeAllResultTabsBtn);
        statusRight.add(toggleResultsBtn);

        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.add(statusLeft, BorderLayout.CENTER);
        statusPanel.add(statusRight, BorderLayout.EAST);
        topSection.add(statusPanel, BorderLayout.SOUTH);

        // Upgraded History sidebar with Search & Pin filter
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel lbl = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                String q = value != null ? value.toString() : "";
                String oneLine = q.replaceAll("\\s+", " ").trim();
                if (oneLine.length() > 65) oneLine = oneLine.substring(0, 62) + "...";
                QueryHistory.HistoryMetadata meta = QueryHistory.getMetadata(q);
                String prefix = (meta != null && meta.pinned) ? "⭐ " : "";
                String suffix = "";
                if (meta != null && meta.durationMs >= 0) {
                    suffix = " [" + meta.durationMs + "ms" + (meta.rowCount >= 0 ? ", " + meta.rowCount + "r" : "") + "]";
                }
                lbl.setText(prefix + oneLine + suffix);
                lbl.setToolTipText("<html><pre>" + q.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</pre></html>");
                return lbl;
            }
        });

        JScrollPane historyScroll = new JScrollPane(historyList);
        historyScroll.setPreferredSize(new Dimension(250, 0));
        JPanel historyPanel = new JPanel(new BorderLayout(2, 2));

        JPanel histHeader = new JPanel(new BorderLayout(2, 2));
        JPanel histTitleRow = new JPanel(new BorderLayout());
        JLabel histLabel = new JLabel(" Query History");
        histLabel.setFont(histLabel.getFont().deriveFont(Font.BOLD));
        histTitleRow.add(histLabel, BorderLayout.WEST);
        historyPinnedOnlyCheck.setToolTipText("Show only pinned favorite queries");
        historyPinnedOnlyCheck.addActionListener(e -> refreshHistory());
        histTitleRow.add(historyPinnedOnlyCheck, BorderLayout.EAST);

        historySearchField.setToolTipText("Search query history...");
        historySearchField.putClientProperty("JTextField.placeholderText", "🔍 Search history...");
        historySearchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refreshHistory(); }
            @Override public void removeUpdate(DocumentEvent e) { refreshHistory(); }
            @Override public void changedUpdate(DocumentEvent e) { refreshHistory(); }
        });

        histHeader.add(histTitleRow, BorderLayout.NORTH);
        histHeader.add(historySearchField, BorderLayout.SOUTH);

        JButton clearHistBtn = new JButton("Clear History");
        historyPanel.add(histHeader, BorderLayout.NORTH);
        historyPanel.add(historyScroll, BorderLayout.CENTER);
        historyPanel.add(clearHistBtn, BorderLayout.SOUTH);
        historyPanel.setVisible(false);

        // Left split: editor top, results bottom (minimized by default until a query runs or user expands it)
        vertSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, topSection, resultTabs);
        vertSplit.setResizeWeight(0.45);

        // Main split: vertSplit left, history right
        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, vertSplit, historyPanel);
        mainSplit.setResizeWeight(0.80);

        add(mainSplit, BorderLayout.CENTER);

        // Actions
        runBtn.addActionListener(e -> executeQuery(getCurrentSql(), false));
        runAllBtn.addActionListener(e -> {
            String text = editor.getText().trim();
            if (!text.isEmpty()) executeQuery(text, false);
        });
        explainBtn.addActionListener(e -> {
            String sql = getCurrentSql();
            if (!sql.isEmpty()) {
                String toRun = sql.toUpperCase().startsWith("EXPLAIN") ? sql : "EXPLAIN ANALYZE " + sql;
                executeQuery(toRun, true);
            }
        });

        // Keyboard Shortcuts:
        // Ctrl+Enter / F5 = Run, Ctrl+Shift+Enter = Run All, Ctrl+Shift+F = Format SQL, Ctrl+Space = Autocomplete
        editor.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.CTRL_DOWN_MASK), "runCurrent");
        editor.getActionMap().put("runCurrent", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                executeQuery(getCurrentSql(), false);
            }
        });

        editor.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK), "runAll");
        editor.getActionMap().put("runAll", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                String text = editor.getText().trim();
                if (!text.isEmpty()) executeQuery(text, false);
            }
        });

        editor.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F5, 0), "runCurrentF5");
        editor.getActionMap().put("runCurrentF5", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                executeQuery(getCurrentSql(), false);
            }
        });

        editor.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, java.awt.event.InputEvent.CTRL_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK), "formatSql");
        editor.getActionMap().put("formatSql", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                formatCurrentEditorSql();
            }
        });

        editor.getInputMap().put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_SPACE, java.awt.event.InputEvent.CTRL_DOWN_MASK), "sqlAutocomplete");
        editor.getActionMap().put("sqlAutocomplete", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                showContextAutocompletePopup();
            }
        });

        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        KeyStroke ksSave = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_S, menuMask);
        KeyStroke ksSaveAs = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_S, menuMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK);
        KeyStroke ksOpen = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, menuMask);
        KeyStroke ksNewTab = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_N, menuMask);
        KeyStroke ksCloseTab = KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_W, menuMask);

        AbstractAction saveAct = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { saveActiveTabWithDialog(false); }
        };
        AbstractAction saveAsAct = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { saveActiveTabWithDialog(true); }
        };
        AbstractAction openAct = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { openSqlFileWithDialog(); }
        };
        AbstractAction newTabAct = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { addNewScratchpad(); }
        };
        AbstractAction closeTabAct = new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) { closeActiveScratchpad(); }
        };

        editor.getInputMap().put(ksSave, "saveSqlFile");
        editor.getActionMap().put("saveSqlFile", saveAct);
        editor.getInputMap().put(ksSaveAs, "saveSqlFileAs");
        editor.getActionMap().put("saveSqlFileAs", saveAsAct);
        editor.getInputMap().put(ksOpen, "openSqlFile");
        editor.getActionMap().put("openSqlFile", openAct);
        editor.getInputMap().put(ksNewTab, "newSqlTab");
        editor.getActionMap().put("newSqlTab", newTabAct);
        editor.getInputMap().put(ksCloseTab, "closeSqlTab");
        editor.getActionMap().put("closeSqlTab", closeTabAct);

        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ksSave, "saveSqlFile");
        getActionMap().put("saveSqlFile", saveAct);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ksSaveAs, "saveSqlFileAs");
        getActionMap().put("saveSqlFileAs", saveAsAct);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ksOpen, "openSqlFile");
        getActionMap().put("openSqlFile", openAct);
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ksCloseTab, "closeSqlTab");
        getActionMap().put("closeSqlTab", closeTabAct);

        clearBtn.addActionListener(e -> {
            editor.setText("");
            saveEditorDraft();
        });
        loadSqlFileBtn.addActionListener(e -> openSqlFileWithDialog());
        saveSqlFileBtn.addActionListener(e -> saveActiveTabWithDialog(false));
        saveSqlFileAsBtn.addActionListener(e -> saveActiveTabWithDialog(true));
        recentSqlFilesBtn.addActionListener(e -> showRecentSqlFilesPopup(recentSqlFilesBtn));
        clearHistBtn.addActionListener(e -> { QueryHistory.clear(); historyModel.clear(); });
        toggleHistoryBtn.addActionListener(e -> {
            boolean isVisible = historyPanel.isVisible();
            historyPanel.setVisible(!isVisible);
            if (!isVisible) {
                mainSplit.setDividerLocation(0.80);
            }
            mainSplit.revalidate();
            mainSplit.repaint();
        });
        historyList.addMouseListener(new java.awt.event.MouseAdapter() {
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && !e.isConsumed() && e.getButton() == java.awt.event.MouseEvent.BUTTON1) {
                    String sel = historyList.getSelectedValue();
                    if (sel != null) editor.setText(sel);
                }
            }
            private void showPopup(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int idx = historyList.locationToIndex(e.getPoint());
                if (idx != -1) {
                    historyList.setSelectedIndex(idx);
                    String sel = historyList.getSelectedValue();
                    if (sel == null) return;
                    javax.swing.JPopupMenu popup = new javax.swing.JPopupMenu();

                    JMenuItem loadItem = new JMenuItem("📥 Load into Editor");
                    loadItem.addActionListener(evt -> editor.setText(sel));
                    popup.add(loadItem);

                    boolean isPinned = QueryHistory.isPinned(sel);
                    JMenuItem pinItem = new JMenuItem(isPinned ? "☆ Unpin Favorite" : "⭐ Pin to Top (Favorite)");
                    pinItem.addActionListener(evt -> {
                        QueryHistory.togglePin(sel);
                        refreshHistory();
                    });
                    popup.add(pinItem);

                    JMenuItem copyItem = new JMenuItem("📋 Copy SQL");
                    copyItem.addActionListener(evt -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(sel), null));
                    popup.add(copyItem);

                    popup.addSeparator();
                    javax.swing.JMenuItem delItem = new javax.swing.JMenuItem("🗑 Delete");
                    delItem.addActionListener(evt -> {
                        QueryHistory.remove(sel);
                        refreshHistory();
                    });
                    popup.add(delItem);
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
            @Override public void mousePressed(java.awt.event.MouseEvent e) { showPopup(e); }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { showPopup(e); }
        });

        historyList.addKeyListener(new java.awt.event.KeyAdapter() {
            public void keyPressed(java.awt.event.KeyEvent e) {
                if (e.getKeyCode() == java.awt.event.KeyEvent.VK_DELETE || e.getKeyCode() == java.awt.event.KeyEvent.VK_BACK_SPACE) {
                    String sel = historyList.getSelectedValue();
                    if (sel != null) {
                        QueryHistory.remove(sel);
                        refreshHistory();
                    }
                }
            }
        });

        exportCsvBtn.addActionListener(e -> {
            JTable t = getActiveResultTable();
            if (t != null) ExportUtil.exportCsv(t, this);
            else JOptionPane.showMessageDialog(this, "No query results to export. Run a SELECT query first.", "Nothing to Export", JOptionPane.INFORMATION_MESSAGE);
        });
        exportXlsxBtn.addActionListener(e -> {
            JTable t = getActiveResultTable();
            if (t != null) ExportUtil.exportExcel(t, this);
            else JOptionPane.showMessageDialog(this, "No query results to export. Run a SELECT query first.", "Nothing to Export", JOptionPane.INFORMATION_MESSAGE);
        });
        exportPdfBtn.addActionListener(e -> {
            JTable t = getActiveResultTable();
            if (t != null) ExportUtil.exportPdf(t, this);
            else JOptionPane.showMessageDialog(this, "No query results to export. Run a SELECT query first.", "Nothing to Export", JOptionPane.INFORMATION_MESSAGE);
        });
        chartBtn.addActionListener(e -> {
            JTable t = getActiveResultTable();
            if (t != null && t.getRowCount() > 0) {
                new DataChartDialog((Frame) SwingUtilities.getWindowAncestor(this), t, "SQL Query Results").setVisible(true);
            } else {
                JOptionPane.showMessageDialog(this, "No query results to chart. Run a query first.");
            }
        });

        refreshHistory();
    }

    // --- Multi-Tab SQL Scratchpad Management ---
    private void rebuildScratchpadTabBar() {
        scratchpadTabBar.removeAll();
        JLabel label = new JLabel(" 📑 Scratchpads: ");
        label.setFont(label.getFont().deriveFont(Font.BOLD, 11f));
        scratchpadTabBar.add(label);

        for (int i = 0; i < scratchpadTitles.size(); i++) {
            final int idx = i;
            String title = scratchpadTitles.get(i);
            boolean dirty = i < scratchpadDirty.size() && Boolean.TRUE.equals(scratchpadDirty.get(i));
            File linkedFile = i < scratchpadFiles.size() ? scratchpadFiles.get(i) : null;
            JButton tabBtn = new JButton(dirty ? title + " *" : title);
            tabBtn.setMargin(new Insets(1, 8, 1, 8));
            if (i == activeScratchpadIndex) {
                tabBtn.setFont(tabBtn.getFont().deriveFont(Font.BOLD));
                tabBtn.setBackground(new Color(52, 101, 164));
                tabBtn.setForeground(Color.WHITE);
            }
            tabBtn.setToolTipText(linkedFile != null
                    ? linkedFile.getAbsolutePath() + " (Ctrl+S to save, right-click for options)"
                    : "Right-click to rename or save this query tab as .sql");
            tabBtn.addActionListener(e -> switchToScratchpad(idx));

            JPopupMenu scratchMenu = new JPopupMenu();
            JMenuItem mSave = new JMenuItem("💾 Save .sql (Ctrl+S)");
            mSave.addActionListener(e -> {
                switchToScratchpad(idx);
                saveActiveTabWithDialog(false);
            });
            scratchMenu.add(mSave);
            JMenuItem mSaveAs = new JMenuItem("Save As .sql...");
            mSaveAs.addActionListener(e -> {
                switchToScratchpad(idx);
                saveActiveTabWithDialog(true);
            });
            scratchMenu.add(mSaveAs);
            scratchMenu.addSeparator();
            JMenuItem mRename = new JMenuItem("✏️ Rename Tab...");
            mRename.addActionListener(e -> promptRenameScratchpad(idx));
            scratchMenu.add(mRename);
            scratchMenu.addSeparator();
            JMenuItem mClose = new JMenuItem("Close Tab");
            mClose.addActionListener(e -> closeScratchpad(idx));
            scratchMenu.add(mClose);
            tabBtn.setComponentPopupMenu(scratchMenu);

            scratchpadTabBar.add(tabBtn);

            JButton closeTabBtn = new JButton("×");
            closeTabBtn.setMargin(new Insets(1, 4, 1, 4));
            closeTabBtn.setToolTipText("Close " + title);
            closeTabBtn.addActionListener(e -> closeScratchpad(idx));
            scratchpadTabBar.add(closeTabBtn);
        }

        JButton addTabBtn = new JButton("+ New Tab");
        addTabBtn.setMargin(new Insets(1, 8, 1, 8));
        addTabBtn.setToolTipText("Open a new SQL scratchpad tab");
        addTabBtn.addActionListener(e -> addNewScratchpad());
        scratchpadTabBar.add(addTabBtn);

        if (!scratchpadTitles.isEmpty()) {
            JButton closeAllScratchBtn = new JButton("✕ Close All");
            closeAllScratchBtn.setMargin(new Insets(1, 8, 1, 8));
            closeAllScratchBtn.setToolTipText("Close all open SQL tabs");
            closeAllScratchBtn.addActionListener(e -> closeAllScratchpads());
            scratchpadTabBar.add(closeAllScratchBtn);
        }

        if (editorCardPanel.getLayout() instanceof CardLayout) {
            ((CardLayout) editorCardPanel.getLayout()).show(editorCardPanel, scratchpadTitles.isEmpty() ? "EMPTY" : "EDITOR");
        }

        scratchpadTabBar.revalidate();
        scratchpadTabBar.repaint();
    }

    private void switchToScratchpad(int index) {
        if (index < 0 || index >= scratchpadContents.size() || index == activeScratchpadIndex) return;
        scratchpadContents.set(activeScratchpadIndex, editor.getText());
        activeScratchpadIndex = index;
        suppressScratchpadSync = true;
        try {
            editor.setText(scratchpadContents.get(index));
            editor.setCaretPosition(0);
        } finally {
            suppressScratchpadSync = false;
        }
        rebuildScratchpadTabBar();
        editor.requestFocusInWindow();
    }

    public void addNewScratchpad() {
        if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadContents.size()) {
            scratchpadContents.set(activeScratchpadIndex, editor.getText());
        }
        int nextNum = scratchpadTitles.size() + 1;
        scratchpadTitles.add("Query " + nextNum);
        scratchpadContents.add("-- Scratchpad Query " + nextNum + "\nSELECT 1;");
        scratchpadFiles.add(null);
        scratchpadDirty.add(false);
        activeScratchpadIndex = scratchpadTitles.size() - 1;
        suppressScratchpadSync = true;
        try {
            editor.setText(scratchpadContents.get(activeScratchpadIndex));
            editor.setCaretPosition(0);
        } finally {
            suppressScratchpadSync = false;
        }
        rebuildScratchpadTabBar();
        editor.requestFocusInWindow();
    }

    private void promptRenameScratchpad(int index) {
        if (index < 0 || index >= scratchpadTitles.size()) return;
        String current = scratchpadTitles.get(index);
        Object input = JOptionPane.showInputDialog(
                this,
                "Enter a new name for this SQL tab:",
                "Rename Tab",
                JOptionPane.PLAIN_MESSAGE,
                null,
                null,
                current
        );
        if (input != null) {
            String trimmed = input.toString().trim();
            if (!trimmed.isEmpty()) {
                renameScratchpad(index, trimmed);
            }
        }
    }

    public void renameScratchpad(int index, String newTitle) {
        if (index < 0 || index >= scratchpadTitles.size() || newTitle == null) return;
        String trimmed = newTitle.trim();
        if (trimmed.isEmpty()) return;
        scratchpadTitles.set(index, trimmed);
        rebuildScratchpadTabBar();
    }

    public void closeActiveScratchpad() {
        if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadTitles.size()) {
            boolean isDirty = activeScratchpadIndex < scratchpadDirty.size()
                    && Boolean.TRUE.equals(scratchpadDirty.get(activeScratchpadIndex));
            if (!isDirty) {
                String title = scratchpadTitles.get(activeScratchpadIndex);
                int confirm = JOptionPane.showConfirmDialog(
                        this,
                        "Are you sure you want to close SQL tab '" + title + "'?",
                        "Confirm Close Tab",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.QUESTION_MESSAGE
                );
                if (confirm != JOptionPane.YES_OPTION) return;
            }
            closeScratchpad(activeScratchpadIndex);
        }
    }

    private void closeScratchpad(int index) {
        if (index < 0 || index >= scratchpadTitles.size()) return;
        boolean isDirty = index < scratchpadDirty.size() && Boolean.TRUE.equals(scratchpadDirty.get(index));
        if (isDirty) {
            String title = scratchpadTitles.get(index);
            int choice = JOptionPane.showOptionDialog(
                    this,
                    "Save changes to '" + title + "' before closing?",
                    "Unsaved SQL Changes",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                    null,
                    new String[]{"Save", "Don't Save", "Cancel"},
                    "Save"
            );
            if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) {
                return;
            }
            if (choice == 0) {
                switchToScratchpad(index);
                if (!saveActiveTabWithDialog(false)) {
                    return;
                }
            }
        }
        scratchpadTitles.remove(index);
        scratchpadContents.remove(index);
        if (index < scratchpadFiles.size()) scratchpadFiles.remove(index);
        if (index < scratchpadDirty.size()) scratchpadDirty.remove(index);
        if (scratchpadTitles.isEmpty()) {
            activeScratchpadIndex = -1;
            suppressScratchpadSync = true;
            try {
                editor.setText("");
            } finally {
                suppressScratchpadSync = false;
            }
            rebuildScratchpadTabBar();
            return;
        }
        if (activeScratchpadIndex >= scratchpadTitles.size()) {
            activeScratchpadIndex = scratchpadTitles.size() - 1;
        }
        suppressScratchpadSync = true;
        try {
            editor.setText(scratchpadContents.get(activeScratchpadIndex));
            editor.setCaretPosition(0);
        } finally {
            suppressScratchpadSync = false;
        }
        rebuildScratchpadTabBar();
    }

    // --- Smart Editor Actions (Format, Expand *, Autocomplete, Lint, Dry-Run) ---
    public void formatCurrentEditorSql() {
        String selected = editor.getSelectedText();
        if (selected != null && !selected.trim().isEmpty()) {
            editor.replaceSelection(SqlFormatter.format(selected));
        } else {
            String full = editor.getText();
            if (full != null && !full.trim().isEmpty()) {
                editor.setText(SqlFormatter.format(full));
            }
        }
        statusLabel.setText("SQL formatted.");
    }

    public void expandSelectStarInEditor() {
        String selected = editor.getSelectedText();
        if (selected != null && !selected.trim().isEmpty()) {
            String expanded = SqlQueryAnalyzer.expandSelectStar(selected, dbManager);
            editor.replaceSelection(expanded);
        } else {
            String currentStmt = getCurrentSql();
            String expanded = SqlQueryAnalyzer.expandSelectStar(currentStmt, dbManager);
            if (!expanded.equals(currentStmt)) {
                editor.setText(editor.getText().replace(currentStmt, expanded));
                statusLabel.setText("Expanded SELECT * to explicit columns.");
            } else {
                statusLabel.setText("Connect to a database and place cursor on a 'SELECT * FROM <table>' query to expand.");
            }
        }
    }

    private void showContextAutocompletePopup() {
        String text = editor.getText();
        int caret = editor.getCaretPosition();
        List<String> suggestions = SqlQueryAnalyzer.suggestCompletions(text, caret, dbManager);
        if (suggestions.isEmpty()) return;

        JPopupMenu popup = new JPopupMenu();
        int limit = Math.min(suggestions.size(), 20);
        for (int i = 0; i < limit; i++) {
            String itemText = suggestions.get(i);
            JMenuItem item = new JMenuItem(itemText);
            item.addActionListener(e -> applyAutocompleteSuggestion(itemText));
            popup.add(item);
        }

        try {
            Rectangle rect = editor.modelToView(caret);
            if (rect != null) {
                popup.show(editor, rect.x, rect.y + rect.height);
            } else {
                popup.show(editor, 20, 20);
            }
        } catch (Exception ex) {
            popup.show(editor, 20, 20);
        }
    }

    private void applyAutocompleteSuggestion(String suggestion) {
        int caret = editor.getCaretPosition();
        String text = editor.getText();
        int start = caret;
        while (start > 0) {
            char c = text.charAt(start - 1);
            if (Character.isLetterOrDigit(c) || c == '_' || c == '.') {
                start--;
            } else {
                break;
            }
        }
        String token = text.substring(start, caret);
        if (token.contains(".") && !suggestion.contains(".")) {
            start = start + token.lastIndexOf('.') + 1;
        }
        editor.select(start, caret);
        editor.replaceSelection(suggestion);
        editor.requestFocusInWindow();
    }

    public void runQueryLinterDialog() {
        String sql = getCurrentSql();
        if (sql == null || sql.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "Write or select a SQL query first.", "SQL Linter", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<SqlQueryAnalyzer.LintIssue> issues = SqlQueryAnalyzer.analyze(sql, dbManager);
        if (issues.isEmpty()) {
            JOptionPane.showMessageDialog(this, "✅ No anti-patterns or safety issues detected in the query!", "SQL Linter — Clean", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        com.dbtool.util.AppUsageTracker.recordLinterIssues(issues.size());

        JPanel panel = new JPanel(new BorderLayout(8, 8));
        DefaultListModel<String> listModel = new DefaultListModel<>();
        String suggestedRewrite = null;
        for (SqlQueryAnalyzer.LintIssue issue : issues) {
            String icon = issue.severity == SqlQueryAnalyzer.Severity.CRITICAL ? "🛑 CRITICAL"
                    : (issue.severity == SqlQueryAnalyzer.Severity.WARNING ? "⚠️ WARNING" : "ℹ️ INFO");
            listModel.addElement(icon + " — " + issue.title + ": " + issue.message);
            if (issue.suggestedSql != null && suggestedRewrite == null) {
                suggestedRewrite = issue.suggestedSql;
            }
        }

        JList<String> issueList = new JList<>(listModel);
        JScrollPane sp = new JScrollPane(issueList);
        sp.setPreferredSize(new Dimension(620, 180));
        panel.add(new JLabel("Detected " + issues.size() + " query optimization / safety notice(s):"), BorderLayout.NORTH);
        panel.add(sp, BorderLayout.CENTER);

        if (suggestedRewrite != null) {
            final String fix = suggestedRewrite;
            Object[] options = {"✨ Apply Suggested Fix", "Close"};
            int choice = JOptionPane.showOptionDialog(this, panel, "SQL Query Linter & Optimizer",
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (choice == 0) {
                editor.setText(fix);
                com.dbtool.util.AppUsageTracker.recordLinterFixApplied();
                statusLabel.setText("Applied suggested SQL optimization.");
            }
        } else {
            JOptionPane.showMessageDialog(this, panel, "SQL Query Linter & Optimizer", JOptionPane.WARNING_MESSAGE);
        }
    }

    public void runDryRunPreview() {
        String sql = getCurrentSql();
        if (sql == null || sql.trim().isEmpty()) return;
        com.dbtool.util.AppUsageTracker.recordDestructiveQueryIntercepted();
        String previewSelect = SqlQueryAnalyzer.buildDryRunSelectSql(sql);
        statusLabel.setText("Running Dry-Run Preview: " + previewSelect);
        executeQueryInternal(previewSelect, false, true);
    }

    private Map<String, String> promptForQueryParameters(List<String> paramNames) {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 6, 4, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        Map<String, JTextField> fields = new LinkedHashMap<>();
        Map<String, String> lastVals = SqlQueryAnalyzer.getLastParameterValues();

        for (int i = 0; i < paramNames.size(); i++) {
            String p = paramNames.get(i);
            gbc.gridx = 0;
            gbc.gridy = i;
            gbc.weightx = 0.0;
            form.add(new JLabel(":" + p + " ="), gbc);

            gbc.gridx = 1;
            gbc.weightx = 1.0;
            JTextField tf = new JTextField(lastVals.getOrDefault(p, ""), 22);
            fields.put(p, tf);
            form.add(tf, gbc);
        }

        int res = JOptionPane.showConfirmDialog(this, form, "Enter Query Parameters",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (res != JOptionPane.OK_OPTION) {
            return null;
        }

        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, JTextField> entry : fields.entrySet()) {
            values.put(entry.getKey(), entry.getValue().getText());
        }
        return values;
    }

    public static class SqlRange {
        public int start;
        public int end;
        public String sql;
        public SqlRange(int start, int end, String sql) {
            this.start = start;
            this.end = end;
            this.sql = sql;
        }
    }

    public static List<SqlRange> extractStatements(String text) {
        List<SqlRange> statements = new ArrayList<>();
        if (text == null || text.trim().isEmpty()) return statements;

        int len = text.length();
        int stmtStart = 0;
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean inLineComment = false;
        boolean inBlockComment = false;
        boolean inDollarQuote = false;
        String dollarTag = "";

        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            char next = (i + 1 < len) ? text.charAt(i + 1) : '\0';

            if (inLineComment) {
                if (c == '\n') inLineComment = false;
                continue;
            }
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (inSingleQuote) {
                if (c == '\'') {
                    if (next == '\'') {
                        i++; // escaped quote ''
                    } else {
                        inSingleQuote = false;
                    }
                }
                continue;
            }
            if (inDoubleQuote) {
                if (c == '"') {
                    if (next == '"') {
                        i++; // escaped quote ""
                    } else {
                        inDoubleQuote = false;
                    }
                }
                continue;
            }
            if (inDollarQuote) {
                if (c == '$' && text.startsWith(dollarTag, i)) {
                    inDollarQuote = false;
                    i += dollarTag.length() - 1;
                }
                continue;
            }

            // Check start of comments
            if (c == '-' && next == '-') {
                inLineComment = true;
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
                continue;
            }

            // Check start of single or double quotes
            if (c == '\'') {
                inSingleQuote = true;
                continue;
            }
            if (c == '"') {
                inDoubleQuote = true;
                continue;
            }

            // Check start of PostgreSQL dollar quotes: $$ or $tag$
            if (c == '$') {
                int closingDollar = text.indexOf('$', i + 1);
                if (closingDollar != -1) {
                    String tag = text.substring(i, closingDollar + 1);
                    boolean validTag = true;
                    for (int t = 1; t < tag.length() - 1; t++) {
                        char tc = tag.charAt(t);
                        if (!Character.isLetterOrDigit(tc) && tc != '_') {
                            validTag = false;
                            break;
                        }
                    }
                    if (validTag) {
                        inDollarQuote = true;
                        dollarTag = tag;
                        i = closingDollar;
                        continue;
                    }
                }
            }

            // Check statement terminator
            if (c == ';') {
                String sub = text.substring(stmtStart, i).trim();
                if (!sub.isEmpty()) {
                    statements.add(new SqlRange(stmtStart, i + 1, sub));
                }
                stmtStart = i + 1;
            }
        }

        // Remaining trailing statement without semicolon
        if (stmtStart < len) {
            String sub = text.substring(stmtStart, len).trim();
            if (!sub.isEmpty()) {
                statements.add(new SqlRange(stmtStart, len, sub));
            }
        }

        return statements;
    }

    private String getCurrentSql() {
        String selected = editor.getSelectedText();
        if (selected != null && !selected.trim().isEmpty()) {
            return selected.trim();
        }
        String text = editor.getText();
        if (text == null || text.trim().isEmpty()) return "";

        List<SqlRange> statements = extractStatements(text);
        if (statements.isEmpty()) return text.trim();

        int caret = editor.getCaretPosition();
        if (caret > text.length()) caret = text.length();

        // 1. Check if caret is directly inside a statement
        for (SqlRange sr : statements) {
            if (caret >= sr.start && caret <= sr.end) {
                return sr.sql;
            }
        }

        // 2. Otherwise find the closest statement before the caret
        SqlRange closestBefore = null;
        for (SqlRange sr : statements) {
            if (sr.end <= caret) {
                closestBefore = sr;
            } else {
                break;
            }
        }
        if (closestBefore != null) {
            return closestBefore.sql;
        }

        // 3. Fallback: return the first statement
        return statements.get(0).sql;
    }

    private String getStatementKind(String sql) {
        if (sql == null) return "Statement";
        String trimmed = sql.trim();
        while (trimmed.startsWith("--") || trimmed.startsWith("/*")) {
            if (trimmed.startsWith("--")) {
                int nl = trimmed.indexOf('\n');
                if (nl == -1) return "Statement";
                trimmed = trimmed.substring(nl + 1).trim();
            } else if (trimmed.startsWith("/*")) {
                int end = trimmed.indexOf("*/");
                if (end == -1) return "Statement";
                trimmed = trimmed.substring(end + 2).trim();
            }
        }
        String upper = trimmed.toUpperCase();
        if (upper.startsWith("SELECT") || upper.startsWith("WITH")) return "Query";
        if (upper.startsWith("INSERT") || upper.startsWith("UPDATE") || upper.startsWith("DELETE") || upper.startsWith("MERGE")) return "DML";
        if (upper.startsWith("CREATE") || upper.startsWith("ALTER") || upper.startsWith("DROP") || upper.startsWith("TRUNCATE") || upper.startsWith("RENAME")) return "DDL";
        if (upper.startsWith("GRANT") || upper.startsWith("REVOKE")) return "DCL";
        if (upper.startsWith("BEGIN") || upper.startsWith("COMMIT") || upper.startsWith("ROLLBACK") || upper.startsWith("SAVEPOINT") || upper.startsWith("SET TRANSACTION")) return "TCL";
        if (upper.startsWith("EXPLAIN")) return "Explain";
        if (upper.startsWith("SHOW") || upper.startsWith("DESCRIBE")) return "Meta";
        if (upper.startsWith("CALL") || upper.startsWith("DO")) return "Procedure";
        return "Statement";
    }

    public static String translateCompatibilitySql(String sql, DatabaseManager dbManager) {
        if (sql == null) return "";
        String trimmed = sql.trim();
        while (trimmed.startsWith("--") || trimmed.startsWith("/*")) {
            if (trimmed.startsWith("--")) {
                int nl = trimmed.indexOf('\n');
                if (nl == -1) break;
                trimmed = trimmed.substring(nl + 1).trim();
            } else if (trimmed.startsWith("/*")) {
                int end = trimmed.indexOf("*/");
                if (end == -1) break;
                trimmed = trimmed.substring(end + 2).trim();
            }
        }
        String clean = trimmed.replaceAll(";+$", "").trim();
        String upper = clean.toUpperCase();

        boolean isPgOrH2 = dbManager.isPostgres() || dbManager.isH2();

        if (isPgOrH2) {
            if (upper.equals("SHOW TABLES")) {
                return "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name;";
            }
            if (upper.equals("SHOW DATABASES")) {
                return "SELECT datname AS database_name FROM pg_database WHERE datistemplate = false ORDER BY datname;";
            }
            if (upper.startsWith("DESCRIBE ") || upper.startsWith("DESC ")) {
                String[] parts = clean.split("\\s+", 2);
                if (parts.length > 1) {
                    String tbl = parts[1].trim().replace(";", "").replace("\"", "").replace("'", "").toLowerCase();
                    return "SELECT column_name, data_type, is_nullable, column_default FROM information_schema.columns WHERE table_name = '" + tbl + "' ORDER BY ordinal_position;";
                }
            }
            if (upper.startsWith("USE ")) {
                String[] parts = clean.split("\\s+", 2);
                if (parts.length > 1) {
                    String sch = parts[1].trim().replace(";", "").replace("\"", "").replace("'", "");
                    return "SET search_path TO " + sch + ", public;";
                }
            }
            if (upper.contains("AUTO_INCREMENT") && upper.startsWith("CREATE TABLE")) {
                sql = sql.replaceAll("(?i)\\bINT\\s+PRIMARY\\s+KEY\\s+AUTO_INCREMENT\\b", "SERIAL PRIMARY KEY")
                         .replaceAll("(?i)\\bINT\\s+AUTO_INCREMENT\\s+PRIMARY\\s+KEY\\b", "SERIAL PRIMARY KEY")
                         .replaceAll("(?i)\\bAUTO_INCREMENT\\b", "");
                upper = sql.toUpperCase();
            }

            if (upper.contains(" PIVOT") || upper.contains("\nPIVOT")) {
                Pattern pivotPat = Pattern.compile("(?is)^\\s*SELECT\\s+.*?\\s+FROM\\s+([a-zA-Z0-9_]+)\\s+PIVOT\\s*\\(\\s*([a-zA-Z0-9_]+)\\s*\\(\\s*([a-zA-Z0-9_]+)\\s*\\)\\s+FOR\\s+([a-zA-Z0-9_]+)\\s+IN\\s*\\(([^)]+)\\)\\s*\\)(?:\\s+AS\\s+[a-zA-Z0-9_]+)?;?\\s*$");
                Matcher pm = pivotPat.matcher(sql);
                if (pm.find()) {
                    String tbl = pm.group(1);
                    String aggFunc = pm.group(2);
                    String aggCol = pm.group(3);
                    String pivotCol = pm.group(4);
                    String inList = pm.group(5);
                    String[] items = inList.split(",");
                    StringBuilder sb = new StringBuilder("SELECT ");
                    for (int i = 0; i < items.length; i++) {
                        String item = items[i].trim().replaceAll("[\\[\\]'\"`]", "");
                        if (i > 0) sb.append(", ");
                        sb.append(aggFunc).append("(CASE WHEN ").append(pivotCol).append(" = '").append(item).append("' THEN ").append(aggCol).append(" ELSE 0 END) AS ").append(item);
                    }
                    sb.append(" FROM ").append(tbl);
                    sql = sb.toString();
                    upper = sql.toUpperCase();
                }
            }
        }

        if (dbManager.isH2()) {
            if (upper.contains("FULL OUTER JOIN") || upper.contains("FULL JOIN")) {
                Pattern foj = Pattern.compile("(?is)^\\s*SELECT\\s+(.+?)\\s+FROM\\s+(.+?)\\s+FULL\\s+(?:OUTER\\s+)?JOIN\\s+(.+?)\\s+ON\\s+(.+?)(?:(\\s+(?:WHERE|GROUP|HAVING|ORDER|LIMIT).*)|;?\\s*)$");
                Matcher m = foj.matcher(sql);
                if (m.find()) {
                    String cols = m.group(1).trim();
                    String t1 = m.group(2).trim();
                    String t2 = m.group(3).trim();
                    String onCond = m.group(4).trim();
                    String tail = m.group(5) != null ? m.group(5).trim() : "";
                    String left = "SELECT " + cols + " FROM " + t1 + " LEFT JOIN " + t2 + " ON " + onCond + (tail.isEmpty() ? "" : " " + tail);
                    String right = "SELECT " + cols + " FROM " + t1 + " RIGHT JOIN " + t2 + " ON " + onCond + (tail.isEmpty() ? "" : " " + tail);
                    sql = left + " UNION " + right;
                    upper = sql.toUpperCase();
                }
            }

            if (upper.contains("GROUP BY ROLLUP") || upper.contains("GROUP BY CUBE") || upper.contains("GROUP BY GROUPING SETS")) {
                sql = sql.replaceAll("(?i)GROUP\\s+BY\\s+ROLLUP\\s*\\(([^)]+)\\)", "GROUP BY $1")
                         .replaceAll("(?i)GROUP\\s+BY\\s+CUBE\\s*\\(([^)]+)\\)", "GROUP BY $1");
                if (sql.toUpperCase().contains("GROUP BY GROUPING SETS")) {
                    Pattern gs = Pattern.compile("(?i)GROUP\\s+BY\\s+GROUPING\\s+SETS\\s*\\((.+?)\\)(?=\\s+(?:HAVING|ORDER|LIMIT)|;|\\s*$)", Pattern.DOTALL);
                    Matcher m = gs.matcher(sql);
                    if (m.find()) {
                        String inner = m.group(1);
                        String cleanInner = inner.replaceAll("[\\(\\)]", " ").trim();
                        String[] tokens = cleanInner.split("[,\\s]+");
                        Set<String> cols = new LinkedHashSet<>();
                        for (String t : tokens) {
                            if (!t.isEmpty()) cols.add(t);
                        }
                        String repl = "GROUP BY " + (cols.isEmpty() ? "1" : String.join(", ", cols));
                        sql = sql.substring(0, m.start()) + repl + sql.substring(m.end());
                    }
                }
            }
            if (upper.contains("WITH RECURSIVE ORG_CHART AS")) {
                sql = sql.replaceAll("(?i)WITH\\s+RECURSIVE\\s+org_chart\\s+AS", "WITH RECURSIVE org_chart(id, name, manager_id, level) AS");
            }

            if (upper.contains("ON CONFLICT")) {
                Pattern onConf = Pattern.compile("(?is)^\\s*INSERT\\s+INTO\\s+([a-zA-Z0-9_]+)\\s*\\(([^)]+)\\)\\s*VALUES\\s*\\(([^)]+)\\)\\s*ON\\s+CONFLICT\\s*\\(([^)]+)\\)\\s*DO\\s+UPDATE\\s+SET\\s+.*$", Pattern.DOTALL);
                Matcher m = onConf.matcher(sql);
                if (m.find()) {
                    String tbl = m.group(1);
                    String cols = m.group(2);
                    String vals = m.group(3);
                    String key = m.group(4);
                    sql = "MERGE INTO " + tbl + " (" + cols + ") KEY(" + key + ") VALUES (" + vals + ")";
                    upper = sql.toUpperCase();
                }
            }
        }

        return sql;
    }

    private void executeQuery(String sql, boolean isExplain) {
        executeQueryInternal(sql, isExplain, false);
    }

    private void executeQueryInternal(String sql, boolean isExplain, boolean isDryRun) {
        if (sql == null || sql.trim().isEmpty()) return;
        saveEditorDraft();

        // 1. Named Parameter Detection (:param or ${param})
        List<String> params = SqlQueryAnalyzer.extractNamedParameters(sql);
        if (!params.isEmpty()) {
            Map<String, String> boundValues = promptForQueryParameters(params);
            if (boundValues == null) {
                statusLabel.setText("Execution cancelled.");
                return;
            }
            sql = SqlQueryAnalyzer.bindParameters(sql, boundValues);
        }

        // 2. Destructive Unfiltered UPDATE / DELETE Guardrail
        if (!isExplain && !isDryRun && SqlQueryAnalyzer.isUnfilteredDestructiveDml(sql)) {
            com.dbtool.util.AppUsageTracker.recordDestructiveQueryIntercepted();
            Object[] options = {"🔍 Preview Affected Rows (Dry-Run)", "⚠️ Execute Anyway", "Cancel"};
            int choice = JOptionPane.showOptionDialog(this,
                    "⚠️ SAFETY WARNING: Unfiltered UPDATE / DELETE Detected!\n\n" +
                    "The statement below has no WHERE filter (or uses a tautology like 1=1) and will affect EVERY row in the table:\n\n" +
                    sql + "\n\nWould you like to preview the affected rows safely first?",
                    "Destructive Query Guardrail",
                    JOptionPane.YES_NO_CANCEL_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                    null,
                    options,
                    options[0]);
            if (choice == 0) {
                String previewSelect = SqlQueryAnalyzer.buildDryRunSelectSql(sql);
                executeQueryInternal(previewSelect, false, true);
                return;
            } else if (choice != 1) {
                statusLabel.setText("Destructive query cancelled.");
                return;
            }
        }

        // Auto-connect Sandbox if no database is connected
        if (!dbManager.isConnected()) {
            progressBar.setVisible(false);
            int opt = JOptionPane.showConfirmDialog(this,
                    "No database is currently connected.\n\n" +
                    "Would you like to connect to the built-in Sandbox Database?\n" +
                    "(Pre-loaded with sample Employees, Departments, Contractors, Orders, and Sales)",
                    "Connect Sandbox Database?",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
            if (opt == JOptionPane.YES_OPTION) {
                try {
                    dbManager.connectSandbox();
                    statusLabel.setText("Sandbox Database loaded.");
                    if (onSchemaModified != null) SwingUtilities.invokeLater(onSchemaModified);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "Failed to initialize sandbox: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                    return;
                }
            } else {
                return;
            }
        }

        final String finalSqlToExecute = sql;
        final int maxRowsToUse = getEffectiveMaxRows();
        statusLabel.setText(isDryRun ? "Running Dry-Run Preview..." : "Running...");
        cancellationMonitor.reset();
        setExecutingState(true);

        com.dbtool.core.concurrency.TaskCoordinator.shared().submitRunnable("SQL Editor Query", cancellationMonitor, () -> {
            try {
                long totalStart = System.currentTimeMillis();
                List<SqlRange> statements = extractStatements(finalSqlToExecute);
                if (statements.isEmpty()) {
                    statements.add(new SqlRange(0, finalSqlToExecute.length(), finalSqlToExecute.trim()));
                }

                int executedCount = 0;
                int lastRowCount = -1;
                boolean hadDdl = false;

                java.sql.Connection editorConn;
                try {
                    editorConn = resolveEditorConnection();
                } catch (Exception connEx) {
                    SwingUtilities.invokeLater(() -> {
                        statusLabel.setText("Connection error: " + connEx.getMessage());
                    });
                    return;
                }

                for (int i = 0; i < statements.size(); i++) {
                    if (cancellationMonitor.isCancelled()) {
                        break;
                    }

                    String rawStmt = statements.get(i).sql.trim();
                    if (rawStmt.isEmpty() || rawStmt.startsWith("--") || (rawStmt.startsWith("/*") && rawStmt.endsWith("*/"))) {
                        continue;
                    }

                    String queryToRun = translateCompatibilitySql(rawStmt, dbManager);
                    String kind = isDryRun ? "Dry-Run Preview" : getStatementKind(rawStmt);
                    if ("DDL".equals(kind)) hadDdl = true;
                    int stmtNum = i + 1;
                    long stmtStart = System.currentTimeMillis();

                    try {
                        if (isExplain || "Explain".equals(kind)) {
                            String explainSql = queryToRun;
                            if (!explainSql.toUpperCase().startsWith("EXPLAIN")) {
                                explainSql = "EXPLAIN " + explainSql;
                            }
                            try (java.sql.Statement s = editorConn.createStatement()) {
                                cancellationMonitor.register(s);
                                try (java.sql.ResultSet rs = s.executeQuery(explainSql)) {
                                    StringBuilder sb = new StringBuilder();
                                    while (rs.next()) sb.append(rs.getString(1)).append("\n");
                                    String plan = sb.toString();
                                    SwingUtilities.invokeLater(() -> {
                                        JTextArea ta = new JTextArea(plan);
                                        ta.setEditable(false);
                                        ta.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
                                        addResultTab("Explain " + (statements.size() > 1 ? "#" + stmtNum : ""), new JScrollPane(ta));
                                    });
                                } finally {
                                    cancellationMonitor.unregister();
                                }
                            }
                        } else {
                            try (java.sql.Statement stmt = editorConn.createStatement()) {
                                int maxRows = maxRowsToUse;
                                if (maxRows > 0) {
                                    stmt.setMaxRows(maxRows);
                                } else {
                                    stmt.setMaxRows(0);
                                }
                                cancellationMonitor.register(stmt);
                                try {
                                    boolean hasRs = stmt.execute(queryToRun);
                                    long stmtElapsed = System.currentTimeMillis() - stmtStart;

                                    if (hasRs) {
                                        try (java.sql.ResultSet rs = stmt.getResultSet()) {
                                            java.sql.ResultSetMetaData metaData = rs.getMetaData();
                                            java.util.Vector<String> columnNames = new java.util.Vector<>();
                                            int columnCount = metaData.getColumnCount();
                                            String[] columnTypes = new String[columnCount];
                                            for (int col = 1; col <= columnCount; col++) {
                                                columnNames.add(metaData.getColumnLabel(col));
                                                columnTypes[col - 1] = metaData.getColumnTypeName(col);
                                            }
                                            java.util.Vector<java.util.Vector<Object>> allRows = new java.util.Vector<>();
                                            while (rs.next()) {
                                                java.util.Vector<Object> vector = new java.util.Vector<>();
                                                for (int col = 1; col <= columnCount; col++) {
                                                    vector.add(rs.getObject(col));
                                                }
                                                allRows.add(vector);
                                            }
                                            int totalRows = allRows.size();
                                            lastRowCount = totalRows;
                                            com.dbtool.util.AppUsageTracker.recordRowsFetched(lastRowCount);
                                            
                                            // Chunked initial rendering: render first 100 rows immediately to avoid UI freeze
                                            int initialCount = Math.min(100, totalRows);
                                            java.util.Vector<java.util.Vector<Object>> initialData = new java.util.Vector<>(initialCount);
                                            for (int r = 0; r < initialCount; r++) {
                                                initialData.add(allRows.get(r));
                                            }
                                            com.dbtool.util.TypedTableModel model = new com.dbtool.util.TypedTableModel(initialData, columnNames, columnTypes);
                                            String capSuffix = (maxRows > 0 && totalRows >= maxRows)
                                                    ? " [Capped at " + java.text.NumberFormat.getInstance().format(maxRows) + " rows]"
                                                    : "";
                                            String tabTitle = (statements.size() > 1 ? kind + " #" + stmtNum : kind) + " (" + totalRows + " rows" + capSuffix + ")";
                                            final String finalTableQuery = queryToRun;
                                            SwingUtilities.invokeLater(() -> {
                                                JComponent resultContainer = buildInteractiveResultTab(model, allRows, finalTableQuery, stmtElapsed);
                                                addResultTab(tabTitle, resultContainer);
                                            });
                                        }
                                    } else {
                                        int affected = stmt.getUpdateCount();
                                        lastRowCount = affected;
                                        if (affected > 0) {
                                            com.dbtool.util.AppUsageTracker.recordRowsMutated(affected);
                                        }
                                        String tabTitle = (statements.size() > 1 ? kind + " #" + stmtNum : kind + " Result");
                                        String msg = ("DDL".equals(kind) || "DCL".equals(kind) || "TCL".equals(kind))
                                                ? kind + " statement executed successfully." + (affected > 0 ? " (" + affected + " rows)" : "") + " [" + stmtElapsed + "ms]"
                                                : (affected >= 0 ? affected + " row(s) affected. [" + stmtElapsed + "ms]" : kind + " executed successfully. [" + stmtElapsed + "ms]");
                                        SwingUtilities.invokeLater(() -> {
                                            addResultTab(tabTitle, createTextTab(msg));
                                        });
                                    }
                                } finally {
                                    cancellationMonitor.unregister();
                                }
                            }
                        }
                        executedCount++;
                        long elapsed = System.currentTimeMillis() - stmtStart;
                        com.dbtool.util.QueryLogger.log(rawStmt, elapsed, true);
                        com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                                new com.dbtool.core.events.QueryExecutedEvent(rawStmt, elapsed, lastRowCount, true, null));
                    } catch (Exception ex) {
                        long elapsed = System.currentTimeMillis() - stmtStart;
                        com.dbtool.util.QueryLogger.log(rawStmt, elapsed, false);
                        com.dbtool.core.events.WorkspaceEventBus.shared().publish(
                                new com.dbtool.core.events.QueryExecutedEvent(rawStmt, elapsed, 0, false, ex.getMessage()));
                        final String errStmt = rawStmt;
                        SwingUtilities.invokeLater(() -> {
                            addResultTab("Error " + (statements.size() > 1 ? "#" + stmtNum : ""),
                                    createTextTab("Statement:\n" + errStmt + "\n\nError:\n" + ex.getMessage()));
                        });
                    }
                }

                if (hadDdl) {
                    dbManager.clearCache();
                    if (onSchemaModified != null) {
                        SwingUtilities.invokeLater(onSchemaModified);
                    }
                }

                long totalElapsed = System.currentTimeMillis() - totalStart;
                final int finalExecuted = executedCount;
                final int finalLastRows = lastRowCount;
                QueryHistory.addWithMetadata(finalSqlToExecute, totalElapsed, lastRowCount);
                SwingUtilities.invokeLater(() -> {
                    if (cancellationMonitor.isCancelled()) {
                        statusLabel.setText("Query execution cancelled. [" + totalElapsed + "ms]");
                    } else {
                        int configuredMax = getEffectiveMaxRows();
                        String capNote = (configuredMax > 0 && finalLastRows >= configuredMax)
                                ? " (Capped at " + java.text.NumberFormat.getInstance().format(configuredMax) + " rows)"
                                : "";
                        statusLabel.setText("Executed " + finalExecuted + " statement(s) in " + totalElapsed + "ms" + capNote);
                    }
                    refreshHistory();
                });
            } finally {
                setExecutingState(false);
            }
        });
    }

    private void setExecutingState(boolean running) {
        SwingUtilities.invokeLater(() -> {
            progressBar.setVisible(running);
            if (cancelBtn != null) {
                cancelBtn.setVisible(running);
                cancelBtn.setEnabled(running);
            }
            if (runBtn != null) runBtn.setEnabled(!running);
            if (runAllBtn != null) runAllBtn.setEnabled(!running);
            if (explainBtn != null) explainBtn.setEnabled(!running);
            if (maxRowsDropdown != null) maxRowsDropdown.setEnabled(!running);
        });
    }

    private synchronized java.sql.Connection resolveEditorConnection() throws java.sql.SQLException {
        if (pinnedConnection == null || pinnedConnection.isClosed() || !isConnectionHealthy(pinnedConnection)) {
            closePinnedConnectionQuietly();
            pinnedConnection = dbManager.openPinnedSession();
        }
        return pinnedConnection;
    }

    private static boolean isConnectionHealthy(java.sql.Connection c) {
        if (c == null) return false;
        try {
            return c.isValid(2);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private synchronized void closePinnedConnectionQuietly() {
        if (pinnedConnection != null) {
            try {
                if (!pinnedConnection.isClosed()) {
                    pinnedConnection.close();
                }
            } catch (Exception ignored) {}
            pinnedConnection = null;
        }
    }

    /**
     * Builds an interactive query result panel featuring:
     * 1. Instant client-side regex row filter bar
     * 2. Sortable JTable with row numbers & column type tooltips
     * 3. Live Selection Statistics footer (Selected Rows, Cells, Nulls, Numeric Count, Sum, Avg, Min, Max)
     */
    JComponent buildInteractiveResultTab(com.dbtool.util.TypedTableModel model, java.util.Vector<java.util.Vector<Object>> allRows, String querySql, long elapsedMs) {
        JPanel container = new JPanel(new BorderLayout(0, 2));

        JTable table = new JTable(model);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.setCellSelectionEnabled(true);
        com.dbtool.ui.components.SmartTableCellRenderer.install(table, null, null);
        com.dbtool.ui.components.SmartTableColumnAdjuster.adjustColumnWidths(table);
        TableRowSorter<TableModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);

        com.dbtool.util.TableTooltipUtil.attachHeaderTooltips(table);
        attachResultTableContextMenu(table, querySql);

        final int totalCount = allRows != null ? allRows.size() : model.getRowCount();

        // Top client-side filter bar
        JPanel filterBar = new JPanel(new BorderLayout(6, 0));
        filterBar.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        JLabel filterLbl = new JLabel("🔍 Filter Results:");
        JTextField filterField = new JTextField();
        filterField.setToolTipText("Filter returned rows instantly (case-insensitive substring or regex)");
        
        String initialCountText = totalCount > model.getRowCount()
                ? " Showing " + model.getRowCount() + " of " + totalCount + " rows [" + elapsedMs + "ms] "
                : " " + totalCount + " rows [" + elapsedMs + "ms] ";
        JLabel matchCountLbl = new JLabel(initialCountText);

        JButton loadAllBtn = null;
        if (allRows != null && totalCount > model.getRowCount()) {
            loadAllBtn = new JButton("⚡ Load All (" + totalCount + ")");
            loadAllBtn.setFont(loadAllBtn.getFont().deriveFont(Font.PLAIN, 11f));
            loadAllBtn.setMargin(new Insets(1, 6, 1, 6));
            loadAllBtn.setToolTipText("Load all " + totalCount + " pre-fetched rows into view immediately");
            final JButton btnRef = loadAllBtn;
            loadAllBtn.addActionListener(e -> {
                int cur = model.getRowCount();
                for (int i = cur; i < allRows.size(); i++) {
                    model.addRow(allRows.get(i));
                }
                btnRef.setVisible(false);
                matchCountLbl.setText(" " + totalCount + " rows [" + elapsedMs + "ms] ");
            });
        }

        final JButton finalLoadAllBtn = loadAllBtn;
        filterField.getDocument().addDocumentListener(new DocumentListener() {
            private void applyFilter() {
                String text = filterField.getText().trim();
                if (!text.isEmpty() && allRows != null && model.getRowCount() < allRows.size()) {
                    int cur = model.getRowCount();
                    for (int i = cur; i < allRows.size(); i++) {
                        model.addRow(allRows.get(i));
                    }
                    if (finalLoadAllBtn != null) finalLoadAllBtn.setVisible(false);
                }
                if (text.isEmpty()) {
                    sorter.setRowFilter(null);
                } else {
                    try {
                        sorter.setRowFilter(RowFilter.regexFilter("(?i)" + Pattern.quote(text)));
                    } catch (Exception ignored) {
                        sorter.setRowFilter(null);
                    }
                }
                matchCountLbl.setText(" Showing " + table.getRowCount() + " / " + model.getRowCount() + " rows [" + elapsedMs + "ms] ");
            }
            @Override public void insertUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { applyFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { applyFilter(); }
        });

        filterBar.add(filterLbl, BorderLayout.WEST);
        filterBar.add(filterField, BorderLayout.CENTER);
        
        JPanel eastActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        eastActions.setOpaque(false);
        if (loadAllBtn != null) {
            eastActions.add(loadAllBtn);
        }
        eastActions.add(matchCountLbl);
        filterBar.add(eastActions, BorderLayout.EAST);

        // Center scroll pane with row numbers
        JScrollPane scrollPane = new JScrollPane(table);
        com.dbtool.util.TableRowUtilities.addRowNumbers(table, scrollPane);

        // Infinite scroll: fetch/append next 100 rows as user scrolls near bottom
        if (allRows != null && totalCount > model.getRowCount()) {
            final boolean[] loadingMore = new boolean[]{false};
            scrollPane.getVerticalScrollBar().addAdjustmentListener(e -> {
                if (loadingMore[0] || e.getValueIsAdjusting()) return;
                int currentLoaded = model.getRowCount();
                if (currentLoaded >= allRows.size()) return;

                JScrollBar bar = scrollPane.getVerticalScrollBar();
                int extent = bar.getModel().getExtent();
                int maximum = bar.getMaximum();
                int value = bar.getValue();

                if (maximum > 0 && value + extent >= maximum - 60) {
                    loadingMore[0] = true;
                    SwingUtilities.invokeLater(() -> {
                        try {
                            int start = model.getRowCount();
                            if (start < allRows.size()) {
                                int end = Math.min(start + 100, allRows.size());
                                for (int i = start; i < end; i++) {
                                    model.addRow(allRows.get(i));
                                }
                                if (model.getRowCount() >= allRows.size()) {
                                    if (finalLoadAllBtn != null) finalLoadAllBtn.setVisible(false);
                                    matchCountLbl.setText(" " + allRows.size() + " rows [" + elapsedMs + "ms] ");
                                } else {
                                    matchCountLbl.setText(" Showing " + model.getRowCount() + " of " + allRows.size() + " rows [" + elapsedMs + "ms] ");
                                }
                            }
                        } finally {
                            loadingMore[0] = false;
                        }
                    });
                }
            });
        }

        // Bottom live selection statistics footer
        JLabel statsFooter = new JLabel(" " + SqlInsertGenerator.calculateSelectionStats(table));
        statsFooter.setFont(statsFooter.getFont().deriveFont(Font.PLAIN, 11f));
        statsFooter.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));

        Runnable updateStats = () -> statsFooter.setText(" " + SqlInsertGenerator.calculateSelectionStats(table));
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) updateStats.run();
        });
        table.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) updateStats.run();
        });

        container.add(filterBar, BorderLayout.NORTH);
        container.add(scrollPane, BorderLayout.CENTER);
        container.add(statsFooter, BorderLayout.SOUTH);
        container.putClientProperty("resultTable", table);
        return container;
    }

    private void setResultsMinimized(boolean minimized) {
        if (resultTabs != null) {
            resultTabs.setVisible(!minimized);
        }
        if (toggleResultsBtn != null) {
            toggleResultsBtn.setText(minimized ? "▲ Results" : "▼ Minimize");
            toggleResultsBtn.setToolTipText(minimized ? "Show query results pane" : "Minimize query results pane");
        }
        if (vertSplit != null) {
            if (!minimized) {
                vertSplit.setDividerLocation(0.45);
            }
            vertSplit.revalidate();
            vertSplit.repaint();
        }
    }

    private void addResultTab(String title, JComponent content) {
        setResultsMinimized(false);
        if (resultTabs.getTabCount() >= 10) resultTabs.removeTabAt(0);
        int idx = resultTabs.getTabCount();
        resultTabs.addTab(title, content);
        updateResultTabButtons();
        // Add close button & context menu
        JPanel tabHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tabHeader.setOpaque(false);
        JLabel lbl = new JLabel(title + "  ");
        JButton closeBtn = new JButton("✕");
        closeBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 11));
        closeBtn.setMargin(new Insets(0, 4, 0, 4));
        closeBtn.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        closeBtn.setContentAreaFilled(false);
        closeBtn.setFocusPainted(false);
        closeBtn.setOpaque(false);
        closeBtn.setToolTipText("Close result tab");
        closeBtn.addActionListener(e -> resultTabs.remove(content));
        closeBtn.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseEntered(java.awt.event.MouseEvent e) { closeBtn.setForeground(Color.RED); }
            @Override public void mouseExited(java.awt.event.MouseEvent e) { closeBtn.setForeground(null); }
        });

        JPopupMenu tabMenu = new JPopupMenu();
        JMenuItem mClose = new JMenuItem("Close Result Tab");
        mClose.addActionListener(e -> resultTabs.remove(content));
        JMenuItem mCloseOthers = new JMenuItem("Close Other Result Tabs");
        mCloseOthers.addActionListener(e -> {
            for (int i = resultTabs.getTabCount() - 1; i >= 0; i--) {
                if (resultTabs.getComponentAt(i) != content) {
                    resultTabs.removeTabAt(i);
                }
            }
        });
        JMenuItem mCloseAll = new JMenuItem("Close All Result Tabs");
        mCloseAll.addActionListener(e -> {
            if (resultTabs.getTabCount() == 0) return;
            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "Are you sure you want to close all " + resultTabs.getTabCount() + " result tab(s)?",
                    "Confirm Close All",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (confirm == JOptionPane.YES_OPTION) {
                resultTabs.removeAll();
            }
        });
        tabMenu.add(mClose);
        tabMenu.add(mCloseOthers);
        tabMenu.addSeparator();
        tabMenu.add(mCloseAll);

        java.awt.event.MouseAdapter popupTrigger = new java.awt.event.MouseAdapter() {
            @Override public void mousePressed(java.awt.event.MouseEvent e) {
                if (SwingUtilities.isMiddleMouseButton(e)) {
                    resultTabs.remove(content);
                } else if (e.isPopupTrigger()) {
                    tabMenu.show(e.getComponent(), e.getX(), e.getY());
                } else if (SwingUtilities.isLeftMouseButton(e)) {
                    int tabIdx = resultTabs.indexOfComponent(content);
                    if (tabIdx >= 0) resultTabs.setSelectedIndex(tabIdx);
                }
            }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    tabMenu.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        };
        tabHeader.addMouseListener(popupTrigger);
        lbl.addMouseListener(popupTrigger);

        tabHeader.add(lbl);
        tabHeader.add(closeBtn);
        resultTabs.setTabComponentAt(idx, tabHeader);
        resultTabs.setSelectedIndex(idx);
    }

    private JScrollPane createTextTab(String text) {
        JTextArea ta = new JTextArea(text);
        ta.setEditable(false);
        return new JScrollPane(ta);
    }

    private void refreshHistory() {
        historyModel.clear();
        String kw = historySearchField != null ? historySearchField.getText() : "";
        boolean pinnedOnly = historyPinnedOnlyCheck != null && historyPinnedOnlyCheck.isSelected();
        for (String q : QueryHistory.search(kw, pinnedOnly)) {
            historyModel.addElement(q);
        }
    }

    private void closeAllScratchpads() {
        if (scratchpadTitles.isEmpty()) return;
        int confirm = JOptionPane.showConfirmDialog(
                this,
                "Are you sure you want to close all " + scratchpadTitles.size() + " open SQL tab(s)?",
                "Confirm Close All",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE
        );
        if (confirm != JOptionPane.YES_OPTION) return;
        scratchpadTitles.clear();
        scratchpadContents.clear();
        scratchpadFiles.clear();
        scratchpadDirty.clear();
        activeScratchpadIndex = -1;
        suppressScratchpadSync = true;
        try {
            editor.setText("");
        } finally {
            suppressScratchpadSync = false;
        }
        rebuildScratchpadTabBar();
    }

    /**
     * Resolves the default SQL scripts folder (prefers OneDrive/Documents/SchemaSync SQL if present).
     */
    public static File getDefaultSqlScriptsDirectory() {
        String userHome = System.getProperty("user.home");
        File oneDriveDocs = new File(userHome, "OneDrive" + File.separator + "Documents");
        File baseDocs = oneDriveDocs.isDirectory()
                ? oneDriveDocs
                : new File(userHome, "Documents");
        File sqlDir = new File(baseDocs, "SchemaSync SQL");
        if (!sqlDir.exists()) {
            sqlDir.mkdirs();
        }
        return sqlDir;
    }

    public void openSqlFileWithDialog() {
        Window owner = SwingUtilities.getWindowAncestor(this);
        Frame parentFrame = owner instanceof Frame ? (Frame) owner : null;
        FileDialog fd = new FileDialog(parentFrame, "Open SQL File", FileDialog.LOAD);
        File defaultDir = getDefaultSqlScriptsDirectory();
        if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadFiles.size()
                && scratchpadFiles.get(activeScratchpadIndex) != null
                && scratchpadFiles.get(activeScratchpadIndex).getParentFile() != null) {
            defaultDir = scratchpadFiles.get(activeScratchpadIndex).getParentFile();
        }
        fd.setDirectory(defaultDir.getAbsolutePath());
        fd.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".sql") || name.toLowerCase().endsWith(".txt"));
        fd.setVisible(true);
        if (fd.getFile() == null) return;
        File selected = new File(fd.getDirectory(), fd.getFile());
        openSqlFileAsTab(selected);
    }

    public void openSqlFileAsTab(File file) {
        if (file == null || !file.isFile()) return;
        try {
            String canonical = file.getCanonicalPath();
            for (int i = 0; i < scratchpadFiles.size(); i++) {
                File existing = scratchpadFiles.get(i);
                if (existing != null && existing.getCanonicalPath().equals(canonical)) {
                    switchToScratchpad(i);
                    statusLabel.setText("Focused open tab: " + file.getName());
                    return;
                }
            }
            if (file.length() > 10L * 1024L * 1024L) {
                int confirm = JOptionPane.showConfirmDialog(
                        this,
                        String.format("File '%s' is %.1f MB. Loading large SQL files into the editor may take a moment. Continue?",
                                file.getName(), file.length() / (1024.0 * 1024.0)),
                        "Large SQL File",
                        JOptionPane.YES_NO_OPTION,
                        JOptionPane.WARNING_MESSAGE
                );
                if (confirm != JOptionPane.YES_OPTION) return;
            }
            String content = new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadContents.size()) {
                scratchpadContents.set(activeScratchpadIndex, editor.getText());
            }
            scratchpadTitles.add(file.getName());
            scratchpadContents.add(content);
            scratchpadFiles.add(file);
            scratchpadDirty.add(false);
            activeScratchpadIndex = scratchpadTitles.size() - 1;
            suppressScratchpadSync = true;
            try {
                editor.setText(content);
                editor.setCaretPosition(0);
            } finally {
                suppressScratchpadSync = false;
            }
            rebuildScratchpadTabBar();
            editor.requestFocusInWindow();
            recordRecentSqlFile(file);
            statusLabel.setText("Opened: " + file.getAbsolutePath());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to open SQL file: " + ex.getMessage(), "Open Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public boolean saveActiveTabWithDialog(boolean forceSaveAs) {
        if (activeScratchpadIndex < 0 || activeScratchpadIndex >= scratchpadTitles.size()) {
            statusLabel.setText("No open SQL tab to save.");
            return false;
        }
        File linked = activeScratchpadIndex < scratchpadFiles.size() ? scratchpadFiles.get(activeScratchpadIndex) : null;
        if (!forceSaveAs && linked != null) {
            return saveActiveTabToFile(linked);
        }
        Window owner = SwingUtilities.getWindowAncestor(this);
        Frame parentFrame = owner instanceof Frame ? (Frame) owner : null;
        FileDialog fd = new FileDialog(parentFrame, "Save SQL File", FileDialog.SAVE);
        File defaultDir = (linked != null && linked.getParentFile() != null)
                ? linked.getParentFile()
                : getDefaultSqlScriptsDirectory();
        fd.setDirectory(defaultDir.getAbsolutePath());
        String baseName = linked != null ? linked.getName() : scratchpadTitles.get(activeScratchpadIndex).replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!baseName.toLowerCase().endsWith(".sql")) {
            baseName += ".sql";
        }
        fd.setFile(baseName);
        fd.setVisible(true);
        if (fd.getFile() == null) return false;
        String chosenName = fd.getFile();
        if (!chosenName.contains(".")) {
            chosenName += ".sql";
        }
        return saveActiveTabToFile(new File(fd.getDirectory(), chosenName));
    }

    public boolean saveActiveTabToFile(File targetFile) {
        if (targetFile == null || activeScratchpadIndex < 0 || activeScratchpadIndex >= scratchpadTitles.size()) {
            return false;
        }
        try {
            if (targetFile.getParentFile() != null && !targetFile.getParentFile().exists()) {
                targetFile.getParentFile().mkdirs();
            }
            String text = editor.getText();
            java.nio.file.Files.write(targetFile.toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            scratchpadContents.set(activeScratchpadIndex, text);
            while (scratchpadFiles.size() <= activeScratchpadIndex) scratchpadFiles.add(null);
            while (scratchpadDirty.size() <= activeScratchpadIndex) scratchpadDirty.add(false);
            scratchpadFiles.set(activeScratchpadIndex, targetFile);
            scratchpadTitles.set(activeScratchpadIndex, targetFile.getName());
            scratchpadDirty.set(activeScratchpadIndex, false);
            rebuildScratchpadTabBar();
            recordRecentSqlFile(targetFile);
            statusLabel.setText("Saved: " + targetFile.getAbsolutePath());
            return true;
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to save SQL file: " + ex.getMessage(), "Save Error", JOptionPane.ERROR_MESSAGE);
            return false;
        }
    }

    private void installSqlFileDragAndDrop(Component target) {
        if (target == null) return;
        new java.awt.dnd.DropTarget(target, java.awt.dnd.DnDConstants.ACTION_COPY, new java.awt.dnd.DropTargetAdapter() {
            @Override
            @SuppressWarnings("unchecked")
            public void drop(java.awt.dnd.DropTargetDropEvent dtde) {
                try {
                    if (!dtde.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                        dtde.rejectDrop();
                        return;
                    }
                    dtde.acceptDrop(java.awt.dnd.DnDConstants.ACTION_COPY);
                    List<File> dropped = (List<File>) dtde.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                    boolean handled = false;
                    if (dropped != null) {
                        for (File f : dropped) {
                            if (f != null && f.isFile()) {
                                String n = f.getName().toLowerCase();
                                if (n.endsWith(".sql") || n.endsWith(".txt")) {
                                    openSqlFileAsTab(f);
                                    handled = true;
                                }
                            }
                        }
                    }
                    dtde.dropComplete(handled);
                } catch (Exception ex) {
                    dtde.dropComplete(false);
                }
            }
        }, true);
    }

    public static List<File> getRecentSqlFiles() {
        List<File> result = new ArrayList<>();
        try {
            File store = FileUtil.getSaveFile("recent_sql_files.txt");
            if (store.isFile()) {
                List<String> lines = java.nio.file.Files.readAllLines(store.toPath(), java.nio.charset.StandardCharsets.UTF_8);
                for (String line : lines) {
                    if (line != null && !line.trim().isEmpty()) {
                        File f = new File(line.trim());
                        if (f.isFile() && !result.contains(f)) {
                            result.add(f);
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    public static void recordRecentSqlFile(File file) {
        if (file == null || !file.isFile()) return;
        try {
            String canonical = file.getCanonicalPath();
            List<String> updated = new ArrayList<>();
            updated.add(canonical);
            for (File existing : getRecentSqlFiles()) {
                String ec = existing.getCanonicalPath();
                if (!ec.equals(canonical)) {
                    updated.add(ec);
                }
                if (updated.size() >= 15) break;
            }
            File store = FileUtil.getSaveFile("recent_sql_files.txt");
            java.nio.file.Files.write(store.toPath(), updated, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    private void showRecentSqlFilesPopup(Component invoker) {
        JPopupMenu menu = new JPopupMenu();
        List<File> recents = getRecentSqlFiles();
        if (recents.isEmpty()) {
            JMenuItem empty = new JMenuItem("(No recent .sql files yet)");
            empty.setEnabled(false);
            menu.add(empty);
        } else {
            for (File f : recents) {
                String parent = f.getParentFile() != null ? f.getParentFile().getName() : "";
                JMenuItem item = new JMenuItem(f.getName() + (parent.isEmpty() ? "" : "  (" + parent + ")"));
                item.setToolTipText(f.getAbsolutePath());
                item.addActionListener(e -> openSqlFileAsTab(f));
                menu.add(item);
            }
            menu.addSeparator();
            JMenuItem clearItem = new JMenuItem("Clear Recent List");
            clearItem.addActionListener(e -> {
                try {
                    File store = FileUtil.getSaveFile("recent_sql_files.txt");
                    if (store.exists()) store.delete();
                } catch (Exception ignored) {}
            });
            menu.add(clearItem);
        }
        menu.show(invoker, 0, invoker.getHeight());
    }

    private void updateResultTabButtons() {
        boolean hasResults = resultTabs != null && resultTabs.getTabCount() > 0;
        if (closeResultTableBtn != null) closeResultTableBtn.setEnabled(hasResults);
        if (closeAllResultTabsBtn != null) closeAllResultTabsBtn.setEnabled(hasResults);
    }

    public void setEditorText(String text) {
        if (scratchpadTitles.isEmpty()) {
            addNewScratchpad();
        }
        editor.setText(text);
        if (activeScratchpadIndex >= 0 && activeScratchpadIndex < scratchpadContents.size()) {
            scratchpadContents.set(activeScratchpadIndex, text);
        }
        saveEditorDraft();
    }

    public String getEditorText() {
        return editor != null ? editor.getText() : "";
    }

    public static synchronized void setDraftFileForTesting(File file) {
        customDraftFile = file;
    }

    public static synchronized File getDraftFile() {
        if (customDraftFile != null) return customDraftFile;
        return FileUtil.getSaveFile("sql_editor_draft.sql");
    }

    public void loadEditorDraft() {
        try {
            File draftFile = getDraftFile();
            if (draftFile.exists() && draftFile.length() > 0) {
                String content = new String(Files.readAllBytes(draftFile.toPath()), StandardCharsets.UTF_8);
                if (!content.trim().isEmpty()) {
                    editor.setText(content);
                    editor.setCaretPosition(0);
                    return;
                }
            }
        } catch (Exception ignored) {}
        editor.setText("-- Write your SQL here\nSELECT 1;");
        editor.setCaretPosition(0);
    }

    public void saveEditorDraft() {
        if (editor == null) return;
        final String text = editor.getText();
        if (customDraftFile != null) {
            try {
                Files.write(getDraftFile().toPath(), text.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
            return;
        }
        if (!draftSaveExecutor.isShutdown()) {
            draftSaveExecutor.submit(() -> {
                try {
                    File draftFile = getDraftFile();
                    Files.write(draftFile.toPath(), text.getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {}
            });
        }
    }

    private JTable getActiveResultTable() {
        Component sel = resultTabs.getSelectedComponent();
        if (sel instanceof JComponent) {
            Object prop = ((JComponent) sel).getClientProperty("resultTable");
            if (prop instanceof JTable) {
                return (JTable) prop;
            }
        }
        if (sel instanceof JScrollPane) {
            JScrollPane sp = (JScrollPane) sel;
            Component view = sp.getViewport().getView();
            if (view instanceof JTable) {
                return (JTable) view;
            }
        }
        return null;
    }

    private void insertSnippet(String snippet) {
        String current = editor.getText();
        if (current.trim().isEmpty() || current.trim().equals("-- Write your SQL here\nSELECT 1;")) {
            editor.setText(snippet);
            editor.setCaretPosition(snippet.length());
        } else {
            editor.replaceSelection(snippet);
        }
        editor.requestFocusInWindow();
    }

    public void openMasteryCheatSheet() {
        Window win = SwingUtilities.getWindowAncestor(this);
        SqlMasteryReferenceDialog dlg = new SqlMasteryReferenceDialog(win, this::insertSnippet);
        dlg.setVisible(true);
    }

    private void showSnippetsMenu(Component invoker) {
        JPopupMenu menu = new JPopupMenu();
        SqlSnippetsLibrary.populatePopupMenu(menu, this::insertSnippet, this::openMasteryCheatSheet);
        menu.show(invoker, 0, invoker.getHeight());
    }

    private void attachResultTableContextMenu(JTable table, String querySql) {
        JPopupMenu popup = new JPopupMenu();
        JMenuItem autoFitItem = new JMenuItem("⚡ Auto-Fit Columns to Content");
        autoFitItem.addActionListener(e -> com.dbtool.ui.components.SmartTableColumnAdjuster.adjustColumnWidths(table));
        popup.add(autoFitItem);
        popup.addSeparator();

        JMenuItem copyCell = new JMenuItem("Copy Cell");
        copyCell.addActionListener(e -> {
            int r = table.getSelectedRow();
            int c = table.getSelectedColumn();
            if (r >= 0 && c >= 0) {
                Object val = table.getValueAt(r, c);
                if (val != null) {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(val.toString()), null);
                }
            }
        });
        popup.add(copyCell);

        JMenuItem copyColName = new JMenuItem("Copy Column Name");
        copyColName.addActionListener(e -> {
            int c = table.getSelectedColumn();
            if (c >= 0 && c < table.getColumnCount()) {
                com.dbtool.util.TableTooltipUtil.copyToClipboard(table.getColumnName(c));
            }
        });
        popup.add(copyColName);

        String detectedTable = extractTableNameFromQuery(querySql);
        if (detectedTable != null && !detectedTable.isEmpty()) {
            JMenuItem copyInsert = new JMenuItem("Copy Row as SQL INSERT");
            copyInsert.addActionListener(e -> {
                int[] rows = table.getSelectedRows();
                if (rows.length == 0) return;
                String insertSql = SqlInsertGenerator.generateInsertStatements(table, rows, detectedTable, dbManager, true);
                if (!insertSql.isEmpty()) {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(insertSql), null);
                }
            });
            popup.add(copyInsert);

            JMenuItem copyInsertWithPk = new JMenuItem("Copy Row as SQL INSERT (Include Primary Key)");
            copyInsertWithPk.addActionListener(e -> {
                int[] rows = table.getSelectedRows();
                if (rows.length == 0) return;
                String insertSql = SqlInsertGenerator.generateInsertStatements(table, rows, detectedTable, dbManager, false);
                if (!insertSql.isEmpty()) {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(insertSql), null);
                }
            });
            popup.add(copyInsertWithPk);

            JMenuItem copyUpdate = new JMenuItem("Copy Row as SQL UPDATE");
            copyUpdate.addActionListener(e -> {
                int[] rows = table.getSelectedRows();
                if (rows.length == 0) return;
                String updateSql = SqlInsertGenerator.generateUpdateStatements(table, rows, detectedTable, dbManager);
                if (!updateSql.isEmpty()) {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(updateSql), null);
                }
            });
            popup.add(copyUpdate);

            JMenuItem copyDelete = new JMenuItem("Copy Row as SQL DELETE");
            copyDelete.addActionListener(e -> {
                int[] rows = table.getSelectedRows();
                if (rows.length == 0) return;
                String deleteSql = SqlInsertGenerator.generateDeleteStatements(table, rows, detectedTable, dbManager);
                if (!deleteSql.isEmpty()) {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(deleteSql), null);
                }
            });
            popup.add(copyDelete);
        }

        JMenuItem copyJson = new JMenuItem("Copy Selected as JSON Array");
        copyJson.addActionListener(e -> {
            int[] rows = table.getSelectedRows();
            if (rows.length == 0) return;
            String json = SqlInsertGenerator.generateJsonArray(table, rows);
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new java.awt.datatransfer.StringSelection(json), null);
        });
        popup.add(copyJson);

        JMenuItem copyMarkdown = new JMenuItem("Copy Selected as Markdown Table");
        copyMarkdown.addActionListener(e -> {
            int[] rows = table.getSelectedRows();
            if (rows.length == 0) return;
            String md = SqlInsertGenerator.generateMarkdownTable(table, rows);
            if (!md.isEmpty()) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(md), null);
            }
        });
        popup.add(copyMarkdown);

        JMenuItem exportCsv = new JMenuItem("Export Selected to CSV");
        exportCsv.addActionListener(e -> {
            int[] rows = table.getSelectedRows();
            if (rows.length == 0) return;
            StringBuilder sb = new StringBuilder();
            for (int c = 0; c < table.getColumnCount(); c++) {
                sb.append("\"").append(table.getColumnName(c)).append("\"").append(c < table.getColumnCount() - 1 ? "," : "");
            }
            sb.append("\n");
            for (int row : rows) {
                for (int c = 0; c < table.getColumnCount(); c++) {
                    Object val = table.getValueAt(row, c);
                    String s = val == null ? "" : val.toString().replace("\"", "\"\"");
                    sb.append("\"").append(s).append("\"").append(c < table.getColumnCount() - 1 ? "," : "");
                }
                sb.append("\n");
            }
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                new java.awt.datatransfer.StringSelection(sb.toString()), null);
        });
        popup.add(exportCsv);

        table.setComponentPopupMenu(popup);
    }

    private static String extractTableNameFromQuery(String sql) {
        if (sql == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)\\bFROM\\s+([a-zA-Z0-9_.\"]+)").matcher(sql);
        if (m.find()) {
            String t = m.group(1).trim().replace("\"", "");
            if (!t.isEmpty() && !t.equalsIgnoreCase("SELECT")) {
                return t;
            }
        }
        return null;
    }
}
