package com.dbtool.ui.components;

import com.dbtool.util.AppUsageTracker;
import com.dbtool.util.ThemeManager;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * High-performance smooth spline area chart with gradient fill, interactive hover crosshair,
 * metric switching, and time range filtering.
 *
 * Implements pure Java 2D Catmull-Rom cubic bezier curve interpolation, dynamic gradient fill,
 * and high-DPI anti-aliased rendering matching modern IDE and Cloud Console aesthetics.
 */
public class SplineAreaChartPanel extends JPanel {

    public enum MetricMode {
        QUERY_VOLUME("Query Volume", new Color(59, 130, 246), "queries"),
        AVG_LATENCY("Avg Latency (ms)", new Color(16, 185, 129), "ms"),
        STORAGE_GROWTH("Storage Footprint", new Color(139, 92, 246), "MB");

        public final String title;
        public final Color accentColor;
        public final String unit;

        MetricMode(String title, Color accentColor, String unit) {
            this.title = title;
            this.accentColor = accentColor;
            this.unit = unit;
        }
    }

    public enum TimeRange {
        HOURS_24("24h"),
        DAYS_7("7d"),
        DAYS_30("30d"),
        MONTHS_12("12m");

        public final String label;
        TimeRange(String label) { this.label = label; }
    }

    public static class DataPoint {
        public final String label;
        public final double value;
        public final String detail;

        public DataPoint(String label, double value, String detail) {
            this.label = label;
            this.value = value;
            this.detail = detail;
        }
    }

    private MetricMode currentMode = MetricMode.QUERY_VOLUME;
    private TimeRange currentRange = TimeRange.DAYS_7;
    private final List<DataPoint> dataPoints = new ArrayList<>();

    // Live telemetry backing state
    private AppUsageTracker.UsageStatsData liveStats = null;
    private long liveTotalStorageBytes = 0L;
    private final List<DataPoint> liveStoragePoints = new ArrayList<>();

    // Interactive state
    private int hoveredPointIndex = -1;
    private Point mousePoint = null;

    // Header labels & control containers for live theme sync
    private JLabel titleLabel;
    private JLabel subLabel;
    private JPanel metricBox;
    private JPanel timeBox;

    // UI Buttons
    private JButton btnVolume;
    private JButton btnLatency;
    private JButton btnStorage;

    private JButton btn24h;
    private JButton btn7d;
    private JButton btn30d;
    private JButton btn12m;

    // Telemetry metric labels underneath the chart
    private JLabel peakValueLabel;
    private JLabel lowValueLabel;
    private JLabel p99ValueLabel;
    private JLabel rateValueLabel;
    private final List<JLabel> telemetryTitleLabels = new ArrayList<>();

    public SplineAreaChartPanel() {
        setLayout(new BorderLayout(0, 10));
        setOpaque(false);
        setBorder(new EmptyBorder(12, 16, 12, 16));

        loadDefaultData();
        initHeaderControls();
        initCanvas();
        initTelemetryRow();

        ThemeManager.addThemeChangeListener(isDark -> applyThemeColors());
    }

    /**
     * Re-applies live theme colors across header labels, filter buttons, borders,
     * and telemetry sub-cards whenever the application theme changes.
     */
    public void applyThemeColors() {
        if (titleLabel != null) titleLabel.setForeground(ThemeManager.getTextColor());
        if (subLabel != null) subLabel.setForeground(ThemeManager.getMutedTextColor());

        Color borderCol = ThemeManager.getBorderColor();
        if (metricBox != null) metricBox.setBorder(BorderFactory.createLineBorder(borderCol, 1));
        if (timeBox != null) timeBox.setBorder(BorderFactory.createLineBorder(borderCol, 1));

        if (btnVolume != null) styleButtonState(btnVolume, currentMode == MetricMode.QUERY_VOLUME);
        if (btnLatency != null) styleButtonState(btnLatency, currentMode == MetricMode.AVG_LATENCY);
        if (btnStorage != null) styleButtonState(btnStorage, currentMode == MetricMode.STORAGE_GROWTH);

        if (btn24h != null) styleButtonState(btn24h, currentRange == TimeRange.HOURS_24);
        if (btn7d != null) styleButtonState(btn7d, currentRange == TimeRange.DAYS_7);
        if (btn30d != null) styleButtonState(btn30d, currentRange == TimeRange.DAYS_30);
        if (btn12m != null) styleButtonState(btn12m, currentRange == TimeRange.MONTHS_12);

        Color mutedCol = ThemeManager.getMutedTextColor();
        for (JLabel lbl : telemetryTitleLabels) {
            lbl.setForeground(mutedCol);
        }
        if (peakValueLabel != null) {
            peakValueLabel.setForeground(ThemeManager.getTextColor());
        }
        revalidate();
        repaint();
    }

