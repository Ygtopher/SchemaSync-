package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.ui.components.EditorFindBar;
import com.dbtool.util.ThemeManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.*;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Enterprise Schema Dependencies Viewer & Interactive Routine Editor.
 *
 * Provides:
 * - Full visual hierarchy of Tables, Views, Stored Functions, Stored Procedures, and Triggers.
 * - Deep dependency tracking: incoming/outgoing FKs, views querying tables, functions/procedures
 *   referencing tables, and trigger affiliations.
 * - Real-time responsive split view with embedded syntax-highlighted editor (RSyntaxTextArea).
 * - Direct Save & Apply DDL execution engine against the live database connection (Ctrl+S).
 * - Detachable Pop-out Editor dialog for complex multi-line stored functions and procedures.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class DependencyGraphPanel extends JPanel {

    private final DatabaseManager dbManager;
    private final JTree tree;
    private final DefaultTreeModel treeModel;
    private final DefaultMutableTreeNode rootNode;
    private final JLabel statusLabel;
    private final JTextField searchField;

    // Split Pane & Editor Components
    private JSplitPane splitPane;
    private RSyntaxTextArea editorArea;
    private RTextScrollPane editorScrollPane;
    private EditorFindBar findBar;
    private JLabel editorTitleLabel;
    private JLabel editorTypeBadge;
    private JButton saveBtn;
    private JButton refreshDefBtn;
    private JButton revertBtn;
    private JButton findBtn;
    private JButton copyBtn;
    private JButton popoutBtn;
    private JLabel editorStatusBanner;
    private JPanel editorPlaceholder;
    private JPanel editorContentPanel;

    // Cache of extracted database objects and definitions
    private final List<String> allTables = new ArrayList<>();
    private final List<String> allViews = new ArrayList<>();
    private final List<String> allFunctions = new ArrayList<>();
    private final List<String> allProcedures = new ArrayList<>();
    private final List<String> allTriggers = new ArrayList<>();

    private final Map<String, List<String>> tableImportedFks = new HashMap<>(); // Table -> List of "col -> ParentTable"
    private final Map<String, List<String>> tableExportedFks = new HashMap<>(); // Table -> List of "ChildTable(col)"
    private final Map<String, List<String>> viewDependencies = new HashMap<>(); // View -> List of Tables it uses
    private final Map<String, List<String>> tableUsedByViews = new HashMap<>(); // Table -> List of Views that use it
    private final Map<String, List<String>> functionDependencies = new HashMap<>(); // Function -> List of Tables it uses
    private final Map<String, List<String>> tableUsedByFunctions = new HashMap<>(); // Table -> List of Functions that use it
    private final Map<String, List<String>> procedureDependencies = new HashMap<>(); // Procedure -> List of Tables it uses
    private final Map<String, List<String>> tableUsedByProcedures = new HashMap<>(); // Table -> List of Procedures that use it
    private final Map<String, List<String>> triggerDependencies = new HashMap<>(); // Trigger -> Table it is on
    private final Map<String, List<String>> tableTriggers = new HashMap<>();
    private final Map<String, String> objectDefinitions = new HashMap<>(); // Object Key -> DDL string

    // Currently active editing state
    private String currentSelectedKey = null;
    private String currentOriginalDefinition = null;

    public DependencyGraphPanel(DatabaseManager dbManager) {
        this.dbManager = dbManager;
        setLayout(new BorderLayout());

        // Top Toolbar
        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setLayout(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 6, 4));

        JButton refreshBtn = new JButton("🔄 Load Dependencies");
        refreshBtn.setFont(refreshBtn.getFont().deriveFont(Font.BOLD, 12f));
        refreshBtn.setToolTipText("Scan database schema, relationships, views, stored functions, procedures, and triggers");
        refreshBtn.addActionListener(e -> loadData());

        searchField = new JTextField(18);
        searchField.putClientProperty("JTextField.placeholderText", "Filter objects...");
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            public void insertUpdate(DocumentEvent e) { buildTreeFromCache(searchField.getText()); }
            public void removeUpdate(DocumentEvent e) { buildTreeFromCache(searchField.getText()); }
            public void changedUpdate(DocumentEvent e) { buildTreeFromCache(searchField.getText()); }
        });

        statusLabel = new JLabel(" Ready. Click 'Load Dependencies' to scan schema.");
        statusLabel.setForeground(ThemeManager.getMutedTextColor());

        toolbar.add(refreshBtn);
        toolbar.addSeparator();
        toolbar.add(new JLabel(" 🔍 Filter Objects: "));
        toolbar.add(searchField);
        toolbar.addSeparator();
        toolbar.add(statusLabel);
        add(toolbar, BorderLayout.NORTH);

        // Dependency Tree
        rootNode = new DefaultMutableTreeNode("Database Objects");
        treeModel = new DefaultTreeModel(rootNode);
        tree = new JTree(treeModel);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        tree.setShowsRootHandles(true);
        tree.setRootVisible(true);

        // Selection Listener: auto-load object into editor on the right
        tree.addTreeSelectionListener(e -> {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
            if (node != null) {
                loadObjectIntoEditor(node.toString());
            }
        });

        // Double-click Listener: open pop-out modal editor
        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent me) {
                if (me.getClickCount() == 2) {
                    DefaultMutableTreeNode node = (DefaultMutableTreeNode) tree.getLastSelectedPathComponent();
                    if (node != null) {
                        String nodeStr = node.toString();
                        String resolvedKey = resolveDefinitionKey(nodeStr);
                        if (resolvedKey != null && objectDefinitions.containsKey(resolvedKey)) {
                            showEditDefinitionDialog(resolvedKey, objectDefinitions.get(resolvedKey));
                        }
                    }
                }
            }
        });

        JScrollPane treeScrollPane = new JScrollPane(tree);
        treeScrollPane.setPreferredSize(new Dimension(360, 400));
        treeScrollPane.setMinimumSize(new Dimension(240, 200));

        // Right-Side Editor & Inspector Panel
        JPanel editorContainer = buildEditorPanel();

        // Responsive Horizontal Split Pane
        splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, treeScrollPane, editorContainer);
        splitPane.setDividerLocation(360);
        splitPane.setResizeWeight(0.32);
        splitPane.setContinuousLayout(true);
        add(splitPane, BorderLayout.CENTER);

        // Global Ctrl+F shortcut across the entire Schema Dependencies tab:
        // opens inline editor search when an object is selected, otherwise focuses the tree filter.
        KeyStroke ctrlF = KeyStroke.getKeyStroke(KeyEvent.VK_F, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ctrlF, "openSmartFind");
        getActionMap().put("openSmartFind", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                openEditorFind();
            }
        });
    }

    /**
     * Constructs the interactive editor panel on the right side of the split pane.
     */
    private JPanel buildEditorPanel() {
        JPanel rightPanel = new JPanel(new CardLayout());

        // Card 1: Empty state placeholder
        editorPlaceholder = new JPanel(new GridBagLayout());
        editorPlaceholder.setBorder(new EmptyBorder(24, 24, 24, 24));
        JLabel placeholderLabel = new JLabel("<html><div style='text-align: center; color: #888; font-size: 13px;'>"
                + "<p style='font-size: 28px; margin-bottom: 8px;'>ƒ(x)</p>"
                + "<b>Select a Stored Function, Procedure, View, or Table</b><br>"
                + "<span style='font-size: 11px;'>View dependencies on the left and inspect or edit SQL definitions here.<br>"
                + "Use <b>Ctrl+S</b> or <b>Save & Apply</b> to execute changes directly against your database.</span>"
                + "</div></html>");
        editorPlaceholder.add(placeholderLabel);

        // Card 2: Interactive Editor Content
        editorContentPanel = new JPanel(new BorderLayout(0, 4));
        editorContentPanel.setBorder(new EmptyBorder(6, 8, 6, 8));

        // Editor Header Toolbar
        JPanel headerBar = new JPanel(new BorderLayout(8, 0));
        headerBar.setBorder(new EmptyBorder(4, 4, 6, 4));

        JPanel titlePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        editorTitleLabel = new JLabel("Object Definition");
        editorTitleLabel.setFont(editorTitleLabel.getFont().deriveFont(Font.BOLD, 14f));

        editorTypeBadge = new JLabel(" Stored Routine ");
        editorTypeBadge.setOpaque(true);
        editorTypeBadge.setBackground(new Color(30, 58, 138));
        editorTypeBadge.setForeground(new Color(191, 219, 254));
        editorTypeBadge.setFont(editorTypeBadge.getFont().deriveFont(Font.BOLD, 11f));
        editorTypeBadge.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(59, 130, 246), 1),
                new EmptyBorder(2, 6, 2, 6)
        ));

        titlePanel.add(editorTitleLabel);
        titlePanel.add(editorTypeBadge);
        headerBar.add(titlePanel, BorderLayout.WEST);

        // Action Buttons: Save & Apply, Refresh, Revert, Find, Copy, Pop-out
        JPanel actionPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));

        saveBtn = new JButton("💾 Save & Apply");
        saveBtn.setFont(saveBtn.getFont().deriveFont(Font.BOLD, 12f));
        saveBtn.setBackground(new Color(16, 185, 129));
        saveBtn.setForeground(Color.WHITE);
        saveBtn.setToolTipText("Execute CREATE OR REPLACE / DDL against the live database connection (Ctrl+S)");
        saveBtn.addActionListener(e -> saveCurrentDefinition());

        refreshDefBtn = new JButton("⟳ Refresh");
        refreshDefBtn.setToolTipText("Reload latest definition of this open object directly from the database (F5)");
        refreshDefBtn.addActionListener(e -> refreshCurrentDefinition());

        revertBtn = new JButton("↩ Revert");
        revertBtn.setToolTipText("Revert unsaved local edits back to the loaded definition");
        revertBtn.addActionListener(e -> revertCurrentDefinition());

        findBtn = new JButton("🔍 Find");
        findBtn.setToolTipText("Search inside the selected definition (Ctrl+F)");
        findBtn.addActionListener(e -> openEditorFind());

        copyBtn = new JButton("📋 Copy");
        copyBtn.setToolTipText("Copy DDL script to system clipboard");
        copyBtn.addActionListener(e -> copyCurrentDefinition());

        popoutBtn = new JButton("⛶ Pop-out");
        popoutBtn.setToolTipText("Open full-sized detached editor dialog");
        popoutBtn.addActionListener(e -> {
            if (currentSelectedKey != null && editorArea != null) {
                showEditDefinitionDialog(currentSelectedKey, editorArea.getText());
            }
        });

        actionPanel.add(saveBtn);
        actionPanel.add(refreshDefBtn);
        actionPanel.add(revertBtn);
        actionPanel.add(findBtn);
        actionPanel.add(copyBtn);
        actionPanel.add(popoutBtn);
        headerBar.add(actionPanel, BorderLayout.EAST);

        editorContentPanel.add(headerBar, BorderLayout.NORTH);

        // Syntax-Highlighted RSyntaxTextArea
        editorArea = new RSyntaxTextArea(20, 60);
        editorArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        editorArea.setCodeFoldingEnabled(true);
        editorArea.setAntiAliasingEnabled(true);
        editorArea.setHighlightCurrentLine(true);
        editorArea.setTabSize(4);
        editorArea.setEditable(true);

        // Register Ctrl+S and F5 Keyboard Shortcuts inside the editor
        KeyStroke ctrlS = KeyStroke.getKeyStroke(KeyEvent.VK_S, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        editorArea.getInputMap().put(ctrlS, "saveDefinition");
        editorArea.getActionMap().put("saveDefinition", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (saveBtn.isEnabled()) {
                    saveCurrentDefinition();
                }
            }
        });

        KeyStroke f5 = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
        editorContentPanel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(f5, "refreshOpenDefinition");
        editorContentPanel.getActionMap().put("refreshOpenDefinition", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (refreshDefBtn.isEnabled()) {
                    refreshCurrentDefinition();
                }
            }
        });

        // Inline Ctrl+F Find Bar docked directly above the editor
        findBar = new EditorFindBar(editorArea);
        findBar.installShortcuts(editorContentPanel);

        editorScrollPane = new RTextScrollPane(editorArea);
        editorScrollPane.setLineNumbersEnabled(true);
        editorScrollPane.setFoldIndicatorEnabled(true);

        JPanel editorCenterWrapper = new JPanel(new BorderLayout());
        editorCenterWrapper.add(findBar, BorderLayout.NORTH);
        editorCenterWrapper.add(editorScrollPane, BorderLayout.CENTER);
        editorContentPanel.add(editorCenterWrapper, BorderLayout.CENTER);

        // Status Feedback Banner
        editorStatusBanner = new JLabel("💡 Tip: Ctrl+F to search, F5 / 'Refresh' to reload from DB, Ctrl+S / 'Save & Apply' to execute DDL.");
        editorStatusBanner.setFont(editorStatusBanner.getFont().deriveFont(Font.PLAIN, 11f));
        editorStatusBanner.setForeground(ThemeManager.getMutedTextColor());
        editorStatusBanner.setBorder(new EmptyBorder(4, 6, 2, 6));
        editorContentPanel.add(editorStatusBanner, BorderLayout.SOUTH);

        rightPanel.add(editorPlaceholder, "PLACEHOLDER");
        rightPanel.add(editorContentPanel, "EDITOR");

        return rightPanel;
    }

    /**
     * Resolves a clicked tree string (e.g. "Function: calculate_tax", "Table: orders")
     * into a canonical objectDefinitions map key.
     */
    public String resolveDefinitionKey(String nodeText) {
        if (nodeText == null || nodeText.trim().isEmpty()) return null;
        String clean = nodeText.trim();

        if (objectDefinitions.containsKey(clean)) {
            return clean;
        }

        // Try prefixes if raw name was clicked
        if (objectDefinitions.containsKey("Function: " + clean)) return "Function: " + clean;
        if (objectDefinitions.containsKey("Procedure: " + clean)) return "Procedure: " + clean;
        if (objectDefinitions.containsKey("View: " + clean)) return "View: " + clean;
        if (objectDefinitions.containsKey("Trigger: " + clean)) return "Trigger: " + clean;
        if (objectDefinitions.containsKey("Table: " + clean)) return "Table: " + clean;

        // Strip prefix if child label contains "Function: xyz"
        for (String key : objectDefinitions.keySet()) {
            if (key.equalsIgnoreCase(clean) || key.endsWith(": " + clean)) {
                return key;
            }
        }
        return null;
    }

    /**
     * Loads the target object's definition into the interactive editor pane.
     */
    public void loadObjectIntoEditor(String nodeText) {
        String key = resolveDefinitionKey(nodeText);
        CardLayout cl = (CardLayout) ((JPanel) splitPane.getRightComponent()).getLayout();

        if (key == null || !objectDefinitions.containsKey(key)) {
            cl.show((JPanel) splitPane.getRightComponent(), "PLACEHOLDER");
            currentSelectedKey = null;
            currentOriginalDefinition = null;
            return;
        }

        currentSelectedKey = key;
        currentOriginalDefinition = objectDefinitions.get(key);

        editorTitleLabel.setText(key);
        editorArea.setText(currentOriginalDefinition);
        editorArea.setCaretPosition(0);

        // Configure Badge & Editable state depending on object type
        if (key.startsWith("Function:")) {
            editorTypeBadge.setText(" ƒ(x) Stored Function ");
            editorTypeBadge.setBackground(new Color(14, 116, 144));
            editorTypeBadge.setForeground(new Color(207, 250, 254));
            editorArea.setEditable(true);
            saveBtn.setEnabled(true);
        } else if (key.startsWith("Procedure:")) {
            editorTypeBadge.setText(" ⚙ Stored Procedure ");
            editorTypeBadge.setBackground(new Color(88, 28, 135));
            editorTypeBadge.setForeground(new Color(243, 232, 255));
            editorArea.setEditable(true);
            saveBtn.setEnabled(true);
        } else if (key.startsWith("View:")) {
            editorTypeBadge.setText(" 👁 Database View ");
            editorTypeBadge.setBackground(new Color(6, 95, 70));
            editorTypeBadge.setForeground(new Color(209, 250, 229));
            editorArea.setEditable(true);
            saveBtn.setEnabled(true);
        } else if (key.startsWith("Trigger:")) {
            editorTypeBadge.setText(" ⚡ Table Trigger ");
            editorTypeBadge.setBackground(new Color(154, 52, 18));
            editorTypeBadge.setForeground(new Color(254, 215, 170));
            editorArea.setEditable(true);
            saveBtn.setEnabled(true);
        } else if (key.startsWith("Table:")) {
            editorTypeBadge.setText(" ⊞ Table Schema (DDL) ");
            editorTypeBadge.setBackground(new Color(30, 41, 59));
            editorTypeBadge.setForeground(new Color(226, 232, 240));
            editorArea.setEditable(false);
            saveBtn.setEnabled(false);
        }

        editorStatusBanner.setText("💡 Tip: Ctrl+F to search, F5 / 'Refresh' to reload from DB, Ctrl+S / 'Save & Apply' to execute DDL.");
        editorStatusBanner.setForeground(ThemeManager.getMutedTextColor());

        cl.show((JPanel) splitPane.getRightComponent(), "EDITOR");
        if (findBar != null) {
            findBar.refreshIfOpen();
        }
    }

    /**
     * Opens the inline Find Bar for the currently selected object's definition (Ctrl+F),
     * or focuses the top object filter field if no object is currently selected.
     */
    public void openEditorFind() {
        if (currentSelectedKey != null && findBar != null) {
            findBar.openFindBar();
        } else if (searchField != null) {
            searchField.requestFocusInWindow();
            searchField.selectAll();
        }
    }

    /**
     * Executes the edited DDL statement against the live database connection.
     */
    public void saveCurrentDefinition() {
        if (currentSelectedKey == null || editorArea == null) return;
        if (dbManager == null || dbManager.connection == null) {
            showEditorError("Not connected to a database. Connect first to apply changes.");
            return;
        }

        String editedSql = editorArea.getText().trim();
        if (editedSql.isEmpty()) {
            showEditorError("Definition SQL cannot be empty.");
            return;
        }

        saveBtn.setEnabled(false);
        editorStatusBanner.setText("⏳ Executing DDL statement against database...");
        editorStatusBanner.setForeground(new Color(234, 179, 8)); // amber

        SwingWorker<Void, Void> worker = new SwingWorker<Void, Void>() {
            private String errorMessage = null;

            @Override
            protected Void doInBackground() {
                try (Statement stmt = dbManager.connection.createStatement()) {
                    stmt.execute(editedSql);
                } catch (Exception ex) {
                    errorMessage = ex.getMessage();
                }
                return null;
            }

            @Override
            protected void done() {
                saveBtn.setEnabled(!currentSelectedKey.startsWith("Table:"));
                if (errorMessage != null) {
                    showEditorError("Compilation / Execution Failed: " + errorMessage);
                } else {
                    objectDefinitions.put(currentSelectedKey, editedSql);
                    currentOriginalDefinition = editedSql;
                    showEditorSuccess("✅ Successfully executed and updated DDL for '" + currentSelectedKey + "'!");
                    updateDynamicDependencies(currentSelectedKey, editedSql);
                }
            }
        };
        worker.execute();
    }

    private void revertCurrentDefinition() {
        if (currentOriginalDefinition != null && editorArea != null) {
            editorArea.setText(currentOriginalDefinition);
            editorArea.setCaretPosition(0);
            editorStatusBanner.setText("↩ Definition reverted to last loaded state.");
            editorStatusBanner.setForeground(ThemeManager.getMutedTextColor());
            if (findBar != null) findBar.refreshIfOpen();
        }
    }

    /**
     * Reloads only the currently open object's latest definition directly from the database
     * without re-scanning the entire schema. Prompts before discarding unsaved edits.
     */
    public void refreshCurrentDefinition() {
        refreshCurrentDefinition(false);
    }

    public void refreshCurrentDefinition(boolean skipDirtyPrompt) {
        if (currentSelectedKey == null || editorArea == null) return;
        if (dbManager == null || dbManager.connection == null) {
            showEditorError("Not connected to a database. Connect first to refresh.");
            return;
        }

        if (!skipDirtyPrompt && currentOriginalDefinition != null
                && !currentOriginalDefinition.equals(editorArea.getText())) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "You have unsaved edits in '" + currentSelectedKey + "'.\n"
                            + "Discard local changes and reload the latest version from the database?",
                    "Discard Unsaved Changes?",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );
            if (choice != JOptionPane.YES_OPTION) return;
        }

        final String targetKey = currentSelectedKey;
        final int previousCaret = editorArea.getCaretPosition();
        if (refreshDefBtn != null) refreshDefBtn.setEnabled(false);
        editorStatusBanner.setText("⏳ Reloading latest definition for '" + targetKey + "' from database...");
        editorStatusBanner.setForeground(new Color(234, 179, 8));

        SwingWorker<String, Void> worker = new SwingWorker<String, Void>() {
            private String errorMessage = null;

            @Override
            protected String doInBackground() {
                try {
                    return fetchLatestDefinitionFromDb(dbManager.connection, targetKey);
                } catch (Exception ex) {
                    errorMessage = ex.getMessage();
                    return null;
                }
            }

            @Override
            protected void done() {
                if (refreshDefBtn != null) refreshDefBtn.setEnabled(true);
                if (errorMessage != null) {
                    showEditorError("Refresh failed: " + errorMessage);
                    return;
                }
                try {
                    String freshSql = get();
                    if (freshSql == null || freshSql.trim().isEmpty()) {
                        showEditorError("Could not find '" + targetKey + "' in the database (it may have been dropped or renamed).");
                        return;
                    }
                    objectDefinitions.put(targetKey, freshSql);
                    if (targetKey.equals(currentSelectedKey)) {
                        currentOriginalDefinition = freshSql;
                        editorArea.setText(freshSql);
                        editorArea.setCaretPosition(Math.min(previousCaret, freshSql.length()));
                        if (findBar != null) findBar.refreshIfOpen();
                        showEditorSuccess("✅ Refreshed latest definition for '" + targetKey + "' from database.");
                    }
                    updateDynamicDependencies(targetKey, freshSql);
                } catch (Exception ex) {
                    showEditorError("Refresh failed: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    /**
     * Fetches the latest live DDL definition for a single database object key
     * (Function, Procedure, View, Trigger, or Table) directly from the active connection.
     */
    public String fetchLatestDefinitionFromDb(Connection conn, String objectKey) throws Exception {
        if (conn == null || objectKey == null) return null;

        if (objectKey.startsWith("Function: ") || objectKey.startsWith("Procedure: ")) {
            boolean isProc = objectKey.startsWith("Procedure: ");
            String fullName = objectKey.substring(objectKey.indexOf(": ") + 2).trim();
            String routineName = fullName;
            String argSig = null;
            int parenIdx = fullName.indexOf('(');
            if (parenIdx > 0 && fullName.endsWith(")")) {
                routineName = fullName.substring(0, parenIdx).trim();
                argSig = fullName.substring(parenIdx + 1, fullName.length() - 1).trim();
            }

            // 1. PostgreSQL pg_proc with pg_get_functiondef
            try {
                String sql = argSig != null
                        ? "SELECT pg_get_functiondef(p.oid) AS full_def, p.prosrc AS body_src " +
                          "FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace " +
                          "WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast') " +
                          "AND p.prokind IN ('f', 'p') AND p.proname = ? " +
                          "AND pg_get_function_identity_arguments(p.oid) = ? LIMIT 1"
                        : "SELECT pg_get_functiondef(p.oid) AS full_def, p.prosrc AS body_src " +
                          "FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace " +
                          "WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast') " +
                          "AND p.prokind = ? AND p.proname = ? ORDER BY p.oid LIMIT 1";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    if (argSig != null) {
                        ps.setString(1, routineName);
                        ps.setString(2, argSig);
                    } else {
                        ps.setString(1, isProc ? "p" : "f");
                        ps.setString(2, routineName);
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            String fullDef = rs.getString("full_def");
                            String bodySrc = rs.getString("body_src");
                            String raw = (fullDef != null && !fullDef.trim().isEmpty()) ? fullDef : bodySrc;
                            if (raw != null && !raw.trim().isEmpty()) {
                                return ensureTrailingSemicolon(raw);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Legacy PostgreSQL fallback (pre-PG11 without p.prokind)
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT pg_get_functiondef(p.oid) AS full_def, p.prosrc AS body_src " +
                        "FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace " +
                        "WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast') " +
                        "AND NOT p.proisagg AND p.proname = ? LIMIT 1")) {
                    ps.setString(1, routineName);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            String fullDef = rs.getString("full_def");
                            String bodySrc = rs.getString("body_src");
                            String raw = (fullDef != null && !fullDef.trim().isEmpty()) ? fullDef : bodySrc;
                            if (raw != null && !raw.trim().isEmpty()) {
                                return ensureTrailingSemicolon(raw);
                            }
                        }
                    }
                } catch (Exception ignored2) {}
            }

            // 2. MySQL SHOW CREATE FUNCTION / PROCEDURE
            try (Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery((isProc ? "SHOW CREATE PROCEDURE `" : "SHOW CREATE FUNCTION `")
                         + routineName.replace("`", "``") + "`")) {
                if (rs.next()) {
                    String createSql = rs.getString(3);
                    if (createSql != null && !createSql.trim().isEmpty()) {
                        return ensureTrailingSemicolon(createSql);
                    }
                }
            } catch (Exception ignored) {}

            // 3. ANSI INFORMATION_SCHEMA.ROUTINES fallback
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT ROUTINE_DEFINITION FROM INFORMATION_SCHEMA.ROUTINES " +
                    "WHERE LOWER(ROUTINE_NAME) = LOWER(?)")) {
                ps.setString(1, routineName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String def = rs.getString("ROUTINE_DEFINITION");
                        if (def != null && !def.trim().isEmpty()) {
                            return ensureTrailingSemicolon(def);
                        }
                    }
                }
            } catch (Exception ignored) {}
            return null;
        }

        if (objectKey.startsWith("View: ")) {
            String viewName = objectKey.substring("View: ".length()).trim();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT VIEW_DEFINITION FROM INFORMATION_SCHEMA.VIEWS WHERE LOWER(TABLE_NAME) = LOWER(?)")) {
                ps.setString(1, viewName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String def = rs.getString("VIEW_DEFINITION");
                        if (def != null && !def.trim().isEmpty()) {
                            String formatted = def.trim().toUpperCase().startsWith("CREATE")
                                    ? def
                                    : "CREATE OR REPLACE VIEW " + viewName + " AS\n" + def;
                            return ensureTrailingSemicolon(formatted);
                        }
                    }
                }
            } catch (Exception ignored) {}

            // SQLite fallback
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT sql FROM sqlite_master WHERE type = 'view' AND LOWER(name) = LOWER(?)")) {
                ps.setString(1, viewName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String sql = rs.getString("sql");
                        if (sql != null && !sql.trim().isEmpty()) {
                            return ensureTrailingSemicolon(sql);
                        }
                    }
                }
            } catch (Exception ignored) {}
            return null;
        }

        if (objectKey.startsWith("Trigger: ")) {
            String trigName = objectKey.substring("Trigger: ".length()).trim();
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT ACTION_STATEMENT FROM INFORMATION_SCHEMA.TRIGGERS WHERE LOWER(TRIGGER_NAME) = LOWER(?)")) {
                ps.setString(1, trigName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String action = rs.getString("ACTION_STATEMENT");
                        if (action != null && !action.trim().isEmpty()) {
                            return ensureTrailingSemicolon(action);
                        }
                    }
                }
            } catch (Exception ignored) {}

            // SQLite fallback
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT sql FROM sqlite_master WHERE type = 'trigger' AND LOWER(name) = LOWER(?)")) {
                ps.setString(1, trigName);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String sql = rs.getString("sql");
                        if (sql != null && !sql.trim().isEmpty()) {
                            return ensureTrailingSemicolon(sql);
                        }
                    }
                }
            } catch (Exception ignored) {}
            return null;
        }

        if (objectKey.startsWith("Table: ")) {
            String tableName = objectKey.substring("Table: ".length()).trim();
            DatabaseMetaData meta = conn.getMetaData();
            String catalog = conn.getCatalog();
            String schema = null;
            try { schema = conn.getSchema(); } catch (Exception ignored) {}

            StringBuilder sb = new StringBuilder("CREATE TABLE " + tableName + " (\n");
            int colCount = 0;
            try (ResultSet rsCols = meta.getColumns(catalog, schema, "%", "%")) {
                while (rsCols.next()) {
                    String tName = rsCols.getString("TABLE_NAME");
                    if (tName == null || !tName.equalsIgnoreCase(tableName)) continue;
                    String colName = rsCols.getString("COLUMN_NAME");
                    String typeName = rsCols.getString("TYPE_NAME");
                    int size = rsCols.getInt("COLUMN_SIZE");
                    String isNullable = rsCols.getString("IS_NULLABLE");

                    sb.append("    ").append(colName).append(" ").append(typeName);
                    if (size > 0 && typeName != null
                            && !typeName.toLowerCase().contains("date")
                            && !typeName.toLowerCase().contains("time")
                            && !typeName.toLowerCase().contains("int")
                            && !typeName.toLowerCase().contains("serial")) {
                        sb.append("(").append(size).append(")");
                    }
                    if ("NO".equalsIgnoreCase(isNullable)) {
                        sb.append(" NOT NULL");
                    }
                    sb.append(",\n");
                    colCount++;
                }
            }
            if (colCount > 0) {
                sb.setLength(sb.length() - 2);
                sb.append("\n);");
                return sb.toString();
            }
        }
        return null;
    }

    private void copyCurrentDefinition() {
        if (editorArea != null) {
            String text = editorArea.getText();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            editorStatusBanner.setText("📋 Copied DDL to clipboard (" + text.length() + " characters).");
            editorStatusBanner.setForeground(new Color(16, 185, 129));
        }
    }

    private void showEditorError(String msg) {
        editorStatusBanner.setText("❌ " + msg);
        editorStatusBanner.setForeground(new Color(239, 68, 68)); // red
    }

    private void showEditorSuccess(String msg) {
        editorStatusBanner.setText(msg);
        editorStatusBanner.setForeground(new Color(16, 185, 129)); // green
    }

    /**
     * Dynamically refreshes table dependency mappings when a function or view is edited.
     */
    private void updateDynamicDependencies(String key, String sql) {
        String lowerSql = sql.toLowerCase();
        if (key.startsWith("Function: ")) {
            String fName = key.substring("Function: ".length()).trim();
            List<String> deps = functionDependencies.computeIfAbsent(fName, k -> new ArrayList<>());
            deps.clear();
            for (String t : allTables) {
                if (Pattern.compile("\\b" + Pattern.quote(t.toLowerCase()) + "\\b").matcher(lowerSql).find()) {
                    deps.add(t);
                    List<String> users = tableUsedByFunctions.computeIfAbsent(t, k -> new ArrayList<>());
                    if (!users.contains(fName)) users.add(fName);
                }
            }
        } else if (key.startsWith("Procedure: ")) {
            String pName = key.substring("Procedure: ".length()).trim();
            List<String> deps = procedureDependencies.computeIfAbsent(pName, k -> new ArrayList<>());
            deps.clear();
            for (String t : allTables) {
                if (Pattern.compile("\\b" + Pattern.quote(t.toLowerCase()) + "\\b").matcher(lowerSql).find()) {
                    deps.add(t);
                    List<String> users = tableUsedByProcedures.computeIfAbsent(t, k -> new ArrayList<>());
                    if (!users.contains(pName)) users.add(pName);
                }
            }
        } else if (key.startsWith("View: ")) {
            String vName = key.substring("View: ".length()).trim();
            List<String> deps = viewDependencies.computeIfAbsent(vName, k -> new ArrayList<>());
            deps.clear();
            for (String t : allTables) {
                if (Pattern.compile("\\b" + Pattern.quote(t.toLowerCase()) + "\\b").matcher(lowerSql).find()) {
                    deps.add(t);
                    List<String> users = tableUsedByViews.computeIfAbsent(t, k -> new ArrayList<>());
                    if (!users.contains(vName)) users.add(vName);
                }
            }
        }
    }

    /**
     * Scans database schema, extracting Tables, Views, Stored Functions, Procedures, Triggers,
     * foreign keys, and DDL bodies.
     */
    public void loadData() {
        if (dbManager == null || dbManager.connection == null) {
            statusLabel.setText(" Not connected to a database.");
            return;
        }
        statusLabel.setText(" Scanning database metadata & routines... Please wait.");
        refreshButtonState(false);

        SwingWorker<Void, Void> worker = new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                clearCache();

                Connection conn = dbManager.connection;
                DatabaseMetaData meta = conn.getMetaData();
                String catalog = conn.getCatalog();
                String schema = null;
                try { schema = conn.getSchema(); } catch (Exception ignored) {}

                // 1. Extract Tables and Views
                try (ResultSet rs = meta.getTables(catalog, schema, "%", new String[]{"TABLE", "VIEW"})) {
                    while (rs.next()) {
                        String name = rs.getString("TABLE_NAME");
                        String type = rs.getString("TABLE_TYPE");
                        if (name == null || name.toLowerCase().startsWith("pg_") || name.toLowerCase().startsWith("sql_")) continue;

                        if ("VIEW".equalsIgnoreCase(type)) {
                            allViews.add(name);
                        } else {
                            allTables.add(name);
                        }
                    }
                }

                // Initialize maps for all tables and views
                for (String t : allTables) {
                    tableImportedFks.put(t, new ArrayList<>());
                    tableExportedFks.put(t, new ArrayList<>());
                    tableUsedByViews.put(t, new ArrayList<>());
                    tableUsedByFunctions.put(t, new ArrayList<>());
                    tableUsedByProcedures.put(t, new ArrayList<>());
                    tableTriggers.put(t, new ArrayList<>());
                }
                for (String v : allViews) {
                    viewDependencies.put(v, new ArrayList<>());
                }

                // 2. Foreign Keys
                for (String tName : allTables) {
                    try (ResultSet rsFk = meta.getImportedKeys(catalog, schema, tName)) {
                        while (rsFk.next()) {
                            String pkTable = rsFk.getString("PKTABLE_NAME");
                            String pkCol = rsFk.getString("PKCOLUMN_NAME");
                            String fkCol = rsFk.getString("FKCOLUMN_NAME");
                            if (pkTable != null) {
                                tableImportedFks.get(tName).add(fkCol + " -> " + pkTable + " (" + pkCol + ")");
                                if (tableExportedFks.containsKey(pkTable)) {
                                    tableExportedFks.get(pkTable).add(tName + " (" + fkCol + ")");
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 3. Triggers
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery("SELECT TRIGGER_NAME, EVENT_OBJECT_TABLE, ACTION_STATEMENT FROM INFORMATION_SCHEMA.TRIGGERS")) {
                    while (rs.next()) {
                        String trigName = rs.getString("TRIGGER_NAME");
                        String targetTable = rs.getString("EVENT_OBJECT_TABLE");
                        if (trigName != null && targetTable != null) {
                            allTriggers.add(trigName);
                            triggerDependencies.put(trigName, new ArrayList<>());
                            triggerDependencies.get(trigName).add(targetTable);
                            try {
                                String action = rs.getString("ACTION_STATEMENT");
                                if (action != null) objectDefinitions.put("Trigger: " + trigName, ensureTrailingSemicolon(action));
                            } catch (Exception ignored) {}

                            String matchedTable = findCaseInsensitiveMatch(targetTable, allTables);
                            if (matchedTable != null) {
                                tableTriggers.get(matchedTable).add(trigName);
                            }
                        }
                    }
                } catch (Exception ignored) {}

                // 4. View Definitions
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery("SELECT TABLE_NAME, VIEW_DEFINITION FROM INFORMATION_SCHEMA.VIEWS")) {
                    while (rs.next()) {
                        String viewName = rs.getString("TABLE_NAME");
                        String def = rs.getString("VIEW_DEFINITION");
                        if (viewName != null && def != null) {
                            String viewMatch = findCaseInsensitiveMatch(viewName, allViews);
                            if (viewMatch != null) {
                                String formattedViewDef = def.trim().toUpperCase().startsWith("CREATE")
                                        ? def
                                        : "CREATE OR REPLACE VIEW " + viewMatch + " AS\n" + def;
                                objectDefinitions.put("View: " + viewMatch, ensureTrailingSemicolon(formattedViewDef));
                                String defLower = def.toLowerCase();
                                for (String tName : allTables) {
                                    if (tName.equalsIgnoreCase(viewName)) continue;
                                    if (Pattern.compile("\\b" + Pattern.quote(tName.toLowerCase()) + "\\b").matcher(defLower).find()) {
                                        viewDependencies.get(viewMatch).add(tName);
                                        tableUsedByViews.get(tName).add(viewMatch);
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}

                // 5. Routines from INFORMATION_SCHEMA (Distinguishing FUNCTION vs PROCEDURE)
                try (Statement stmt = conn.createStatement();
                     ResultSet rs = stmt.executeQuery("SELECT ROUTINE_NAME, ROUTINE_TYPE, ROUTINE_DEFINITION, ROUTINE_SCHEMA FROM INFORMATION_SCHEMA.ROUTINES")) {
                    while (rs.next()) {
                        String routName = rs.getString("ROUTINE_NAME");
                        String rType = "PROCEDURE";
                        try {
                            String typeCol = rs.getString("ROUTINE_TYPE");
                            if (typeCol != null && !typeCol.trim().isEmpty()) {
                                rType = typeCol.trim().toUpperCase();
                            }
                        } catch (Exception ignored) {}

                        String schemaName = rs.getString("ROUTINE_SCHEMA");
                        if (schemaName != null && (schemaName.equalsIgnoreCase("pg_catalog") || schemaName.equalsIgnoreCase("information_schema"))) {
                            continue;
                        }

                        String def = rs.getString("ROUTINE_DEFINITION");
                        if (def == null) {
                            def = "-- Routine definition not provided by INFORMATION_SCHEMA";
                        } else {
                            def = ensureTrailingSemicolon(def);
                        }

                        if (routName != null) {
                            boolean isFunc = "FUNCTION".equalsIgnoreCase(rType);
                            if (isFunc) {
                                if (!allFunctions.contains(routName)) allFunctions.add(routName);
                                functionDependencies.putIfAbsent(routName, new ArrayList<>());
                                objectDefinitions.put("Function: " + routName, def);

                                String defLower = def.toLowerCase();
                                for (String tName : allTables) {
                                    if (Pattern.compile("\\b" + Pattern.quote(tName.toLowerCase()) + "\\b").matcher(defLower).find()) {
                                        if (!functionDependencies.get(routName).contains(tName)) {
                                            functionDependencies.get(routName).add(tName);
                                        }
                                        if (!tableUsedByFunctions.get(tName).contains(routName)) {
                                            tableUsedByFunctions.get(tName).add(routName);
                                        }
                                    }
                                }
                            } else {
                                if (!allProcedures.contains(routName)) allProcedures.add(routName);
                                procedureDependencies.putIfAbsent(routName, new ArrayList<>());
                                objectDefinitions.put("Procedure: " + routName, def);

                                String defLower = def.toLowerCase();
                                for (String tName : allTables) {
                                    if (Pattern.compile("\\b" + Pattern.quote(tName.toLowerCase()) + "\\b").matcher(defLower).find()) {
                                        if (!procedureDependencies.get(routName).contains(tName)) {
                                            procedureDependencies.get(routName).add(tName);
                                        }
                                        if (!tableUsedByProcedures.get(tName).contains(routName)) {
                                            tableUsedByProcedures.get(tName).add(routName);
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {
                    // Fallback query if ROUTINE_TYPE column is not available
                    try (Statement stmt = conn.createStatement();
                         ResultSet rs = stmt.executeQuery("SELECT ROUTINE_NAME, ROUTINE_DEFINITION, ROUTINE_SCHEMA FROM INFORMATION_SCHEMA.ROUTINES")) {
                        while (rs.next()) {
                            String routName = rs.getString("ROUTINE_NAME");
                            String schemaName = rs.getString("ROUTINE_SCHEMA");
                            if (schemaName != null && (schemaName.equalsIgnoreCase("pg_catalog") || schemaName.equalsIgnoreCase("information_schema"))) {
                                continue;
                            }
                            String def = rs.getString("ROUTINE_DEFINITION");
                            if (def == null) def = "-- Routine definition not provided by INFORMATION_SCHEMA";

                            if (routName != null && !allProcedures.contains(routName)) {
                                allProcedures.add(routName);
                                procedureDependencies.putIfAbsent(routName, new ArrayList<>());
                                objectDefinitions.put("Procedure: " + routName, def);
                            }
                        }
                    } catch (Exception ignored2) {}
                }

                // 6. PostgreSQL pg_proc extraction: gets full executable CREATE OR REPLACE FUNCTION DDL
                try (Statement stmt = conn.createStatement()) {
                    String pgProcSql = "SELECT p.proname, n.nspname, " +
                            "pg_get_function_identity_arguments(p.oid) AS arg_sig, " +
                            "CASE WHEN p.prokind = 'p' THEN 'PROCEDURE' ELSE 'FUNCTION' END AS r_type, " +
                            "pg_get_functiondef(p.oid) AS full_def, p.prosrc AS body_src " +
                            "FROM pg_proc p " +
                            "JOIN pg_namespace n ON n.oid = p.pronamespace " +
                            "WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast') " +
                            "AND p.prokind IN ('f', 'p') " +
                            "ORDER BY n.nspname, p.proname, p.oid";
                    Set<String> seenPgFuncs = new HashSet<>();
                    Set<String> seenPgProcs = new HashSet<>();
                    try (ResultSet rs = stmt.executeQuery(pgProcSql)) {
                        while (rs.next()) {
                            String proname = rs.getString("proname");
                            String argSig = rs.getString("arg_sig");
                            String rType = rs.getString("r_type");
                            String fullDef = rs.getString("full_def");
                            String bodySrc = rs.getString("body_src");
                            String rawDef = (fullDef != null && !fullDef.trim().isEmpty()) ? fullDef : bodySrc;
                            String def = ensureTrailingSemicolon(rawDef);

                            if (proname != null && def != null) {
                                boolean isProc = "PROCEDURE".equalsIgnoreCase(rType);
                                String defLower = def.toLowerCase();

                                if (isProc) {
                                    String displayName = seenPgProcs.add(proname)
                                            ? proname
                                            : proname + "(" + (argSig != null ? argSig : "") + ")";
                                    if (!allProcedures.contains(displayName)) allProcedures.add(displayName);
                                    procedureDependencies.putIfAbsent(displayName, new ArrayList<>());
                                    objectDefinitions.put("Procedure: " + displayName, def);

                                    for (String tName : allTables) {
                                        if (Pattern.compile("\\b" + Pattern.quote(tName.toLowerCase()) + "\\b").matcher(defLower).find()) {
                                            if (!procedureDependencies.get(displayName).contains(tName)) {
                                                procedureDependencies.get(displayName).add(tName);
                                            }
                                            if (!tableUsedByProcedures.get(tName).contains(displayName)) {
                                                tableUsedByProcedures.get(tName).add(displayName);
                                            }
                                        }
                                    }
                                } else {
                                    String displayName = seenPgFuncs.add(proname)
                                            ? proname
                                            : proname + "(" + (argSig != null ? argSig : "") + ")";
                                    if (!allFunctions.contains(displayName)) allFunctions.add(displayName);
                                    functionDependencies.putIfAbsent(displayName, new ArrayList<>());
                                    objectDefinitions.put("Function: " + displayName, def);

                                    for (String tName : allTables) {
                                        if (Pattern.compile("\\b" + Pattern.quote(tName.toLowerCase()) + "\\b").matcher(defLower).find()) {
                                            if (!functionDependencies.get(displayName).contains(tName)) {
                                                functionDependencies.get(displayName).add(tName);
                                            }
                                            if (!tableUsedByFunctions.get(tName).contains(displayName)) {
                                                tableUsedByFunctions.get(tName).add(displayName);
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception exFallback) {
                        // Older PostgreSQL without p.prokind
                        try (ResultSet rsOld = stmt.executeQuery(
                                "SELECT p.proname, n.nspname, pg_get_functiondef(p.oid) AS full_def, p.prosrc AS body_src " +
                                "FROM pg_proc p " +
                                "JOIN pg_namespace n ON n.oid = p.pronamespace " +
                                "WHERE n.nspname NOT IN ('pg_catalog', 'information_schema', 'pg_toast') " +
                                "AND NOT p.proisagg " +
                                "ORDER BY n.nspname, p.proname")) {
                            while (rsOld.next()) {
                                String proname = rsOld.getString("proname");
                                String fullDef = rsOld.getString("full_def");
                                String bodySrc = rsOld.getString("body_src");
                                String rawDef = (fullDef != null && !fullDef.trim().isEmpty()) ? fullDef : bodySrc;
                                String def = ensureTrailingSemicolon(rawDef);
                                if (proname != null && def != null) {
                                    if (!allFunctions.contains(proname)) allFunctions.add(proname);
                                    functionDependencies.putIfAbsent(proname, new ArrayList<>());
                                    objectDefinitions.put("Function: " + proname, def);
                                }
                            }
                        } catch (Exception ignored) {}
                    }
                } catch (Exception ignored) {}

                // 7. MySQL SHOW CREATE FUNCTION / SHOW CREATE PROCEDURE extraction
                for (String fName : new ArrayList<>(allFunctions)) {
                    try (Statement stmt = conn.createStatement();
                         ResultSet rs = stmt.executeQuery("SHOW CREATE FUNCTION `" + fName + "`")) {
                        if (rs.next()) {
                            String createSql = rs.getString(3);
                            if (createSql != null && !createSql.isEmpty()) {
                                objectDefinitions.put("Function: " + fName, ensureTrailingSemicolon(createSql));
                            }
                        }
                    } catch (Exception ignored) {}
                }
                for (String pName : new ArrayList<>(allProcedures)) {
                    try (Statement stmt = conn.createStatement();
                         ResultSet rs = stmt.executeQuery("SHOW CREATE PROCEDURE `" + pName + "`")) {
                        if (rs.next()) {
                            String createSql = rs.getString(3);
                            if (createSql != null && !createSql.isEmpty()) {
                                objectDefinitions.put("Procedure: " + pName, ensureTrailingSemicolon(createSql));
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 8. Universal JDBC Metadata Fallback for Functions & Procedures
                if (allFunctions.isEmpty()) {
                    try (ResultSet rsFunc = meta.getFunctions(catalog, schema, "%")) {
                        while (rsFunc.next()) {
                            String fName = rsFunc.getString("FUNCTION_NAME");
                            if (fName != null && !allFunctions.contains(fName)) {
                                allFunctions.add(fName);
                                functionDependencies.putIfAbsent(fName, new ArrayList<>());
                                objectDefinitions.putIfAbsent("Function: " + fName, "-- Stored Function: " + fName);
                            }
                        }
                    } catch (Exception ignored) {}
                }
                if (allProcedures.isEmpty()) {
                    try (ResultSet rsProc = meta.getProcedures(catalog, schema, "%")) {
                        while (rsProc.next()) {
                            String pName = rsProc.getString("PROCEDURE_NAME");
                            if (pName != null && !allProcedures.contains(pName)) {
                                allProcedures.add(pName);
                                procedureDependencies.putIfAbsent(pName, new ArrayList<>());
                                objectDefinitions.putIfAbsent("Procedure: " + pName, "-- Stored Procedure: " + pName);
                            }
                        }
                    } catch (Exception ignored) {}
                }

                // 9. Enrich Trigger Definitions with underlying Function bodies
                for (String trigName : allTriggers) {
                    String trigKey = "Trigger: " + trigName;
                    String def = objectDefinitions.get(trigKey);
                    if (def != null) {
                        String defUpper = def.toUpperCase();
                        if (defUpper.contains("EXECUTE FUNCTION") || defUpper.contains("EXECUTE PROCEDURE")) {
                            String defLower = def.toLowerCase();
                            // Check functions first
                            for (String fName : allFunctions) {
                                if (defLower.contains(fName.toLowerCase())) {
                                    String funcDef = objectDefinitions.get("Function: " + fName);
                                    if (funcDef != null && !funcDef.isEmpty()) {
                                        objectDefinitions.put(trigKey, def + "\n\n/* --- FUNCTION BODY: " + fName + " --- */\n" + funcDef);
                                        break;
                                    }
                                }
                            }
                            // Then check procedures
                            for (String pName : allProcedures) {
                                if (defLower.contains(pName.toLowerCase()) && !objectDefinitions.get(trigKey).contains("/* --- FUNCTION BODY")) {
                                    String procDef = objectDefinitions.get("Procedure: " + pName);
                                    if (procDef != null && !procDef.isEmpty()) {
                                        objectDefinitions.put(trigKey, def + "\n\n/* --- PROCEDURE BODY: " + pName + " --- */\n" + procDef);
                                        break;
                                    }
                                }
                            }
                        }
                    }
                }

                // 10. Generate Table Schema DDL definitions
                try (ResultSet rsCols = meta.getColumns(catalog, schema, "%", "%")) {
                    Map<String, StringBuilder> tableSchemas = new HashMap<>();
                    while (rsCols.next()) {
                        String tName = rsCols.getString("TABLE_NAME");
                        if (!allTables.contains(tName) && !allTables.contains(tName.toLowerCase())) continue;
                        String colName = rsCols.getString("COLUMN_NAME");
                        String typeName = rsCols.getString("TYPE_NAME");
                        int size = rsCols.getInt("COLUMN_SIZE");
                        String isNullable = rsCols.getString("IS_NULLABLE");

                        String exactTName = findCaseInsensitiveMatch(tName, allTables);
                        if (exactTName == null) exactTName = tName;

                        tableSchemas.putIfAbsent(exactTName, new StringBuilder("CREATE TABLE " + exactTName + " (\n"));
                        StringBuilder sb = tableSchemas.get(exactTName);
                        sb.append("    ").append(colName).append(" ").append(typeName);
                        if (size > 0 && typeName != null && !typeName.toLowerCase().contains("date") && !typeName.toLowerCase().contains("time") && !typeName.toLowerCase().contains("int") && !typeName.toLowerCase().contains("serial")) {
                            sb.append("(").append(size).append(")");
                        }
                        if ("NO".equalsIgnoreCase(isNullable)) {
                            sb.append(" NOT NULL");
                        }
                        sb.append(",\n");
                    }

                    for (Map.Entry<String, StringBuilder> entry : tableSchemas.entrySet()) {
                        String tName = entry.getKey();
                        StringBuilder sb = entry.getValue();
                        if (sb.length() > 2) {
                            sb.setLength(sb.length() - 2);
                        }
                        sb.append("\n);");
                        objectDefinitions.put("Table: " + tName, sb.toString());
                    }
                } catch (Exception ignored) {}

                Collections.sort(allTables);
                Collections.sort(allViews);
                Collections.sort(allFunctions);
                Collections.sort(allProcedures);
                Collections.sort(allTriggers);

                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    buildTreeFromCache("");
                    statusLabel.setText(String.format(" Loaded %d Tables, %d Views, %d Functions, %d Procedures, %d Triggers.",
                            allTables.size(), allViews.size(), allFunctions.size(), allProcedures.size(), allTriggers.size()));
                } catch (Exception ex) {
                    statusLabel.setText(" Error: " + ex.getMessage());
                } finally {
                    refreshButtonState(true);
                }
            }
        };
        worker.execute();
    }

    /**
     * Ensures executable SQL DDL (such as PostgreSQL pg_get_functiondef output ending in `$function$`,
     * MySQL SHOW CREATE ROUTINE, or CREATE OR REPLACE VIEW) ends with a terminating semicolon `;`.
     */
    public static String ensureTrailingSemicolon(String ddl) {
        if (ddl == null) return null;
        String trimmed = ddl.stripTrailing();
        if (trimmed.isEmpty() || trimmed.endsWith(";")) {
            return trimmed;
        }
        // Leave single-line informational placeholder comments untouched
        if (trimmed.startsWith("--") && !trimmed.contains("\n")) {
            return trimmed;
        }
        return trimmed + ";";
    }

    private String findCaseInsensitiveMatch(String target, List<String> list) {
        for (String item : list) {
            if (item.equalsIgnoreCase(target)) return item;
        }
        return null;
    }

    private void clearCache() {
        allTables.clear();
        allViews.clear();
        allFunctions.clear();
        allProcedures.clear();
        allTriggers.clear();
        tableImportedFks.clear();
        tableExportedFks.clear();
        viewDependencies.clear();
        tableUsedByViews.clear();
        functionDependencies.clear();
        tableUsedByFunctions.clear();
        procedureDependencies.clear();
        tableUsedByProcedures.clear();
        triggerDependencies.clear();
        tableTriggers.clear();
        objectDefinitions.clear();
    }

    /**
     * Builds the interactive tree nodes from cache, with separate categories for
     * Tables, Views, Functions, Procedures, and Triggers.
     */
    public void buildTreeFromCache(String filterQuery) {
        rootNode.removeAllChildren();
        String q = filterQuery != null ? filterQuery.toLowerCase() : "";

        // Tables Category
        DefaultMutableTreeNode tablesRoot = new DefaultMutableTreeNode("Tables (" + allTables.size() + ")");
        for (String t : allTables) {
            if (!q.isEmpty() && !t.toLowerCase().contains(q)) continue;

            DefaultMutableTreeNode tableNode = new DefaultMutableTreeNode("Table: " + t);

            // Outgoing FKs
            List<String> imported = tableImportedFks.getOrDefault(t, Collections.emptyList());
            if (!imported.isEmpty()) {
                DefaultMutableTreeNode outFks = new DefaultMutableTreeNode("⬆️ Depends On (Outgoing FKs)");
                for (String fk : imported) outFks.add(new DefaultMutableTreeNode(fk));
                tableNode.add(outFks);
            }

            // Incoming FKs
            List<String> exported = tableExportedFks.getOrDefault(t, Collections.emptyList());
            if (!exported.isEmpty()) {
                DefaultMutableTreeNode inFks = new DefaultMutableTreeNode("⬇️ Used By (Incoming FKs)");
                for (String fk : exported) inFks.add(new DefaultMutableTreeNode(fk));
                tableNode.add(inFks);
            }

            // Views that query this table
            List<String> views = tableUsedByViews.getOrDefault(t, Collections.emptyList());
            if (!views.isEmpty()) {
                DefaultMutableTreeNode vNode = new DefaultMutableTreeNode("👁️ Views that query this table");
                for (String v : views) vNode.add(new DefaultMutableTreeNode("View: " + v));
                tableNode.add(vNode);
            }

            // Functions that query this table
            List<String> funcs = tableUsedByFunctions.getOrDefault(t, Collections.emptyList());
            if (!funcs.isEmpty()) {
                DefaultMutableTreeNode fNode = new DefaultMutableTreeNode("ƒ(x) Functions referencing this table");
                for (String f : funcs) fNode.add(new DefaultMutableTreeNode("Function: " + f));
                tableNode.add(fNode);
            }

            // Procedures that query this table
            List<String> procs = tableUsedByProcedures.getOrDefault(t, Collections.emptyList());
            if (!procs.isEmpty()) {
                DefaultMutableTreeNode pNode = new DefaultMutableTreeNode("⚙️ Procedures referencing this table");
                for (String p : procs) pNode.add(new DefaultMutableTreeNode("Procedure: " + p));
                tableNode.add(pNode);
            }

            // Triggers attached to this table
            List<String> trigs = tableTriggers.getOrDefault(t, Collections.emptyList());
            if (!trigs.isEmpty()) {
                DefaultMutableTreeNode trNode = new DefaultMutableTreeNode("⚡ Triggers on this table");
                for (String tr : trigs) trNode.add(new DefaultMutableTreeNode("Trigger: " + tr));
                tableNode.add(trNode);
            }

            tablesRoot.add(tableNode);
        }

        // Views Category
        DefaultMutableTreeNode viewsRoot = new DefaultMutableTreeNode("Views (" + allViews.size() + ")");
        for (String v : allViews) {
            if (!q.isEmpty() && !v.toLowerCase().contains(q)) continue;
            DefaultMutableTreeNode viewNode = new DefaultMutableTreeNode("View: " + v);
            List<String> deps = viewDependencies.getOrDefault(v, Collections.emptyList());
            if (!deps.isEmpty()) {
                DefaultMutableTreeNode dNode = new DefaultMutableTreeNode("Queries Tables");
                for (String d : deps) dNode.add(new DefaultMutableTreeNode("Table: " + d));
                viewNode.add(dNode);
            }
            viewsRoot.add(viewNode);
        }

        // Functions Category (NEW!)
        DefaultMutableTreeNode funcsRoot = new DefaultMutableTreeNode("Functions (" + allFunctions.size() + ")");
        for (String f : allFunctions) {
            if (!q.isEmpty() && !f.toLowerCase().contains(q)) continue;
            DefaultMutableTreeNode fNode = new DefaultMutableTreeNode("Function: " + f);
            List<String> deps = functionDependencies.getOrDefault(f, Collections.emptyList());
            if (!deps.isEmpty()) {
                DefaultMutableTreeNode dNode = new DefaultMutableTreeNode("Uses Tables");
                for (String d : deps) dNode.add(new DefaultMutableTreeNode("Table: " + d));
                fNode.add(dNode);
            }
            funcsRoot.add(fNode);
        }

        // Procedures Category
        DefaultMutableTreeNode procsRoot = new DefaultMutableTreeNode("Procedures (" + allProcedures.size() + ")");
        for (String p : allProcedures) {
            if (!q.isEmpty() && !p.toLowerCase().contains(q)) continue;
            DefaultMutableTreeNode pNode = new DefaultMutableTreeNode("Procedure: " + p);
            List<String> deps = procedureDependencies.getOrDefault(p, Collections.emptyList());
            if (!deps.isEmpty()) {
                DefaultMutableTreeNode dNode = new DefaultMutableTreeNode("Uses Tables");
                for (String d : deps) dNode.add(new DefaultMutableTreeNode("Table: " + d));
                pNode.add(dNode);
            }
            procsRoot.add(pNode);
        }

        // Triggers Category
        DefaultMutableTreeNode trigsRoot = new DefaultMutableTreeNode("Triggers (" + allTriggers.size() + ")");
        for (String tr : allTriggers) {
            if (!q.isEmpty() && !tr.toLowerCase().contains(q)) continue;
            DefaultMutableTreeNode tNode = new DefaultMutableTreeNode("Trigger: " + tr);
            List<String> deps = triggerDependencies.getOrDefault(tr, Collections.emptyList());
            if (!deps.isEmpty()) {
                DefaultMutableTreeNode dNode = new DefaultMutableTreeNode("Attached to Table");
                for (String d : deps) dNode.add(new DefaultMutableTreeNode("Table: " + d));
                tNode.add(dNode);
            }
            trigsRoot.add(tNode);
        }

        if (tablesRoot.getChildCount() > 0) rootNode.add(tablesRoot);
        if (viewsRoot.getChildCount() > 0) rootNode.add(viewsRoot);
        if (funcsRoot.getChildCount() > 0) rootNode.add(funcsRoot);
        if (procsRoot.getChildCount() > 0) rootNode.add(procsRoot);
        if (trigsRoot.getChildCount() > 0) rootNode.add(trigsRoot);

        treeModel.reload();

        if (!q.isEmpty()) {
            for (int i = 0; i < tree.getRowCount(); i++) {
                tree.expandRow(i);
            }
        }
    }

    private void refreshButtonState(boolean enabled) {
        for (Component c : ((JToolBar) getComponent(0)).getComponents()) {
            if (c instanceof JButton) {
                c.setEnabled(enabled);
            }
        }
    }

    /**
     * Opens a dedicated full-sized modal editor dialog with syntax highlighting and live Save & Apply execution.
     */
    public void showEditDefinitionDialog(String title, String definition) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), "Edit: " + title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setLayout(new BorderLayout(0, 6));

        RSyntaxTextArea popoutArea = new RSyntaxTextArea(24, 75);
        popoutArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        popoutArea.setCodeFoldingEnabled(true);
        popoutArea.setAntiAliasingEnabled(true);
        popoutArea.setEditable(!title.startsWith("Table:"));
        popoutArea.setText(definition);
        popoutArea.setCaretPosition(0);

        EditorFindBar popoutFindBar = new EditorFindBar(popoutArea);
        popoutFindBar.installShortcuts(dialog.getRootPane());

        RTextScrollPane scroll = new RTextScrollPane(popoutArea);
        scroll.setLineNumbersEnabled(true);
        scroll.setFoldIndicatorEnabled(true);

        JPanel popoutCenter = new JPanel(new BorderLayout());
        popoutCenter.add(popoutFindBar, BorderLayout.NORTH);
        popoutCenter.add(scroll, BorderLayout.CENTER);
        dialog.add(popoutCenter, BorderLayout.CENTER);

        // Feedback Banner
        JLabel dialogStatusLabel = new JLabel("💡 Ctrl+F to search, F5 / 'Refresh' to reload from DB, Ctrl+S / 'Save & Apply' to execute DDL.");
        dialogStatusLabel.setBorder(new EmptyBorder(4, 12, 4, 12));
        dialogStatusLabel.setFont(dialogStatusLabel.getFont().deriveFont(Font.PLAIN, 11f));
        dialogStatusLabel.setForeground(ThemeManager.getMutedTextColor());

        // Buttons
        JPanel bottomPanel = new JPanel(new BorderLayout(8, 4));
        bottomPanel.setBorder(new EmptyBorder(6, 12, 10, 12));
        bottomPanel.add(dialogStatusLabel, BorderLayout.NORTH);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));

        JButton popoutSaveBtn = new JButton("💾 Save & Apply");
        popoutSaveBtn.setFont(popoutSaveBtn.getFont().deriveFont(Font.BOLD, 12f));
        popoutSaveBtn.setBackground(new Color(16, 185, 129));
        popoutSaveBtn.setForeground(Color.WHITE);
        popoutSaveBtn.setEnabled(!title.startsWith("Table:"));

        Runnable doSave = () -> {
            if (dbManager == null || dbManager.connection == null) {
                dialogStatusLabel.setText("❌ Not connected to a database.");
                dialogStatusLabel.setForeground(new Color(239, 68, 68));
                return;
            }
            String newSql = popoutArea.getText().trim();
            if (newSql.isEmpty()) {
                dialogStatusLabel.setText("❌ Definition cannot be empty.");
                dialogStatusLabel.setForeground(new Color(239, 68, 68));
                return;
            }
            popoutSaveBtn.setEnabled(false);
            dialogStatusLabel.setText("⏳ Executing DDL against database...");
            dialogStatusLabel.setForeground(new Color(234, 179, 8));

            SwingWorker<Void, Void> popoutWorker = new SwingWorker<Void, Void>() {
                private String err = null;
                @Override
                protected Void doInBackground() {
                    try (Statement stmt = dbManager.connection.createStatement()) {
                        stmt.execute(newSql);
                    } catch (Exception ex) {
                        err = ex.getMessage();
                    }
                    return null;
                }
                @Override
                protected void done() {
                    popoutSaveBtn.setEnabled(!title.startsWith("Table:"));
                    if (err != null) {
                        dialogStatusLabel.setText("❌ Error: " + err);
                        dialogStatusLabel.setForeground(new Color(239, 68, 68));
                    } else {
                        objectDefinitions.put(title, newSql);
                        currentOriginalDefinition = newSql;
                        dialogStatusLabel.setText("✅ DDL successfully compiled and updated in database!");
                        dialogStatusLabel.setForeground(new Color(16, 185, 129));
                        if (currentSelectedKey != null && currentSelectedKey.equals(title) && editorArea != null) {
                            editorArea.setText(newSql);
                            showEditorSuccess("✅ Updated definition from pop-out dialog.");
                        }
                        updateDynamicDependencies(title, newSql);
                    }
                }
            };
            popoutWorker.execute();
        };

        popoutSaveBtn.addActionListener(e -> doSave.run());

        // Ctrl+S shortcut inside popout
        KeyStroke ctrlS = KeyStroke.getKeyStroke(KeyEvent.VK_S, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        popoutArea.getInputMap().put(ctrlS, "savePopout");
        popoutArea.getActionMap().put("savePopout", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (popoutSaveBtn.isEnabled()) doSave.run();
            }
        });

        JButton popoutRefreshBtn = new JButton("⟳ Refresh");
        popoutRefreshBtn.setToolTipText("Reload latest definition directly from the database (F5)");
        Runnable doRefresh = () -> {
            if (dbManager == null || dbManager.connection == null) {
                dialogStatusLabel.setText("❌ Not connected to a database.");
                dialogStatusLabel.setForeground(new Color(239, 68, 68));
                return;
            }
            final int prevCaret = popoutArea.getCaretPosition();
            popoutRefreshBtn.setEnabled(false);
            dialogStatusLabel.setText("⏳ Reloading latest definition from database...");
            dialogStatusLabel.setForeground(new Color(234, 179, 8));

            new SwingWorker<String, Void>() {
                private String err = null;
                @Override
                protected String doInBackground() {
                    try {
                        return fetchLatestDefinitionFromDb(dbManager.connection, title);
                    } catch (Exception ex) {
                        err = ex.getMessage();
                        return null;
                    }
                }
                @Override
                protected void done() {
                    popoutRefreshBtn.setEnabled(true);
                    if (err != null) {
                        dialogStatusLabel.setText("❌ Refresh error: " + err);
                        dialogStatusLabel.setForeground(new Color(239, 68, 68));
                        return;
                    }
                    try {
                        String fresh = get();
                        if (fresh == null || fresh.trim().isEmpty()) {
                            dialogStatusLabel.setText("❌ Object not found in database.");
                            dialogStatusLabel.setForeground(new Color(239, 68, 68));
                            return;
                        }
                        objectDefinitions.put(title, fresh);
                        popoutArea.setText(fresh);
                        popoutArea.setCaretPosition(Math.min(prevCaret, fresh.length()));
                        popoutFindBar.refreshIfOpen();
                        dialogStatusLabel.setText("✅ Refreshed latest definition from database!");
                        dialogStatusLabel.setForeground(new Color(16, 185, 129));
                        if (currentSelectedKey != null && currentSelectedKey.equals(title) && editorArea != null) {
                            currentOriginalDefinition = fresh;
                            editorArea.setText(fresh);
                            if (findBar != null) findBar.refreshIfOpen();
                            showEditorSuccess("✅ Refreshed latest definition for '" + title + "' from database.");
                        }
                        updateDynamicDependencies(title, fresh);
                    } catch (Exception ex) {
                        dialogStatusLabel.setText("❌ Refresh error: " + ex.getMessage());
                        dialogStatusLabel.setForeground(new Color(239, 68, 68));
                    }
                }
            }.execute();
        };
        popoutRefreshBtn.addActionListener(e -> doRefresh.run());

        // F5 shortcut inside popout
        KeyStroke f5 = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
        dialog.getRootPane().getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(f5, "refreshPopout");
        dialog.getRootPane().getActionMap().put("refreshPopout", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (popoutRefreshBtn.isEnabled()) doRefresh.run();
            }
        });

        JButton popoutFindBtn = new JButton("🔍 Find");
        popoutFindBtn.setToolTipText("Search inside this definition (Ctrl+F)");
        popoutFindBtn.addActionListener(e -> popoutFindBar.openFindBar());

        JButton popoutCopyBtn = new JButton("📋 Copy");
        popoutCopyBtn.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(popoutArea.getText()), null);
            dialogStatusLabel.setText("📋 Copied to clipboard.");
            dialogStatusLabel.setForeground(new Color(16, 185, 129));
        });

        JButton closeBtn = new JButton("Close");
        closeBtn.addActionListener(e -> dialog.dispose());

        btnPanel.add(popoutSaveBtn);
        btnPanel.add(popoutRefreshBtn);
        btnPanel.add(popoutFindBtn);
        btnPanel.add(popoutCopyBtn);
        btnPanel.add(closeBtn);
        bottomPanel.add(btnPanel, BorderLayout.SOUTH);

        dialog.add(bottomPanel, BorderLayout.SOUTH);

        dialog.pack();
        dialog.setMinimumSize(new Dimension(650, 450));
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    // Getters for Testing and Verification
    public List<String> getAllTables() { return Collections.unmodifiableList(allTables); }
    public List<String> getAllViews() { return Collections.unmodifiableList(allViews); }
    public List<String> getAllFunctions() { return Collections.unmodifiableList(allFunctions); }
    public List<String> getAllProcedures() { return Collections.unmodifiableList(allProcedures); }
    public List<String> getAllTriggers() { return Collections.unmodifiableList(allTriggers); }
    public Map<String, String> getObjectDefinitions() { return Collections.unmodifiableMap(objectDefinitions); }
    public Map<String, List<String>> getFunctionDependencies() { return Collections.unmodifiableMap(functionDependencies); }
    public Map<String, List<String>> getTableUsedByFunctions() { return Collections.unmodifiableMap(tableUsedByFunctions); }
    public RSyntaxTextArea getEditorArea() { return editorArea; }
    public EditorFindBar getFindBar() { return findBar; }
    public JButton getSaveBtn() { return saveBtn; }
    public JButton getRefreshDefBtn() { return refreshDefBtn; }
    public JTree getTree() { return tree; }
    public String getCurrentSelectedKey() { return currentSelectedKey; }

    public void putObjectDefinition(String key, String ddl) {
        objectDefinitions.put(key, ddl);
    }

    public void addFunctionForTesting(String funcName, String ddl) {
        if (!allFunctions.contains(funcName)) allFunctions.add(funcName);
        functionDependencies.putIfAbsent(funcName, new ArrayList<>());
        objectDefinitions.put("Function: " + funcName, ddl);
    }

    public void addProcedureForTesting(String procName, String ddl) {
        if (!allProcedures.contains(procName)) allProcedures.add(procName);
        procedureDependencies.putIfAbsent(procName, new ArrayList<>());
        objectDefinitions.put("Procedure: " + procName, ddl);
    }

    public void addTableForTesting(String tableName, String ddl) {
        if (!allTables.contains(tableName)) allTables.add(tableName);
        tableUsedByFunctions.putIfAbsent(tableName, new ArrayList<>());
        tableUsedByProcedures.putIfAbsent(tableName, new ArrayList<>());
        tableUsedByViews.putIfAbsent(tableName, new ArrayList<>());
        objectDefinitions.put("Table: " + tableName, ddl);
    }
}
