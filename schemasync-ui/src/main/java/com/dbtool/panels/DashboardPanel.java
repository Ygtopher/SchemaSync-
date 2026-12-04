package com.dbtool.panels;

import com.dbtool.DatabaseManager;
import com.dbtool.ui.components.DashboardTelemetryCharts;
import com.dbtool.ui.components.SplineAreaChartPanel;
import com.dbtool.ui.components.UiIconFactory;
import com.dbtool.util.AppUsageTracker;
import com.dbtool.util.QueryHistory;
import com.dbtool.util.ThemeManager;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Modern Executive Database Mission Control & Interactive Intelligence Dashboard.
 *
 * Features:
 * - Live Database Identity Banner with Radial Schema Health Score Gauge
 * - 4 Primary High-Impact KPI Metric Cards (Catalog, Storage, Query Performance, Pool & Safety)
 * - Central Smooth Spline Area Chart (Catmull-Rom Bezier with translucent gradient fill & timeline)
 * - Actionable Schema & Performance Insights Feed with 1-click execution buttons
 * - Visual Storage Footprint Meters for Top Tables (with double-click navigation)
 * - Executive Studio Launchpad with procedural vector icons
 * - Live Recent Query Execution Stream with duration badges and instant rerun
 */
public class DashboardPanel extends JPanel {

    public static class TableStorageInfo {
        public final String tableName;
        public final long rowCount;
        public final long sizeBytes;
        public double percentOfTotal;

        public TableStorageInfo(String tableName, long rowCount, long sizeBytes) {
            this.tableName = tableName;
            this.rowCount = rowCount;
            this.sizeBytes = sizeBytes;
            this.percentOfTotal = 0.0;
        }
    }

    private DatabaseManager dbManager;
    private final java.util.concurrent.atomic.AtomicBoolean isRefreshing = new java.util.concurrent.atomic.AtomicBoolean(false);

    public void setDbManager(DatabaseManager dbManager) {
        this.dbManager = dbManager;
        refresh();
    }

    public DatabaseManager getDbManager() {
        return dbManager;
    }
    private final Consumer<String> onNavigateToTable;
    private final Runnable onOpenIndexAdvisor;
    private final Runnable onOpenErDiagram;
    private final Runnable onOpenSchemaDrift;
    private final Runnable onOpenOmniSearch;
    private final Runnable onOpenDataMasking;
    private final Runnable onOpenVault;
    private final Runnable onOpenImporter;
    private final Runnable onOpenMockData;

    // Hero Header Components
    private JLabel engineIconLabel;
    private JLabel dbNameLabel;
    private JLabel connStatusPill;
    private JLabel versionBadge;
    private JLabel connDetailsLabel;
    private HealthDialComponent healthDial;
    private JButton refreshBtn;
    private JButton disconnectBtn;

    // 4 KPI Cards
    private JLabel kpiTablesCountLabel;
    private JLabel kpiTablesSubLabel;

    private JLabel kpiStorageSizeLabel;
    private JLabel kpiStorageSubLabel;

    private JLabel kpiLatencyAvgLabel;
    private JLabel kpiLatencySubLabel;

    private JLabel kpiPoolActiveLabel;
    private JLabel kpiPoolSubLabel;

    // Central Spline Chart & Additional Live Telemetry Charts
    private SplineAreaChartPanel splineChartPanel;
    private DashboardTelemetryCharts.QueryMixDonutChart queryMixChart;
    private DashboardTelemetryCharts.LatencyHistogramChart latencyHistogramChart;
    private DashboardTelemetryCharts.HotTablesBarChart hotTablesChart;
    private DashboardTelemetryCharts.ActivityHeatmapChart activityHeatmapChart;
    private DashboardTelemetryCharts.EngineHealthGaugeChart engineHealthChart;
    private long lastTotalStorageBytes = 0L;

    // Actionable Insights Panel
    private JPanel insightsContainer;

    // Storage Distribution Container
    private JPanel storageBarsContainer;

    // Recent Query Timeline Container
    private JPanel queryTimelineContainer;
    private JScrollPane mainScrollPane;

    // Dynamic theme-synced component collections
    private final List<JLabel> primaryTextLabels = new ArrayList<>();
    private final List<JLabel> mutedTextLabels = new ArrayList<>();
    private final List<Map.Entry<JLabel, UiIconFactory.IconType>> accentIcons = new ArrayList<>();

    // State Tracking
    private volatile int lastHealthScore = 95;
    private volatile int lastMissingPks = -1;
    private final List<TableStorageInfo> currentTopTables = new ArrayList<>();

    public DashboardPanel(DatabaseManager dbManager,
                          Consumer<String> onNavigateToTable,
                          Runnable onOpenIndexAdvisor,
                          Runnable onOpenErDiagram,
                          Runnable onOpenSchemaDrift,
                          Runnable onOpenOmniSearch,
                          Runnable onOpenDataMasking,
                          Runnable onOpenVault,
                          Runnable onOpenImporter,
                          Runnable onOpenMockData) {
        this.dbManager = dbManager;
        this.onNavigateToTable = onNavigateToTable;
        this.onOpenIndexAdvisor = onOpenIndexAdvisor;
        this.onOpenErDiagram = onOpenErDiagram;
        this.onOpenSchemaDrift = onOpenSchemaDrift;
        this.onOpenOmniSearch = onOpenOmniSearch;
        this.onOpenDataMasking = onOpenDataMasking;
        this.onOpenVault = onOpenVault;
        this.onOpenImporter = onOpenImporter;
        this.onOpenMockData = onOpenMockData;

        setLayout(new BorderLayout());
        setOpaque(false);

        initUI();
        refreshUsageStatistics();

        // Live theme synchronization across all Dark, Light, Frosted Glass, and Liquid Glass presets
        ThemeManager.addThemeChangeListener(isDark -> applyThemeColors());

        // Auto-refresh when telemetry records new actions (only when dashboard is visible)
        AppUsageTracker.addListener(() -> {
            if (isShowing()) {
                SwingUtilities.invokeLater(this::refreshUsageStatistics);
            }
        });

        // Periodic light heartbeat for live session time & RAM
        javax.swing.Timer heartbeat = new javax.swing.Timer(10000, e -> {
            if (isShowing()) {
                refreshUsageStatistics();
            }
        });
        heartbeat.start();
    }

