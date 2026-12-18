package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.Main;
import com.dbtool.model.VisualJoinState;
import com.dbtool.util.ExportUtil;
import com.dbtool.util.SqlSnippetsLibrary;
import com.dbtool.util.VisualJoinProjectManager;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.sql.SQLException;
import java.util.*;
import java.util.List;
    public class BrowseTabPanel extends JPanel {
    public Main.SearchableComboBox browseTableDropdown = new Main.SearchableComboBox();
    private JButton selectColsButton = new JButton("Columns (All)");
    private List<String> currentSelectedColumns = new ArrayList<>();
    private JTextField limitField = new JTextField(5);
    private final JLabel browseRowCountLabel = new JLabel("");
    private final JTable browseTable;
    private JPanel browseWhereContainer = new JPanel();
    private List<Main.WherePanel> browseWherePanels = new ArrayList<>();
    private JPanel browseOrderByContainer = new JPanel();
    private List<Main.OrderByPanel> browseOrderByPanels = new ArrayList<>();
    private JPanel browseAggregateContainer = new JPanel();
    private List<Main.AggregateRowPanel> browseAggregatePanels = new ArrayList<>();
    private JPanel browseGroupByContainer = new JPanel();
    private List<Main.GroupByRowPanel> browseGroupByPanels = new ArrayList<>();
    private JPanel browseHavingContainer = new JPanel();
    private List<Main.HavingRowPanel> browseHavingPanels = new ArrayList<>();
    private JPanel browseWindowFuncContainer = new JPanel();
    private List<Main.WindowFuncRowPanel> browseWindowFuncPanels = new ArrayList<>();
    private JComboBox<String> browseLockDropdown = new JComboBox<>(new String[]{
        "Lock: None", "FOR UPDATE", "FOR UPDATE SKIP LOCKED", "FOR SHARE", "FOR NO KEY UPDATE"
    });
    private JComboBox<String> browseSampleDropdown = new JComboBox<>(new String[]{
        "Sample: None", "BERNOULLI (10)", "BERNOULLI (5)", "BERNOULLI (1)", "SYSTEM (10)", "SYSTEM (5)"
    });
    private String lastExecutedBrowseQuery = "";
    private int browseCurrentOffset = 0;
    private boolean isBrowseLoading = false;
    private boolean browseHasMore = true;
    private String lastBrowseBaseQuery = "";
    private JCheckBox browseDistinctCheckbox = new JCheckBox("Distinct");
    private boolean suppressTableChangeReset = false;
    private volatile int clearGeneration = 0;

    private JPanel createBrowsePanel() {
            JPanel panel = new JPanel(new BorderLayout());
            
            JPanel tbSelect = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));
    
            
            tbSelect.add(new JLabel(" |  Table: "));
            browseTableDropdown.addActionListener(e -> {
                if (suppressTableChangeReset || browseTableDropdown.isAdjusting) return;
                String selected = (String) browseTableDropdown.getSelectedItem();
                if (selected == null || !mainFrame.getLoadedTables().contains(selected)) return;
    
                currentSelectedColumns.clear();
                selectColsButton.setText("Columns (All)");
                browseWherePanels.clear();
                browseWhereContainer.removeAll();
                browseOrderByPanels.clear();
                browseOrderByContainer.removeAll();
                browseAggregatePanels.clear();
                browseAggregateContainer.removeAll();
                browseGroupByPanels.clear();
                browseGroupByContainer.removeAll();
                browseHavingPanels.clear();
                browseHavingContainer.removeAll();
                browseWindowFuncPanels.clear();
                browseWindowFuncContainer.removeAll();
                browseWhereContainer.revalidate();
                browseWhereContainer.repaint();
                browseAggregateContainer.revalidate();
                browseAggregateContainer.repaint();
                browseGroupByContainer.revalidate();
                browseGroupByContainer.repaint();
                browseHavingContainer.revalidate();
                browseHavingContainer.repaint();
                browseWindowFuncContainer.revalidate();
                browseWindowFuncContainer.repaint();
                refreshOrderByDropdown();
                loadTableData();
            });
            browseTableDropdown.setPreferredSize(new Dimension(200, 26));
            tbSelect.add(browseTableDropdown);

            JButton runBrowseTopBtn = new JButton("▶ Run Query");
            runBrowseTopBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
            runBrowseTopBtn.setForeground(com.dbtool.util.ThemeManager.getSuccessColor());
            runBrowseTopBtn.setIcon(com.dbtool.ui.components.UiIconFactory.getIcon(com.dbtool.ui.components.UiIconFactory.IconType.RUN, 13));
            runBrowseTopBtn.setToolTipText("Execute query for selected table (Ctrl+Enter / F5)");
            runBrowseTopBtn.addActionListener(e -> loadTableData());
            tbSelect.add(runBrowseTopBtn);
            
            tbSelect.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            selectColsButton.addActionListener(e -> openColumnSelector());
            tbSelect.add(selectColsButton);
            
            tbSelect.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            tbSelect.add(new JLabel(" Limit: "));
            limitField.setPreferredSize(new Dimension(65, 26));
            limitField.setToolTipText("Maximum rows to fetch (leave blank for infinite 100-row scroll; press Enter to run)");
            limitField.putClientProperty("JTextField.placeholderText", "All / ∞");
            limitField.addActionListener(e -> loadTableData());
            tbSelect.add(limitField);

            browseRowCountLabel.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.PLAIN, 11));
            browseRowCountLabel.setForeground(com.dbtool.util.ThemeManager.getMutedTextColor());
            tbSelect.add(browseRowCountLabel);

            tbSelect.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            JToggleButton compactBuilderBtn = new JToggleButton("▲ Compact Grid");
            compactBuilderBtn.setToolTipText("Collapse secondary query builder toolbars to maximize data grid space");
            tbSelect.add(compactBuilderBtn);

            JToggleButton inspectorToggleBtn = new JToggleButton("📐 Row Inspector");
            inspectorToggleBtn.setToolTipText("Toggle side-by-side TablePlus-style Row Inspector & Quick Editor drawer");
            tbSelect.add(inspectorToggleBtn);

            JButton autoFitBrowseBtn = new JButton("⚡ Auto-Fit");
            autoFitBrowseBtn.setToolTipText("Automatically adjust all column widths to match the length of data contents and headers");
            autoFitBrowseBtn.addActionListener(e -> com.dbtool.ui.components.SmartTableColumnAdjuster.adjustColumnWidths(browseTable));
            tbSelect.add(autoFitBrowseBtn);

            JLabel activeClausesBadge = new JLabel("");
            activeClausesBadge.setForeground(com.dbtool.util.ThemeManager.getPrimaryActionColor());
            activeClausesBadge.setFont(activeClausesBadge.getFont().deriveFont(Font.BOLD, 11.5f));
            tbSelect.add(activeClausesBadge);
            
            JPanel tbQuery = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));

            JButton applyOrderBtn = new JButton("▶ Run Query");
            applyOrderBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
            applyOrderBtn.setForeground(com.dbtool.util.ThemeManager.getSuccessColor());
            applyOrderBtn.setIcon(com.dbtool.ui.components.UiIconFactory.getIcon(com.dbtool.ui.components.UiIconFactory.IconType.RUN, 13));
            applyOrderBtn.setToolTipText("Execute query (Ctrl+Enter / F5)");
            applyOrderBtn.addActionListener(e -> loadTableData());
            tbQuery.add(applyOrderBtn);
            tbQuery.add(com.dbtool.util.ThemeManager.createToolbarSeparator());

            JButton addWhereBtn = new JButton("+ Add Where");
            addWhereBtn.addActionListener(e -> addBrowseWhereRow());
            tbQuery.add(addWhereBtn);
            
            JButton addAggBtn = new JButton("+ Add Aggregate");
            addAggBtn.setToolTipText("Add dynamic aggregate row: COUNT, SUM, AVG, MIN, MAX with optional FILTER clause");
            addAggBtn.addActionListener(e -> addBrowseAggregateRow());
            tbQuery.add(addAggBtn);

            JButton addGrpBtn = new JButton("+ Add Group By");
            addGrpBtn.setToolTipText("Add GROUP BY column row");
            addGrpBtn.addActionListener(e -> addBrowseGroupByRow());
            tbQuery.add(addGrpBtn);

            JButton addHavBtn = new JButton("+ Add Having");
            addHavBtn.setToolTipText("Add HAVING condition row");
            addHavBtn.addActionListener(e -> addBrowseHavingRow());
            tbQuery.add(addHavBtn);

            JButton addWinBtn = new JButton("+ Add Window Func");
            addWinBtn.setToolTipText("Add Window function row (OVER partition/order/frame)");
            addWinBtn.addActionListener(e -> addBrowseWindowFuncRow());
            tbQuery.add(addWinBtn);

            JButton addBrowseOrderBtn = new JButton("+ Add Order By");
            addBrowseOrderBtn.addActionListener(e -> addBrowseOrderByRow());
            tbQuery.add(addBrowseOrderBtn);

            JPanel tbAdvanced = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));

            browseSampleDropdown.setToolTipText("TABLESAMPLE clause (Bernoulli or System sampling)");
            tbAdvanced.add(browseSampleDropdown);
            browseLockDropdown.setToolTipText("Row-level locking clause (FOR UPDATE, SKIP LOCKED)");
            tbAdvanced.add(browseLockDropdown);
            tbAdvanced.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            tbAdvanced.add(browseDistinctCheckbox);
            tbAdvanced.add(com.dbtool.util.ThemeManager.createToolbarSeparator());

            JButton aggregatesBtn = new JButton("📊 Aggregates Dialog");
            aggregatesBtn.setToolTipText("Open full-table aggregate metrics & grouping dialog");
            aggregatesBtn.addActionListener(e -> openBrowseAggregatesDialog());
            tbAdvanced.add(aggregatesBtn);

            JButton explainBtn = new JButton("🔍 EXPLAIN ▾");
            explainBtn.setToolTipText("Inspect execution plan for query (EXPLAIN, ANALYZE, BUFFERS)");
            explainBtn.addActionListener(e -> mainFrame.showExplainMenu(explainBtn, () -> buildCurrentBrowseQuery(false)));
            tbAdvanced.add(explainBtn);
            
            JPanel tbRecordActions = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));
            JButton insertRowBtn = new JButton("➕ Insert Row");
            JButton updateRowBtn = new JButton("✏️ Update Row");
            JButton deleteRowBtn = new JButton("🗑 Delete Row");
            JButton cascadeDeleteBtn = new JButton("⚡ Cascade Delete");
            JButton cascadeUpdateBtn = new JButton("⚡ Cascade Update");
            insertRowBtn.setToolTipText("Insert a new record into the current table");
            updateRowBtn.setToolTipText("Edit & update the selected table row in a dialog (or double-click row)");
            deleteRowBtn.setToolTipText("Permanently delete selected row(s) (or press Delete key)");
            cascadeDeleteBtn.setToolTipText("Inspect foreign key dependencies and safely cascade-delete selected record(s) in a transaction");
            cascadeUpdateBtn.setToolTipText("Cascade update attributes (e.g. first_name) or IDs across all related tables linked by foreign keys");
            insertRowBtn.addActionListener(e -> openInsertRowDialog());
            updateRowBtn.addActionListener(e -> openUpdateRowDialog());
            deleteRowBtn.addActionListener(e -> deleteSelectedRow());
            cascadeDeleteBtn.addActionListener(e -> openCascadeDeleteDialog());
            cascadeUpdateBtn.addActionListener(e -> openCascadeUpdateDialog());
            tbRecordActions.add(insertRowBtn);
            tbRecordActions.add(updateRowBtn);
            tbRecordActions.add(deleteRowBtn);
            tbRecordActions.add(cascadeDeleteBtn);
            tbRecordActions.add(cascadeUpdateBtn);
            tbRecordActions.add(com.dbtool.util.ThemeManager.createToolbarSeparator());

            JButton importDataBtn = new JButton("📥 Import Data");
            JButton mockDataBtn = new JButton("🧪 Mock Data");
            JButton codeGenBtn = new JButton("💻 Generate Code");
            JButton indexAdvisorBtn = new JButton("⚡ Index Advisor");
            importDataBtn.setToolTipText("Import data from CSV, TSV, or Excel (.xlsx) file into this table");
            mockDataBtn.setToolTipText("Generate realistic synthetic test data respecting foreign keys");
            codeGenBtn.setToolTipText("Generate Spring Boot JPA, TypeScript, Python, or C# model code for this table");
            indexAdvisorBtn.setToolTipText("Analyze unindexed foreign keys, redundant indexes, and bloat for this table");
            importDataBtn.addActionListener(e -> openDataImportDialog());
            mockDataBtn.addActionListener(e -> openMockDataDialog());
            codeGenBtn.addActionListener(e -> openCodeGenDialog());
            indexAdvisorBtn.addActionListener(e -> openIndexAdvisorDialog());
            tbRecordActions.add(importDataBtn);
            tbRecordActions.add(mockDataBtn);
            tbRecordActions.add(codeGenBtn);
            tbRecordActions.add(indexAdvisorBtn);
            tbRecordActions.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            
            JCheckBox autoCommitCheck = new JCheckBox("Auto-Commit", true);
            JButton commitBtn = new JButton("Commit");
            JButton rollbackBtn = new JButton("Rollback");
            commitBtn.setEnabled(false);
            rollbackBtn.setEnabled(false);
            autoCommitCheck.addActionListener(e -> {
                boolean ac = autoCommitCheck.isSelected();
                try {
                    if (mainFrame.getDbManager().connection != null) mainFrame.getDbManager().connection.setAutoCommit(ac);
                    commitBtn.setEnabled(!ac);
                    rollbackBtn.setEnabled(!ac);
                } catch (Exception ex) {}
            });
            commitBtn.addActionListener(e -> {
                try { if (mainFrame.getDbManager().connection != null) mainFrame.getDbManager().connection.commit(); JOptionPane.showMessageDialog(this, "Transaction committed."); } catch (Exception ex) {}
            });
            rollbackBtn.addActionListener(e -> {
                try { if (mainFrame.getDbManager().connection != null) mainFrame.getDbManager().connection.rollback(); JOptionPane.showMessageDialog(this, "Transaction rolled back."); loadTableData(); } catch (Exception ex) {}
            });
            
            tbRecordActions.add(autoCommitCheck);
            tbRecordActions.add(commitBtn);
            tbRecordActions.add(rollbackBtn);

            JPanel tbDataTools = new JPanel(new com.dbtool.ui.components.WrapLayout(FlowLayout.LEFT, 4, 2));

            JButton exportMenuBtn = new JButton("📥 Export ▾");
            exportMenuBtn.setToolTipText("Export table records to CSV, Excel, PDF, or SQL Inserts");
            exportMenuBtn.addActionListener(e -> {
                JPopupMenu menu = new JPopupMenu();
                JMenuItem mCsv = new JMenuItem("📄 Export to CSV (.csv)");
                mCsv.addActionListener(ev -> ExportUtil.exportCsv(browseTable, this));
                menu.add(mCsv);

                JMenuItem mExcel = new JMenuItem("📥 Export to Excel (.xlsx)");
                mExcel.addActionListener(ev -> ExportUtil.exportExcel(browseTable, this));
                menu.add(mExcel);

                JMenuItem mPdf = new JMenuItem("📄 Export to PDF (.pdf)");
                mPdf.addActionListener(ev -> ExportUtil.exportPdf(browseTable, this));
                menu.add(mPdf);

                JMenuItem mSql = new JMenuItem("📥 Export to SQL INSERT Statements (.sql)");
                mSql.addActionListener(ev -> {
                    String tbl = (String) browseTableDropdown.getSelectedItem();
                    if (tbl != null) ExportUtil.exportSqlInserts(browseTable, tbl, this);
                });
                menu.add(mSql);

                menu.show(exportMenuBtn, 0, exportMenuBtn.getHeight());
            });

            JButton exportCsvBtn = new JButton("📄 CSV");
            JButton exportPdfBtn = new JButton("📄 PDF");
            JButton exportXlsxBtn = new JButton("📥 Excel");
            JButton exportInsertBtn = new JButton("📥 SQL Inserts");
            JButton chartBtn = new JButton("📊 Chart");
            chartBtn.setToolTipText("Visualize table data as Bar, Line, or Donut Chart");
            JButton copyBtn = new JButton("📋 Copy Data");
            JButton copySqlBtn = new JButton("📋 Copy SQL");
            exportCsvBtn.addActionListener(e -> ExportUtil.exportCsv(browseTable, this));
            exportXlsxBtn.addActionListener(e -> ExportUtil.exportExcel(browseTable, this));
            exportPdfBtn.addActionListener(e -> ExportUtil.exportPdf(browseTable, this));
            chartBtn.addActionListener(e -> {
                if (browseTable.getRowCount() == 0) {
                    JOptionPane.showMessageDialog(this, "No data available to chart. Run a query first.");
                    return;
                }
                String tbl = (String) browseTableDropdown.getSelectedItem();
                new com.dbtool.panels.DataChartDialog(mainFrame, browseTable, tbl).setVisible(true);
            });
            exportInsertBtn.addActionListener(e -> {
                String tbl = (String) browseTableDropdown.getSelectedItem();
                if (tbl != null) ExportUtil.exportSqlInserts(browseTable, tbl, this);
            });
            copyBtn.addActionListener(e -> ExportUtil.copyToClipboard(browseTable));
            copySqlBtn.addActionListener(e -> {
                if (!lastExecutedBrowseQuery.isEmpty()) {
                    java.awt.Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(lastExecutedBrowseQuery), null);
                    JOptionPane.showMessageDialog(this, "SQL copied to clipboard!");
                } else {
                    JOptionPane.showMessageDialog(this, "No query executed yet.");
                }
            });
            JButton openInSqlBtn = new JButton("▶ Open in SQL Editor");
            openInSqlBtn.setToolTipText("Open current query in SQL Editor tab");
            openInSqlBtn.addActionListener(e -> {
                if (!lastExecutedBrowseQuery.isEmpty()) {
                    mainFrame.getSqlEditorPanel().setEditorText(lastExecutedBrowseQuery);
                    mainFrame.getTabbedPane().setSelectedComponent(mainFrame.getSqlEditorPanel());
                } else {
                    JOptionPane.showMessageDialog(this, "Please run a query first.");
                }
            });

            tbDataTools.add(exportMenuBtn);
            tbDataTools.add(exportCsvBtn);
            tbDataTools.add(exportXlsxBtn);
            tbDataTools.add(exportPdfBtn);
            tbDataTools.add(exportInsertBtn);
            tbDataTools.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            tbDataTools.add(chartBtn);
            tbDataTools.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            tbDataTools.add(copyBtn);
            tbDataTools.add(copySqlBtn);
            tbDataTools.add(openInSqlBtn);
            tbDataTools.add(com.dbtool.util.ThemeManager.createToolbarSeparator());

            JButton templatesBtn = new JButton("📝 SQL Templates ▾");
            templatesBtn.setToolTipText("Browse advanced SQL snippets & templates (LATERAL, Window frames, Recursive CTEs, Advisory locks, Indexes...)");
            templatesBtn.addActionListener(e -> {
                JPopupMenu menu = new JPopupMenu();
                SqlSnippetsLibrary.populatePopupMenu(menu, sql -> {
                    int opt = JOptionPane.showOptionDialog(this,
                        "Snippet selected:\n\n" + (sql.length() > 220 ? sql.substring(0, 220) + "..." : sql) + "\n\nWhere would you like to use this snippet?",
                        "SQL Template Action",
                        JOptionPane.YES_NO_CANCEL_OPTION,
                        JOptionPane.QUESTION_MESSAGE,
                        null,
                        new String[]{"Open in SQL Editor", "Copy to Clipboard", "Cancel"},
                        "Open in SQL Editor");
                    if (opt == 0) {
                        mainFrame.getSqlEditorPanel().setEditorText(sql);
                        mainFrame.getTabbedPane().setSelectedComponent(mainFrame.getSqlEditorPanel());
                    } else if (opt == 1) {
                        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(sql), null);
                        JOptionPane.showMessageDialog(this, "Snippet copied to clipboard!");
                    }
                });
                menu.show(templatesBtn, 0, templatesBtn.getHeight());
            });

            JButton cheatSheetBtn = new JButton("💡 Cheat Sheet");
            cheatSheetBtn.setToolTipText("Open interactive Advanced SQL Mastery Cheat Sheet");
            cheatSheetBtn.addActionListener(e -> {
                new SqlMasteryReferenceDialog(mainFrame, sql -> {
                    mainFrame.getSqlEditorPanel().setEditorText(sql);
                    mainFrame.getTabbedPane().setSelectedComponent(mainFrame.getSqlEditorPanel());
                }).setVisible(true);
            });
            JButton maskDataBtn = new JButton("🔒 Mask Data");
            maskDataBtn.setToolTipText("Sensitive Data Masking & Anonymization Studio (GDPR/PII)");
            maskDataBtn.addActionListener(e -> mainFrame.openDataMaskingDialog());

            JButton profilerBtn = new JButton("⏱️ Profiler");
            profilerBtn.setToolTipText("SQL Query Profiler & Latency Bottleneck Analyzer");
            profilerBtn.addActionListener(e -> mainFrame.openQueryProfilerDialog());

            tbDataTools.add(templatesBtn);
            tbDataTools.add(cheatSheetBtn);
            tbDataTools.add(com.dbtool.util.ThemeManager.createToolbarSeparator());
            tbDataTools.add(maskDataBtn);
            tbDataTools.add(profilerBtn);
    
            // Enable sorting on browseTable
            browseTable.setAutoCreateRowSorter(true);
            com.dbtool.util.TableTooltipUtil.attachHeaderTooltips(browseTable);
            browseTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
    
            browseWhereContainer.setLayout(new BoxLayout(browseWhereContainer, BoxLayout.Y_AXIS));
            browseAggregateContainer.setLayout(new BoxLayout(browseAggregateContainer, BoxLayout.Y_AXIS));
            browseGroupByContainer.setLayout(new BoxLayout(browseGroupByContainer, BoxLayout.Y_AXIS));
            browseHavingContainer.setLayout(new BoxLayout(browseHavingContainer, BoxLayout.Y_AXIS));
            browseWindowFuncContainer.setLayout(new BoxLayout(browseWindowFuncContainer, BoxLayout.Y_AXIS));
            browseOrderByContainer.setLayout(new BoxLayout(browseOrderByContainer, BoxLayout.Y_AXIS));
            
            com.dbtool.ui.components.ScrollablePanel northPanel = new com.dbtool.ui.components.ScrollablePanel(new BorderLayout());
            JPanel rowsPanel = new JPanel();
            rowsPanel.setLayout(new BoxLayout(rowsPanel, BoxLayout.Y_AXIS));
            rowsPanel.add(tbSelect);
            rowsPanel.add(tbQuery);
            rowsPanel.add(tbAdvanced);
            rowsPanel.add(tbRecordActions);
            rowsPanel.add(tbDataTools);
            northPanel.add(rowsPanel, BorderLayout.NORTH);
            JPanel filtersPanel = new JPanel();
            filtersPanel.setLayout(new BoxLayout(filtersPanel, BoxLayout.Y_AXIS));
            filtersPanel.add(browseWhereContainer);
            filtersPanel.add(browseAggregateContainer);
            filtersPanel.add(browseGroupByContainer);
            filtersPanel.add(browseHavingContainer);
            filtersPanel.add(browseWindowFuncContainer);
            filtersPanel.add(browseOrderByContainer);
            northPanel.add(filtersPanel, BorderLayout.CENTER);
            
            JScrollPane northScroll = new JScrollPane(northPanel);
            northScroll.setBorder(BorderFactory.createEmptyBorder());
            northScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
            northScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED);
            northScroll.getVerticalScrollBar().setUnitIncrement(16);

            JScrollPane browseScroll = new JScrollPane(browseTable);
            com.dbtool.util.TableRowUtilities.addRowNumbers(browseTable, browseScroll);
            browseScroll.getVerticalScrollBar().addAdjustmentListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    javax.swing.JScrollBar scrollBar = (javax.swing.JScrollBar) e.getAdjustable();
                    int extent = scrollBar.getModel().getExtent();
                    int maximum = scrollBar.getModel().getMaximum();
                    if (maximum > 0 && scrollBar.getValue() + extent >= maximum - 50) {
                        if (!isBrowseLoading && lastBrowseBaseQuery != null && !lastBrowseBaseQuery.isEmpty()) {
                            fetchBrowseData(true);
                        }
                    }
                }
            });

            JSplitPane browseSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, northScroll, null);
            browseSplit.setResizeWeight(0.20);
            browseSplit.setDividerSize(6);
            browseSplit.setBorder(BorderFactory.createEmptyBorder());

            final com.dbtool.panels.RowInspectorDrawer[] drawerHolder = new com.dbtool.panels.RowInspectorDrawer[1];
            JSplitPane tableAndInspectorSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, browseScroll, null);
            tableAndInspectorSplit.setResizeWeight(1.0);
            tableAndInspectorSplit.setDividerSize(0);
            tableAndInspectorSplit.setBorder(BorderFactory.createEmptyBorder());

            drawerHolder[0] = new com.dbtool.panels.RowInspectorDrawer(
                mainFrame.getDbManager(),
                () -> {
                    inspectorToggleBtn.setSelected(false);
                    tableAndInspectorSplit.setRightComponent(null);
                    tableAndInspectorSplit.setDividerSize(0);
                    tableAndInspectorSplit.revalidate();
                    tableAndInspectorSplit.repaint();
                },
                this::loadTableData
            );

            Runnable syncInspectorSelection = () -> {
                if (!inspectorToggleBtn.isSelected()) return;
                int selRow = browseTable.getSelectedRow();
                String tbl = (String) browseTableDropdown.getSelectedItem();
                if (selRow >= 0 && selRow < browseTable.getRowCount()) {
                    drawerHolder[0].inspectRow(tbl, browseTable, selRow);
                } else {
                    drawerHolder[0].showEmptyState();
                }
            };

            inspectorToggleBtn.addActionListener(e -> {
                if (inspectorToggleBtn.isSelected()) {
                    tableAndInspectorSplit.setRightComponent(drawerHolder[0]);
                    tableAndInspectorSplit.setDividerSize(6);
                    int w = tableAndInspectorSplit.getWidth();
                    tableAndInspectorSplit.setDividerLocation(w > 450 ? w - 350 : 650);
                    syncInspectorSelection.run();
                } else {
                    tableAndInspectorSplit.setRightComponent(null);
                    tableAndInspectorSplit.setDividerSize(0);
                }
                tableAndInspectorSplit.revalidate();
                tableAndInspectorSplit.repaint();
            });

            browseTable.getSelectionModel().addListSelectionListener(e -> {
                if (!e.getValueIsAdjusting()) {
                    syncInspectorSelection.run();
                }
            });

            Runnable updateClauseBadges = () -> {
                int wCount = browseWherePanels.size();
                int oCount = browseOrderByPanels.size();
                int aCount = browseAggregatePanels.size() + browseGroupByPanels.size() + browseHavingPanels.size() + browseWindowFuncPanels.size();
                if (wCount + oCount + aCount > 0) {
                    activeClausesBadge.setText(String.format("  •  Active Clauses: WHERE (%d) | ORDER (%d) | AGG/GROUP (%d)", wCount, oCount, aCount));
                } else {
                    activeClausesBadge.setText("");
                }
            };

            compactBuilderBtn.addActionListener(e -> {
                boolean compact = compactBuilderBtn.isSelected();
                tbQuery.setVisible(!compact);
                tbAdvanced.setVisible(!compact);
                tbRecordActions.setVisible(!compact);
                tbDataTools.setVisible(!compact);
                filtersPanel.setVisible(!compact);
                compactBuilderBtn.setText(compact ? "▼ Expand Builder" : "▲ Compact Grid");
                updateClauseBadges.run();
                northPanel.revalidate();
                northPanel.repaint();
                SwingUtilities.invokeLater(() -> {
                    browseSplit.setDividerLocation(compact ? 42 : Math.min(240, northPanel.getPreferredSize().height + 12));
                });
            });

            browseSplit.setBottomComponent(tableAndInspectorSplit);
            panel.add(browseSplit, BorderLayout.CENTER);

            // Shortcuts (Ctrl+Enter / F5 / Delete)
            KeyStroke ctrlEnter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.CTRL_DOWN_MASK);
            KeyStroke f5 = KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0);
            Action runAction = new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { loadTableData(); }
            };
            panel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(ctrlEnter, "runBrowseQuery");
            panel.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(f5, "runBrowseQuery");
            panel.getActionMap().put("runBrowseQuery", runAction);

            KeyStroke delKey = KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0);
            browseTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(delKey, "deleteRowAction");
            browseTable.getActionMap().put("deleteRowAction", new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { deleteSelectedRow(); }
            });

            JPopupMenu tableMenu = browseTable.getComponentPopupMenu();
            if (tableMenu != null) {
                tableMenu.addSeparator();
                JMenuItem inspectDrawerItem = new JMenuItem("📐 Inspect Row in Side Drawer");
                inspectDrawerItem.setFont(inspectDrawerItem.getFont().deriveFont(Font.BOLD));
                inspectDrawerItem.addActionListener(e -> {
                    if (!inspectorToggleBtn.isSelected()) {
                        inspectorToggleBtn.doClick();
                    } else {
                        syncInspectorSelection.run();
                    }
                });
                tableMenu.add(inspectDrawerItem);

                JMenuItem editMenuItem = new JMenuItem("✏️ Update Selected Row (Modal Dialog)...");
                editMenuItem.setFont(editMenuItem.getFont().deriveFont(Font.BOLD));
                editMenuItem.addActionListener(e -> openUpdateRowDialog());
                tableMenu.add(editMenuItem);

                JMenuItem delMenuItem = new JMenuItem("🗑 Delete Selected Row(s)");
                delMenuItem.setFont(delMenuItem.getFont().deriveFont(Font.BOLD));
                delMenuItem.setForeground(new Color(220, 38, 38));
                delMenuItem.addActionListener(e -> deleteSelectedRow());
                tableMenu.add(delMenuItem);

                JMenuItem cascadeDelMenuItem = new JMenuItem("⚡ Cascade Delete & Inspect Dependencies...");
                cascadeDelMenuItem.setFont(cascadeDelMenuItem.getFont().deriveFont(Font.BOLD));
                cascadeDelMenuItem.setForeground(new Color(234, 88, 12));
                cascadeDelMenuItem.addActionListener(e -> openCascadeDeleteDialog());
                tableMenu.add(cascadeDelMenuItem);

                JMenuItem cascadeUpdateMenuItem = new JMenuItem("⚡ Cascade Update Linked Records...");
                cascadeUpdateMenuItem.setFont(cascadeUpdateMenuItem.getFont().deriveFont(Font.BOLD));
                cascadeUpdateMenuItem.setForeground(new Color(16, 185, 129));
                cascadeUpdateMenuItem.addActionListener(e -> openCascadeUpdateDialog());
                tableMenu.add(cascadeUpdateMenuItem);

                tableMenu.addSeparator();
                JMenuItem codeGenMenuItem = new JMenuItem("💻 Generate Entity / ORM Code...");
                codeGenMenuItem.addActionListener(e -> openCodeGenDialog());
                tableMenu.add(codeGenMenuItem);

                JMenuItem mockDataMenuItem = new JMenuItem("🧪 Generate Mock Test Data...");
                mockDataMenuItem.addActionListener(e -> openMockDataDialog());
                tableMenu.add(mockDataMenuItem);

                JMenuItem importDataMenuItem = new JMenuItem("📥 Import Data (CSV / Excel)...");
                importDataMenuItem.addActionListener(e -> openDataImportDialog());
                tableMenu.add(importDataMenuItem);

                JMenuItem indexAdvisorMenuItem = new JMenuItem("⚡ Table Index & Performance Advisor...");
                indexAdvisorMenuItem.addActionListener(e -> openIndexAdvisorDialog());
                tableMenu.add(indexAdvisorMenuItem);
            }

            browseTable.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseClicked(java.awt.event.MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                        openUpdateRowDialog();
                    }
                }
            });

            return panel;
        }
    private void refreshOrderByDropdown() {
            String tbl = (String) browseTableDropdown.getSelectedItem();
            if (tbl != null) {
                java.util.List<String> cols = mainFrame.getDbManager().getColumnNames(tbl);
                for (Main.OrderByPanel op : browseOrderByPanels) op.updateColumns(cols);
            }
        }
    private boolean showResizableRowFormDialog(String title, List<JLabel> labels, List<JTextField> fields, String okButtonText) {
        JDialog dialog = new JDialog(mainFrame, title, true);
        dialog.setResizable(true);
        dialog.setLayout(new BorderLayout(8, 8));

        // Top search / filter bar for tables with many columns
        JPanel topBar = new JPanel(new BorderLayout(6, 0));
        topBar.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));
        JLabel filterLbl = new JLabel("🔍 Filter columns (" + fields.size() + "): ");
        JTextField filterField = new JTextField();
        filterField.setToolTipText("Type to filter columns by name...");
        topBar.add(filterLbl, BorderLayout.WEST);
        topBar.add(filterField, BorderLayout.CENTER);
        dialog.add(topBar, BorderLayout.NORTH);

        // Form built with GridBagLayout anchored at NORTH so rows stay compact and stretch horizontally on resize
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(6, 12, 10, 12));

        Runnable rebuildFormRows = () -> {
            form.removeAll();
            String query = filterField.getText().trim().toLowerCase(java.util.Locale.ROOT);
            GridBagConstraints gbc = new GridBagConstraints();
            gbc.insets = new Insets(4, 4, 4, 4);
            gbc.anchor = GridBagConstraints.WEST;
            int rowIdx = 0;
            for (int i = 0; i < labels.size(); i++) {
                JLabel lbl = labels.get(i);
                JTextField tf = fields.get(i);
                if (!query.isEmpty() && !lbl.getText().toLowerCase(java.util.Locale.ROOT).contains(query)) {
                    continue;
                }
                gbc.gridx = 0;
                gbc.gridy = rowIdx;
                gbc.weightx = 0.0;
                gbc.fill = GridBagConstraints.NONE;
                form.add(lbl, gbc);

                gbc.gridx = 1;
                gbc.weightx = 1.0;
                gbc.fill = GridBagConstraints.HORIZONTAL;
                form.add(tf, gbc);
                rowIdx++;
            }
            form.revalidate();
            form.repaint();
        };
        rebuildFormRows.run();

        filterField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { rebuildFormRows.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { rebuildFormRows.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { rebuildFormRows.run(); }
        });

        JPanel formNorthWrapper = new JPanel(new BorderLayout());
        formNorthWrapper.add(form, BorderLayout.NORTH);

        JScrollPane scrollPane = new JScrollPane(
                formNorthWrapper,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED
        );
        scrollPane.getVerticalScrollBar().setUnitIncrement(18);
        scrollPane.getHorizontalScrollBar().setUnitIncrement(18);
        scrollPane.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(0, 12, 0, 12),
                scrollPane.getBorder()
        ));
        dialog.add(scrollPane, BorderLayout.CENTER);

        final boolean[] confirmed = {false};
        JPanel bottomBar = new JPanel(new BorderLayout(8, 0));
        bottomBar.setBorder(BorderFactory.createEmptyBorder(6, 12, 10, 12));
        JLabel tipLabel = new JLabel("💡 Drag edges to resize • Scroll with mouse wheel");
        tipLabel.setFont(tipLabel.getFont().deriveFont(Font.ITALIC, 11f));
        bottomBar.add(tipLabel, BorderLayout.WEST);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton okBtn = new JButton(okButtonText);
        okBtn.setFont(okBtn.getFont().deriveFont(Font.BOLD));
        JButton cancelBtn = new JButton("Cancel");

        okBtn.addActionListener(e -> {
            confirmed[0] = true;
            dialog.dispose();
        });
        cancelBtn.addActionListener(e -> dialog.dispose());

        btnPanel.add(okBtn);
        btnPanel.add(cancelBtn);
        bottomBar.add(btnPanel, BorderLayout.EAST);
        dialog.add(bottomBar, BorderLayout.SOUTH);

        dialog.getRootPane().setDefaultButton(okBtn);
        dialog.getRootPane().registerKeyboardAction(
                e -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int maxH = Math.min(640, (int) (screen.height * 0.78));
        int desiredH = Math.min(maxH, Math.max(280, fields.size() * 36 + 150));
        dialog.setMinimumSize(new Dimension(420, 260));
        dialog.setSize(580, desiredH);
        dialog.setLocationRelativeTo(mainFrame);
        SwingUtilities.invokeLater(() -> scrollPane.getVerticalScrollBar().setValue(0));
        dialog.setVisible(true);

        return confirmed[0];
    }

    private void openInsertRowDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) return;
        List<String> cols = mainFrame.getDbManager().getColumnNames(tbl);
        if (cols.isEmpty()) return;

        List<JLabel> labels = new ArrayList<>();
        List<JTextField> fields = new ArrayList<>();
        for (String col : cols) {
            labels.add(new JLabel(col + ":"));
            JTextField tf = new JTextField(22);
            fields.add(tf);
        }
        if (!showResizableRowFormDialog("➕ Insert Row into " + tbl, labels, fields, "Insert Row")) return;

        StringBuilder sql = new StringBuilder("INSERT INTO " + mainFrame.getDbManager().quoteTableName(tbl) + " (");
        StringBuilder vals = new StringBuilder(") VALUES (");
        List<Object> params = new ArrayList<>();

        boolean first = true;
        for (int i = 0; i < cols.size(); i++) {
            String val = fields.get(i).getText().trim();
            // If field is left empty, skip to let the database assign default/auto-increment value
            if (val.isEmpty()) continue;

            if (!first) {
                sql.append(", ");
                vals.append(", ");
            }
            first = false;

            sql.append(mainFrame.getDbManager().quoteColumnName(cols.get(i)));
            vals.append("?");
            params.add(val);
        }

        if (params.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No values were provided to insert.", "Insert Skipped", JOptionPane.WARNING_MESSAGE);
            return;
        }

        List<String> insertParamCols = new ArrayList<>();
        for (int i = 0; i < cols.size(); i++) {
            String val = fields.get(i).getText().trim();
            if (!val.isEmpty()) insertParamCols.add(cols.get(i));
        }

        sql.append(vals).append(")");
        try {
            mainFrame.getDbManager().executeUpdateForTable(tbl, sql.toString(), insertParamCols, params);
            JOptionPane.showMessageDialog(this, "Row inserted successfully.", "Success", JOptionPane.INFORMATION_MESSAGE);
            loadTableData();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Insert failed:\n" + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openUpdateRowDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int viewRow = browseTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(this, "Please select a row from the table to update.", "No Row Selected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int modelRow = browseTable.convertRowIndexToModel(viewRow);
        DefaultTableModel model = (DefaultTableModel) browseTable.getModel();
        int totalCols = model.getColumnCount();
        if (totalCols == 0) return;

        List<String> pks = mainFrame.getDbManager().getPrimaryKeys(tbl);

        List<JLabel> labels = new ArrayList<>();
        List<JTextField> fields = new ArrayList<>();
        List<Object> oldValues = new ArrayList<>();
        List<String> colNames = new ArrayList<>();

        for (int c = 0; c < totalCols; c++) {
            String colName = model.getColumnName(c);
            String cleanCol = colName.contains(".") ? colName.split("\\.", 2)[1] : colName;
            colNames.add(cleanCol);

            boolean isPk = false;
            for (String pk : pks) {
                if (pk.equalsIgnoreCase(cleanCol)) { isPk = true; break; }
            }

            JLabel lbl = new JLabel(cleanCol + (isPk ? " (PK):" : ":"));
            if (isPk) {
                lbl.setFont(lbl.getFont().deriveFont(Font.BOLD));
                lbl.setForeground(new Color(16, 185, 129));
            }
            labels.add(lbl);

            Object currentVal = model.getValueAt(modelRow, c);
            oldValues.add(currentVal);

            JTextField tf = new JTextField(currentVal != null ? currentVal.toString() : "", 22);
            fields.add(tf);
        }

        if (!showResizableRowFormDialog("✏️ Update Row in " + tbl, labels, fields, "Update Row")) return;

        // Collect changed fields (distinguishing <NULL> from empty string "")
        List<String> changedCols = new ArrayList<>();
        List<Object> newValues = new ArrayList<>();
        for (int c = 0; c < totalCols; c++) {
            Object oldObj = oldValues.get(c);
            String oldValStr = oldObj != null ? oldObj.toString() : "<NULL>";
            String newValStr = fields.get(c).getText();
            if (oldObj == null && newValStr.trim().isEmpty()) {
                continue; // Unchanged NULL
            }
            if (!newValStr.equals(oldValStr)) {
                changedCols.add(colNames.get(c));
                newValues.add("<NULL>".equalsIgnoreCase(newValStr.trim()) ? null : newValStr);
            }
        }

        if (changedCols.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No columns were modified.", "Notice", JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        StringBuilder sql = new StringBuilder("UPDATE " + mainFrame.getDbManager().quoteTableName(tbl) + " SET ");
        List<Object> params = new ArrayList<>();
        List<String> paramCols = new ArrayList<>();
        for (int i = 0; i < changedCols.size(); i++) {
            sql.append(mainFrame.getDbManager().quoteColumnName(changedCols.get(i))).append(" = ?");
            params.add(newValues.get(i));
            paramCols.add(changedCols.get(i));
            if (i < changedCols.size() - 1) sql.append(", ");
        }

        sql.append(" WHERE ");

        // Primary key targeting
        List<Integer> pkIndices = new ArrayList<>();
        List<String> matchedPks = new ArrayList<>();
        for (String pk : pks) {
            for (int c = 0; c < totalCols; c++) {
                if (colNames.get(c).equalsIgnoreCase(pk)) {
                    pkIndices.add(c);
                    matchedPks.add(colNames.get(c));
                    break;
                }
            }
        }

        if (!pks.isEmpty() && pkIndices.size() == pks.size()) {
            for (int i = 0; i < pkIndices.size(); i++) {
                int c = pkIndices.get(i);
                Object val = oldValues.get(c);
                sql.append(mainFrame.getDbManager().quoteColumnName(matchedPks.get(i)));
                if (val == null) {
                    sql.append(" IS NULL");
                } else {
                    sql.append(" = ?");
                    params.add(val);
                    paramCols.add(matchedPks.get(i));
                }
                if (i < pkIndices.size() - 1) sql.append(" AND ");
            }
        } else {
            boolean first = true;
            for (int c = 0; c < totalCols; c++) {
                Object val = oldValues.get(c);
                if (!first) sql.append(" AND ");
                first = false;
                sql.append(mainFrame.getDbManager().quoteColumnName(colNames.get(c)));
                if (val == null) {
                    sql.append(" IS NULL");
                } else {
                    sql.append(" = ?");
                    params.add(val);
                    paramCols.add(colNames.get(c));
                }
            }
        }

        try {
            mainFrame.getDbManager().executeUpdateForTable(tbl, sql.toString(), paramCols, params);
            JOptionPane.showMessageDialog(this, "Row updated successfully.", "Success", JOptionPane.INFORMATION_MESSAGE);
            loadTableData();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Update failed:\n" + ex.getMessage(), "Database Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void deleteSelectedRow() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int[] rows = browseTable.getSelectedRows();
        if (rows.length == 0) {
            JOptionPane.showMessageDialog(this, "Please select at least one row from the table to delete.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int confirm = JOptionPane.showConfirmDialog(this,
            "Are you sure you want to permanently delete " + rows.length + " selected row(s) from table '" + tbl + "'?",
            "Confirm Delete", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        DefaultTableModel model = (DefaultTableModel) browseTable.getModel();
        int totalCols = model.getColumnCount();
        if (totalCols == 0) return;

        // 1. Detect Primary Key columns for table 'tbl'
        List<String> pkNames = mainFrame.getDbManager().getPrimaryKeys(tbl);

        // 2. Map PK names to model column indices if present in the current view
        List<Integer> pkColIndices = new ArrayList<>();
        List<String> matchedPkNames = new ArrayList<>();
        for (String pk : pkNames) {
            for (int c = 0; c < totalCols; c++) {
                String colHeader = model.getColumnName(c);
                String cleanHeader = colHeader.contains(".") ? colHeader.split("\\.", 2)[1] : colHeader;
                if (cleanHeader.equalsIgnoreCase(pk)) {
                    pkColIndices.add(c);
                    matchedPkNames.add(cleanHeader);
                    break;
                }
            }
        }

        boolean usePk = !pkNames.isEmpty() && (pkColIndices.size() == pkNames.size());

        int deleted = 0;
        List<String> errors = new ArrayList<>();

        for (int viewRow : rows) {
            int modelRow = browseTable.convertRowIndexToModel(viewRow);
            StringBuilder sql = new StringBuilder("DELETE FROM " + mainFrame.getDbManager().quoteTableName(tbl) + " WHERE ");
            List<Object> params = new ArrayList<>();

            if (usePk) {
                // Delete specifically by Primary Key(s) - 100% reliable across all database engines
                for (int i = 0; i < pkColIndices.size(); i++) {
                    int c = pkColIndices.get(i);
                    String pkCol = matchedPkNames.get(i);
                    Object val = model.getValueAt(modelRow, c);
                    sql.append(mainFrame.getDbManager().quoteColumnName(pkCol));
                    if (val == null) {
                        sql.append(" IS NULL");
                    } else {
                        sql.append(" = ?");
                        params.add(val);
                    }
                    if (i < pkColIndices.size() - 1) {
                        sql.append(" AND ");
                    }
                }
            } else {
                // No PK available or PK not visible: match by all visible columns in the row
                boolean first = true;
                for (int c = 0; c < totalCols; c++) {
                    String colHeader = model.getColumnName(c);
                    String cleanCol = colHeader.contains(".") ? colHeader.split("\\.", 2)[1] : colHeader;
                    Object val = model.getValueAt(modelRow, c);

                    if (!first) sql.append(" AND ");
                    first = false;

                    sql.append(mainFrame.getDbManager().quoteColumnName(cleanCol));
                    if (val == null) {
                        sql.append(" IS NULL");
                    } else {
                        sql.append(" = ?");
                        params.add(val);
                    }
                }
                // Only MySQL supports LIMIT on DELETE; omit on Postgres, SQLite, and Access
                if (mainFrame.getDbManager().isMySQL()) {
                    sql.append(" LIMIT 1");
                }
            }

            try {
                mainFrame.getDbManager().executeUpdate(sql.toString(), params);
                deleted++;
            } catch (Exception ex) {
                String msg = ex.getMessage();
                if (msg != null && !errors.contains(msg)) {
                    errors.add(msg);
                }
            }
        }

        if (!errors.isEmpty()) {
            StringBuilder errMsg = new StringBuilder();
            errMsg.append("Could not delete ").append(rows.length - deleted).append(" row(s).\n\n");
            errMsg.append("Reason:\n");
            String childTable = null;
            boolean isFkViolation = false;
            for (String err : errors) {
                errMsg.append("• ").append(err).append("\n");
                if (err.toLowerCase().contains("foreign key constraint") || err.toLowerCase().contains("clé étrangère") || err.contains("23503")) {
                    isFkViolation = true;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:table [«\"]|from table [«\"])([^»\"]+)[»\"]").matcher(err);
                    if (m.find()) {
                        childTable = m.group(1);
                    }
                }
            }

            if (isFkViolation) {
                final String targetChildTable = childTable;
                List<Object> optionsList = new ArrayList<>();
                optionsList.add("⚡ Open Cascade Delete Assistant");
                if (targetChildTable != null && mainFrame.getLoadedTables().contains(targetChildTable)) {
                    optionsList.add("🔍 View Child Rows in '" + targetChildTable + "'");
                }
                optionsList.add("OK");
                Object[] options = optionsList.toArray();
                int choice = JOptionPane.showOptionDialog(this,
                    errMsg.toString() + "\n💡 Tip: Relational integrity requires deleting or reassigning child records first.\nWould you like SchemaSync to safely inspect dependencies and prepare an atomic cascade deletion?",
                    "Foreign Key Constraint Blocked Delete",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE,
                    null, options, options[0]);

                if (choice == 0) {
                    openCascadeDeleteDialog();
                } else if (choice == 1 && targetChildTable != null && mainFrame.getLoadedTables().contains(targetChildTable)) {
                    browseTableDropdown.setSelectedItem(targetChildTable);
                }
            } else {
                JOptionPane.showMessageDialog(this, errMsg.toString(), "Delete Error", JOptionPane.ERROR_MESSAGE);
            }
        } else {
            JOptionPane.showMessageDialog(this, "Successfully deleted " + deleted + " row(s).", "Delete Success", JOptionPane.INFORMATION_MESSAGE);
        }

        loadTableData();
    }

    private void openCascadeDeleteDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int[] rows = browseTable.getSelectedRows();
        if (rows.length == 0) {
            JOptionPane.showMessageDialog(this, "Please select at least one row from the table to inspect cascade dependencies.", "No Selection", JOptionPane.WARNING_MESSAGE);
            return;
        }

        DefaultTableModel model = (DefaultTableModel) browseTable.getModel();
        int totalCols = model.getColumnCount();
        if (totalCols == 0) return;

        List<Map<String, Object>> targetRows = new ArrayList<>();
        for (int viewRow : rows) {
            int modelRow = browseTable.convertRowIndexToModel(viewRow);
            Map<String, Object> rowVals = new LinkedHashMap<>();
            for (int c = 0; c < totalCols; c++) {
                String colHeader = model.getColumnName(c);
                String cleanHeader = colHeader.contains(".") ? colHeader.split("\\.", 2)[1] : colHeader;
                rowVals.put(cleanHeader, model.getValueAt(modelRow, c));
            }
            targetRows.add(rowVals);
        }

        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        final String targetTableName = tbl;
        final List<Map<String, Object>> finalTargetRows = targetRows;
        new SwingWorker<com.dbtool.DatabaseManager.CascadePlan, Void>() {
            @Override
            protected com.dbtool.DatabaseManager.CascadePlan doInBackground() {
                return mainFrame.getDbManager().buildCascadePlan(targetTableName, finalTargetRows);
            }

            @Override
            protected void done() {
                setCursor(Cursor.getDefaultCursor());
                try {
                    com.dbtool.DatabaseManager.CascadePlan plan = get();
                    new com.dbtool.panels.CascadeDeleteDialog(mainFrame, mainFrame.getDbManager(), plan, BrowseTabPanel.this::loadTableData).setVisible(true);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(BrowseTabPanel.this, "Failed to inspect foreign key dependencies:\n" + cause.getMessage(), "Inspection Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    public String getSelectedTable() {
        return (String) browseTableDropdown.getSelectedItem();
    }

    public void openCascadeUpdateDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int[] rows = browseTable.getSelectedRows();
        List<Map<String, Object>> targetRows = new ArrayList<>();
        DefaultTableModel model = (DefaultTableModel) browseTable.getModel();
        int totalCols = model.getColumnCount();

        if (rows.length > 0 && totalCols > 0) {
            for (int viewRow : rows) {
                int modelRow = browseTable.convertRowIndexToModel(viewRow);
                Map<String, Object> rowVals = new LinkedHashMap<>();
                for (int c = 0; c < totalCols; c++) {
                    String colHeader = model.getColumnName(c);
                    String cleanHeader = colHeader.contains(".") ? colHeader.split("\\.", 2)[1] : colHeader;
                    rowVals.put(cleanHeader, model.getValueAt(modelRow, c));
                }
                targetRows.add(rowVals);
            }
        }

        List<String> colNames = mainFrame.getDbManager().getColumnNames(tbl);
        if (colNames.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No columns found for table " + tbl, "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }

        // Interactive modal dialog with searchable column picker(s) and "+ Add Column" support
        final List<com.dbtool.ui.components.SearchableComboBox<String>> colCombos = new ArrayList<>();
        final List<JTextField> valFields = new ArrayList<>();
        final List<JButton> removeButtons = new ArrayList<>();
        final List<JPanel> rowPanels = new ArrayList<>();

        JDialog cfgDialog = new JDialog(mainFrame, "⚡ Configure Multi-Table Cascade Update", true);
        cfgDialog.setLayout(new BorderLayout(10, 10));
        ((JComponent) cfgDialog.getContentPane()).setBorder(new javax.swing.border.EmptyBorder(14, 16, 12, 16));

        JPanel topInfo = new JPanel(new BorderLayout(8, 4));
        JLabel tblLabel = new JLabel("Target Table:");
        tblLabel.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        JLabel tblVal = new JLabel("<html><b>" + tbl + "</b> (" + (targetRows.isEmpty() ? "All / Filtered" : targetRows.size() + " row(s) selected") + ")</html>");
        topInfo.add(tblLabel, BorderLayout.WEST);
        topInfo.add(tblVal, BorderLayout.CENTER);
        cfgDialog.add(topInfo, BorderLayout.NORTH);

        JPanel rowsContainer = new JPanel();
        rowsContainer.setLayout(new BoxLayout(rowsContainer, BoxLayout.Y_AXIS));

        // Column headers for the dynamic rows
        JPanel colHeaders = new JPanel(new GridBagLayout());
        colHeaders.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        GridBagConstraints hgc = new GridBagConstraints();
        hgc.insets = new Insets(0, 0, 4, 8);
        hgc.fill = GridBagConstraints.HORIZONTAL;
        hgc.anchor = GridBagConstraints.WEST;
        hgc.gridx = 0; hgc.weightx = 0.52;
        JLabel colHdr = new JLabel("Column to Cascade (type to search):");
        colHdr.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        colHeaders.add(colHdr, hgc);
        hgc.gridx = 1; hgc.weightx = 0.48;
        JLabel valHdr = new JLabel("New Value:");
        valHdr.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        colHeaders.add(valHdr, hgc);
        hgc.gridx = 2; hgc.weightx = 0;
        colHeaders.add(Box.createHorizontalStrut(30), hgc);

        Runnable syncRemoveVisibility = () -> {
            boolean canRemove = removeButtons.size() > 1;
            for (JButton b : removeButtons) {
                b.setEnabled(canRemove);
                b.setVisible(canRemove);
            }
        };

        Runnable addColumnRow = () -> {
            JPanel rowPanel = new JPanel(new GridBagLayout());
            rowPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
            GridBagConstraints gc = new GridBagConstraints();
            gc.insets = new Insets(3, 0, 3, 8);
            gc.fill = GridBagConstraints.HORIZONTAL;

            com.dbtool.ui.components.SearchableComboBox<String> colBox = new com.dbtool.ui.components.SearchableComboBox<>(colNames);
            colBox.setPreferredSize(new Dimension(230, 30));
            colBox.setToolTipText("Type to filter columns or click to open the dropdown");

            // Pick a smart default column not yet used in earlier rows
            Set<String> alreadyPicked = new HashSet<>();
            for (com.dbtool.ui.components.SearchableComboBox<String> existing : colCombos) {
                String sel = existing.getSelectedText();
                if (!sel.isEmpty()) alreadyPicked.add(sel.toLowerCase());
            }
            String defaultCol = null;
            if (colCombos.isEmpty()) {
                for (String c : colNames) {
                    if (c.equalsIgnoreCase("first_name") || c.equalsIgnoreCase("name")) {
                        defaultCol = c;
                        break;
                    }
                }
                if (defaultCol == null) {
                    defaultCol = colNames.size() > 1 ? colNames.get(1) : colNames.get(0);
                }
            } else {
                for (String c : colNames) {
                    if (!alreadyPicked.contains(c.toLowerCase())) {
                        defaultCol = c;
                        break;
                    }
                }
                if (defaultCol == null) defaultCol = colNames.get(0);
            }
            colBox.setSelectedItem(defaultCol);

            JTextField newValField = new JTextField(18);
            newValField.setPreferredSize(new Dimension(210, 30));
            newValField.setToolTipText("New value to cascade (type <NULL> or leave empty for NULL on numeric/date columns)");
            if (!targetRows.isEmpty() && defaultCol != null) {
                Object currVal = targetRows.get(0).get(defaultCol);
                if (currVal != null) newValField.setText(currVal.toString());
            }

            colBox.addActionListener(ev -> {
                if (colBox.isAdjusting || targetRows.isEmpty()) return;
                String sc = colBox.getSelectedText();
                if (sc != null && !sc.isEmpty()) {
                    Object cv = targetRows.get(0).get(sc);
                    newValField.setText(cv != null ? cv.toString() : "");
                }
            });

            JButton removeBtn = new JButton("✕");
            removeBtn.setToolTipText("Remove this column");
            removeBtn.setMargin(new Insets(2, 6, 2, 6));
            removeBtn.setPreferredSize(new Dimension(30, 28));
            removeBtn.setFocusPainted(false);

            gc.gridx = 0; gc.weightx = 0.52;
            rowPanel.add(colBox, gc);
            gc.gridx = 1; gc.weightx = 0.48;
            rowPanel.add(newValField, gc);
            gc.gridx = 2; gc.weightx = 0; gc.insets = new Insets(3, 0, 3, 0);
            rowPanel.add(removeBtn, gc);

            colCombos.add(colBox);
            valFields.add(newValField);
            removeButtons.add(removeBtn);
            rowPanels.add(rowPanel);

            removeBtn.addActionListener(ev -> {
                int idx = rowPanels.indexOf(rowPanel);
                if (idx >= 0 && rowPanels.size() > 1) {
                    colCombos.remove(idx);
                    valFields.remove(idx);
                    removeButtons.remove(idx);
                    rowPanels.remove(idx);
                    rowsContainer.remove(rowPanel);
                    syncRemoveVisibility.run();
                    rowsContainer.revalidate();
                    rowsContainer.repaint();
                    cfgDialog.pack();
                }
            });

            rowsContainer.add(rowPanel);
            syncRemoveVisibility.run();
            rowsContainer.revalidate();
            rowsContainer.repaint();
            cfgDialog.pack();
        };

        // Start with one column row
        addColumnRow.run();

        JScrollPane rowsScroll = new JScrollPane(rowsContainer);
        rowsScroll.setBorder(BorderFactory.createEmptyBorder());
        rowsScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        rowsScroll.setPreferredSize(new Dimension(520, 120));

        JButton addColBtn = new JButton("+ Add Another Column");
        addColBtn.setFocusPainted(false);
        addColBtn.setToolTipText("Add another column to cascade update in the same atomic transaction");
        addColBtn.addActionListener(ev -> {
            addColumnRow.run();
            int targetH = Math.min(280, Math.max(90, rowPanels.size() * 40 + 12));
            rowsScroll.setPreferredSize(new Dimension(520, targetH));
            cfgDialog.pack();
            // Focus the newly added searchable column combo
            com.dbtool.ui.components.SearchableComboBox<String> lastBox = colCombos.get(colCombos.size() - 1);
            SwingUtilities.invokeLater(() -> {
                lastBox.requestFocusInWindow();
                if (lastBox.getEditor() != null && lastBox.getEditor().getEditorComponent() instanceof JTextField) {
                    ((JTextField) lastBox.getEditor().getEditorComponent()).selectAll();
                }
            });
        });

        JCheckBox traceLinkedCheck = new JCheckBox("Trace linked child tables via foreign keys (uncheck to update only the selected row(s))", true);
        traceLinkedCheck.setToolTipText("Uncheck for an instant single-table update on only the selected row(s) with zero foreign-key queries.");

        JPanel centerPanel = new JPanel(new BorderLayout(0, 6));
        centerPanel.add(colHeaders, BorderLayout.NORTH);
        centerPanel.add(rowsScroll, BorderLayout.CENTER);
        JPanel addRowBar = new JPanel();
        addRowBar.setLayout(new BoxLayout(addRowBar, BoxLayout.Y_AXIS));
        JPanel addBtnWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 4));
        addBtnWrap.add(addColBtn);
        JPanel checkWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        checkWrap.add(traceLinkedCheck);
        addRowBar.add(addBtnWrap);
        addRowBar.add(checkWrap);
        centerPanel.add(addRowBar, BorderLayout.SOUTH);
        cfgDialog.add(centerPanel, BorderLayout.CENTER);

        final boolean[] accepted = {false};
        final Map<String, Object> collectedUpdates = new LinkedHashMap<>();

        JButton okBtn = new JButton("OK");
        okBtn.setFont(com.dbtool.util.ThemeManager.getUiFont(Font.BOLD, 12));
        okBtn.setBackground(new Color(59, 130, 246));
        okBtn.setForeground(Color.WHITE);
        okBtn.setFocusPainted(false);

        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.setFocusPainted(false);
        cancelBtn.addActionListener(ev -> cfgDialog.dispose());

        okBtn.addActionListener(ev -> {
            collectedUpdates.clear();
            Set<String> validColsLower = new HashSet<>();
            Map<String, String> exactCaseLookup = new HashMap<>();
            for (String c : colNames) {
                validColsLower.add(c.toLowerCase());
                exactCaseLookup.put(c.toLowerCase(), c);
            }

            for (int i = 0; i < colCombos.size(); i++) {
                String rawCol = colCombos.get(i).getSelectedText();
                if (rawCol.isEmpty() || !validColsLower.contains(rawCol.toLowerCase())) {
                    JOptionPane.showMessageDialog(cfgDialog,
                            "Row " + (i + 1) + ": Please select a valid column from table '" + tbl + "'.",
                            "Invalid Column", JOptionPane.WARNING_MESSAGE);
                    colCombos.get(i).requestFocusInWindow();
                    return;
                }
                String exactCol = exactCaseLookup.get(rawCol.toLowerCase());
                if (collectedUpdates.containsKey(exactCol)) {
                    JOptionPane.showMessageDialog(cfgDialog,
                            "Column '" + exactCol + "' is listed more than once. Please pick distinct columns.",
                            "Duplicate Column", JOptionPane.WARNING_MESSAGE);
                    colCombos.get(i).requestFocusInWindow();
                    return;
                }
                collectedUpdates.put(exactCol, valFields.get(i).getText().trim());
            }

            if (collectedUpdates.isEmpty()) return;
            accepted[0] = true;
            cfgDialog.dispose();
        });

        // Escape key closes dialog
        cfgDialog.getRootPane().registerKeyboardAction(
                ev -> cfgDialog.dispose(),
                KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW
        );

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnPanel.add(okBtn);
        btnPanel.add(cancelBtn);
        cfgDialog.add(btnPanel, BorderLayout.SOUTH);

        rowsScroll.setPreferredSize(new Dimension(520, 52));
        cfgDialog.pack();
        cfgDialog.setMinimumSize(new Dimension(540, 210));
        cfgDialog.setLocationRelativeTo(this);
        cfgDialog.setVisible(true);

        if (!accepted[0] || collectedUpdates.isEmpty()) return;

        try {
            new com.dbtool.panels.CascadeUpdateDialog(
                    mainFrame,
                    mainFrame.getDbManager(),
                    tbl,
                    targetRows,
                    collectedUpdates,
                    traceLinkedCheck.isSelected(),
                    this::loadTableData
            ).setVisible(true);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "Failed to launch Cascade Update:\n" + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openCodeGenDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        new com.dbtool.panels.EntityCodeGeneratorDialog(mainFrame, mainFrame.getDbManager(), tbl).setVisible(true);
    }

    private void openMockDataDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        if (tbl == null || tbl.trim().isEmpty()) {
            JOptionPane.showMessageDialog(this, "No table is currently selected.", "Warning", JOptionPane.WARNING_MESSAGE);
            return;
        }
        new com.dbtool.panels.MockDataGeneratorDialog(mainFrame, mainFrame.getDbManager(), tbl, this::loadTableData).setVisible(true);
    }

    private void openDataImportDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        new com.dbtool.panels.DataImporterDialog(mainFrame, mainFrame.getDbManager(), tbl, this::loadTableData).setVisible(true);
    }

    private void openIndexAdvisorDialog() {
        String tbl = (String) browseTableDropdown.getSelectedItem();
        new com.dbtool.panels.IndexAdvisorDialog(mainFrame, mainFrame.getDbManager(), tbl).setVisible(true);
    }

    private void openColumnSelector() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            if (selectedTable == null) return;
            List<String> rawCols = mainFrame.getDbManager().getColumnNames(selectedTable);
            if (rawCols == null || rawCols.isEmpty()) return;
            List<String> allCols = new ArrayList<>(new LinkedHashSet<>(rawCols));
            if (allCols.isEmpty()) return;
    
            JDialog dialog = new JDialog(mainFrame, "Select Columns — " + selectedTable, true);
            dialog.setResizable(true);
            dialog.setLayout(new BorderLayout(6, 6));
            JPanel cbPanel = new JPanel();
            cbPanel.setLayout(new BoxLayout(cbPanel, BoxLayout.Y_AXIS));
            cbPanel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            
            Set<String> selectedSet = new LinkedHashSet<>(currentSelectedColumns);
            Set<String> addedCheckboxes = new HashSet<>();
            List<JCheckBox> checkBoxes = new ArrayList<>();
            for (String col : allCols) {
                if (!addedCheckboxes.add(col.trim())) continue;
                JCheckBox cb = new JCheckBox(col.trim());
                if (selectedSet.isEmpty() || selectedSet.contains(col.trim())) {
                    cb.setSelected(true);
                }
                checkBoxes.add(cb);
                cbPanel.add(cb);
            }
            
            JScrollPane scroll = new JScrollPane(cbPanel);
            scroll.getVerticalScrollBar().setUnitIncrement(16);
            dialog.add(scroll, BorderLayout.CENTER);
            
            // Search bar + Select All / Unselect All header
            JPanel northContainer = new JPanel(new BorderLayout(4, 4));
            northContainer.setBorder(BorderFactory.createEmptyBorder(8, 10, 2, 10));

            JPanel searchRow = new JPanel(new BorderLayout(6, 0));
            JLabel searchLbl = new JLabel("🔍 Search:");
            JTextField searchField = new JTextField();
            searchField.setToolTipText("Type to filter columns by name...");
            JButton clearSearchBtn = new JButton("✕");
            clearSearchBtn.setMargin(new Insets(2, 6, 2, 6));
            clearSearchBtn.setToolTipText("Clear search filter");
            clearSearchBtn.addActionListener(e -> searchField.setText(""));
            searchRow.add(searchLbl, BorderLayout.WEST);
            searchRow.add(searchField, BorderLayout.CENTER);
            searchRow.add(clearSearchBtn, BorderLayout.EAST);

            JLabel countLabel = new JLabel();
            Runnable updateCountLabel = () -> {
                int sel = 0;
                for (JCheckBox cb : checkBoxes) if (cb.isSelected()) sel++;
                countLabel.setText("Selected: " + sel + " / " + checkBoxes.size());
            };
            for (JCheckBox cb : checkBoxes) {
                cb.addActionListener(e -> updateCountLabel.run());
            }
            updateCountLabel.run();

            Runnable filterColumns = () -> {
                String q = searchField.getText().trim().toLowerCase(java.util.Locale.ROOT);
                cbPanel.removeAll();
                for (JCheckBox cb : checkBoxes) {
                    if (q.isEmpty() || cb.getText().toLowerCase(java.util.Locale.ROOT).contains(q)) {
                        cbPanel.add(cb);
                    }
                }
                cbPanel.revalidate();
                cbPanel.repaint();
            };

            searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { filterColumns.run(); }
                @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { filterColumns.run(); }
                @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { filterColumns.run(); }
            });

            JPanel topPanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 2));
            JButton selectAllBtn = new JButton("Select All");
            JButton unselectAllBtn = new JButton("Unselect All");
            selectAllBtn.addActionListener(e -> {
                String q = searchField.getText().trim().toLowerCase(java.util.Locale.ROOT);
                for (JCheckBox cb : checkBoxes) {
                    if (q.isEmpty() || cb.getText().toLowerCase(java.util.Locale.ROOT).contains(q)) {
                        cb.setSelected(true);
                    }
                }
                updateCountLabel.run();
            });
            unselectAllBtn.addActionListener(e -> {
                String q = searchField.getText().trim().toLowerCase(java.util.Locale.ROOT);
                for (JCheckBox cb : checkBoxes) {
                    if (q.isEmpty() || cb.getText().toLowerCase(java.util.Locale.ROOT).contains(q)) {
                        cb.setSelected(false);
                    }
                }
                updateCountLabel.run();
            });
            topPanel.add(selectAllBtn);
            topPanel.add(unselectAllBtn);

            northContainer.add(searchRow, BorderLayout.NORTH);
            northContainer.add(topPanel, BorderLayout.SOUTH);
            dialog.add(northContainer, BorderLayout.NORTH);
            
            JButton okBtn = new JButton("OK");
            okBtn.setFont(okBtn.getFont().deriveFont(Font.BOLD));
            okBtn.addActionListener(e -> {
                currentSelectedColumns.clear();
                Set<String> chosen = new LinkedHashSet<>();
                for (JCheckBox cb : checkBoxes) {
                    if (cb.isSelected()) {
                        chosen.add(cb.getText().trim());
                    }
                }
                currentSelectedColumns.addAll(chosen);
                if (currentSelectedColumns.size() == allCols.size() || currentSelectedColumns.isEmpty()) {
                    currentSelectedColumns.clear();
                    selectColsButton.setText("Columns (All)");
                } else {
                    selectColsButton.setText("Columns (" + currentSelectedColumns.size() + ")");
                }
                dialog.dispose();
                loadTableData();
            });
            JButton cancelBtn = new JButton("Cancel");
            cancelBtn.addActionListener(e -> dialog.dispose());
            
            JPanel bottomPanel = new JPanel(new BorderLayout(8, 0));
            bottomPanel.setBorder(BorderFactory.createEmptyBorder(4, 12, 8, 12));
            bottomPanel.add(countLabel, BorderLayout.WEST);
            JPanel btnRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
            btnRight.add(okBtn);
            btnRight.add(cancelBtn);
            bottomPanel.add(btnRight, BorderLayout.EAST);
            dialog.add(bottomPanel, BorderLayout.SOUTH);

            dialog.getRootPane().setDefaultButton(okBtn);
            dialog.getRootPane().registerKeyboardAction(
                    e -> dialog.dispose(),
                    KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                    JComponent.WHEN_IN_FOCUSED_WINDOW
            );
            
            dialog.setSize(380, 480);
            dialog.setLocationRelativeTo(this);
            SwingUtilities.invokeLater(searchField::requestFocusInWindow);
            dialog.setVisible(true);
    }

    private void openBrowseAggregatesDialog() {
        String selectedTable = (String) browseTableDropdown.getSelectedItem();
        if (selectedTable == null) {
            JOptionPane.showMessageDialog(this, "Please select a table first.", "No Table Selected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<String> cols = mainFrame.getDbManager().getColumnNames(selectedTable);
        if (cols.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No columns found for table: " + selectedTable, "Empty Table", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JDialog dialog = new JDialog(mainFrame, "📊 Aggregates & Group By — " + selectedTable, true);
        dialog.setLayout(new BorderLayout(8, 8));
        dialog.setSize(680, 560);
        dialog.setLocationRelativeTo(mainFrame);

        JPanel mainForm = new JPanel(new GridBagLayout());
        mainForm.setBorder(BorderFactory.createEmptyBorder(10, 14, 8, 14));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        // Group By row
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0.35;
        mainForm.add(new JLabel("GROUP BY Column:"), gbc);
        JComboBox<String> groupByCb = new JComboBox<>();
        groupByCb.addItem("-- None (Overall Table Summary) --");
        for (String c : cols) groupByCb.addItem(c);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(groupByCb, gbc);

        // Header
        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 2;
        JLabel aggHeader = new JLabel("Aggregate Metrics (COUNT, SUM, AVG, MIN, MAX):");
        aggHeader.setFont(aggHeader.getFont().deriveFont(Font.BOLD));
        mainForm.add(aggHeader, gbc);
        gbc.gridwidth = 1;

        // 1. COUNT(*)
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0.35;
        JCheckBox countAllCb = new JCheckBox("COUNT(*) Total Rows", true);
        mainForm.add(countAllCb, gbc);
        JTextField countAllAlias = new JTextField("total_count", 10);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(countAllAlias, gbc);

        // 2. COUNT(DISTINCT col)
        gbc.gridx = 0; gbc.gridy = 3; gbc.weightx = 0.35;
        JCheckBox countDistCb = new JCheckBox("COUNT(DISTINCT):");
        mainForm.add(countDistCb, gbc);
        JPanel cdP = new JPanel(new BorderLayout(4, 0));
        JComboBox<String> countDistCol = new JComboBox<>(cols.toArray(new String[0]));
        JTextField countDistAlias = new JTextField("distinct_count", 10);
        cdP.add(countDistCol, BorderLayout.CENTER);
        cdP.add(countDistAlias, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(cdP, gbc);

        // 3. SUM(col)
        gbc.gridx = 0; gbc.gridy = 4; gbc.weightx = 0.35;
        JCheckBox sumCb = new JCheckBox("SUM(col):");
        mainForm.add(sumCb, gbc);
        JPanel sumP = new JPanel(new BorderLayout(4, 0));
        JComboBox<String> sumCol = new JComboBox<>(cols.toArray(new String[0]));
        JTextField sumAlias = new JTextField("total_sum", 10);
        sumP.add(sumCol, BorderLayout.CENTER);
        sumP.add(sumAlias, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(sumP, gbc);

        // 4. AVG(col)
        gbc.gridx = 0; gbc.gridy = 5; gbc.weightx = 0.35;
        JCheckBox avgCb = new JCheckBox("AVG(col):");
        mainForm.add(avgCb, gbc);
        JPanel avgP = new JPanel(new BorderLayout(4, 0));
        JComboBox<String> avgCol = new JComboBox<>(cols.toArray(new String[0]));
        JTextField avgAlias = new JTextField("avg_val", 10);
        avgP.add(avgCol, BorderLayout.CENTER);
        avgP.add(avgAlias, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(avgP, gbc);

        // 5. MIN(col)
        gbc.gridx = 0; gbc.gridy = 6; gbc.weightx = 0.35;
        JCheckBox minCb = new JCheckBox("MIN(col):");
        mainForm.add(minCb, gbc);
        JPanel minP = new JPanel(new BorderLayout(4, 0));
        JComboBox<String> minCol = new JComboBox<>(cols.toArray(new String[0]));
        JTextField minAlias = new JTextField("min_val", 10);
        minP.add(minCol, BorderLayout.CENTER);
        minP.add(minAlias, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(minP, gbc);

        // 6. MAX(col)
        gbc.gridx = 0; gbc.gridy = 7; gbc.weightx = 0.35;
        JCheckBox maxCb = new JCheckBox("MAX(col):");
        mainForm.add(maxCb, gbc);
        JPanel maxP = new JPanel(new BorderLayout(4, 0));
        JComboBox<String> maxCol = new JComboBox<>(cols.toArray(new String[0]));
        JTextField maxAlias = new JTextField("max_val", 10);
        maxP.add(maxCol, BorderLayout.CENTER);
        maxP.add(maxAlias, BorderLayout.EAST);
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(maxP, gbc);

        // HAVING Clause
        gbc.gridx = 0; gbc.gridy = 8; gbc.weightx = 0.35;
        mainForm.add(new JLabel("HAVING (Optional):"), gbc);
        JTextField havingField = new JTextField(20);
        havingField.setToolTipText("e.g. COUNT(*) > 1 or AVG(salary) > 50000");
        gbc.gridx = 1; gbc.weightx = 0.65;
        mainForm.add(havingField, gbc);

        // Preview Area
        JTextArea previewArea = new JTextArea(4, 40);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        previewArea.setEditable(false);
        previewArea.setLineWrap(true);
        previewArea.setWrapStyleWord(true);
        JScrollPane previewScroll = new JScrollPane(previewArea);
        previewScroll.setBorder(BorderFactory.createTitledBorder("Generated SQL Statement"));

        Runnable updatePreview = () -> {
            List<String> selectParts = new ArrayList<>();
            String groupCol = (String) groupByCb.getSelectedItem();
            boolean hasGroup = groupCol != null && !groupCol.startsWith("--");
            if (hasGroup) {
                selectParts.add(mainFrame.getDbManager().quoteColumnName(groupCol));
            }
            if (countAllCb.isSelected()) {
                String al = countAllAlias.getText().trim();
                selectParts.add("COUNT(*)" + (al.isEmpty() ? "" : " AS " + al));
            }
            if (countDistCb.isSelected() && countDistCol.getSelectedItem() != null) {
                String al = countDistAlias.getText().trim();
                selectParts.add("COUNT(DISTINCT " + mainFrame.getDbManager().quoteColumnName((String) countDistCol.getSelectedItem()) + ")" + (al.isEmpty() ? "" : " AS " + al));
            }
            if (sumCb.isSelected() && sumCol.getSelectedItem() != null) {
                String al = sumAlias.getText().trim();
                selectParts.add("SUM(" + mainFrame.getDbManager().quoteColumnName((String) sumCol.getSelectedItem()) + ")" + (al.isEmpty() ? "" : " AS " + al));
            }
            if (avgCb.isSelected() && avgCol.getSelectedItem() != null) {
                String al = avgAlias.getText().trim();
                selectParts.add("AVG(" + mainFrame.getDbManager().quoteColumnName((String) avgCol.getSelectedItem()) + ")" + (al.isEmpty() ? "" : " AS " + al));
            }
            if (minCb.isSelected() && minCol.getSelectedItem() != null) {
                String al = minAlias.getText().trim();
                selectParts.add("MIN(" + mainFrame.getDbManager().quoteColumnName((String) minCol.getSelectedItem()) + ")" + (al.isEmpty() ? "" : " AS " + al));
            }
            if (maxCb.isSelected() && maxCol.getSelectedItem() != null) {
                String al = maxAlias.getText().trim();
                selectParts.add("MAX(" + mainFrame.getDbManager().quoteColumnName((String) maxCol.getSelectedItem()) + ")" + (al.isEmpty() ? "" : " AS " + al));
            }

            if (selectParts.isEmpty()) {
                selectParts.add("COUNT(*)");
            }

            StringBuilder q = new StringBuilder("SELECT ");
            q.append(String.join(", ", selectParts));
            q.append(" FROM ").append(mainFrame.getDbManager().quoteTableName(selectedTable));
            String where = buildBrowseWhereClause();
            if (where != null && !where.isEmpty()) {
                q.append(where);
            }
            if (hasGroup) {
                q.append(" GROUP BY ").append(mainFrame.getDbManager().quoteColumnName(groupCol));
            }
            String hav = havingField.getText().trim();
            if (!hav.isEmpty()) {
                q.append(" HAVING ").append(hav);
            }
            previewArea.setText(q.toString());
        };

        groupByCb.addActionListener(e -> updatePreview.run());
        countAllCb.addActionListener(e -> updatePreview.run());
        countDistCb.addActionListener(e -> updatePreview.run());
        countDistCol.addActionListener(e -> updatePreview.run());
        sumCb.addActionListener(e -> updatePreview.run());
        sumCol.addActionListener(e -> updatePreview.run());
        avgCb.addActionListener(e -> updatePreview.run());
        avgCol.addActionListener(e -> updatePreview.run());
        minCb.addActionListener(e -> updatePreview.run());
        minCol.addActionListener(e -> updatePreview.run());
        maxCb.addActionListener(e -> updatePreview.run());
        maxCol.addActionListener(e -> updatePreview.run());
        countAllAlias.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
        });
        havingField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { updatePreview.run(); }
        });
        updatePreview.run();

        JPanel centerPanel = new JPanel(new BorderLayout(4, 4));
        centerPanel.add(mainForm, BorderLayout.NORTH);
        centerPanel.add(previewScroll, BorderLayout.CENTER);
        dialog.add(centerPanel, BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 6));
        JButton runBtn = new JButton("▶ Run Aggregate Query");
        runBtn.setFont(runBtn.getFont().deriveFont(Font.BOLD));
        runBtn.setForeground(new Color(0, 150, 0));
        JButton openSqlBtn = new JButton("Open in SQL Editor");
        JButton copySqlBtn = new JButton("📋 Copy SQL");
        JButton closeBtn = new JButton("Close");

        runBtn.addActionListener(e -> {
            String sql = previewArea.getText();
            dialog.dispose();
            lastExecutedBrowseQuery = sql;
            new Thread(() -> {
                try {
                    DefaultTableModel model = mainFrame.getDbManager().executeQuery(sql);
                    SwingUtilities.invokeLater(() -> browseTable.setModel(model));
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(mainFrame, "Error executing aggregate query: " + ex.getMessage(), "Query Error", JOptionPane.ERROR_MESSAGE));
                }
            }).start();
        });

        openSqlBtn.addActionListener(e -> {
            String sql = previewArea.getText();
            mainFrame.getSqlEditorPanel().setEditorText(sql);
            mainFrame.getTabbedPane().setSelectedComponent(mainFrame.getSqlEditorPanel());
            dialog.dispose();
        });

        copySqlBtn.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(previewArea.getText()), null);
            JOptionPane.showMessageDialog(dialog, "Aggregate SQL copied to clipboard!");
        });

        closeBtn.addActionListener(e -> dialog.dispose());

        btnPanel.add(copySqlBtn);
        btnPanel.add(openSqlBtn);
        btnPanel.add(runBtn);
        btnPanel.add(closeBtn);
        dialog.add(btnPanel, BorderLayout.SOUTH);

        dialog.setVisible(true);
    }

    private String buildCurrentBrowseQuery(boolean includeLimit) {
        String selectedTable = (String) browseTableDropdown.getSelectedItem();
        if (selectedTable == null) return "";

        List<String> selectParts = new ArrayList<>();
        for (Main.AggregateRowPanel arp : browseAggregatePanels) {
            String expr = arp.buildExpression(mainFrame.getDbManager());
            if (!expr.isEmpty()) selectParts.add(expr);
        }
        for (Main.WindowFuncRowPanel wfp : browseWindowFuncPanels) {
            String expr = wfp.buildExpression(mainFrame.getDbManager());
            if (!expr.isEmpty()) selectParts.add(expr);
        }

        List<String> groupByParts = new ArrayList<>();
        for (Main.GroupByRowPanel grp : browseGroupByPanels) {
            String colExpr = grp.getColumnExpression(mainFrame.getDbManager());
            if (!colExpr.isEmpty()) {
                groupByParts.add(colExpr);
                if (!selectParts.isEmpty() && !selectParts.contains(colExpr)) {
                    selectParts.add(0, colExpr);
                }
            }
        }

        String cols;
        if (!selectParts.isEmpty()) {
            List<String> combined = new ArrayList<>();
            Set<String> added = new HashSet<>();
            if (!currentSelectedColumns.isEmpty()) {
                for (String c : new LinkedHashSet<>(currentSelectedColumns)) {
                    String q = mainFrame.getDbManager().quoteColumnName(c);
                    if (added.add(q)) combined.add(q);
                }
            }
            for (String part : selectParts) {
                if (added.add(part)) combined.add(part);
            }
            cols = String.join(", ", combined);
        } else if (!currentSelectedColumns.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            Set<String> uniqueCols = new LinkedHashSet<>(currentSelectedColumns);
            int i = 0;
            for (String c : uniqueCols) {
                sb.append(mainFrame.getDbManager().quoteColumnName(c));
                if (++i < uniqueCols.size()) sb.append(", ");
            }
            cols = sb.toString();
        } else {
            cols = "*";
        }

        String distinctStr = browseDistinctCheckbox.isSelected() ? "DISTINCT " : "";
        String sampleStr = "";
        String sampleChoice = (String) browseSampleDropdown.getSelectedItem();
        if (sampleChoice != null && !sampleChoice.equals("Sample: None")) {
            sampleStr = " TABLESAMPLE " + sampleChoice;
        }

        StringBuilder q = new StringBuilder();
        q.append("SELECT ").append(distinctStr).append(cols)
         .append(" FROM ").append(mainFrame.getDbManager().quoteTableName(selectedTable))
         .append(sampleStr);

        q.append(buildBrowseWhereClause());

        if (!groupByParts.isEmpty()) {
            q.append(" GROUP BY ").append(String.join(", ", groupByParts));
        }

        if (!browseHavingPanels.isEmpty()) {
            StringBuilder hsb = new StringBuilder(" HAVING ");
            int hCount = 0;
            for (Main.HavingRowPanel hrp : browseHavingPanels) {
                String clause = hrp.buildClause(mainFrame.getDbManager());
                if (clause.isEmpty()) continue;
                if (hCount > 0) hsb.append(" ").append(hrp.logicDropdown.getSelectedItem()).append(" ");
                hsb.append(clause);
                hCount++;
            }
            if (hCount > 0) q.append(hsb.toString());
        }

        if (!browseOrderByPanels.isEmpty()) {
            StringBuilder osb = new StringBuilder(" ORDER BY ");
            for (int i = 0; i < browseOrderByPanels.size(); i++) {
                Main.OrderByPanel op = browseOrderByPanels.get(i);
                String col = (String) op.columnDropdown.getSelectedItem();
                String dir = (String) op.dirDropdown.getSelectedItem();
                if (col != null) {
                    osb.append(mainFrame.getDbManager().quoteColumnName(col)).append(" ").append(dir);
                    if (i < browseOrderByPanels.size() - 1) osb.append(", ");
                }
            }
            q.append(osb.toString());
        }

        if (includeLimit) {
            String limitStr = limitField.getText().trim();
            if (!limitStr.isEmpty()) {
                try { q.append(" LIMIT ").append(Integer.parseInt(limitStr)); } catch (Exception ignored) {}
            }
            String lockChoice = (String) browseLockDropdown.getSelectedItem();
            if (lockChoice != null && !lockChoice.equals("Lock: None")) {
                q.append(" ").append(lockChoice);
            }
        }

        return q.toString();
    }

    public void loadTableData() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            if (selectedTable == null) return;
            
            lastBrowseBaseQuery = buildCurrentBrowseQuery(false);
            browseCurrentOffset = 0;
            browseHasMore = true;
            fetchBrowseData(false);
        }
    private void fetchBrowseData(boolean append) {
        if (isBrowseLoading || lastBrowseBaseQuery == null || lastBrowseBaseQuery.isEmpty()) return;
        if (append && !browseHasMore) return;
        
        String limitStr = limitField.getText().trim();
        Integer userLimit = null;
        if (!limitStr.isEmpty()) {
            try {
                userLimit = Integer.parseInt(limitStr);
                if (userLimit <= 0) userLimit = null;
            } catch (NumberFormatException ignored) {}
        }
        
        if (userLimit != null && append && browseCurrentOffset >= userLimit) {
            browseHasMore = false;
            return;
        }
        
        isBrowseLoading = true;
        
        int fetchLimit;
        if (userLimit != null) {
            int remaining = userLimit - browseCurrentOffset;
            if (remaining <= 0) {
                browseHasMore = false;
                isBrowseLoading = false;
                return;
            }
            if (userLimit <= 1000) {
                fetchLimit = remaining;
                browseHasMore = false;
            } else {
                fetchLimit = Math.min(500, remaining);
                browseHasMore = (browseCurrentOffset + fetchLimit < userLimit);
            }
        } else {
            fetchLimit = 100; // Show first 100 and add more as you scroll
        }
        
        if (fetchLimit <= 0) {
            browseHasMore = false;
            isBrowseLoading = false;
            return;
        }
        
        String lockChoice = (String) browseLockDropdown.getSelectedItem();
        String lockStr = (lockChoice != null && !lockChoice.equals("Lock: None")) ? " " + lockChoice : "";
        String pagingStr = (browseCurrentOffset > 0)
                ? " LIMIT " + fetchLimit + " OFFSET " + browseCurrentOffset
                : " LIMIT " + fetchLimit;
        String query = lastBrowseBaseQuery + pagingStr + lockStr;
        
        if (!append) {
            lastExecutedBrowseQuery = query;
            browseTable.setModel(new DefaultTableModel(new Object[][]{{"Loading..."}}, new String[]{"Status"}));
            browseRowCountLabel.setText(" (Loading...)");
        }
        
        final String finalQuery = query;
        final int currentLimit = fetchLimit;
        final Integer finalUserLimit = userLimit;
        final DatabaseManager targetDb = mainFrame.getDbManager();
        final int fetchGen = clearGeneration;

        com.dbtool.core.concurrency.TaskCoordinator.shared().submitRunnable("Browse Fetch", () -> {
            try {
                final DefaultTableModel model = targetDb.executeQuery(finalQuery);
                SwingUtilities.invokeLater(() -> {
                    if (fetchGen != clearGeneration) {
                        isBrowseLoading = false;
                        return;
                    }
                    if (append) {
                        if (browseTable.getModel() instanceof DefaultTableModel
                                && browseTable.getModel().getColumnCount() == model.getColumnCount()) {
                            DefaultTableModel existing = (DefaultTableModel) browseTable.getModel();
                            for (int r = 0; r < model.getRowCount(); r++) {
                                java.util.Vector<Object> row = new java.util.Vector<>();
                                for (int c = 0; c < model.getColumnCount(); c++) {
                                    row.add(model.getValueAt(r, c));
                                }
                                existing.addRow(row);
                            }
                        }
                    } else {
                        browseTable.setModel(model);
                        com.dbtool.ui.components.SmartTableColumnAdjuster.adjustColumnWidths(browseTable);
                    }

                    if (model.getRowCount() > 0) {
                        browseCurrentOffset += model.getRowCount();
                    }
                    if (model.getRowCount() < currentLimit) {
                        browseHasMore = false;
                    }
                    if (finalUserLimit != null && browseCurrentOffset >= finalUserLimit) {
                        browseHasMore = false;
                    }

                    int totalLoaded = browseTable.getRowCount();
                    if (finalUserLimit != null) {
                        browseRowCountLabel.setText(" (" + totalLoaded + " rows, Limit: " + finalUserLimit + ")");
                    } else {
                        browseRowCountLabel.setText(browseHasMore ? " (" + totalLoaded + "+ rows)" : " (" + totalLoaded + " rows)");
                    }
                    isBrowseLoading = false;
                });
            } catch (Exception ex) {
                ex.printStackTrace();
                String debugInfo = "Query: " + finalQuery + "\n";
                try (java.sql.Connection c = mainFrame.getDbManager().borrowConnection();
                     java.sql.Statement st = c.createStatement();
                     java.sql.ResultSet rs = st.executeQuery("SELECT current_database(), current_schema()")) {
                    if (rs.next()) debugInfo += "DB: " + rs.getString(1) + ", Schema: " + rs.getString(2) + "\n";
                } catch (Exception ignored) {}
                final String finalDebugInfo = debugInfo;
                SwingUtilities.invokeLater(() -> {
                    if (!append) {
                        browseTable.setModel(new DefaultTableModel(new Object[][]{{"Error"}}, new String[]{"Status"}));
                        browseRowCountLabel.setText(" (Error)");
                    }
                    isBrowseLoading = false;
                    JOptionPane.showMessageDialog(mainFrame, finalDebugInfo + "Error fetching data: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        });
    }
    private String buildBrowseWhereClause() {
            if (browseWherePanels.isEmpty()) return "";
            StringBuilder sb = new StringBuilder(" WHERE ");
            int count = 0;
            for (int i = 0; i < browseWherePanels.size(); i++) {
                Main.WherePanel wp = browseWherePanels.get(i);
                String cond = wp.buildConditionClause(mainFrame.getDbManager());
                if (cond.isEmpty()) continue;
                if (count > 0) sb.append(wp.logicDropdown.getSelectedItem()).append(" ");
                sb.append(cond);
                count++;
            }
            return count > 0 ? sb.toString() : "";
        }
    private void addBrowseAggregateRow() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            List<String> cols = selectedTable != null ? mainFrame.getDbManager().getColumnNames(selectedTable) : new ArrayList<>();
            Main.AggregateRowPanel row = mainFrame.new AggregateRowPanel(false, browseAggregatePanels, browseAggregateContainer);
            row.updateColumns(cols);
            browseAggregatePanels.add(row);
            browseAggregateContainer.add(row);
            browseAggregateContainer.revalidate();
            browseAggregateContainer.repaint();
        }
    private void addBrowseGroupByRow() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            List<String> cols = selectedTable != null ? mainFrame.getDbManager().getColumnNames(selectedTable) : new ArrayList<>();
            Main.GroupByRowPanel row = mainFrame.new GroupByRowPanel(false, browseGroupByPanels, browseGroupByContainer);
            row.updateColumns(cols);
            browseGroupByPanels.add(row);
            browseGroupByContainer.add(row);
            browseGroupByContainer.revalidate();
            browseGroupByContainer.repaint();
        }
    private void addBrowseHavingRow() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            List<String> cols = selectedTable != null ? mainFrame.getDbManager().getColumnNames(selectedTable) : new ArrayList<>();
            boolean isFirst = browseHavingPanels.isEmpty();
            Main.HavingRowPanel row = mainFrame.new HavingRowPanel(isFirst, false, browseHavingPanels, browseHavingContainer);
            row.updateColumns(cols);
            browseHavingPanels.add(row);
            browseHavingContainer.add(row);
            browseHavingContainer.revalidate();
            browseHavingContainer.repaint();
        }
    private void addBrowseWindowFuncRow() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            List<String> cols = selectedTable != null ? mainFrame.getDbManager().getColumnNames(selectedTable) : new ArrayList<>();
            Main.WindowFuncRowPanel row = mainFrame.new WindowFuncRowPanel(browseWindowFuncPanels, browseWindowFuncContainer);
            row.updateColumns(cols);
            browseWindowFuncPanels.add(row);
            browseWindowFuncContainer.add(row);
            browseWindowFuncContainer.revalidate();
            browseWindowFuncContainer.repaint();
        }
    private void addBrowseOrderByRow() {
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            List<String> cols = selectedTable != null ? mainFrame.getDbManager().getColumnNames(selectedTable) : new ArrayList<>();
            Main.OrderByPanel op = mainFrame.new OrderByPanel(false, browseOrderByPanels, browseOrderByContainer);
            op.updateColumns(cols);
            browseOrderByPanels.add(op);
            browseOrderByContainer.add(op);
            browseOrderByContainer.revalidate();
            browseOrderByContainer.repaint();
        }
    public void addBrowseWhereRow() {
            boolean isFirst = browseWherePanels.isEmpty();
            String selectedTable = (String) browseTableDropdown.getSelectedItem();
            Main.WherePanel wp = mainFrame.new WherePanel(isFirst, browseWherePanels, browseWhereContainer);
            List<String> tables = new ArrayList<>();
            if (selectedTable != null) tables.add(selectedTable);
            wp.updateTables(tables);
            if (selectedTable != null) wp.tableDropdown.setSelectedItem(selectedTable);
            wp.fetchTablesFromDb();
            browseWherePanels.add(wp);
            browseWhereContainer.add(wp);
            browseWhereContainer.revalidate();
            browseWhereContainer.repaint();
        }
        private final Main mainFrame;

    public BrowseTabPanel(Main mainFrame) {
        this.mainFrame = mainFrame;
        this.browseTable = mainFrame.new UpdatableTable(() -> (String) browseTableDropdown.getSelectedItem());
            setLayout(new BorderLayout());
            add(createBrowsePanel(), BorderLayout.CENTER);
        }
        public JTable getBrowseTable() {
            return browseTable;
        }

        public void clearData() {
            clearGeneration++;
            suppressTableChangeReset = true;
            try {
                browseTableDropdown.setAllItems(Collections.emptyList());
            } finally {
                suppressTableChangeReset = false;
            }
            currentSelectedColumns.clear();
            selectColsButton.setText("Columns (All)");
            browseWherePanels.clear();
            browseWhereContainer.removeAll();
            browseOrderByPanels.clear();
            browseOrderByContainer.removeAll();
            browseAggregatePanels.clear();
            browseAggregateContainer.removeAll();
            browseGroupByPanels.clear();
            browseGroupByContainer.removeAll();
            browseHavingPanels.clear();
            browseHavingContainer.removeAll();
            browseWindowFuncPanels.clear();
            browseWindowFuncContainer.removeAll();

            lastExecutedBrowseQuery = "";
            lastBrowseBaseQuery = "";
            browseCurrentOffset = 0;
            browseHasMore = false;
            isBrowseLoading = false;
            browseRowCountLabel.setText("");
            browseTable.setModel(new DefaultTableModel());

            browseWhereContainer.revalidate(); browseWhereContainer.repaint();
            browseOrderByContainer.revalidate(); browseOrderByContainer.repaint();
            browseAggregateContainer.revalidate(); browseAggregateContainer.repaint();
            browseGroupByContainer.revalidate(); browseGroupByContainer.repaint();
            browseHavingContainer.revalidate(); browseHavingContainer.repaint();
            browseWindowFuncContainer.revalidate(); browseWindowFuncContainer.repaint();
        }

        public void refreshTables() {
            Object sel = browseTableDropdown.getSelectedItem();
            suppressTableChangeReset = true;
            try {
                browseTableDropdown.setAllItems(mainFrame.getLoadedTables());
                if (sel != null && mainFrame.getLoadedTables().contains(sel)) {
                    browseTableDropdown.setSelectedItem(sel);
                }
            } finally {
                suppressTableChangeReset = false;
            }
            for (Main.WherePanel wp : browseWherePanels) {
                wp.fetchTablesFromDb();
            }
        }
        public void setBrowseTableDropdownValue(String val) {
            browseTableDropdown.setSelectedItem(val);
        }

        public com.dbtool.model.SessionSnapshot.BrowseState captureBrowseState() {
            com.dbtool.model.SessionSnapshot.BrowseState bs = new com.dbtool.model.SessionSnapshot.BrowseState();
            bs.tableName = (String) browseTableDropdown.getSelectedItem();
            bs.distinct = browseDistinctCheckbox.isSelected();
            bs.limit = limitField.getText();
            bs.selectedColumns = new ArrayList<>(currentSelectedColumns);
            for (Main.WherePanel wp : browseWherePanels) {
                bs.wheres.add(wp.captureWhereState());
            }
            for (Main.OrderByPanel op : browseOrderByPanels) {
                bs.orderBys.add(op.captureOrderByState());
            }
            return bs;
        }

        public void restoreBrowseState(com.dbtool.model.SessionSnapshot.BrowseState bs) {
            if (bs == null) return;
            suppressTableChangeReset = true;
            try {
                if (bs.tableName != null && !bs.tableName.isEmpty()) {
                    browseTableDropdown.setSelectedItem(bs.tableName);
                }
            } finally {
                suppressTableChangeReset = false;
            }
            browseDistinctCheckbox.setSelected(bs.distinct);
            if (bs.limit != null) limitField.setText(bs.limit);
            if (bs.selectedColumns != null) {
                currentSelectedColumns.clear();
                currentSelectedColumns.addAll(new LinkedHashSet<>(bs.selectedColumns));
                selectColsButton.setText(currentSelectedColumns.isEmpty() ? "Columns (All)" : "Columns (" + currentSelectedColumns.size() + ")");
            }
            browseWherePanels.clear();
            browseWhereContainer.removeAll();
            if (bs.wheres != null && !bs.wheres.isEmpty()) {
                for (VisualJoinState.WhereState ws : bs.wheres) {
                    addBrowseWhereRow();
                    if (!browseWherePanels.isEmpty()) {
                        browseWherePanels.get(browseWherePanels.size() - 1).restoreWhereState(ws);
                    }
                }
            }
            browseOrderByPanels.clear();
            browseOrderByContainer.removeAll();
            if (bs.orderBys != null && !bs.orderBys.isEmpty()) {
                for (VisualJoinState.OrderByState os : bs.orderBys) {
                    addBrowseOrderByRow();
                    if (!browseOrderByPanels.isEmpty()) {
                        browseOrderByPanels.get(browseOrderByPanels.size() - 1).restoreOrderByState(os);
                    }
                }
            }
            refreshOrderByDropdown();
            browseWhereContainer.revalidate(); browseWhereContainer.repaint();
            browseOrderByContainer.revalidate(); browseOrderByContainer.repaint();
        }
    }