    /**
     * Updates the chart and telemetry cards with real execution & storage metrics.
     */
    public void updateFromLiveStats(AppUsageTracker.UsageStatsData stats, long totalStorageBytes, List<DataPoint> storagePoints) {
        this.liveStats = stats;
        this.liveTotalStorageBytes = Math.max(0L, totalStorageBytes);
        this.liveStoragePoints.clear();
        if (storagePoints != null) {
            this.liveStoragePoints.addAll(storagePoints);
        }
        loadDefaultData();
        updateTelemetryValues();
        repaint();
    }

    private void loadDefaultData() {
        dataPoints.clear();
        AppUsageTracker.UsageStatsData s = liveStats != null ? liveStats : AppUsageTracker.getStats();

        if (currentMode == MetricMode.QUERY_VOLUME) {
            buildQueryVolumePoints(s);
        } else if (currentMode == MetricMode.AVG_LATENCY) {
            buildLatencyPoints(s);
        } else {
            buildStoragePoints();
        }

        if (subLabel != null) {
            if (currentMode == MetricMode.STORAGE_GROWTH) {
                subLabel.setText(String.format("Live table footprint • %s across %d top tables",
                        formatBytes(liveTotalStorageBytes), liveStoragePoints.size()));
            } else {
                long todayCount = AppUsageTracker.getTodayQueriesCount();
                subLabel.setText(String.format("Live telemetry • %,d total queries • %,d today",
                        s.totalQueriesExecuted, todayCount));
            }
        }
    }

    private void buildQueryVolumePoints(AppUsageTracker.UsageStatsData s) {
        Map<String, Long> daily = s.dailyQueryCounts != null ? s.dailyQueryCounts : Collections.emptyMap();
        Map<String, Long> hourly = s.hourlyQueryCounts != null ? s.hourlyQueryCounts : Collections.emptyMap();

        if (currentRange == TimeRange.HOURS_24) {
            LocalDateTime now = LocalDateTime.now();
            DateTimeFormatter hourFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH");
            DateTimeFormatter labelFmt = DateTimeFormatter.ofPattern("HH:00");
            for (int i = 21; i >= 0; i -= 3) {
                long bucketSum = 0L;
                for (int h = 0; h < 3; h++) {
                    LocalDateTime t = now.minusHours(i + (2 - h));
                    bucketSum += hourly.getOrDefault(t.format(hourFmt), 0L);
                }
                LocalDateTime labelTime = now.minusHours(i);
                dataPoints.add(new DataPoint(labelTime.format(labelFmt), bucketSum, "3h window"));
            }
        } else if (currentRange == TimeRange.DAYS_7) {
            LocalDate today = LocalDate.now();
            for (int i = 6; i >= 0; i--) {
                LocalDate d = today.minusDays(i);
                String key = d.format(DateTimeFormatter.ISO_LOCAL_DATE);
                long cnt = daily.getOrDefault(key, 0L);
                String dayName = d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
                dataPoints.add(new DataPoint(dayName, cnt, key));
            }
        } else if (currentRange == TimeRange.DAYS_30) {
            LocalDate today = LocalDate.now();
            DateTimeFormatter shortFmt = DateTimeFormatter.ofPattern("MM/dd");
            for (int i = 27; i >= 0; i -= 3) {
                long sum = 0L;
                for (int dOff = 0; dOff < 3; dOff++) {
                    LocalDate d = today.minusDays(i + (2 - dOff));
                    sum += daily.getOrDefault(d.format(DateTimeFormatter.ISO_LOCAL_DATE), 0L);
                }
                LocalDate endDay = today.minusDays(i);
                dataPoints.add(new DataPoint(endDay.format(shortFmt), sum, "3-day total"));
            }
        } else {
            YearMonth curMonth = YearMonth.now();
            for (int i = 11; i >= 0; i--) {
                YearMonth ym = curMonth.minusMonths(i);
                String prefix = ym.toString(); // yyyy-MM
                long monthSum = 0L;
                for (Map.Entry<String, Long> e : daily.entrySet()) {
                    if (e.getKey() != null && e.getKey().startsWith(prefix) && e.getValue() != null) {
                        monthSum += e.getValue();
                    }
                }
                String lbl = ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
                dataPoints.add(new DataPoint(lbl, monthSum, prefix));
            }
        }
    }