    private void initUI() {
        JPanel scrollRoot = new JPanel();
        scrollRoot.setLayout(new BoxLayout(scrollRoot, BoxLayout.Y_AXIS));
        scrollRoot.setBorder(new EmptyBorder(16, 20, 20, 20));
        scrollRoot.setOpaque(false);

        // 1. Hero Connection & Health Header
        scrollRoot.add(createHeroHeader());
        scrollRoot.add(Box.createVerticalStrut(14));

        // 2. 4 Primary High-Impact KPI Cards
        scrollRoot.add(createKpiCardsRow());
        scrollRoot.add(Box.createVerticalStrut(14));

        // 3. Central Smooth Spline Area Chart (Catmull-Rom Bezier with Gradient Fill)
        JPanel chartCard = createCardWrapper();
        splineChartPanel = new SplineAreaChartPanel();
        chartCard.add(splineChartPanel, BorderLayout.CENTER);
        scrollRoot.add(chartCard);
        scrollRoot.add(Box.createVerticalStrut(14));

        // 3b. Workload Mix & Latency Distribution Row
        JPanel analyticsRow1 = new JPanel(new GridLayout(1, 2, 12, 0));
        analyticsRow1.setOpaque(false);
        JPanel mixCard = createCardWrapper();
        queryMixChart = new DashboardTelemetryCharts.QueryMixDonutChart();
        mixCard.add(queryMixChart, BorderLayout.CENTER);
        analyticsRow1.add(mixCard);

        JPanel latCard = createCardWrapper();
        latencyHistogramChart = new DashboardTelemetryCharts.LatencyHistogramChart();
        latCard.add(latencyHistogramChart, BorderLayout.CENTER);
        analyticsRow1.add(latCard);
        scrollRoot.add(analyticsRow1);
        scrollRoot.add(Box.createVerticalStrut(14));

        // 3c. Hottest Queried Tables & Daily Activity Heatmap Row
        JPanel analyticsRow2 = new JPanel(new GridLayout(1, 2, 12, 0));
        analyticsRow2.setOpaque(false);
        JPanel hotCard = createCardWrapper();
        hotTablesChart = new DashboardTelemetryCharts.HotTablesBarChart();
        hotCard.add(hotTablesChart, BorderLayout.CENTER);
        analyticsRow2.add(hotCard);

        JPanel heatCard = createCardWrapper();
        activityHeatmapChart = new DashboardTelemetryCharts.ActivityHeatmapChart();
        heatCard.add(activityHeatmapChart, BorderLayout.CENTER);
        analyticsRow2.add(heatCard);
        scrollRoot.add(analyticsRow2);
        scrollRoot.add(Box.createVerticalStrut(14));

        // 3d. Live Engine Cache & Session Health Gauge
        JPanel engineHealthCard = createCardWrapper();
        engineHealthChart = new DashboardTelemetryCharts.EngineHealthGaugeChart();
        engineHealthCard.add(engineHealthChart, BorderLayout.CENTER);
        scrollRoot.add(engineHealthCard);
        scrollRoot.add(Box.createVerticalStrut(14));

        // 4. Actionable Schema & Performance Insights
        scrollRoot.add(createActionableInsightsSection());
        scrollRoot.add(Box.createVerticalStrut(14));

        // 5. Two-Column Grid: Left = Top 5 Storage Footprint; Right = Executive Studio Launchpad
        scrollRoot.add(createTwoColumnMiddleSection());
        scrollRoot.add(Box.createVerticalStrut(14));

        // 6. Recent Query Execution Activity Timeline
        scrollRoot.add(createQueryActivitySection());

        mainScrollPane = new JScrollPane(scrollRoot);
        mainScrollPane.setBorder(BorderFactory.createEmptyBorder());
        mainScrollPane.getVerticalScrollBar().setUnitIncrement(16);
        mainScrollPane.setOpaque(false);
        mainScrollPane.getViewport().setOpaque(false);

        add(mainScrollPane, BorderLayout.CENTER);
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (ThemeManager.isTransparentFrostedTheme() && ThemeManager.isWallpaperBackdropEnabled()) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                com.dbtool.ui.components.GlassSurfacePainter.paintBackdropCanvas(g2, this, getWidth(), getHeight());
            } finally {
                g2.dispose();
            }
        }
    }

    private JPanel createCardWrapper() {
        ThemedCardPanel card = new ThemedCardPanel(CardVariant.PRIMARY, new BorderLayout());
        card.setBorder(new EmptyBorder(5, 5, 5, 5));
        return card;
    }

    private JLabel trackPrimaryLabel(JLabel lbl) {
        lbl.setForeground(ThemeManager.getTextColor());
        primaryTextLabels.add(lbl);
        return lbl;
    }

    private JLabel trackMutedLabel(JLabel lbl) {
        lbl.setForeground(ThemeManager.getMutedTextColor());
        mutedTextLabels.add(lbl);
        return lbl;
    }

    /**
     * Re-applies live theme colors, icons, borders, and dynamic child cards whenever
     * the user switches between Dark, Light, Frosted Glass, or Liquid Glass themes.
     */
    public void applyThemeColors() {
        Color textCol = ThemeManager.getTextColor();
        Color mutedCol = ThemeManager.getMutedTextColor();
        Color accentCol = ThemeManager.getAccentColor();
        Color borderCol = ThemeManager.getBorderColor();

        for (JLabel lbl : primaryTextLabels) {
            lbl.setForeground(textCol);
        }
        for (JLabel lbl : mutedTextLabels) {
            lbl.setForeground(mutedCol);
        }
        for (Map.Entry<JLabel, UiIconFactory.IconType> entry : accentIcons) {
            entry.getKey().setIcon(UiIconFactory.getIcon(entry.getValue(), 16, accentCol));
        }

        if (engineIconLabel != null) {
            engineIconLabel.setIcon(UiIconFactory.getIcon(UiIconFactory.IconType.DATABASE, 26, accentCol));
        }
        if (refreshBtn != null) {
            refreshBtn.setIcon(UiIconFactory.getIcon(UiIconFactory.IconType.REFRESH, 12, textCol));
        }
        if (connStatusPill != null) {
            connStatusPill.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderCol, 1),
                    new EmptyBorder(2, 7, 2, 7)
            ));
            if (dbManager == null || !dbManager.isConnected()) {
                connStatusPill.setForeground(mutedCol);
            }
        }
        if (versionBadge != null) {
            versionBadge.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(borderCol, 1),
                    new EmptyBorder(2, 5, 2, 5)
            ));
        }

        if (splineChartPanel != null) {
            splineChartPanel.applyThemeColors();
        }
        if (queryMixChart != null) queryMixChart.applyThemeColors();
        if (latencyHistogramChart != null) latencyHistogramChart.applyThemeColors();
        if (hotTablesChart != null) hotTablesChart.applyThemeColors();
        if (activityHeatmapChart != null) activityHeatmapChart.applyThemeColors();
        if (engineHealthChart != null) engineHealthChart.applyThemeColors();
        // Update dynamic containers IN-PLACE without disk I/O (QueryHistory.load) or rebuilding panels
        if (insightsContainer != null) {
            refreshDynamicThemeTree(insightsContainer, textCol, mutedCol, borderCol);
        }
        if (storageBarsContainer != null) {
            refreshDynamicThemeTree(storageBarsContainer, textCol, mutedCol, borderCol);
        }
        if (queryTimelineContainer != null) {
            refreshDynamicThemeTree(queryTimelineContainer, textCol, mutedCol, borderCol);
        }
        if (mainScrollPane != null) {
            mainScrollPane.setOpaque(false);
            if (mainScrollPane.getViewport() != null) {
                mainScrollPane.getViewport().setOpaque(false);
            }
        }

        revalidate();
        repaint();
    }

    private void refreshDynamicThemeTree(Container container, Color textCol, Color mutedCol, Color borderCol) {
        boolean dark = ThemeManager.isDarkMode();
        for (Component comp : container.getComponents()) {
            if (comp instanceof JLabel lbl) {
                Object role = lbl.getClientProperty("themeRole");
                if ("primary".equals(role)) {
                    lbl.setForeground(textCol);
                } else if ("muted".equals(role)) {
                    lbl.setForeground(mutedCol);
                }
            } else if (comp instanceof JProgressBar bar) {
                bar.setBackground(dark ? new Color(36, 42, 58) : new Color(225, 230, 240));
            } else if (comp instanceof JPanel p && Boolean.TRUE.equals(p.getClientProperty("themeBorderRow"))) {
                p.setBorder(BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(borderCol, 1),
                        new EmptyBorder(6, 10, 6, 10)
                ));
            }
            if (comp instanceof Container child) {
                refreshDynamicThemeTree(child, textCol, mutedCol, borderCol);
            }
        }
    }

    // ==========================================
    // 1. HERO HEADER WITH RADIAL HEALTH GAUGE
    // ==========================================
    private JPanel createHeroHeader() {
        ThemedCardPanel hero = new ThemedCardPanel(CardVariant.HERO, new BorderLayout(14, 10));
        hero.setBorder(new EmptyBorder(14, 18, 14, 18));

        // Left: Engine Emblem, Name, Status Pill & Host Info
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        left.setOpaque(false);

        engineIconLabel = new JLabel(UiIconFactory.getIcon(UiIconFactory.IconType.DATABASE, 26, ThemeManager.getAccentColor()));
        left.add(engineIconLabel);

        JPanel infoBlock = new JPanel();
        infoBlock.setLayout(new BoxLayout(infoBlock, BoxLayout.Y_AXIS));
        infoBlock.setOpaque(false);

        JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        titleRow.setOpaque(false);

        dbNameLabel = trackPrimaryLabel(new JLabel("Database Overview"));
        dbNameLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 18));
        titleRow.add(dbNameLabel);

        connStatusPill = new JLabel("Offline");
        connStatusPill.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        connStatusPill.setForeground(ThemeManager.getMutedTextColor());
        connStatusPill.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeManager.getBorderColor(), 1),
                new EmptyBorder(2, 7, 2, 7)
        ));
        titleRow.add(connStatusPill);

        versionBadge = trackMutedLabel(new JLabel("v" + com.dbtool.Main.APP_VERSION));
        versionBadge.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        versionBadge.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeManager.getBorderColor(), 1),
                new EmptyBorder(2, 5, 2, 5)
        ));
        titleRow.add(versionBadge);

        infoBlock.add(titleRow);
        infoBlock.add(Box.createVerticalStrut(3));

        connDetailsLabel = trackMutedLabel(new JLabel("No active database session • Connect to view live telemetry"));
        connDetailsLabel.setFont(ThemeManager.getUiFont(Font.PLAIN, 12));
        infoBlock.add(connDetailsLabel);

        left.add(infoBlock);
        hero.add(left, BorderLayout.WEST);

        // Right: Health Score Dial + Actions
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        right.setOpaque(false);

        healthDial = new HealthDialComponent();
        healthDial.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        healthDial.setToolTipText("Click to launch Index & Schema Performance Advisor");
        healthDial.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (onOpenIndexAdvisor != null) onOpenIndexAdvisor.run();
            }
        });
        right.add(healthDial);

        refreshBtn = new JButton("Refresh");
        refreshBtn.setIcon(UiIconFactory.getIcon(UiIconFactory.IconType.REFRESH, 12, ThemeManager.getTextColor()));
        refreshBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        refreshBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        refreshBtn.addActionListener(e -> refresh());
        right.add(refreshBtn);

        disconnectBtn = new JButton("Disconnect");
        disconnectBtn.setIcon(UiIconFactory.getIcon(UiIconFactory.IconType.DISCONNECT, 12, new Color(239, 68, 68)));
        disconnectBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        disconnectBtn.setForeground(new Color(239, 68, 68));
        disconnectBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        disconnectBtn.addActionListener(e -> {
            if (dbManager != null) dbManager.closePool();
            refresh();
        });
        right.add(disconnectBtn);

        hero.add(right, BorderLayout.EAST);
        return hero;
    }

    // ==========================================
    // 2. FOUR HIGH-IMPACT PRIMARY KPI CARDS
    // ==========================================
    private JPanel createKpiCardsRow() {
        JPanel row = new JPanel(new GridLayout(1, 4, 12, 0));
        row.setOpaque(false);

        // Card 1: Catalog Inventory
        kpiTablesCountLabel = new JLabel("0 Tables");
        kpiTablesSubLabel = new JLabel("0 Views • 0 Columns • 0 FKs");
        row.add(createKpiCard("Catalog Inventory", UiIconFactory.IconType.TABLE, new Color(59, 130, 246),
                kpiTablesCountLabel, kpiTablesSubLabel));

        // Card 2: Storage Volume
        kpiStorageSizeLabel = new JLabel("0.0 MB");
        kpiStorageSubLabel = new JLabel("0 Est. Rows • 0 MB Indexes");
        row.add(createKpiCard("Storage Footprint", UiIconFactory.IconType.DATABASE, new Color(139, 92, 246),
                kpiStorageSizeLabel, kpiStorageSubLabel));

        // Card 3: Query Throughput & Latency
        kpiLatencyAvgLabel = new JLabel("0.0 ms");
        kpiLatencySubLabel = new JLabel("P95: 0ms • 100% Success");
        row.add(createKpiCard("Query Latency", UiIconFactory.IconType.RUN, new Color(16, 185, 129),
                kpiLatencyAvgLabel, kpiLatencySubLabel));

        // Card 4: Connection Pool & Safety
        kpiPoolActiveLabel = new JLabel("0 / 0 Active");
        kpiPoolSubLabel = new JLabel("Auto-Commit: ON • Safe DML");
        row.add(createKpiCard("Pool & Governance", UiIconFactory.IconType.LOCK, new Color(245, 158, 11),
                kpiPoolActiveLabel, kpiPoolSubLabel));

        return row;
    }

    private JPanel createKpiCard(String title, UiIconFactory.IconType iconType, Color accentColor,
                                 JLabel mainValueLabel, JLabel subLabel) {
        ThemedCardPanel card = new ThemedCardPanel(CardVariant.PRIMARY, new BorderLayout(8, 6));
        card.setBorder(new EmptyBorder(12, 14, 12, 14));

        // Top line: Title + Icon
        JPanel topLine = new JPanel(new BorderLayout());
        topLine.setOpaque(false);

        JLabel titleLbl = trackMutedLabel(new JLabel(title.toUpperCase()));
        titleLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
        topLine.add(titleLbl, BorderLayout.WEST);

        JLabel iconLbl = new JLabel(UiIconFactory.getIcon(iconType, 15, accentColor));
        topLine.add(iconLbl, BorderLayout.EAST);
        card.add(topLine, BorderLayout.NORTH);

        // Center: Big Bold Number
        mainValueLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 22));
        trackPrimaryLabel(mainValueLabel);
        card.add(mainValueLabel, BorderLayout.CENTER);

        // Bottom: Detail subtitle
        subLabel.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        trackMutedLabel(subLabel);
        card.add(subLabel, BorderLayout.SOUTH);

        return card;
    }

    // ==========================================
    // 3. ACTIONABLE SCHEMA INSIGHTS FEED
    // ==========================================
    private JPanel createActionableInsightsSection() {
        ThemedCardPanel section = new ThemedCardPanel(CardVariant.INSIGHT_SECTION, new BorderLayout(8, 8));
        section.setBorder(new EmptyBorder(12, 16, 12, 16));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel title = new JLabel("💡 Actionable Schema & Performance Insights");
        title.setFont(ThemeManager.getUiFont(Font.BOLD, 12));
        title.setForeground(new Color(217, 119, 6));
        header.add(title, BorderLayout.WEST);

        JLabel note = trackMutedLabel(new JLabel("Live Automated Diagnostics"));
        note.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        header.add(note, BorderLayout.EAST);
        section.add(header, BorderLayout.NORTH);

        insightsContainer = new JPanel(new GridLayout(1, 2, 10, 0));
        insightsContainer.setOpaque(false);

        populateDefaultInsights();

        section.add(insightsContainer, BorderLayout.CENTER);
        return section;
    }

    private void populateDefaultInsights() {
        insightsContainer.removeAll();
        insightsContainer.add(createInsightItem(
                "Missing Primary Key",
                "Tables without Primary Keys risk replication errors and slow lookups.",
                "Review PKs",
                onOpenIndexAdvisor
        ));
        insightsContainer.add(createInsightItem(
                "Unindexed Foreign Keys",
                "Foreign keys without indexes cause full table scans on parent DELETE/JOIN.",
                "Add Index",
                onOpenIndexAdvisor
        ));
        insightsContainer.revalidate();
        insightsContainer.repaint();
    }

    private JPanel createInsightItem(String heading, String desc, String buttonText, Runnable action) {
        ThemedCardPanel item = new ThemedCardPanel(CardVariant.INSIGHT_ITEM, new BorderLayout(8, 4));
        item.setBorder(new EmptyBorder(8, 12, 8, 12));

        JPanel textBlock = new JPanel();
        textBlock.setLayout(new BoxLayout(textBlock, BoxLayout.Y_AXIS));
        textBlock.setOpaque(false);

        JLabel headLbl = new JLabel(heading);
        headLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        headLbl.setForeground(ThemeManager.getTextColor());
        headLbl.putClientProperty("themeRole", "primary");

        JLabel descLbl = new JLabel("<html>" + desc + "</html>");
        descLbl.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        descLbl.setForeground(ThemeManager.getMutedTextColor());
        descLbl.putClientProperty("themeRole", "muted");

        textBlock.add(headLbl);
        textBlock.add(Box.createVerticalStrut(2));
        textBlock.add(descLbl);
        item.add(textBlock, BorderLayout.CENTER);

        if (buttonText != null && action != null) {
            JButton actBtn = new JButton(buttonText);
            actBtn.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
            actBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            actBtn.addActionListener(e -> action.run());
            item.add(actBtn, BorderLayout.EAST);
        }

        return item;
    }

    // ==========================================
    // 4. MIDDLE TWO-COLUMN GRID: Storage vs Launchpad
    // ==========================================
    private JPanel createTwoColumnMiddleSection() {
        JPanel middle = new JPanel(new GridLayout(1, 2, 14, 0));
        middle.setOpaque(false);

        // Left Column: Top 5 Storage Footprint Meters
        JPanel storageCard = createCardWrapper();
        JPanel storageInner = new JPanel(new BorderLayout(0, 10));
        storageInner.setOpaque(false);
        storageInner.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel sHeader = new JPanel(new BorderLayout());
        sHeader.setOpaque(false);
        JLabel sTitle = trackPrimaryLabel(new JLabel("Largest Tables by Storage Footprint"));
        sTitle.setFont(ThemeManager.getUiFont(Font.BOLD, 13));
        sHeader.add(sTitle, BorderLayout.WEST);

        JLabel sSub = trackMutedLabel(new JLabel("Double-click to Browse"));
        sSub.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        sHeader.add(sSub, BorderLayout.EAST);
        storageInner.add(sHeader, BorderLayout.NORTH);

        storageBarsContainer = new JPanel();
        storageBarsContainer.setLayout(new BoxLayout(storageBarsContainer, BoxLayout.Y_AXIS));
        storageBarsContainer.setOpaque(false);
        populateDefaultStorageBars();

        storageInner.add(storageBarsContainer, BorderLayout.CENTER);
        storageCard.add(storageInner, BorderLayout.CENTER);
        middle.add(storageCard);

        // Right Column: Executive Studio Launchpad Grid
        JPanel launchpadCard = createCardWrapper();
        JPanel launchpadInner = new JPanel(new BorderLayout(0, 10));
        launchpadInner.setOpaque(false);
        launchpadInner.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel lHeader = new JPanel(new BorderLayout());
        lHeader.setOpaque(false);
        JLabel lTitle = trackPrimaryLabel(new JLabel("Executive Studio Launchpad"));
        lTitle.setFont(ThemeManager.getUiFont(Font.BOLD, 13));
        lHeader.add(lTitle, BorderLayout.WEST);

        JLabel lSub = trackMutedLabel(new JLabel("Quick Workbenches"));
        lSub.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        lHeader.add(lSub, BorderLayout.EAST);
        launchpadInner.add(lHeader, BorderLayout.NORTH);

        JPanel launchpadGrid = new JPanel(new GridLayout(3, 2, 8, 8));
        launchpadGrid.setOpaque(false);

        launchpadGrid.add(createLaunchTile("OmniSearch", "Global text, ID & schema search",
                UiIconFactory.IconType.SEARCH, onOpenOmniSearch));
        launchpadGrid.add(createLaunchTile("ER Diagram", "Interactive relationship topology",
                UiIconFactory.IconType.ER_DIAGRAM, onOpenErDiagram));
        launchpadGrid.add(createLaunchTile("Dual DB Compare", "Live diff & chunked data hashes",
                UiIconFactory.IconType.DUAL_DB, onOpenSchemaDrift));
        launchpadGrid.add(createLaunchTile("Schema Drift", "Snapshots & UP/DOWN migrations",
                UiIconFactory.IconType.CHART, onOpenSchemaDrift));
        launchpadGrid.add(createLaunchTile("Data Masking", "Sanitize sensitive PII for GDPR",
                UiIconFactory.IconType.LOCK, onOpenDataMasking));
        launchpadGrid.add(createLaunchTile("Mock Data Gen", "Synthetic rows with FK integrity",
                UiIconFactory.IconType.TABLE, onOpenMockData));

        launchpadInner.add(launchpadGrid, BorderLayout.CENTER);
        launchpadCard.add(launchpadInner, BorderLayout.CENTER);
        middle.add(launchpadCard);

        return middle;
    }

    private void populateDefaultStorageBars() {
        storageBarsContainer.removeAll();
        if (currentTopTables.isEmpty()) {
            JLabel empty = new JLabel("No table storage data available. Connect to a database or click Refresh.");
            empty.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
            empty.setForeground(ThemeManager.getMutedTextColor());
            empty.putClientProperty("themeRole", "muted");
            storageBarsContainer.add(empty);
        } else {
            for (TableStorageInfo info : currentTopTables) {
                storageBarsContainer.add(createTableStorageBar(info));
                storageBarsContainer.add(Box.createVerticalStrut(8));
            }
        }
        storageBarsContainer.revalidate();
        storageBarsContainer.repaint();
    }

    private JPanel createTableStorageBar(TableStorageInfo info) {
        JPanel row = new JPanel(new BorderLayout(4, 2));
        row.setOpaque(false);
        row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        row.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && onNavigateToTable != null) {
                    onNavigateToTable.accept(info.tableName);
                }
            }
        });

        // Top line: Name + Details
        JPanel line = new JPanel(new BorderLayout());
        line.setOpaque(false);

        JLabel nameLbl = new JLabel(info.tableName);
        nameLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
        nameLbl.setForeground(ThemeManager.getTextColor());
        nameLbl.putClientProperty("themeRole", "primary");
        line.add(nameLbl, BorderLayout.WEST);

        String sizeStr = formatBytes(info.sizeBytes);
        String rowsStr = String.format("%,d rows", info.rowCount);
        String pctStr = String.format("%.1f%%", info.percentOfTotal);

        JLabel valLbl = new JLabel(sizeStr + " • " + rowsStr + " (" + pctStr + ")");
        valLbl.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        valLbl.setForeground(new Color(59, 130, 246));
        line.add(valLbl, BorderLayout.EAST);
        row.add(line, BorderLayout.NORTH);

        // Progress bar meter
        JProgressBar bar = new JProgressBar(0, 100);
        bar.setValue((int) Math.min(100, Math.max(0, info.percentOfTotal)));
        bar.setPreferredSize(new Dimension(100, 6));
        bar.setBorderPainted(false);
        bar.setForeground(new Color(59, 130, 246));
        bar.setBackground(ThemeManager.isDark() ? new Color(36, 42, 58) : new Color(225, 230, 240));
        row.add(bar, BorderLayout.SOUTH);

        return row;
    }

    private JPanel createLaunchTile(String title, String desc, UiIconFactory.IconType iconType, Runnable action) {
        ThemedCardPanel tile = new ThemedCardPanel(CardVariant.LAUNCH_TILE, new BorderLayout(6, 4));
        tile.setBorder(new EmptyBorder(8, 10, 8, 10));
        tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        JLabel icon = new JLabel(UiIconFactory.getIcon(iconType, 16, ThemeManager.getAccentColor()));
        accentIcons.add(Map.entry(icon, iconType));
        tile.add(icon, BorderLayout.WEST);

        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.setOpaque(false);

        JLabel t = trackPrimaryLabel(new JLabel(title));
        t.setFont(ThemeManager.getUiFont(Font.BOLD, 11));

        JLabel d = trackMutedLabel(new JLabel(desc));
        d.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));

        text.add(t);
        text.add(d);
        tile.add(text, BorderLayout.CENTER);

        tile.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (action != null) action.run();
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                tile.setHovered(true);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                tile.setHovered(false);
            }
        });

        return tile;
    }

    // ==========================================
    // 5. RECENT QUERY EXECUTION STREAM
    // ==========================================
    private JPanel createQueryActivitySection() {
        JPanel card = createCardWrapper();
        JPanel inner = new JPanel(new BorderLayout(0, 8));
        inner.setOpaque(false);
        inner.setBorder(new EmptyBorder(12, 14, 12, 14));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);

        JLabel title = trackPrimaryLabel(new JLabel("Recent Query Execution Activity"));
        title.setFont(ThemeManager.getUiFont(Font.BOLD, 13));
        header.add(title, BorderLayout.WEST);

        JLabel sub = trackMutedLabel(new JLabel("Real-Time Execution Telemetry"));
        sub.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        header.add(sub, BorderLayout.EAST);
        inner.add(header, BorderLayout.NORTH);

        queryTimelineContainer = new JPanel();
        queryTimelineContainer.setLayout(new BoxLayout(queryTimelineContainer, BoxLayout.Y_AXIS));
        queryTimelineContainer.setOpaque(false);
        populateRecentQueries();

        inner.add(queryTimelineContainer, BorderLayout.CENTER);
        card.add(inner, BorderLayout.CENTER);
        return card;
    }

    private void populateRecentQueries() {
        queryTimelineContainer.removeAll();
        List<String> history = QueryHistory.load();
        Map<String, QueryHistory.HistoryMetadata> metaMap = QueryHistory.loadMetadataMap();

        if (history == null || history.isEmpty()) {
            JLabel empty = new JLabel("No queries executed yet. Run queries in the SQL Editor to stream activity here.");
            empty.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
            empty.setForeground(ThemeManager.getMutedTextColor());
            empty.putClientProperty("themeRole", "muted");
            queryTimelineContainer.add(empty);
        } else {
            int count = Math.min(5, history.size());
            for (int i = 0; i < count; i++) {
                String sql = history.get(i);
                QueryHistory.HistoryMetadata meta = metaMap != null ? metaMap.get(sql) : null;
                long dur = (meta != null && meta.durationMs > 0) ? meta.durationMs : 8L;
                long ts = (meta != null && meta.timestamp > 0) ? meta.timestamp : System.currentTimeMillis();
                queryTimelineContainer.add(createQueryItemRow(sql, dur, ts));
                if (i < count - 1) {
                    queryTimelineContainer.add(Box.createVerticalStrut(6));
                }
            }
        }
        queryTimelineContainer.revalidate();
        queryTimelineContainer.repaint();
    }

    private JPanel createQueryItemRow(String sql, long durationMs, long timestamp) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.putClientProperty("themeBorderRow", Boolean.TRUE);
        row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ThemeManager.getBorderColor(), 1),
                new EmptyBorder(6, 10, 6, 10)
        ));

        // Left: Success indicator + SQL
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);

        JLabel status = new JLabel("✓");
        status.setFont(ThemeManager.getUiFont(Font.BOLD, 13));
        status.setForeground(new Color(16, 185, 129));
        left.add(status);

        String sqlPreview = sql != null ? sql.replace("\n", " ").trim() : "";
        if (sqlPreview.length() > 90) sqlPreview = sqlPreview.substring(0, 90) + "...";

        JLabel sqlLbl = new JLabel(sqlPreview);
        sqlLbl.setFont(ThemeManager.getMonospaceFont(Font.PLAIN, 11));
        sqlLbl.setForeground(ThemeManager.getTextColor());
        sqlLbl.putClientProperty("themeRole", "primary");
        left.add(sqlLbl);
        row.add(left, BorderLayout.CENTER);

        // Right: Duration + Timestamp
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);

        JLabel durLbl = new JLabel(durationMs + " ms");
        durLbl.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
        durLbl.setForeground(new Color(16, 185, 129));
        durLbl.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(16, 185, 129, 90), 1),
                new EmptyBorder(1, 5, 1, 5)
        ));
        right.add(durLbl);

        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss");
        JLabel timeLbl = new JLabel(sdf.format(new Date(timestamp)));
        timeLbl.setFont(ThemeManager.getUiFont(Font.PLAIN, 10));
        timeLbl.setForeground(ThemeManager.getMutedTextColor());
        timeLbl.putClientProperty("themeRole", "muted");
        right.add(timeLbl);

        row.add(right, BorderLayout.EAST);
        return row;
    }

    // ==========================================
    // PUBLIC REFRESH APIs
    // ==========================================
    public void refresh() {
        if (dbManager == null) return;

        boolean connected = dbManager.isConnected();
        if (!connected) {
            lastMissingPks = -1;
            dbNameLabel.setText("Database Overview (Offline)");
            connStatusPill.setText("Offline");
            connStatusPill.setForeground(ThemeManager.getMutedTextColor());
            connDetailsLabel.setText("No active database session • Connect to view live telemetry");
            healthDial.setScore(0);
            return;
        }

        if (!isRefreshing.compareAndSet(false, true)) {
            return;
        }

        // Run heavy metadata inspection asynchronously on virtual threads
        Executors.newVirtualThreadPerTaskExecutor().submit(() -> {
            try (java.sql.Connection conn = dbManager.borrowConnection()) {
                if (conn == null) return;
                DatabaseMetaData meta = conn.getMetaData();
                String engine = meta.getDatabaseProductName();
                String version = meta.getDatabaseProductVersion();
                String dbName = dbManager.getLastDbName();
                if (dbName == null || dbName.isEmpty()) dbName = "Connected Database";
                String host = dbManager.getLastHost();
                String port = dbManager.getLastPort();
                String location = (host != null && !host.isEmpty()) ? (host + ":" + port) : "Local / Embedded";

                // Measure ping
                long pingMs = 1;
                try {
                    long t0 = System.currentTimeMillis();
                    try (Statement st = conn.createStatement()) {
                        st.setQueryTimeout(2);
                        st.execute("SELECT 1");
                    }
                    pingMs = Math.max(1, System.currentTimeMillis() - t0);
                } catch (Exception ignored) {}

                List<String> tableNames = dbManager.getTableNames();
                int tableCount = tableNames.size();
                long totalRows = 0;
                long totalBytes = 0;

                List<TableStorageInfo> storageList = new ArrayList<>();

                // Fast catalog extraction for PostgreSQL and MySQL
                String lowerEngine = engine != null ? engine.toLowerCase() : "";
                if (lowerEngine.contains("postgresql")) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                            "SELECT c.relname, GREATEST(0, c.reltuples::bigint) AS est_rows, " +
                            "COALESCE(pg_total_relation_size(c.oid), 0) AS est_bytes " +
                            "FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace " +
                            "WHERE n.nspname = CURRENT_SCHEMA() AND c.relkind = 'r'")) {
                        while (rs.next()) {
                            String tbl = rs.getString(1);
                            long rCount = rs.getLong(2);
                            long bCount = rs.getLong(3);
                            storageList.add(new TableStorageInfo(tbl, rCount, bCount));
                            totalRows += rCount;
                            totalBytes += bCount;
                        }
                    } catch (Exception ignored) {}
                } else if (lowerEngine.contains("mysql") || lowerEngine.contains("mariadb")) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                            "SELECT table_name, COALESCE(table_rows, 0) AS est_rows, " +
                            "COALESCE(data_length + index_length, 0) AS est_bytes " +
                            "FROM information_schema.tables WHERE table_schema = DATABASE()")) {
                        while (rs.next()) {
                            String tbl = rs.getString(1);
                            long rCount = rs.getLong(2);
                            long bCount = rs.getLong(3);
                            storageList.add(new TableStorageInfo(tbl, rCount, bCount));
                            totalRows += rCount;
                            totalBytes += bCount;
                        }
                    } catch (Exception ignored) {}
                }

                // If engine-specific catalog was not applicable or returned no rows, fall back to safe sampled scan
                if (storageList.isEmpty()) {
                    int maxTablesToSample = Math.min(tableNames.size(), 25);
                    for (int i = 0; i < maxTablesToSample; i++) {
                        String tbl = tableNames.get(i);
                        long rows = estimateRowCount(conn, tbl);
                        totalRows += rows;
                        long estBytes = rows * 128L;
                        totalBytes += estBytes;
                        storageList.add(new TableStorageInfo(tbl, rows, estBytes));
                    }
                }

                // Live Engine Cache Hit & Session Activity (PostgreSQL / MySQL)
                double cacheHitPct = -1.0;
                int activeSess = 0;
                int idleSess = 0;
                if (lowerEngine.contains("postgresql")) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                                 "SELECT CASE WHEN (blks_hit + blks_read) > 0 " +
                                 "THEN ROUND((blks_hit * 100.0 / (blks_hit + blks_read))::numeric, 2) ELSE 100.0 END " +
                                 "FROM pg_stat_database WHERE datname = current_database()")) {
                        if (rs.next()) cacheHitPct = rs.getDouble(1);
                    } catch (Exception ignored) {}
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                                 "SELECT COALESCE(SUM(CASE WHEN state = 'active' THEN 1 ELSE 0 END), 0), " +
                                 "COALESCE(SUM(CASE WHEN state IS DISTINCT FROM 'active' THEN 1 ELSE 0 END), 0) " +
                                 "FROM pg_stat_activity WHERE datname = current_database()")) {
                        if (rs.next()) {
                            activeSess = rs.getInt(1);
                            idleSess = rs.getInt(2);
                        }
                    } catch (Exception ignored) {}
                } else if (lowerEngine.contains("mysql") || lowerEngine.contains("mariadb")) {
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery(
                                 "SHOW GLOBAL STATUS WHERE Variable_name IN ('Innodb_buffer_pool_read_requests','Innodb_buffer_pool_reads')")) {
                        long reqs = 0, reads = 0;
                        while (rs.next()) {
                            if ("Innodb_buffer_pool_read_requests".equalsIgnoreCase(rs.getString(1))) reqs = rs.getLong(2);
                            if ("Innodb_buffer_pool_reads".equalsIgnoreCase(rs.getString(1))) reads = rs.getLong(2);
                        }
                        if (reqs + reads > 0) cacheHitPct = (reqs * 100.0) / (reqs + reads);
                    } catch (Exception ignored) {}
                    try (Statement st = conn.createStatement();
                         ResultSet rs = st.executeQuery("SHOW PROCESSLIST")) {
                        while (rs.next()) {
                            String cmd = rs.getString("Command");
                            if ("Sleep".equalsIgnoreCase(cmd)) idleSess++;
                            else activeSess++;
                        }
                    } catch (Exception ignored) {}
                } else {
                    activeSess = 1;
                }

                // Columns and Foreign Keys using in-memory cache
                int colCount = dbManager.getCachedColumnCount();
                int fkCount = dbManager.getCachedFkCount();
                if (colCount == 0 && tableCount > 0) {
                    dbManager.preloadAllColumns();
                    colCount = dbManager.getCachedColumnCount();
                }
                if (fkCount == 0 && tableCount > 0) {
                    dbManager.preloadAllForeignKeys();
                    fkCount = dbManager.getCachedFkCount();
                }

                int missingPks = 0;
                // Quick check for primary keys
                for (String tbl : tableNames) {
                    boolean hasPk = false;
                    try (ResultSet rs = meta.getPrimaryKeys(null, null, tbl)) {
                        if (rs.next()) hasPk = true;
                    } catch (Exception ignored) {}
                    if (!hasPk) missingPks++;
                }

                // Compute percentages and sort top 5
                storageList.sort((a, b) -> Long.compare(b.rowCount, a.rowCount));
                long finalTotalBytes = totalBytes;
                for (TableStorageInfo tsi : storageList) {
                    tsi.percentOfTotal = (finalTotalBytes > 0) ? (tsi.sizeBytes * 100.0 / finalTotalBytes) : 0.0;
                }

                List<TableStorageInfo> top5 = new ArrayList<>();
                for (int i = 0; i < Math.min(5, storageList.size()); i++) {
                    top5.add(storageList.get(i));
                }

                // Compute Schema Health Score
                int computedHealth = 100 - (missingPks * 6);
                computedHealth = Math.max(50, Math.min(100, computedHealth));
                lastHealthScore = computedHealth;

                final String finalDbName = dbName;
                final long finalPing = pingMs;
                final int finalTableCount = tableCount;
                final int finalColCount = colCount;
                final int finalFkCount = fkCount;
                final long finalTotalRows = totalRows;
                final long finalTotalBytes1 = totalBytes;
                final int finalMissingPks = missingPks;
                final double finalCacheHitPct = cacheHitPct;
                final int finalActiveSess = activeSess;
                final int finalIdleSess = idleSess;

                SwingUtilities.invokeLater(() -> {
                    dbNameLabel.setText(finalDbName);
                    connStatusPill.setText("Live (Read / Write)");
                    connStatusPill.setForeground(new Color(16, 185, 129));

                    connDetailsLabel.setText(String.format("%s %s • %s • ⚡ %d ms",
                            engine, version, location, finalPing));

                    healthDial.setScore(lastHealthScore);

                    // Update KPIs
                    kpiTablesCountLabel.setText(finalTableCount + " Tables");
                    kpiTablesSubLabel.setText(finalColCount + " Columns • " + finalFkCount + " FKs");

                    kpiStorageSizeLabel.setText(formatBytes(finalTotalBytes1));
                    kpiStorageSubLabel.setText(String.format("%,d Est. Rows", finalTotalRows));

                    lastTotalStorageBytes = finalTotalBytes1;
                    currentTopTables.clear();
                    currentTopTables.addAll(top5);
                    populateDefaultStorageBars();

                    updateActionableInsights(finalMissingPks);
                    if (engineHealthChart != null) {
                        engineHealthChart.updateEngineStats(engine, finalCacheHitPct, finalActiveSess, finalIdleSess);
                    }
                    refreshUsageStatistics();
                });

            } catch (Exception e) {
                // Keep UI resilient on failure
            } finally {
                isRefreshing.set(false);
            }
        });
    }

    private long estimateRowCount(java.sql.Connection conn, String table) {
        if (conn == null) return 0L;
        try (Statement stmt = conn.createStatement()) {
            stmt.setQueryTimeout(1);
            try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM \"" + table + "\"")) {
                if (rs.next()) return rs.getLong(1);
            }
        } catch (Exception ignored) {
            try (Statement stmt = conn.createStatement()) {
                stmt.setQueryTimeout(1);
                try (ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
                    if (rs.next()) return rs.getLong(1);
                }
            } catch (Exception ignored2) {}
        }
        return 0L;
    }

    private void updateActionableInsights(int missingPks) {
        lastMissingPks = missingPks;
        insightsContainer.removeAll();

        if (missingPks > 0) {
            insightsContainer.add(createInsightItem(
                    "⚠️ " + missingPks + " Tables Missing Primary Key",
                    "Tables without PKs degrade replication and join performance.",
                    "Review PKs",
                    onOpenIndexAdvisor
            ));
        } else {
            insightsContainer.add(createInsightItem(
                    "✓ Primary Key Integrity Verified",
                    "All tables have explicit primary keys defined.",
                    null,
                    null
            ));
        }

        insightsContainer.add(createInsightItem(
                "⚡ Foreign Key Index Optimization",
                "Ensure parent-child relationships have matching indexes for fast JOINs.",
                "Index Advisor",
                onOpenIndexAdvisor
        ));

        insightsContainer.revalidate();
        insightsContainer.repaint();
    }

    public void refreshUsageStatistics() {
        AppUsageTracker.UsageStatsData stats = AppUsageTracker.getStats();

        // Query throughput & latency KPI
        long avgLatency = (stats.totalQueriesExecuted > 0) ? (stats.totalQueryDurationMs / stats.totalQueriesExecuted) : 0L;
        long p95Latency = AppUsageTracker.getP95LatencyMs();
        double successRate = (stats.totalQueriesExecuted > 0)
                ? (stats.successfulQueries * 100.0 / stats.totalQueriesExecuted) : 100.0;

        kpiLatencyAvgLabel.setText(avgLatency + " ms");
        kpiLatencySubLabel.setText(String.format("P95: %dms • %.1f%% OK", p95Latency, successRate));

        // Pool & Governance KPI
        int poolActive = dbManager != null && dbManager.isConnected() ? 1 : 0;
        kpiPoolActiveLabel.setText(poolActive + " / 10 Active");
        kpiPoolSubLabel.setText("HikariCP • Safe DML Guard ON");

        // Refresh spline chart with live usage + storage telemetry
        if (splineChartPanel != null) {
            List<SplineAreaChartPanel.DataPoint> storagePts = new ArrayList<>();
            for (TableStorageInfo tsi : currentTopTables) {
                double mb = Math.round((tsi.sizeBytes / (1024.0 * 1024.0)) * 100.0) / 100.0;
                storagePts.add(new SplineAreaChartPanel.DataPoint(
                        tsi.tableName,
                        mb,
                        String.format("%s • %,d rows", formatBytes(tsi.sizeBytes), tsi.rowCount)));
            }
            splineChartPanel.updateFromLiveStats(stats, lastTotalStorageBytes, storagePts);
        }
        if (queryMixChart != null) queryMixChart.updateFromStats(stats);
        if (latencyHistogramChart != null) latencyHistogramChart.updateFromStats(stats);
        if (hotTablesChart != null) hotTablesChart.updateFromStats(stats);
        if (activityHeatmapChart != null) activityHeatmapChart.updateFromStats(stats);

        // Refresh recent queries list
        populateRecentQueries();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %cB", bytes / Math.pow(1024, exp), pre);
    }

    // ==========================================
    // RADIAL HEALTH SCORE DIAL COMPONENT
    // ==========================================
    private static class HealthDialComponent extends JComponent {
        private int score = 94;

        public HealthDialComponent() {
            setPreferredSize(new Dimension(140, 50));
        }

        public void setScore(int score) {
            this.score = score;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int h = getHeight();

            // Background pill (glass-aware)
            com.dbtool.ui.components.GlassSurfacePainter.paintGlassCard(g2, this, 0, 2, getWidth() - 2, h - 4, 12);

            // Ring gauge on the left
            int dialSize = 34;
            int dialX = 8;
            int dialY = (h - dialSize) / 2;

            g2.setColor(ThemeManager.isDark() ? new Color(50, 58, 80) : new Color(220, 225, 235));
            g2.setStroke(new BasicStroke(3.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawOval(dialX, dialY, dialSize, dialSize);

            // Progress arc
            Color scoreColor = (score >= 85) ? new Color(16, 185, 129) :
                    ((score >= 65) ? new Color(245, 158, 11) : new Color(239, 68, 68));
            g2.setColor(scoreColor);
            int arcAngle = (int) (360.0 * (score / 100.0));
            g2.drawArc(dialX, dialY, dialSize, dialSize, 90, -arcAngle);

            // Score text inside ring
            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
            String scStr = String.valueOf(score);
            FontMetrics fm = g2.getFontMetrics();
            int sx = dialX + (dialSize - fm.stringWidth(scStr)) / 2;
            int sy = dialY + (dialSize + fm.getAscent()) / 2 - 2;
            g2.drawString(scStr, sx, sy);

            // Text on right
            int tx = dialX + dialSize + 8;
            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
            g2.setColor(ThemeManager.getMutedTextColor());
            g2.drawString("HEALTH SCORE", tx, dialY + 12);

            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
            g2.setColor(scoreColor);
            String status = (score >= 85) ? "Optimal (" + score + "/100)" :
                    ((score >= 65) ? "Good (" + score + "/100)" : "Attention (" + score + "/100)");
            g2.drawString(status, tx, dialY + 26);

            g2.dispose();
        }
    }

    // ==========================================
    // DYNAMIC THEME-AWARE DASHBOARD CARD SURFACE
    // ==========================================
    private enum CardVariant {
        PRIMARY,
        HERO,
        INSIGHT_SECTION,
        INSIGHT_ITEM,
        LAUNCH_TILE
    }

    private static class ThemedCardPanel extends JPanel {
        private final CardVariant variant;
        private boolean hovered = false;

        public ThemedCardPanel(CardVariant variant, LayoutManager layout) {
            super(layout);
            this.variant = variant;
            setOpaque(false);
        }

        public void setHovered(boolean hovered) {
            if (this.hovered != hovered) {
                this.hovered = hovered;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            int w = getWidth();
            int h = getHeight();
            if (w <= 2 || h <= 2) return;

            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean dark = ThemeManager.isDarkMode();
                double arc = ThemeManager.isGlassTheme() ? 12.0 : 10.0;
                RoundRectangle2D.Double shape = new RoundRectangle2D.Double(0.5, 0.5, w - 1.0, h - 1.0, arc, arc);

                if (ThemeManager.isGlassTheme()) {
                    com.dbtool.ui.components.GlassSurfacePainter.paintGlassCard(g2, this, 0.5, 0.5, w - 1.0, h - 1.0, arc);
                    if (variant == CardVariant.INSIGHT_SECTION) {
                        g2.setColor(new Color(245, 158, 11, dark ? 16 : 24));
                        g2.fill(shape);
                        g2.setColor(new Color(245, 158, 11, dark ? 95 : 145));
                        g2.draw(shape);
                    } else if (variant == CardVariant.LAUNCH_TILE && hovered) {
                        Color acc = ThemeManager.getAccentColor();
                        g2.setColor(new Color(acc.getRed(), acc.getGreen(), acc.getBlue(), dark ? 34 : 26));
                        g2.fill(shape);
                        g2.setColor(acc);
                        g2.draw(shape);
                    }
                } else {
                    Color fill;
                    switch (variant) {
                        case HERO:
                            fill = dark ? new Color(24, 28, 42) : Color.WHITE;
                            break;
                        case INSIGHT_SECTION:
                            fill = dark ? new Color(26, 30, 44) : new Color(255, 251, 235);
                            break;
                        case INSIGHT_ITEM:
                            fill = dark ? new Color(20, 24, 36) : Color.WHITE;
                            break;
                        case LAUNCH_TILE:
                            if (hovered) {
                                fill = dark ? new Color(38, 45, 65) : new Color(235, 243, 255);
                            } else {
                                fill = dark ? new Color(28, 33, 48) : new Color(248, 250, 252);
                            }
                            break;
                        case PRIMARY:
                        default:
                            fill = dark ? new Color(24, 28, 40) : Color.WHITE;
                            break;
                    }
                    g2.setColor(fill);
                    g2.fill(shape);

                    Color borderCol = (variant == CardVariant.INSIGHT_SECTION)
                            ? new Color(245, 158, 11, dark ? 90 : 145)
                            : ThemeManager.getBorderColor();
                    g2.setColor(borderCol);
                    g2.draw(shape);
                }
            } finally {
                g2.dispose();
            }
        }
    }
}
