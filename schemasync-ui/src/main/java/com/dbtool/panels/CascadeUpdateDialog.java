package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.DatabaseManager.CascadeUpdatePlan;
import com.dbtool.DatabaseManager.CascadeUpdateRowNode;
import com.dbtool.DatabaseManager.CascadeUpdateTableMapping;
import com.dbtool.DatabaseManager.PreparedUpdate;
import com.dbtool.util.ThemeManager;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rtextarea.RTextScrollPane;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.*;
import java.util.List;

/**
 * Enterprise Multi-Table Cascade Update Studio.
 * Enables updating attributes (e.g. first_name) or primary/foreign key IDs
 * across all related database tables linked by foreign keys and relational constraints
 * inside an atomic, rollback-safe transaction.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class CascadeUpdateDialog extends JDialog {

    private final DatabaseManager dbManager;
    private CascadeUpdatePlan plan;
    private final Runnable onSuccessCallback;

    // Top configuration bar
    private com.dbtool.ui.components.SearchableComboBox<String> tableCombo;
    private com.dbtool.ui.components.SearchableComboBox<String> columnCombo;
    private JTextField filterField;
    private JTextField newValField;
    private JButton addFieldBtn;
    private JCheckBox traceLinkedCheck;
    private JCheckBox bypassFkCheck;
    private JButton analyzeBtn;
    private JPanel extraFieldsBar;

    // Async progress / status banner
    private JPanel progressBanner;
    private JLabel progressLabel;
    private JProgressBar progressBar;
    private JButton cancelTraceBtn;
    private JButton executeBtn;
    private volatile java.util.concurrent.atomic.AtomicBoolean activeCancelFlag;
    private volatile SwingWorker<?, ?> activeWorker;

    // Header Badges
    private JLabel totalBadge;
    private JLabel tableBadge;
    private JLabel modeBadge;

    // Main tabs
    private JTree dependencyTree;
    private DefaultTableModel recordDetailsModel;
    private JTable recordDetailsTable;
    private JLabel selectedNodeInfoLabel;

    private DefaultTableModel mappingTableModel;
    private JTable mappingTable;

    private RSyntaxTextArea sqlArea;
    private DefaultTableModel summaryModel;

    // Initial state
    private String currentTable;
    private List<Map<String, Object>> currentRows;
    private String currentColumn;
    private Object currentNewVal;
    private boolean traceForeignKeys = true;
    private boolean autoTraceOnOpen = false;
    private final Map<String, Object> extraFieldUpdates = new LinkedHashMap<>();

    public CascadeUpdateDialog(Frame owner, DatabaseManager dbManager, CascadeUpdatePlan initialPlan, Runnable onSuccessCallback) {
        super(owner, "⚡ Multi-Table Cascade Update & Linked Records Studio", true);
        this.dbManager = dbManager;
        this.plan = initialPlan;
        this.onSuccessCallback = onSuccessCallback;
        if (initialPlan != null) {
            this.currentTable = initialPlan.rootTable;
            this.currentRows = initialPlan.rootTargetRows;
            if (!initialPlan.fieldUpdates.isEmpty()) {
                Iterator<Map.Entry<String, Object>> it = initialPlan.fieldUpdates.entrySet().iterator();
                Map.Entry<String, Object> first = it.next();
                this.currentColumn = first.getKey();
                this.currentNewVal = first.getValue();
                while (it.hasNext()) {
                    Map.Entry<String, Object> extra = it.next();
                    this.extraFieldUpdates.put(extra.getKey(), extra.getValue());
                }
            }
        }
        initDialog();
    }

    public CascadeUpdateDialog(Frame owner, DatabaseManager dbManager, String table,
                               List<Map<String, Object>> rows, String column, Object newVal,
                               Runnable onSuccessCallback) {
        this(owner, dbManager, table, rows,
                column != null ? buildSingleFieldMap(column, newVal) : Collections.emptyMap(),
                true,
                onSuccessCallback);
    }

    public CascadeUpdateDialog(Frame owner, DatabaseManager dbManager, String table,
                               List<Map<String, Object>> rows, Map<String, Object> fieldUpdates,
                               Runnable onSuccessCallback) {
        this(owner, dbManager, table, rows, fieldUpdates, true, onSuccessCallback);
    }

    public CascadeUpdateDialog(Frame owner, DatabaseManager dbManager, String table,
                               List<Map<String, Object>> rows, Map<String, Object> fieldUpdates,
                               boolean traceForeignKeys,
                               Runnable onSuccessCallback) {
        super(owner, "⚡ Multi-Table Cascade Update & Linked Records Studio", true);
        this.dbManager = dbManager;
        this.currentTable = table;
        this.currentRows = rows != null ? rows : new ArrayList<>();
        this.traceForeignKeys = traceForeignKeys;
        this.onSuccessCallback = onSuccessCallback;

        Map<String, Object> sanitized = new LinkedHashMap<>();
        if (fieldUpdates != null) {
            for (Map.Entry<String, Object> e : fieldUpdates.entrySet()) {
                if (e.getKey() != null && !e.getKey().trim().isEmpty()) {
                    sanitized.put(e.getKey().trim(), e.getValue());
                }
            }
        }
        if (!sanitized.isEmpty()) {
            Iterator<Map.Entry<String, Object>> it = sanitized.entrySet().iterator();
            Map.Entry<String, Object> first = it.next();
            this.currentColumn = first.getKey();
            this.currentNewVal = first.getValue();
            while (it.hasNext()) {
                Map.Entry<String, Object> extra = it.next();
                this.extraFieldUpdates.put(extra.getKey(), extra.getValue());
            }
        }

        if (table != null && !this.currentRows.isEmpty() && !sanitized.isEmpty()) {
            this.autoTraceOnOpen = true;
        }

        initDialog();
    }

    private static Map<String, Object> buildSingleFieldMap(String column, Object newVal) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put(column, newVal);
        return map;
    }

    private void initDialog() {
        setSize(1020, 720);
        setLocationRelativeTo(getOwner());
        setLayout(new BorderLayout());

        initComponents();
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cancelActiveTrace();
            }
        });
        if (plan != null) {
            populateUIFromPlan();
        } else if (autoTraceOnOpen) {
            SwingUtilities.invokeLater(this::executeAnalysisAndBuildPlan);
        }
    }

    private void cancelActiveTrace() {
        if (activeCancelFlag != null) {
            activeCancelFlag.set(true);
        }
        if (activeWorker != null && !activeWorker.isDone()) {
            activeWorker.cancel(true);
        }
    }

    private void initComponents() {
        // --- 1. Top Header Banner ---
        JPanel headerPanel = new JPanel(new BorderLayout(10, 10));
        headerPanel.setBorder(new EmptyBorder(12, 16, 12, 16));
        headerPanel.setBackground(ThemeManager.isDarkMode() ? new Color(30, 41, 59) : new Color(248, 250, 252));

        JPanel titleBox = new JPanel(new GridLayout(2, 1, 2, 2));
        titleBox.setOpaque(false);
        JLabel titleLabel = new JLabel("⚡ Multi-Table Cascade Update & Linked Records Studio");
        titleLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 16));

        JLabel subtitleLabel = new JLabel("Update attributes (e.g. first_name) or IDs across all related database tables linked by foreign keys in an atomic transaction.");
        subtitleLabel.setFont(ThemeManager.getUiFont(Font.PLAIN, 12));
        subtitleLabel.setForeground(Color.GRAY);

        titleBox.add(titleLabel);
        titleBox.add(subtitleLabel);

        JPanel badgesPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        badgesPanel.setOpaque(false);

        totalBadge = new JLabel("  0 Records Affected  ");
        totalBadge.setOpaque(true);
        totalBadge.setBackground(new Color(16, 185, 129));
        totalBadge.setForeground(Color.WHITE);
        totalBadge.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        totalBadge.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        tableBadge = new JLabel("  0 Tables Involved  ");
        tableBadge.setOpaque(true);
        tableBadge.setBackground(new Color(59, 130, 246));
        tableBadge.setForeground(Color.WHITE);
        tableBadge.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        tableBadge.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        modeBadge = new JLabel("  Mode: Linked Attributes  ");
        modeBadge.setOpaque(true);
        modeBadge.setBackground(new Color(139, 92, 246));
        modeBadge.setForeground(Color.WHITE);
        modeBadge.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        modeBadge.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));

        badgesPanel.add(totalBadge);
        badgesPanel.add(tableBadge);
        badgesPanel.add(modeBadge);

        headerPanel.add(titleBox, BorderLayout.WEST);
        headerPanel.add(badgesPanel, BorderLayout.EAST);

        // --- 2. Top Control / Target Bar ---
        JPanel controlBar = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 10, 6));
        controlBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeManager.isDarkMode() ? new Color(51, 65, 85) : new Color(226, 232, 240)),
                new EmptyBorder(4, 10, 4, 10)
        ));

        controlBar.add(new JLabel("Root Table:"));
        List<String> allTables = dbManager != null ? dbManager.getTableNames() : new ArrayList<>();
        tableCombo = new com.dbtool.ui.components.SearchableComboBox<>(allTables);
        tableCombo.setPreferredSize(new Dimension(170, 28));
        if (currentTable != null) tableCombo.setSelectedItem(currentTable);
        tableCombo.addActionListener(e -> {
            if (!tableCombo.isAdjusting) {
                extraFieldUpdates.clear();
                refreshExtraFieldsBar();
                updateColumnsForSelectedTable();
            }
        });
        controlBar.add(tableCombo);

        controlBar.add(new JLabel("Field to Update:"));
        columnCombo = new com.dbtool.ui.components.SearchableComboBox<>();
        columnCombo.setPreferredSize(new Dimension(180, 28));
        columnCombo.setToolTipText("Type to search columns or select from dropdown");
        updateColumnsForSelectedTable();
        if (currentColumn != null) columnCombo.setSelectedItem(currentColumn);
        controlBar.add(columnCombo);

        controlBar.add(new JLabel("Target / Filter:"));
        String filterText = (currentRows != null && !currentRows.isEmpty())
                ? currentRows.size() + " selected record(s)"
                : "id = 1";
        filterField = new JTextField(filterText, 12);
        filterField.setToolTipText("Filter criteria or row count to target in the root table");
        controlBar.add(filterField);

        controlBar.add(new JLabel("New Value:"));
        newValField = new JTextField(currentNewVal != null ? currentNewVal.toString() : "", 14);
        newValField.setToolTipText("Proposed new value to cascade across linked tables (press Enter to re-analyze)");
        newValField.addActionListener(e -> executeAnalysisAndBuildPlan());
        controlBar.add(newValField);

        addFieldBtn = new JButton("+ Add Column");
        addFieldBtn.setToolTipText("Add another column to update in the same cascade transaction");
        addFieldBtn.setFocusPainted(false);
        addFieldBtn.addActionListener(e -> promptAndAddExtraColumn());
        controlBar.add(addFieldBtn);

        traceLinkedCheck = new JCheckBox("Trace Linked Tables", traceForeignKeys);
        traceLinkedCheck.setToolTipText("Uncheck to update only the target table row(s) without tracing foreign keys");
        traceLinkedCheck.addActionListener(e -> executeAnalysisAndBuildPlan());
        controlBar.add(traceLinkedCheck);

        bypassFkCheck = new JCheckBox("Bypass FK Checks", false);
        bypassFkCheck.setToolTipText("Temporarily disable foreign key checks during this transaction (automatically re-enabled afterward, even on failure)");
        controlBar.add(bypassFkCheck);

        analyzeBtn = new JButton("⚡ Analyze & Trace Linked Records");
        analyzeBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        analyzeBtn.setBackground(new Color(59, 130, 246));
        analyzeBtn.setForeground(Color.WHITE);
        analyzeBtn.addActionListener(e -> executeAnalysisAndBuildPlan());
        controlBar.add(analyzeBtn);

        extraFieldsBar = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 8, 4));
        extraFieldsBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeManager.isDarkMode() ? new Color(51, 65, 85) : new Color(226, 232, 240)),
                new EmptyBorder(2, 12, 4, 12)
        ));
        refreshExtraFieldsBar();

        // Non-blocking progress / truncation banner
        progressBanner = new JPanel(new BorderLayout(10, 0));
        progressBanner.setBorder(new EmptyBorder(6, 14, 6, 14));
        progressBanner.setBackground(ThemeManager.isDarkMode() ? new Color(30, 58, 138) : new Color(219, 234, 254));
        progressLabel = new JLabel("⏳ Analyzing linked records...");
        progressLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        progressLabel.setForeground(ThemeManager.isDarkMode() ? Color.WHITE : new Color(30, 64, 175));
        progressBar = new JProgressBar();
        progressBar.setIndeterminate(true);
        progressBar.setPreferredSize(new Dimension(140, 14));
        cancelTraceBtn = new JButton("✕ Cancel Trace");
        cancelTraceBtn.setFocusPainted(false);
        cancelTraceBtn.addActionListener(e -> cancelActiveTrace());
        JPanel progressRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        progressRight.setOpaque(false);
        progressRight.add(progressBar);
        progressRight.add(cancelTraceBtn);
        progressBanner.add(progressLabel, BorderLayout.CENTER);
        progressBanner.add(progressRight, BorderLayout.EAST);
        progressBanner.setVisible(false);

        JPanel controlsStack = new JPanel(new BorderLayout());
        controlsStack.add(controlBar, BorderLayout.NORTH);
        controlsStack.add(extraFieldsBar, BorderLayout.CENTER);
        controlsStack.add(progressBanner, BorderLayout.SOUTH);

        JPanel northContainer = new JPanel(new BorderLayout());
        northContainer.add(headerPanel, BorderLayout.NORTH);
        northContainer.add(controlsStack, BorderLayout.SOUTH);
        add(northContainer, BorderLayout.NORTH);

        // --- 3. Main Center Tabs ---
        JTabbedPane tabbedPane = new JTabbedPane();

        // Tab 1: Dependency Tree & Field Diffs
        tabbedPane.addTab("🌳 Linked Dependency Tree & Preview", createTreeTab());

        // Tab 2: Column & Table Mapping Configurator
        tabbedPane.addTab("⚙️ Column & Table Mapping Configurator", createConfigTab());

        // Tab 3: Generated SQL Transaction Script
        tabbedPane.addTab("📜 Generated SQL Script", createScriptTab());

        // Tab 4: Affected Tables Breakdown
        tabbedPane.addTab("📊 Affected Tables Breakdown", createSummaryTab());

        add(tabbedPane, BorderLayout.CENTER);

        // --- 4. Bottom Button Bar ---
        JPanel buttonBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
        buttonBar.setBorder(new EmptyBorder(6, 12, 10, 12));

        JButton copyScriptBtn = new JButton("📋 Copy SQL Script");
        copyScriptBtn.addActionListener(e -> {
            if (plan != null && plan.fullScript != null) {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(plan.fullScript), null);
                JOptionPane.showMessageDialog(this, "SQL cascade update script copied to clipboard!", "Copied", JOptionPane.INFORMATION_MESSAGE);
            }
        });

        executeBtn = new JButton("⚡ Execute Cascade Update (Safe Transaction)");
        executeBtn.setFont(executeBtn.getFont().deriveFont(Font.BOLD));
        executeBtn.setBackground(new Color(16, 185, 129)); // emerald green
        executeBtn.setForeground(Color.WHITE);
        executeBtn.setFocusPainted(false);
        executeBtn.addActionListener(e -> executeCascadeUpdate());

        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(e -> {
            cancelActiveTrace();
            dispose();
        });

        buttonBar.add(copyScriptBtn);
        buttonBar.add(cancelBtn);
        buttonBar.add(executeBtn);

        add(buttonBar, BorderLayout.SOUTH);
    }

    private void updateColumnsForSelectedTable() {
        String tbl = tableCombo.getSelectedText();
        if (tbl != null && !tbl.isEmpty() && dbManager != null) {
            List<String> cols = dbManager.getColumnNames(tbl);
            columnCombo.setAllItems(cols);
            if (!cols.isEmpty()) {
                columnCombo.setSelectedItem(cols.get(0));
            }
        } else {
            columnCombo.setAllItems(Collections.emptyList());
        }
    }

    private void refreshExtraFieldsBar() {
        if (extraFieldsBar == null) return;
        extraFieldsBar.removeAll();
        if (extraFieldUpdates.isEmpty()) {
            extraFieldsBar.setVisible(false);
        } else {
            extraFieldsBar.setVisible(true);
            JLabel lbl = new JLabel("Additional Columns:");
            lbl.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
            lbl.setForeground(Color.GRAY);
            extraFieldsBar.add(lbl);

            for (Map.Entry<String, Object> entry : new ArrayList<>(extraFieldUpdates.entrySet())) {
                String col = entry.getKey();
                Object val = entry.getValue();
                String valDisplay = (val == null || val.toString().isEmpty()) ? "<NULL>" : val.toString();

                JPanel chip = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 1));
                chip.setOpaque(true);
                chip.setBackground(ThemeManager.isDarkMode() ? new Color(30, 58, 138) : new Color(219, 234, 254));
                chip.setBorder(BorderFactory.createLineBorder(ThemeManager.isDarkMode() ? new Color(59, 130, 246) : new Color(147, 197, 253)));

                JLabel text = new JLabel("⚡ " + col + " = " + valDisplay);
                text.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
                text.setForeground(ThemeManager.isDarkMode() ? Color.WHITE : new Color(30, 64, 175));
                chip.add(text);

                JButton rm = new JButton("✕");
                rm.setMargin(new Insets(0, 3, 0, 3));
                rm.setBorderPainted(false);
                rm.setContentAreaFilled(false);
                rm.setFocusPainted(false);
                rm.setForeground(ThemeManager.isDarkMode() ? new Color(248, 113, 113) : new Color(185, 28, 28));
                rm.setToolTipText("Remove " + col + " from this cascade update");
                rm.addActionListener(ev -> {
                    extraFieldUpdates.remove(col);
                    refreshExtraFieldsBar();
                    executeAnalysisAndBuildPlan();
                });
                chip.add(rm);
                extraFieldsBar.add(chip);
            }
        }
        extraFieldsBar.revalidate();
        extraFieldsBar.repaint();
    }

    private void promptAndAddExtraColumn() {
        String tbl = tableCombo.getSelectedText();
        if (tbl == null || tbl.isEmpty() || dbManager == null) {
            JOptionPane.showMessageDialog(this, "Please select a root table first.", "Table Required", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<String> allCols = dbManager.getColumnNames(tbl);
        if (allCols.isEmpty()) return;

        String primaryCol = columnCombo.getSelectedText();
        List<String> available = new ArrayList<>();
        for (String c : allCols) {
            if ((primaryCol == null || !c.equalsIgnoreCase(primaryCol)) && !extraFieldUpdates.containsKey(c)) {
                available.add(c);
            }
        }
        if (available.isEmpty()) {
            JOptionPane.showMessageDialog(this, "All columns of '" + tbl + "' are already included in this cascade update.", "No Remaining Columns", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        com.dbtool.ui.components.SearchableComboBox<String> pickCol = new com.dbtool.ui.components.SearchableComboBox<>(available);
        pickCol.setPreferredSize(new Dimension(220, 28));
        pickCol.setSelectedItem(available.get(0));

        JTextField pickVal = new JTextField(18);
        if (currentRows != null && !currentRows.isEmpty()) {
            Object existing = currentRows.get(0).get(available.get(0));
            if (existing != null) pickVal.setText(existing.toString());
        }
        pickCol.addActionListener(ev -> {
            if (!pickCol.isAdjusting && currentRows != null && !currentRows.isEmpty()) {
                String sel = pickCol.getSelectedText();
                if (!sel.isEmpty()) {
                    Object existing = currentRows.get(0).get(sel);
                    pickVal.setText(existing != null ? existing.toString() : "");
                }
            }
        });

        JPanel panel = new JPanel(new GridLayout(2, 2, 8, 8));
        panel.add(new JLabel("Column (type to search):"));
        panel.add(pickCol);
        panel.add(new JLabel("New Value:"));
        panel.add(pickVal);

        int res = JOptionPane.showConfirmDialog(this, panel, "+ Add Column to Cascade Update", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return;

        String chosen = pickCol.getSelectedText();
        if (chosen.isEmpty()) return;
        for (String c : allCols) {
            if (c.equalsIgnoreCase(chosen)) {
                chosen = c;
                break;
            }
        }
        if (primaryCol != null && chosen.equalsIgnoreCase(primaryCol)) {
            newValField.setText(pickVal.getText().trim());
        } else {
            extraFieldUpdates.put(chosen, pickVal.getText().trim());
        }
        refreshExtraFieldsBar();
        executeAnalysisAndBuildPlan();
    }

    private JPanel createTreeTab() {
        JPanel panel = new JPanel(new BorderLayout());

        DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode("Root Update Target");
        dependencyTree = new JTree(rootNode);
        dependencyTree.setRootVisible(false);
        dependencyTree.setShowsRootHandles(true);

        dependencyTree.setCellRenderer(new DefaultTreeCellRenderer() {
            @Override
            public Component getTreeCellRendererComponent(JTree tree, Object value, boolean sel, boolean expanded, boolean leaf, int row, boolean hasFocus) {
                super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
                if (value instanceof DefaultMutableTreeNode) {
                    Object userObj = ((DefaultMutableTreeNode) value).getUserObject();
                    if (userObj instanceof CascadeUpdateRowNode) {
                        CascadeUpdateRowNode node = (CascadeUpdateRowNode) userObj;
                        if (node.depth == 0) {
                            setText("🎯 " + node.getDisplayLabel() + " [TARGET RECORD]");
                            setFont(getFont().deriveFont(Font.BOLD));
                            setForeground(ThemeManager.isDarkMode() ? new Color(52, 211, 153) : new Color(5, 150, 105));
                        } else if (node.updateColumn != null) {
                            setText("🔗 " + node.getDisplayLabel() + " (Level " + node.depth + ")");
                            setFont(getFont().deriveFont(Font.PLAIN));
                        } else {
                            setText("⚪ " + node.tableName + " (Linked, no matching column update)");
                            setFont(getFont().deriveFont(Font.ITALIC));
                            setForeground(Color.GRAY);
                        }
                    }
                }
                return this;
            }
        });

        selectedNodeInfoLabel = new JLabel("Click any record node above to inspect its columns and relational constraint.");
        selectedNodeInfoLabel.setBorder(new EmptyBorder(6, 8, 6, 8));
        selectedNodeInfoLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 12));

        recordDetailsModel = new DefaultTableModel(new String[]{"Column Name", "Current / Old Value", "Proposed New Value"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        recordDetailsTable = new JTable(recordDetailsModel);
        recordDetailsTable.setRowHeight(24);

        // Custom renderer for updated column row highlighting
        recordDetailsTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                String colName = String.valueOf(table.getValueAt(row, 0));
                if (colName.startsWith("⚡ ")) {
                    if (!isSelected) {
                        c.setBackground(ThemeManager.isDarkMode() ? new Color(6, 78, 59) : new Color(209, 250, 229));
                        c.setForeground(ThemeManager.isDarkMode() ? new Color(110, 231, 183) : new Color(4, 120, 87));
                    }
                    setFont(getFont().deriveFont(Font.BOLD));
                } else {
                    if (!isSelected) {
                        c.setBackground(table.getBackground());
                        c.setForeground(table.getForeground());
                    }
                    setFont(getFont().deriveFont(Font.PLAIN));
                }
                return c;
            }
        });

        dependencyTree.addTreeSelectionListener(e -> {
            TreePath path = dependencyTree.getSelectionPath();
            if (path == null) return;
            DefaultMutableTreeNode selected = (DefaultMutableTreeNode) path.getLastPathComponent();
            if (selected.getUserObject() instanceof CascadeUpdateRowNode) {
                displayNodeDetails((CascadeUpdateRowNode) selected.getUserObject());
            }
        });

        JScrollPane treeScroll = new JScrollPane(dependencyTree);
        treeScroll.setBorder(BorderFactory.createTitledBorder("Relational Dependency Tree (Parents ➔ Children ➔ Grandchildren)"));

        JPanel detailsPanel = new JPanel(new BorderLayout());
        detailsPanel.add(selectedNodeInfoLabel, BorderLayout.NORTH);
        detailsPanel.add(new JScrollPane(recordDetailsTable), BorderLayout.CENTER);
        detailsPanel.setBorder(BorderFactory.createTitledBorder("Selected Record Column Details & Proposed Changes"));

        JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, treeScroll, detailsPanel);
        splitPane.setDividerLocation(300);
        splitPane.setResizeWeight(0.5);

        panel.add(splitPane, BorderLayout.CENTER);
        return panel;
    }

    private void displayNodeDetails(CascadeUpdateRowNode node) {
        selectedNodeInfoLabel.setText("Table: " + node.tableName + "  |  Relation: " + node.relationReason);
        recordDetailsModel.setRowCount(0);

        for (Map.Entry<String, Object> entry : node.allRowValues.entrySet()) {
            String col = entry.getKey();
            Object val = entry.getValue();

            boolean isUpdated = false;
            Object proposedVal = null;
            if (!node.columnUpdates.isEmpty()) {
                for (Map.Entry<String, Object> cu : node.columnUpdates.entrySet()) {
                    if (cu.getKey() != null && cu.getKey().equalsIgnoreCase(col)) {
                        isUpdated = true;
                        proposedVal = cu.getValue();
                        break;
                    }
                }
            } else if (node.updateColumn != null && col.equalsIgnoreCase(node.updateColumn)) {
                isUpdated = true;
                proposedVal = node.newValue;
            }
            boolean isKey = node.keyValues.containsKey(col);

            String colLabel = (isUpdated ? "⚡ " : (isKey ? "🔑 " : "")) + col;
            String oldValStr = val != null ? val.toString() : "<NULL>";
            String newValStr = isUpdated ? (proposedVal != null ? proposedVal.toString() : "<NULL>") : "-";

            recordDetailsModel.addRow(new Object[]{colLabel, oldValStr, newValStr});
        }
    }

    private JPanel createConfigTab() {
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(new EmptyBorder(8, 10, 8, 10));

        JLabel info = new JLabel("💡 Customize which tables participate in the cascade, map target column names per table, or provide custom new values:");
        info.setFont(ThemeManager.getUiFont(Font.PLAIN, 12));
        panel.add(info, BorderLayout.NORTH);

        String[] cols = {"Include?", "Table Name", "Link Relationship", "Column to Update", "New Value", "Records"};
        mappingTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public Class<?> getColumnClass(int col) {
                return col == 0 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(int row, int col) {
                return col == 0 || col == 3 || col == 4;
            }
        };

        mappingTable = new JTable(mappingTableModel);
        mappingTable.setRowHeight(28);
        mappingTable.getColumnModel().getColumn(0).setMaxWidth(70);
        mappingTable.getColumnModel().getColumn(5).setMaxWidth(90);

        panel.add(new JScrollPane(mappingTable), BorderLayout.CENTER);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        JButton selAllBtn = new JButton("Select All");
        JButton deselAllBtn = new JButton("Deselect All");
        JButton applyConfigBtn = new JButton("🔄 Re-calculate Plan & Script");
        applyConfigBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        applyConfigBtn.setBackground(new Color(59, 130, 246));
        applyConfigBtn.setForeground(Color.WHITE);

        selAllBtn.addActionListener(e -> toggleAllMappings(true));
        deselAllBtn.addActionListener(e -> toggleAllMappings(false));
        applyConfigBtn.addActionListener(e -> applyMappingChangesAndRecalculate());

        toolbar.add(selAllBtn);
        toolbar.add(deselAllBtn);
        toolbar.add(applyConfigBtn);

        panel.add(toolbar, BorderLayout.SOUTH);
        return panel;
    }

    private void toggleAllMappings(boolean select) {
        for (int r = 0; r < mappingTableModel.getRowCount(); r++) {
            mappingTableModel.setValueAt(select, r, 0);
        }
    }

    private void applyMappingChangesAndRecalculate() {
        if (plan == null) return;

        Map<String, String> columnOverrides = new LinkedHashMap<>();
        Map<String, Object> valueOverrides = new LinkedHashMap<>();
        Set<String> excluded = new HashSet<>();

        for (int r = 0; r < mappingTableModel.getRowCount(); r++) {
            boolean inc = (Boolean) mappingTableModel.getValueAt(r, 0);
            String tbl = (String) mappingTableModel.getValueAt(r, 1);
            String targetCol = (String) mappingTableModel.getValueAt(r, 3);
            String newValStr = (String) mappingTableModel.getValueAt(r, 4);

            CascadeUpdateTableMapping m = plan.tableMappings.get(tbl);
            if (m != null) {
                m.isIncluded = inc;
                if (!inc) {
                    excluded.add(tbl);
                }
                m.columnUpdates.clear();
                if (targetCol != null && !targetCol.trim().isEmpty() && !targetCol.equalsIgnoreCase("<Skip>")) {
                    String[] colsArr = targetCol.split(",");
                    String[] valsArr = newValStr != null ? newValStr.split(",", colsArr.length) : new String[0];
                    for (int idx = 0; idx < colsArr.length; idx++) {
                        String cName = colsArr[idx].trim();
                        if (cName.isEmpty()) continue;
                        String vStr = idx < valsArr.length ? valsArr[idx].trim() : (valsArr.length > 0 ? valsArr[valsArr.length - 1].trim() : "");
                        m.columnUpdates.put(cName, vStr);
                    }
                    if (!m.columnUpdates.isEmpty()) {
                        Map.Entry<String, Object> firstEntry = m.columnUpdates.entrySet().iterator().next();
                        m.targetColumn = firstEntry.getKey();
                        m.newValue = firstEntry.getValue();
                    } else {
                        m.targetColumn = null;
                        m.newValue = null;
                    }
                } else {
                    m.targetColumn = null;
                    m.newValue = null;
                }
                columnOverrides.put(tbl, m.targetColumn);
                valueOverrides.put(tbl, m.newValue);
            }
        }

        dbManager.regenerateCascadeUpdateScript(plan);
        populateUIFromPlan();
        JOptionPane.showMessageDialog(this, "Plan and SQL script recalculated successfully!", "Recalculated", JOptionPane.INFORMATION_MESSAGE);
    }

    private JPanel createScriptTab() {
        JPanel panel = new JPanel(new BorderLayout());
        sqlArea = new RSyntaxTextArea(plan != null ? plan.fullScript : "");
        sqlArea.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_SQL);
        sqlArea.setEditable(false);
        sqlArea.setFont(new Font("Consolas", Font.PLAIN, 13));

        RTextScrollPane scroll = new RTextScrollPane(sqlArea);
        panel.add(scroll, BorderLayout.CENTER);

        JLabel info = new JLabel("💡 All statements execute in a single database transaction. If any statement fails, changes are completely rolled back.");
        info.setBorder(new EmptyBorder(8, 10, 8, 10));
        panel.add(info, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel createSummaryTab() {
        JPanel panel = new JPanel(new BorderLayout());
        String[] cols = {"Table Name", "Role in Cascade", "Column Updated", "Target New Value", "Affected Records"};
        summaryModel = new DefaultTableModel(cols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };

        JTable summaryTable = new JTable(summaryModel);
        summaryTable.setRowHeight(26);
        panel.add(new JScrollPane(summaryTable), BorderLayout.CENTER);

        return panel;
    }

    private void executeAnalysisAndBuildPlan() {
        String tbl = tableCombo.getSelectedText();
        String col = columnCombo.getSelectedText();
        String newVal = newValField.getText().trim();

        if (tbl == null || tbl.isEmpty() || col == null || col.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please select both a table and a field to update.", "Input Required", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Cancel any previous in-flight trace before starting a new one
        cancelActiveTrace();

        final String filter = filterField.getText().trim();
        final boolean shouldTraceFks = traceLinkedCheck == null || traceLinkedCheck.isSelected();
        final Map<String, Object> fieldUpdates = new LinkedHashMap<>();
        fieldUpdates.put(col, newVal);
        for (Map.Entry<String, Object> extra : extraFieldUpdates.entrySet()) {
            if (extra.getKey() != null && !extra.getKey().equalsIgnoreCase(col)) {
                fieldUpdates.put(extra.getKey(), extra.getValue());
            }
        }

        final java.util.concurrent.atomic.AtomicBoolean cancelFlag = new java.util.concurrent.atomic.AtomicBoolean(false);
        this.activeCancelFlag = cancelFlag;

        progressBanner.setBackground(ThemeManager.isDarkMode() ? new Color(30, 58, 138) : new Color(219, 234, 254));
        progressLabel.setForeground(ThemeManager.isDarkMode() ? Color.WHITE : new Color(30, 64, 175));
        progressLabel.setText(shouldTraceFks
                ? "⏳ Tracing linked records for '" + tbl + "' (click Cancel Trace to stop)..."
                : "⏳ Building update plan for '" + tbl + "'...");
        progressBar.setVisible(true);
        cancelTraceBtn.setVisible(true);
        progressBanner.setVisible(true);
        if (executeBtn != null) executeBtn.setEnabled(false);
        if (analyzeBtn != null) analyzeBtn.setEnabled(false);

        SwingWorker<CascadeUpdatePlan, Void> worker = new SwingWorker<CascadeUpdatePlan, Void>() {
            private String warningMessage = null;

            @Override
            protected CascadeUpdatePlan doInBackground() throws Exception {
                List<Map<String, Object>> targetRows = null;

                boolean isSelectedRowsPlaceholder = filter.matches("^\\d+\\s+selected\\s+record\\(s\\)$");
                if (isSelectedRowsPlaceholder && currentRows != null && !currentRows.isEmpty()
                        && currentTable != null && tbl.equalsIgnoreCase(currentTable)) {
                    targetRows = currentRows;
                } else if (!filter.isEmpty() && !isSelectedRowsPlaceholder) {
                    // User provided an explicit filter or ID condition - query directly from database
                    targetRows = new ArrayList<>();
                    String whereClause = filter;
                    if (whereClause.toLowerCase().startsWith("where ")) {
                        whereClause = whereClause.substring(6).trim();
                    } else if (whereClause.matches("^\\d+$")) {
                        List<String> pks = dbManager.getPrimaryKeys(tbl);
                        if (!pks.isEmpty()) {
                            whereClause = dbManager.quoteColumnName(pks.get(0)) + " = " + whereClause;
                        }
                    }
                    String query = "SELECT * FROM " + dbManager.quoteTableName(tbl) + " WHERE " + whereClause;
                    try (java.sql.Statement stmt = dbManager.connection.createStatement()) {
                        stmt.setMaxRows(1000);
                        try (java.sql.ResultSet rs = stmt.executeQuery(query)) {
                            java.sql.ResultSetMetaData md = rs.getMetaData();
                            int cc = md.getColumnCount();
                            while (rs.next() && !cancelFlag.get()) {
                                Map<String, Object> row = new LinkedHashMap<>();
                                for (int c = 1; c <= cc; c++) {
                                    row.put(md.getColumnName(c), rs.getObject(c));
                                }
                                targetRows.add(row);
                            }
                        }
                    }
                } else if (currentRows != null && !currentRows.isEmpty()) {
                    targetRows = currentRows;
                } else {
                    // No filter and no current table selection: query rows from the table (up to 1000)
                    targetRows = new ArrayList<>();
                    String query = "SELECT * FROM " + dbManager.quoteTableName(tbl);
                    try (java.sql.Statement stmt = dbManager.connection.createStatement()) {
                        stmt.setMaxRows(1000);
                        try (java.sql.ResultSet rs = stmt.executeQuery(query)) {
                            java.sql.ResultSetMetaData md = rs.getMetaData();
                            int cc = md.getColumnCount();
                            while (rs.next() && !cancelFlag.get()) {
                                Map<String, Object> row = new LinkedHashMap<>();
                                for (int c = 1; c <= cc; c++) {
                                    row.put(md.getColumnName(c), rs.getObject(c));
                                }
                                targetRows.add(row);
                            }
                        }
                    }
                }

                if (targetRows.isEmpty()) {
                    warningMessage = "No records found matching the criteria in " + tbl;
                    return null;
                }

                return dbManager.buildCascadeUpdatePlan(
                        tbl, targetRows, fieldUpdates, null, null, null, shouldTraceFks, cancelFlag);
            }

            @Override
            protected void done() {
                if (activeCancelFlag != cancelFlag) {
                    return; // Superseded by a newer analysis request
                }
                if (executeBtn != null) executeBtn.setEnabled(true);
                if (analyzeBtn != null) analyzeBtn.setEnabled(true);
                progressBar.setVisible(false);
                cancelTraceBtn.setVisible(false);

                try {
                    if (isCancelled() && !cancelFlag.get()) {
                        progressBanner.setVisible(false);
                        return;
                    }
                    CascadeUpdatePlan built = get();
                    if (warningMessage != null) {
                        progressBanner.setVisible(false);
                        JOptionPane.showMessageDialog(CascadeUpdateDialog.this, warningMessage, "No Records Found", JOptionPane.WARNING_MESSAGE);
                        return;
                    }
                    if (built != null) {
                        CascadeUpdateDialog.this.plan = built;
                        populateUIFromPlan();
                        if (built.cancelled) {
                            progressBanner.setBackground(ThemeManager.isDarkMode() ? new Color(120, 53, 15) : new Color(254, 243, 199));
                            progressLabel.setForeground(ThemeManager.isDarkMode() ? new Color(253, 224, 71) : new Color(146, 64, 14));
                            progressLabel.setText("⚠️ Trace was cancelled early. Showing records discovered so far (uncheck 'Trace Linked Tables' for target table only).");
                            progressBanner.setVisible(true);
                        } else if (built.truncated) {
                            progressBanner.setBackground(ThemeManager.isDarkMode() ? new Color(120, 53, 15) : new Color(254, 243, 199));
                            progressLabel.setForeground(ThemeManager.isDarkMode() ? new Color(253, 224, 71) : new Color(146, 64, 14));
                            progressLabel.setText("⚠️ " + built.truncationReason + " Review the affected tables before executing.");
                            progressBanner.setVisible(true);
                        } else {
                            progressBanner.setVisible(false);
                        }
                    } else {
                        progressBanner.setVisible(false);
                    }
                } catch (java.util.concurrent.CancellationException ce) {
                    progressBanner.setVisible(false);
                } catch (Exception ex) {
                    progressBanner.setVisible(false);
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(CascadeUpdateDialog.this,
                            "Failed to analyze cascade update plan:\n" + cause.getMessage(),
                            "Analysis Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        };
        this.activeWorker = worker;
        worker.execute();
    }

    private void populateUIFromPlan() {
        if (plan == null) return;

        // 1. Badges
        totalBadge.setText("  " + plan.totalRows + " Records Affected  ");
        tableBadge.setText("  " + plan.tableCounts.size() + " Table(s) Involved  ");
        modeBadge.setText("  Mode: " + (plan.isKeyCascade ? "Key Cascade" : "Linked Attributes") + "  ");

        // 2. Tree
        DefaultMutableTreeNode rootGroup = new DefaultMutableTreeNode("Root Target Group (" + plan.rootTable + ")");
        for (CascadeUpdateRowNode rootNode : plan.rootNodes) {
            rootGroup.add(buildTreeNode(rootNode));
        }
        DefaultTreeModel treeModel = (DefaultTreeModel) dependencyTree.getModel();
        treeModel.setRoot(rootGroup);
        for (int i = 0; i < dependencyTree.getRowCount(); i++) {
            dependencyTree.expandRow(i);
        }
        if (rootGroup.getChildCount() > 0) {
            dependencyTree.setSelectionPath(new TreePath(((DefaultMutableTreeNode) rootGroup.getFirstChild()).getPath()));
        }

        // 3. Mapping Table
        mappingTableModel.setRowCount(0);
        for (Map.Entry<String, CascadeUpdateTableMapping> entry : plan.tableMappings.entrySet()) {
            CascadeUpdateTableMapping m = entry.getValue();
            String colSummary = formatMappingColumns(m);
            String valSummary = formatMappingValues(m);
            mappingTableModel.addRow(new Object[]{
                    m.isIncluded,
                    m.tableName,
                    m.linkRelationship,
                    colSummary,
                    valSummary,
                    m.affectedRowCount + " record(s)"
            });
        }

        // 4. Script
        sqlArea.setText(plan.fullScript);
        sqlArea.setCaretPosition(0);

        // 5. Summary Table
        summaryModel.setRowCount(0);
        for (Map.Entry<String, Integer> e : plan.tableCounts.entrySet()) {
            String tbl = e.getKey();
            int count = e.getValue();
            CascadeUpdateTableMapping m = plan.tableMappings.get(tbl);
            String role = tbl.equalsIgnoreCase(plan.rootTable) ? "🎯 Root Target" : "🔗 Referencing Child Table";
            String col = m != null ? formatMappingColumns(m) : "-";
            String val = m != null ? formatMappingValues(m) : "-";
            summaryModel.addRow(new Object[]{tbl, role, col, val, count});
        }
    }

    private String formatMappingColumns(CascadeUpdateTableMapping m) {
        if (m.columnUpdates != null && !m.columnUpdates.isEmpty()) {
            return String.join(", ", m.columnUpdates.keySet());
        }
        return m.targetColumn != null ? m.targetColumn : "<Skip>";
    }

    private String formatMappingValues(CascadeUpdateTableMapping m) {
        if (m.columnUpdates != null && !m.columnUpdates.isEmpty()) {
            List<String> vals = new ArrayList<>();
            for (Object v : m.columnUpdates.values()) {
                vals.add(v != null ? v.toString() : "<NULL>");
            }
            return String.join(", ", vals);
        }
        return m.newValue != null ? m.newValue.toString() : "";
    }

    private DefaultMutableTreeNode buildTreeNode(CascadeUpdateRowNode node) {
        DefaultMutableTreeNode treeNode = new DefaultMutableTreeNode(node);
        for (CascadeUpdateRowNode child : node.children) {
            treeNode.add(buildTreeNode(child));
        }
        return treeNode;
    }

    private void executeCascadeUpdate() {
        if (plan == null || plan.totalRows == 0) {
            JOptionPane.showMessageDialog(this, "No records found to update.", "Notice", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(this,
                "Are you sure you want to cascade update " + plan.totalRows + " record(s) across " +
                        plan.tableCounts.size() + " table(s)?\n\n" +
                        "All statements will be executed in a single atomic transaction.\n" +
                        "If any statement fails, the entire transaction will be rolled back safely with zero data corruption.",
                "Confirm Atomic Cascade Update",
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE);

        if (confirm != JOptionPane.YES_OPTION) return;

        boolean bypassFk = bypassFkCheck != null && bypassFkCheck.isSelected();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            dbManager.executeCascadeUpdatePlan(plan, bypassFk);
            setCursor(Cursor.getDefaultCursor());
            JOptionPane.showMessageDialog(this,
                    "Cascade update completed successfully!\n" +
                            plan.totalRows + " record(s) updated across " + plan.tableCounts.size() + " table(s).",
                    "Success", JOptionPane.INFORMATION_MESSAGE);

            if (onSuccessCallback != null) {
                onSuccessCallback.run();
            }
            dispose();
        } catch (Exception ex) {
            setCursor(Cursor.getDefaultCursor());
            if (isForeignKeyViolation(ex)) {
                handleForeignKeyViolation(ex);
            } else {
                JOptionPane.showMessageDialog(this,
                        "Cascade update failed and was safely rolled back:\n\n" + ex.getMessage(),
                        "Execution Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private static boolean isForeignKeyViolation(Throwable ex) {
        if (ex == null) return false;
        if (ex instanceof java.sql.SQLException) {
            String state = ((java.sql.SQLException) ex).getSQLState();
            if ("23503".equals(state)) return true;
        }
        String msg = ex.getMessage();
        if (msg == null) return false;
        String lower = msg.toLowerCase();
        return lower.contains("foreign key")
                || lower.contains("clé étrangère")
                || lower.contains("n'est pas présente")
                || lower.contains("fkey");
    }

    private void handleForeignKeyViolation(Exception ex) {
        String rootTable = plan != null ? plan.rootTable : tableCombo.getSelectedText();
        String primaryCol = columnCombo.getSelectedText();

        String parentTable = null;
        String parentCol = null;
        if (dbManager != null && dbManager.connection != null && rootTable != null && !rootTable.isEmpty()) {
            try {
                String cleanTable = rootTable.contains(".") ? rootTable.substring(rootTable.indexOf('.') + 1) : rootTable;
                try (java.sql.ResultSet rs = dbManager.connection.getMetaData().getImportedKeys(null, null, cleanTable)) {
                    while (rs.next()) {
                        String fkCol = rs.getString("FKCOLUMN_NAME");
                        if (primaryCol != null && primaryCol.equalsIgnoreCase(fkCol)) {
                            parentTable = rs.getString("PKTABLE_NAME");
                            parentCol = rs.getString("PKCOLUMN_NAME");
                            break;
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        List<String> options = new ArrayList<>();
        if (parentTable != null && parentCol != null) {
            options.add("Pick Valid Value from " + parentTable);
        }
        if (dbManager != null && dbManager.isPostgres()) {
            options.add("Force Update (Bypass FK)");
        }
        options.add("Cancel");

        String hint = (parentTable != null && parentCol != null)
                ? "\n\nColumn '" + primaryCol + "' references '" + parentTable + "." + parentCol + "'.\n" +
                  "You can pick an existing valid value from '" + parentTable + "' or force the update (requires superuser)."
                : "";

        int choice = JOptionPane.showOptionDialog(
                this,
                "Cascade update failed due to a Foreign Key constraint and was safely rolled back:\n\n" +
                        ex.getMessage() + hint,
                "Foreign Key Constraint Violation",
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.ERROR_MESSAGE,
                null,
                options.toArray(new String[0]),
                options.get(0)
        );
        if (choice < 0 || choice >= options.size()) return;
        String chosen = options.get(choice);

        if (parentTable != null && chosen.startsWith("Pick Valid Value from ")) {
            promptValidParentValue(parentTable, parentCol);
        } else if ("Force Update (Bypass FK)".equals(chosen)) {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            try {
                dbManager.executeCascadeUpdatePlan(plan, true);
                setCursor(Cursor.getDefaultCursor());
                JOptionPane.showMessageDialog(this,
                        "Cascade update completed successfully (with FK bypass)!\n" +
                                plan.totalRows + " record(s) updated.",
                        "Success", JOptionPane.INFORMATION_MESSAGE);
                if (onSuccessCallback != null) onSuccessCallback.run();
                dispose();
            } catch (Exception bypassEx) {
                setCursor(Cursor.getDefaultCursor());
                JOptionPane.showMessageDialog(this,
                        "Force update failed (PostgreSQL requires superuser/replication role to bypass FK triggers):\n\n" +
                                bypassEx.getMessage(),
                        "Execution Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void promptValidParentValue(String parentTable, String parentCol) {
        if (dbManager == null || dbManager.connection == null) return;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                try (java.sql.Statement st = dbManager.connection.createStatement();
                     java.sql.ResultSet rs = st.executeQuery("SELECT * FROM " + dbManager.quoteTableName(parentTable) + " LIMIT 200")) {
                    java.sql.ResultSetMetaData meta = rs.getMetaData();
                    int cols = meta.getColumnCount();
                    String[] headers = new String[cols];
                    int targetColIdx = 0;
                    for (int i = 0; i < cols; i++) {
                        headers[i] = meta.getColumnName(i + 1);
                        if (headers[i].equalsIgnoreCase(parentCol)) targetColIdx = i;
                    }
                    DefaultTableModel model = new DefaultTableModel(headers, 0) {
                        @Override public boolean isCellEditable(int r, int c) { return false; }
                    };
                    while (rs.next()) {
                        Object[] row = new Object[cols];
                        for (int i = 0; i < cols; i++) row[i] = rs.getObject(i + 1);
                        model.addRow(row);
                    }
                    return new Object[]{model, targetColIdx};
                }
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    Object[] res = get();
                    DefaultTableModel model = (DefaultTableModel) res[0];
                    int targetColIdx = (Integer) res[1];
                    if (model.getRowCount() == 0) {
                        JOptionPane.showMessageDialog(CascadeUpdateDialog.this, "Parent table '" + parentTable + "' has no rows.", "Empty Parent Table", JOptionPane.INFORMATION_MESSAGE);
                        return;
                    }
                    JTable tbl = new JTable(model);
                    tbl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
                    tbl.setRowSelectionInterval(0, 0);
                    tbl.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
                    JScrollPane sp = new JScrollPane(tbl);
                    sp.setPreferredSize(new Dimension(620, 280));
                    int ok = JOptionPane.showConfirmDialog(CascadeUpdateDialog.this, sp, "Select Valid Row from " + parentTable + " (" + parentCol + ")",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
                    if (ok == JOptionPane.OK_OPTION && tbl.getSelectedRow() >= 0) {
                        Object val = model.getValueAt(tbl.getSelectedRow(), targetColIdx);
                        newValField.setText(val != null ? val.toString() : "");
                        executeAnalysisAndBuildPlan();
                    }
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(CascadeUpdateDialog.this, "Failed to load parent table '" + parentTable + "': " + cause.getMessage(),
                            "Lookup Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }
}