    private void buildLatencyPoints(AppUsageTracker.UsageStatsData s) {
        List<Long> samples = s.recentLatenciesMs != null ? s.recentLatenciesMs : Collections.emptyList();
        if (samples.isEmpty()) {
            for (int i = 1; i <= 7; i++) {
                dataPoints.add(new DataPoint("S" + i, 0.0, "No queries yet"));
            }
            return;
        }
        int buckets = Math.min(10, samples.size());
        int bucketSize = Math.max(1, (int) Math.ceil(samples.size() / (double) buckets));
        for (int b = 0; b < buckets; b++) {
            int start = b * bucketSize;
            int end = Math.min(samples.size(), start + bucketSize);
            if (start >= end) break;
            long sum = 0L;
            long max = 0L;
            for (int idx = start; idx < end; idx++) {
                long v = samples.get(idx);
                sum += v;
                if (v > max) max = v;
            }
            double avg = sum / (double) (end - start);
            dataPoints.add(new DataPoint("#" + (b + 1), Math.round(avg * 10.0) / 10.0,
                    String.format("Avg %.1fms • Max %dms", avg, max)));
        }
        if (dataPoints.size() == 1) {
            DataPoint only = dataPoints.get(0);
            dataPoints.add(0, new DataPoint("#0", only.value, only.detail));
        }
    }

    private void buildStoragePoints() {
        if (!liveStoragePoints.isEmpty()) {
            dataPoints.addAll(liveStoragePoints);
            if (dataPoints.size() == 1) {
                DataPoint only = dataPoints.get(0);
                dataPoints.add(new DataPoint("Total", only.value, only.detail));
            }
        } else {
            dataPoints.add(new DataPoint("DB Start", 0.0, "0 MB"));
            dataPoints.add(new DataPoint("Current", liveTotalStorageBytes / (1024.0 * 1024.0), formatBytes(liveTotalStorageBytes)));
        }
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        char pre = "KMGTPE".charAt(exp - 1);
        return String.format("%.1f %cB", bytes / Math.pow(1024, exp), pre);
    }

    private void initHeaderControls() {
        JPanel headerPanel = new JPanel(new BorderLayout(8, 4));
        headerPanel.setOpaque(false);

        // Title and subtitle on the left
        JPanel titlePanel = new JPanel();
        titlePanel.setLayout(new BoxLayout(titlePanel, BoxLayout.Y_AXIS));
        titlePanel.setOpaque(false);

        titleLabel = new JLabel("📈 Database Workload & Execution Throughput");
        titleLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 14));
        titleLabel.setForeground(ThemeManager.getTextColor());

        subLabel = new JLabel("Continuous execution volume, latency distribution, and throughput trend");
        subLabel.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        subLabel.setForeground(ThemeManager.getMutedTextColor());

        titlePanel.add(titleLabel);
        titlePanel.add(Box.createVerticalStrut(2));
        titlePanel.add(subLabel);
        headerPanel.add(titlePanel, BorderLayout.WEST);

        // Right side: Metric tabs + Time filters
        JPanel controlsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        controlsPanel.setOpaque(false);

        // Metric switch buttons
        metricBox = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
        metricBox.setOpaque(false);
        metricBox.setBorder(BorderFactory.createLineBorder(ThemeManager.getBorderColor(), 1));

        btnVolume = createFilterButton("Query Volume", true);
        btnLatency = createFilterButton("Avg Latency", false);
        btnStorage = createFilterButton("Storage", false);

        btnVolume.addActionListener(e -> setMetricMode(MetricMode.QUERY_VOLUME));
        btnLatency.addActionListener(e -> setMetricMode(MetricMode.AVG_LATENCY));
        btnStorage.addActionListener(e -> setMetricMode(MetricMode.STORAGE_GROWTH));

        metricBox.add(btnVolume);
        metricBox.add(btnLatency);
        metricBox.add(btnStorage);
        controlsPanel.add(metricBox);

        // Time range buttons
        timeBox = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
        timeBox.setOpaque(false);
        timeBox.setBorder(BorderFactory.createLineBorder(ThemeManager.getBorderColor(), 1));

        btn24h = createFilterButton("24h", false);
        btn7d = createFilterButton("7d", true);
        btn30d = createFilterButton("30d", false);
        btn12m = createFilterButton("12m", false);

        btn24h.addActionListener(e -> setTimeRange(TimeRange.HOURS_24));
        btn7d.addActionListener(e -> setTimeRange(TimeRange.DAYS_7));
        btn30d.addActionListener(e -> setTimeRange(TimeRange.DAYS_30));
        btn12m.addActionListener(e -> setTimeRange(TimeRange.MONTHS_12));

        timeBox.add(btn24h);
        timeBox.add(btn7d);
        timeBox.add(btn30d);
        timeBox.add(btn12m);
        controlsPanel.add(timeBox);

        headerPanel.add(controlsPanel, BorderLayout.EAST);
        add(headerPanel, BorderLayout.NORTH);
    }

    private JButton createFilterButton(String text, boolean active) {
        JButton btn = new JButton(text);
        btn.setFont(ThemeManager.getUiFont(active ? Font.BOLD : Font.PLAIN, 11));
        btn.setFocusPainted(false);
        btn.setBorder(new EmptyBorder(4, 9, 4, 9));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        styleButtonState(btn, active);
        return btn;
    }

    private void styleButtonState(JButton btn, boolean active) {
        if (active) {
            btn.setBackground(ThemeManager.getAccentColor());
            btn.setForeground(Color.WHITE);
        } else {
            boolean dark = ThemeManager.isDark();
            btn.setBackground(dark ? new Color(30, 35, 48) : new Color(236, 241, 248));
            btn.setForeground(dark ? new Color(180, 192, 210) : new Color(51, 65, 85));
        }
    }

    private void setMetricMode(MetricMode mode) {
        this.currentMode = mode;
        styleButtonState(btnVolume, mode == MetricMode.QUERY_VOLUME);
        styleButtonState(btnLatency, mode == MetricMode.AVG_LATENCY);
        styleButtonState(btnStorage, mode == MetricMode.STORAGE_GROWTH);
        loadDefaultData();
        updateTelemetryValues();
        repaint();
    }

    private void setTimeRange(TimeRange range) {
        this.currentRange = range;
        styleButtonState(btn24h, range == TimeRange.HOURS_24);
        styleButtonState(btn7d, range == TimeRange.DAYS_7);
        styleButtonState(btn30d, range == TimeRange.DAYS_30);
        styleButtonState(btn12m, range == TimeRange.MONTHS_12);
        loadDefaultData();
        updateTelemetryValues();
        repaint();
    }

    private void initCanvas() {
        ChartCanvas canvas = new ChartCanvas();
        canvas.setPreferredSize(new Dimension(800, 210));
        add(canvas, BorderLayout.CENTER);
    }

    private void initTelemetryRow() {
        JPanel row = new JPanel(new GridLayout(1, 4, 10, 0));
        row.setOpaque(false);

        peakValueLabel = new JLabel("0 queries");
        lowValueLabel = new JLabel("0 today");
        p99ValueLabel = new JLabel("0 ms (P95)");
        rateValueLabel = new JLabel("0.00% Error");

        row.add(createTelemetryCard("Peak / Max", peakValueLabel, ThemeManager.getTextColor()));
        row.add(createTelemetryCard("Today / Avg", lowValueLabel, new Color(16, 185, 129)));
        row.add(createTelemetryCard("95th Percentile", p99ValueLabel, new Color(245, 158, 11)));
        row.add(createTelemetryCard("Query Error Rate", rateValueLabel, new Color(16, 185, 129)));

        add(row, BorderLayout.SOUTH);
        updateTelemetryValues();
    }

    private JPanel createTelemetryCard(String title, JLabel valueLabel, Color valueColor) {
        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                int w = getWidth();
                int h = getHeight();
                if (w <= 2 || h <= 2) return;
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    if (ThemeManager.isGlassTheme()) {
                        GlassSurfacePainter.paintGlassCard(g2, this, 0.5, 0.5, w - 1.0, h - 1.0, 10.0);
                    } else {
                        RoundRectangle2D.Double shape = new RoundRectangle2D.Double(0.5, 0.5, w - 1.0, h - 1.0, 8.0, 8.0);
                        g2.setColor(ThemeManager.isDark() ? new Color(24, 28, 40) : new Color(245, 248, 252));
                        g2.fill(shape);
                        g2.setColor(ThemeManager.getBorderColor());
                        g2.draw(shape);
                    }
                } finally {
                    g2.dispose();
                }
            }
        };
        card.setOpaque(false);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(8, 12, 8, 12));

        JLabel titleLbl = new JLabel(title);
        titleLbl.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
        titleLbl.setForeground(ThemeManager.getMutedTextColor());
        telemetryTitleLabels.add(titleLbl);

        valueLabel.setFont(ThemeManager.getUiFont(Font.BOLD, 13));
        valueLabel.setForeground(valueColor);

        card.add(titleLbl);
        card.add(Box.createVerticalStrut(2));
        card.add(valueLabel);
        return card;
    }

    private void updateTelemetryValues() {
        if (peakValueLabel == null) return;
        AppUsageTracker.UsageStatsData s = liveStats != null ? liveStats : AppUsageTracker.getStats();
        long p95 = AppUsageTracker.getP95LatencyMs();
        double errRate = s.totalQueriesExecuted > 0 ? (s.failedQueries * 100.0 / s.totalQueriesExecuted) : 0.0;
        long avgMs = s.totalQueriesExecuted > 0 ? (s.totalQueryDurationMs / s.totalQueriesExecuted) : 0L;

        if (currentMode == MetricMode.QUERY_VOLUME) {
            double peak = 0;
            for (DataPoint dp : dataPoints) {
                if (dp.value > peak) peak = dp.value;
            }
            peakValueLabel.setText(String.format("%,d queries", Math.round(peak)));
            lowValueLabel.setText(String.format("%,d today", AppUsageTracker.getTodayQueriesCount()));
            p99ValueLabel.setText(p95 + " ms (P95)");
            rateValueLabel.setText(String.format("%.2f%% Error", errRate));
        } else if (currentMode == MetricMode.AVG_LATENCY) {
            peakValueLabel.setText(s.maxQueryDurationMs + " ms (Max)");
            lowValueLabel.setText(avgMs + " ms (Avg)");
            p99ValueLabel.setText(p95 + " ms (P95)");
            rateValueLabel.setText(String.format("%.1f%% OK", 100.0 - errRate));
        } else {
            peakValueLabel.setText(formatBytes(liveTotalStorageBytes));
            lowValueLabel.setText(liveStoragePoints.size() + " top tables");
            p99ValueLabel.setText(p95 + " ms (P95)");
            rateValueLabel.setText(String.format("%,d queries", s.totalQueriesExecuted));
        }
    }

    /**
     * Set external live query and throughput points dynamically from AppUsageTracker or DatabaseManager.
     */
    public void setChartData(List<DataPoint> points) {
        if (points != null && !points.isEmpty()) {
            this.dataPoints.clear();
            this.dataPoints.addAll(points);
            repaint();
        }
    }

    /**
     * Internal Canvas performing Java 2D spline curve interpolation and gradient area rendering.
     */
    private class ChartCanvas extends JComponent {

        public ChartCanvas() {
            setOpaque(false);
            MouseAdapter mouseHandler = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    mousePoint = e.getPoint();
                    updateHoveredIndex(e.getX());
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    mousePoint = null;
                    hoveredPointIndex = -1;
                    repaint();
                }
            };
            addMouseListener(mouseHandler);
            addMouseMotionListener(mouseHandler);
        }

        private void updateHoveredIndex(int mouseX) {
            if (dataPoints.isEmpty()) {
                hoveredPointIndex = -1;
                return;
            }
            int width = getWidth() - 80;
            if (width <= 0) return;

            int n = dataPoints.size();
            double step = (double) width / Math.max(1, n - 1);
            int closest = -1;
            double minDist = Double.MAX_VALUE;

            for (int i = 0; i < n; i++) {
                double px = 40 + i * step;
                double dist = Math.abs(px - mouseX);
                if (dist < minDist) {
                    minDist = dist;
                    closest = i;
                }
            }
            hoveredPointIndex = (minDist <= step * 0.8) ? closest : -1;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (dataPoints.isEmpty()) return;

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            int width = getWidth();
            int height = getHeight();

            int padLeft = 45;
            int padRight = 40;
            int padTop = 25;
            int padBottom = 35;

            int plotWidth = width - padLeft - padRight;
            int plotHeight = height - padTop - padBottom;
            int baselineY = padTop + plotHeight;

            if (plotWidth <= 0 || plotHeight <= 0) {
                g2.dispose();
                return;
            }

            // Draw horizontal gridlines (4 levels)
            g2.setColor(ThemeManager.isDark() ? new Color(255, 255, 255, 18) : new Color(0, 0, 0, 16));
            Stroke gridStroke = new BasicStroke(1.0f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{4, 4}, 0);
            g2.setStroke(gridStroke);

            for (int i = 0; i <= 3; i++) {
                int gy = padTop + (plotHeight * i) / 3;
                g2.drawLine(padLeft, gy, padLeft + plotWidth, gy);
            }

            // Find Max Value for scaling
            double maxVal = 1.0;
            for (DataPoint dp : dataPoints) {
                if (dp.value > maxVal) maxVal = dp.value;
            }
            maxVal *= 1.15; // headroom

            int n = dataPoints.size();
            Point2D.Double[] pixelPoints = new Point2D.Double[n];
            for (int i = 0; i < n; i++) {
                double px = padLeft + (n == 1 ? plotWidth / 2.0 : (double) i * plotWidth / (n - 1));
                double py = baselineY - (dataPoints.get(i).value / maxVal) * plotHeight;
                pixelPoints[i] = new Point2D.Double(px, py);
            }

            // Calculate Catmull-Rom to Cubic Bezier spline paths
            Path2D.Double splinePath = new Path2D.Double();
            Path2D.Double areaPath = new Path2D.Double();

            splinePath.moveTo(pixelPoints[0].x, pixelPoints[0].y);
            areaPath.moveTo(pixelPoints[0].x, baselineY);
            areaPath.lineTo(pixelPoints[0].x, pixelPoints[0].y);

            for (int i = 0; i < n - 1; i++) {
                Point2D.Double p0 = (i > 0) ? pixelPoints[i - 1] : pixelPoints[i];
                Point2D.Double p1 = pixelPoints[i];
                Point2D.Double p2 = pixelPoints[i + 1];
                Point2D.Double p3 = (i + 2 < n) ? pixelPoints[i + 2] : p2;

                double c1x = p1.x + (p2.x - p0.x) / 6.0;
                double c1y = p1.y + (p2.y - p0.y) / 6.0;
                double c2x = p2.x - (p3.x - p1.x) / 6.0;
                double c2y = p2.y - (p3.y - p1.y) / 6.0;

                splinePath.curveTo(c1x, c1y, c2x, c2y, p2.x, p2.y);
                areaPath.curveTo(c1x, c1y, c2x, c2y, p2.x, p2.y);
            }

            areaPath.lineTo(pixelPoints[n - 1].x, baselineY);
            areaPath.closePath();

            // 1. Fill translucent vertical gradient
            Color accent = currentMode.accentColor;
            GradientPaint areaPaint = new GradientPaint(
                    0, padTop, new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 125),
                    0, baselineY, new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0)
            );
            g2.setPaint(areaPaint);
            g2.fill(areaPath);

            // 2. Stroke glowing spline line
            g2.setPaint(accent);
            g2.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(splinePath);

            // 3. Highlight Peak Dot (August / max point)
            int peakIdx = 0;
            double highest = 0;
            for (int i = 0; i < n; i++) {
                if (dataPoints.get(i).value > highest) {
                    highest = dataPoints.get(i).value;
                    peakIdx = i;
                }
            }

            // Draw glowing peak halo
            Point2D.Double peakPt = pixelPoints[peakIdx];
            g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 60));
            g2.fillOval((int) peakPt.x - 7, (int) peakPt.y - 7, 14, 14);
            g2.setColor(Color.WHITE);
            g2.fillOval((int) peakPt.x - 4, (int) peakPt.y - 4, 8, 8);
            g2.setColor(accent);
            g2.drawOval((int) peakPt.x - 4, (int) peakPt.y - 4, 8, 8);

            // 4. Draw X-axis Timeline Labels along bottom
            g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
            FontMetrics fm = g2.getFontMetrics();

            for (int i = 0; i < n; i++) {
                String lbl = dataPoints.get(i).label;
                int strW = fm.stringWidth(lbl);
                int lx = (int) pixelPoints[i].x - strW / 2;
                int ly = baselineY + 18;

                if (i == peakIdx) {
                    g2.setColor(accent);
                    g2.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
                } else {
                    g2.setColor(ThemeManager.getMutedTextColor());
                    g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 11));
                }
                g2.drawString(lbl, lx, ly);
            }

            // 5. Draw Interactive Hover Crosshair & Tooltip
            if (hoveredPointIndex >= 0 && hoveredPointIndex < n) {
                Point2D.Double hPt = pixelPoints[hoveredPointIndex];
                DataPoint dp = dataPoints.get(hoveredPointIndex);

                // Vertical dashed crosshair
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 160));
                g2.setStroke(new BasicStroke(1.2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL, 0, new float[]{3, 3}, 0));
                g2.drawLine((int) hPt.x, padTop, (int) hPt.x, baselineY);

                // Glowing indicator dot
                g2.setColor(accent);
                g2.fillOval((int) hPt.x - 6, (int) hPt.y - 6, 12, 12);
                g2.setColor(Color.WHITE);
                g2.fillOval((int) hPt.x - 3, (int) hPt.y - 3, 6, 6);

                // Tooltip Box
                String valStr = String.format("%.0f %s", dp.value, currentMode.unit);
                String line1 = dp.label;
                String line2 = valStr + (dp.detail != null && !dp.detail.isEmpty() ? " • " + dp.detail : "");

                int tipW = Math.max(fm.stringWidth(line1), fm.stringWidth(line2)) + 24;
                int tipH = 44;
                int tipX = (int) hPt.x - tipW / 2;
                tipX = Math.max(padLeft, Math.min(tipX, padLeft + plotWidth - tipW));
                int tipY = (int) hPt.y - tipH - 12;
                if (tipY < padTop - 10) tipY = (int) hPt.y + 14;

                RoundRectangle2D.Double tipRect = new RoundRectangle2D.Double(tipX, tipY, tipW, tipH, 10, 10);
                g2.setColor(ThemeManager.isDark() ? new Color(18, 22, 34, 235) : new Color(255, 255, 255, 240));
                g2.fill(tipRect);
                g2.setColor(accent);
                g2.setStroke(new BasicStroke(1.2f));
                g2.draw(tipRect);

                g2.setFont(ThemeManager.getUiFont(Font.BOLD, 10));
                g2.setColor(ThemeManager.getMutedTextColor());
                g2.drawString(line1, tipX + 12, tipY + 16);

                g2.setFont(ThemeManager.getUiFont(Font.BOLD, 11));
                g2.setColor(ThemeManager.getTextColor());
                g2.drawString(line2, tipX + 12, tipY + 32);
            }

            g2.dispose();
        }
    }
}
