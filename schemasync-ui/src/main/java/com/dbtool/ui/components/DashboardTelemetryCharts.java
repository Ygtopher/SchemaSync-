package com.dbtool.ui.components;

import com.dbtool.util.AppUsageTracker;
import com.dbtool.util.ThemeManager;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.RoundRectangle2D;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;

/**
 * Collection of 5 live-telemetry Java 2D chart components for DashboardPanel:
 * 1. QueryMixDonutChart — SELECT / DML / DDL / EXPLAIN / Errors breakdown
 * 2. LatencyHistogramChart — 5-bucket latency distribution (<10ms .. >500ms)
 * 3. HotTablesBarChart — Top 6 most-queried tables
 * 4. ActivityHeatmapChart — 12-week daily query activity calendar grid
 * 5. EngineHealthGaugeChart — Buffer Cache Hit Ratio & Active/Idle Sessions
 */
public final class DashboardTelemetryCharts {

    private DashboardTelemetryCharts() {}

    // -------------------------------------------------------------------------
    // Shared card header helper
    // -------------------------------------------------------------------------
    private static JPanel buildHeader(String title, String subtitle, JLabel titleOut, JLabel subOut) {
        JPanel hdr = new JPanel();
        hdr.setLayout(new BoxLayout(hdr, BoxLayout.Y_AXIS));
        hdr.setOpaque(false);
        titleOut.setText(title);
        titleOut.setFont(ThemeManager.getUiFont(Font.BOLD, 13.5f));
        titleOut.setForeground(ThemeManager.getTextColor());
        subOut.setText(subtitle);
        subOut.setFont(ThemeManager.getUiFont(Font.PLAIN, 11f));
        subOut.setForeground(ThemeManager.getMutedTextColor());
        hdr.add(titleOut);
        hdr.add(Box.createVerticalStrut(2));
        hdr.add(subOut);
        return hdr;
    }

    // -------------------------------------------------------------------------
    // 1. Query Mix Donut Chart
    // -------------------------------------------------------------------------
    public static class QueryMixDonutChart extends JPanel {
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();

        private long selectCnt, dmlCnt, ddlCnt, explainCnt, errorCnt;
        private int hoveredSlice = -1;

        private static final String[] LABELS = {"SELECT", "DML", "DDL", "EXPLAIN/Other", "Errors"};
        private static final Color[] COLORS = {
                new Color(59, 130, 246),
                new Color(16, 185, 129),
                new Color(139, 92, 246),
                new Color(245, 158, 11),
                new Color(239, 68, 68)
        };

        public QueryMixDonutChart() {
            setLayout(new BorderLayout(0, 8));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 12, 14));
            add(buildHeader("🍩 Query Mix Breakdown", "SELECT, DML, DDL & error ratio", titleLbl, subLbl), BorderLayout.NORTH);

            JComponent canvas = new JComponent() {
                {
                    setPreferredSize(new Dimension(280, 175));
                    setToolTipText("");
                    addMouseMotionListener(new MouseAdapter() {
                        @Override
                        public void mouseMoved(MouseEvent e) {
                            int prev = hoveredSlice;
                            hoveredSlice = hitTestSlice(e.getX(), e.getY(), getWidth(), getHeight());
                            if (hoveredSlice != prev) repaint();
                        }
                    });
                    addMouseListener(new MouseAdapter() {
                        @Override
                        public void mouseExited(MouseEvent e) {
                            hoveredSlice = -1;
                            repaint();
                        }
                    });
                }

                @Override
                protected void paintComponent(Graphics g) {
                    paintDonut((Graphics2D) g, getWidth(), getHeight());
                }
            };
            add(canvas, BorderLayout.CENTER);
        }

        public void updateFromStats(AppUsageTracker.UsageStatsData s) {
            if (s == null) return;
            this.selectCnt = s.selectQueries;
            this.dmlCnt = s.dmlQueries;
            this.ddlCnt = s.ddlQueries;
            this.explainCnt = s.explainQueries + s.otherQueries;
            this.errorCnt = s.failedQueries;
            long total = selectCnt + dmlCnt + ddlCnt + explainCnt + errorCnt;
            subLbl.setText(String.format("%,d recorded operations", total));
            repaint();
        }

        public void applyThemeColors() {
            titleLbl.setForeground(ThemeManager.getTextColor());
            subLbl.setForeground(ThemeManager.getMutedTextColor());
            repaint();
        }

        private long[] values() {
            return new long[]{selectCnt, dmlCnt, ddlCnt, explainCnt, errorCnt};
        }

        private int hitTestSlice(int mx, int my, int w, int h) {
            long[] vals = values();
            long total = 0;
            for (long v : vals) total += v;
            if (total == 0) return -1;

            int size = Math.min(w / 2 - 12, h - 16);
            if (size < 50) return -1;
            int cx = size / 2 + 12;
            int cy = h / 2;
            double dx = mx - cx;
            double dy = my - cy;
            double dist = Math.hypot(dx, dy);
            if (dist < size * 0.28 || dist > size * 0.52) return -1;

            double angle = Math.toDegrees(Math.atan2(-dy, dx));
            if (angle < 0) angle += 360;
            // Java2D Arc2D starts at 90 deg and goes counter-clockwise
            double fromTop = (angle - 90 + 360) % 360;
            double cur = 0;
            for (int i = 0; i < vals.length; i++) {
                double sweep = (vals[i] * 360.0) / total;
                if (fromTop >= cur && fromTop <= cur + sweep) return i;
                cur += sweep;
            }
            return -1;
        }

        private void paintDonut(Graphics2D g2, int w, int h) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            long[] vals = values();
            long total = 0;
            for (long v : vals) total += v;

            int size = Math.max(70, Math.min(w / 2 - 12, h - 16));
            int cx = size / 2 + 12;
            int cy = h / 2;
            int x = cx - size / 2;
            int y = cy - size / 2;

            if (total == 0) {
                g2.setColor(ThemeManager.isDark() ? new Color(45, 55, 72) : new Color(226, 232, 240));
                g2.setStroke(new BasicStroke(16f));
                g2.drawOval(x + 8, y + 8, size - 16, size - 16);
            } else {
                double start = 90.0;
                for (int i = 0; i < vals.length; i++) {
                    if (vals[i] <= 0) continue;
                    double sweep = (vals[i] * 360.0) / total;
                    double pad = (i == hoveredSlice) ? -4.0 : 0.0;
                    g2.setColor(COLORS[i]);
                    g2.fill(new Arc2D.Double(x + pad, y + pad, size - pad * 2, size - pad * 2, start, sweep, Arc2D.PIE));
                    start += sweep;
                }
            }

            // Inner cutout
            int inner = (int) (size * 0.58);
            Color cardBg = ThemeManager.isDark() ? new Color(20, 26, 38) : Color.WHITE;
            g2.setColor(cardBg);
            g2.fillOval(cx - inner / 2, cy - inner / 2, inner, inner);

            // Center text
            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 16f));
            g2.setColor(ThemeManager.getTextColor());
            String centerNum = hoveredSlice >= 0 && total > 0
                    ? String.format("%.0f%%", vals[hoveredSlice] * 100.0 / total)
                    : String.format("%,d", total);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(centerNum, cx - fm.stringWidth(centerNum) / 2, cy + 4);

            g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 10f));
            g2.setColor(ThemeManager.getMutedTextColor());
            String sub = hoveredSlice >= 0 ? LABELS[hoveredSlice] : "Total";
            FontMetrics fm2 = g2.getFontMetrics();
            g2.drawString(sub, cx - fm2.stringWidth(sub) / 2, cy + 18);

            // Legend on right
            int lx = cx + size / 2 + 22;
            int ly = Math.max(18, cy - (LABELS.length * 22) / 2);
            for (int i = 0; i < LABELS.length; i++) {
                g2.setColor(COLORS[i]);
                g2.fillRoundRect(lx, ly + i * 24, 10, 10, 3, 3);
                g2.setFont(ThemeManager.getUiFont(i == hoveredSlice ? Font.BOLD : Font.PLAIN, 11.5f));
                g2.setColor(ThemeManager.getTextColor());
                double pct = total > 0 ? (vals[i] * 100.0 / total) : 0.0;
                String txt = String.format("%s: %,d (%.0f%%)", LABELS[i], vals[i], pct);
                g2.drawString(txt, lx + 16, ly + i * 24 + 9);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 2. Latency Distribution Histogram
    // -------------------------------------------------------------------------
    public static class LatencyHistogramChart extends JPanel {
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();
        private final long[] buckets = new long[5];
        private int hoveredBar = -1;

        private static final String[] BUCKET_LABELS = {"<10ms", "10-50ms", "50-200ms", "200-500ms", ">500ms"};
        private static final Color[] BUCKET_COLORS = {
                new Color(16, 185, 129),
                new Color(59, 130, 246),
                new Color(139, 92, 246),
                new Color(245, 158, 11),
                new Color(239, 68, 68)
        };

        public LatencyHistogramChart() {
            setLayout(new BorderLayout(0, 8));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 12, 14));
            add(buildHeader("⏱️ Latency Distribution", "Query duration histogram (last 500)", titleLbl, subLbl), BorderLayout.NORTH);

            JComponent canvas = new JComponent() {
                {
                    setPreferredSize(new Dimension(280, 175));
                    addMouseMotionListener(new MouseAdapter() {
                        @Override
                        public void mouseMoved(MouseEvent e) {
                            int w = getWidth();
                            int slotW = Math.max(1, (w - 32) / 5);
                            int idx = (e.getX() - 16) / slotW;
                            int next = (idx >= 0 && idx < 5) ? idx : -1;
                            if (next != hoveredBar) { hoveredBar = next; repaint(); }
                        }
                    });
                    addMouseListener(new MouseAdapter() {
                        @Override
                        public void mouseExited(MouseEvent e) {
                            hoveredBar = -1;
                            repaint();
                        }
                    });
                }

                @Override
                protected void paintComponent(Graphics g) {
                    paintHistogram((Graphics2D) g, getWidth(), getHeight());
                }
            };
            add(canvas, BorderLayout.CENTER);
        }

        public void updateFromStats(AppUsageTracker.UsageStatsData s) {
            Arrays.fill(buckets, 0L);
            if (s != null && s.recentLatenciesMs != null) {
                for (long ms : s.recentLatenciesMs) {
                    if (ms < 10) buckets[0]++;
                    else if (ms < 50) buckets[1]++;
                    else if (ms < 200) buckets[2]++;
                    else if (ms < 500) buckets[3]++;
                    else buckets[4]++;
                }
                subLbl.setText(String.format("%,d samples • %d slow (>=500ms)", s.recentLatenciesMs.size(), buckets[4]));
            }
            repaint();
        }

        public void applyThemeColors() {
            titleLbl.setForeground(ThemeManager.getTextColor());
            subLbl.setForeground(ThemeManager.getMutedTextColor());
            repaint();
        }

        private void paintHistogram(Graphics2D g2, int w, int h) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            long maxVal = 1;
            for (long b : buckets) if (b > maxVal) maxVal = b;

            int padL = 16, padR = 16, padT = 22, padB = 26;
            int chartW = Math.max(60, w - padL - padR);
            int chartH = Math.max(40, h - padT - padB);
            int slotW = chartW / 5;
            int barW = Math.max(18, Math.min(44, slotW - 14));

            // Baseline
            g2.setColor(ThemeManager.getBorderColor());
            g2.drawLine(padL, padT + chartH, padL + chartW, padT + chartH);

            for (int i = 0; i < 5; i++) {
                int cx = padL + i * slotW + slotW / 2;
                int bx = cx - barW / 2;
                int barH = (int) Math.round((buckets[i] / (double) maxVal) * (chartH - 8));
                if (buckets[i] > 0 && barH < 4) barH = 4;
                int by = padT + chartH - barH;

                Color c = BUCKET_COLORS[i];
                g2.setColor(i == hoveredBar ? c.brighter() : c);
                if (barH > 0) {
                    g2.fill(new RoundRectangle2D.Double(bx, by, barW, barH, 6, 6));
                }

                // Count label above bar
                g2.setFont(ThemeManager.getUiFont(Font.BOLD, 11f));
                g2.setColor(ThemeManager.getTextColor());
                String cntStr = String.valueOf(buckets[i]);
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(cntStr, cx - fm.stringWidth(cntStr) / 2, Math.max(12, by - 5));

                // X-axis label
                g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 10.5f));
                g2.setColor(ThemeManager.getMutedTextColor());
                FontMetrics fm2 = g2.getFontMetrics();
                g2.drawString(BUCKET_LABELS[i], cx - fm2.stringWidth(BUCKET_LABELS[i]) / 2, padT + chartH + 16);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 3. Hottest Queried Tables (Horizontal Bar Chart)
    // -------------------------------------------------------------------------
    public static class HotTablesBarChart extends JPanel {
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();
        private final List<Map.Entry<String, Long>> topTables = new ArrayList<>();

        public HotTablesBarChart() {
            setLayout(new BorderLayout(0, 8));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 12, 14));
            add(buildHeader("🔥 Hottest Queried Tables", "Most frequently accessed tables", titleLbl, subLbl), BorderLayout.NORTH);

            JComponent canvas = new JComponent() {
                {
                    setPreferredSize(new Dimension(280, 175));
                }

                @Override
                protected void paintComponent(Graphics g) {
                    paintBars((Graphics2D) g, getWidth(), getHeight());
                }
            };
            add(canvas, BorderLayout.CENTER);
        }

        public void updateFromStats(AppUsageTracker.UsageStatsData s) {
            topTables.clear();
            if (s != null && s.queriedTableCounts != null) {
                List<Map.Entry<String, Long>> entries = new ArrayList<>(s.queriedTableCounts.entrySet());
                entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
                for (int i = 0; i < Math.min(6, entries.size()); i++) {
                    topTables.add(entries.get(i));
                }
            }
            subLbl.setText(topTables.isEmpty() ? "Run queries to rank hot tables" : "Top " + topTables.size() + " tables by query hits");
            repaint();
        }

        public void applyThemeColors() {
            titleLbl.setForeground(ThemeManager.getTextColor());
            subLbl.setForeground(ThemeManager.getMutedTextColor());
            repaint();
        }

        private void paintBars(Graphics2D g2, int w, int h) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (topTables.isEmpty()) {
                g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 12f));
                g2.setColor(ThemeManager.getMutedTextColor());
                String msg = "No table access data recorded yet";
                FontMetrics fm = g2.getFontMetrics();
                g2.drawString(msg, (w - fm.stringWidth(msg)) / 2, h / 2);
                return;
            }

            long maxHits = Math.max(1L, topTables.get(0).getValue());
            int rowH = Math.max(22, Math.min(28, (h - 10) / 6));
            int labelW = Math.min(130, w / 3);
            int barMaxW = Math.max(60, w - labelW - 60);
            Color[] palette = {
                    new Color(239, 68, 68),
                    new Color(245, 158, 11),
                    new Color(59, 130, 246),
                    new Color(16, 185, 129),
                    new Color(139, 92, 246),
                    new Color(100, 116, 139)
            };

            for (int i = 0; i < topTables.size(); i++) {
                Map.Entry<String, Long> e = topTables.get(i);
                int y = 6 + i * rowH;

                g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 11.5f));
                g2.setColor(ThemeManager.getTextColor());
                String name = e.getKey();
                if (name.length() > 18) name = name.substring(0, 16) + "..";
                g2.drawString(name, 4, y + 14);

                int bw = Math.max(6, (int) Math.round((e.getValue() / (double) maxHits) * barMaxW));
                g2.setColor(ThemeManager.isDark() ? new Color(30, 41, 59) : new Color(241, 245, 249));
                g2.fillRoundRect(labelW, y + 4, barMaxW, 12, 6, 6);

                g2.setColor(palette[i % palette.length]);
                g2.fillRoundRect(labelW, y + 4, bw, 12, 6, 6);

                g2.setFont(ThemeManager.getUiFont(Font.BOLD, 11f));
                g2.setColor(ThemeManager.getMutedTextColor());
                g2.drawString(e.getValue() + "x", labelW + barMaxW + 8, y + 14);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Daily Activity Heatmap (12-Week Calendar Grid)
    // -------------------------------------------------------------------------
    public static class ActivityHeatmapChart extends JPanel {
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();
        private final Map<LocalDate, Long> dateCounts = new HashMap<>();
        private long maxDayCount = 1L;
        private LocalDate hoveredDate = null;

        public ActivityHeatmapChart() {
            setLayout(new BorderLayout(0, 8));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 12, 14));
            add(buildHeader("🟩 Daily Activity Heatmap", "Last 12 weeks query cadence", titleLbl, subLbl), BorderLayout.NORTH);

            JComponent canvas = new JComponent() {
                {
                    setPreferredSize(new Dimension(280, 175));
                    setToolTipText("");
                    addMouseMotionListener(new MouseAdapter() {
                        @Override
                        public void mouseMoved(MouseEvent e) {
                            LocalDate d = hitTestCell(e.getX(), e.getY(), getWidth(), getHeight());
                            if (!Objects.equals(d, hoveredDate)) {
                                hoveredDate = d;
                                setToolTipText(d == null ? null : d + ": " + dateCounts.getOrDefault(d, 0L) + " queries");
                                repaint();
                            }
                        }
                    });
                    addMouseListener(new MouseAdapter() {
                        @Override
                        public void mouseExited(MouseEvent e) {
                            hoveredDate = null;
                            repaint();
                        }
                    });
                }

                @Override
                protected void paintComponent(Graphics g) {
                    paintHeatmap((Graphics2D) g, getWidth(), getHeight());
                }
            };
            add(canvas, BorderLayout.CENTER);
        }

        public void updateFromStats(AppUsageTracker.UsageStatsData s) {
            dateCounts.clear();
            maxDayCount = 1L;
            long total84 = 0L;
            if (s != null && s.dailyQueryCounts != null) {
                for (Map.Entry<String, Long> e : s.dailyQueryCounts.entrySet()) {
                    try {
                        LocalDate d = LocalDate.parse(e.getKey(), DateTimeFormatter.ISO_LOCAL_DATE);
                        long val = e.getValue() != null ? e.getValue() : 0L;
                        dateCounts.put(d, val);
                        if (val > maxDayCount) maxDayCount = val;
                        if (!d.isBefore(LocalDate.now().minusDays(84))) total84 += val;
                    } catch (Exception ignored) {}
                }
            }
            subLbl.setText(String.format("%,d queries over last 12 weeks • %d-day streak", total84, AppUsageTracker.getCurrentDayStreak()));
            repaint();
        }

        public void applyThemeColors() {
            titleLbl.setForeground(ThemeManager.getTextColor());
            subLbl.setForeground(ThemeManager.getMutedTextColor());
            repaint();
        }

        private LocalDate gridStart() {
            LocalDate today = LocalDate.now();
            LocalDate start = today.minusWeeks(11);
            while (start.getDayOfWeek() != DayOfWeek.MONDAY) {
                start = start.minusDays(1);
            }
            return start;
        }

        private LocalDate hitTestCell(int mx, int my, int w, int h) {
            int cols = 12;
            int cell = Math.max(10, Math.min(18, Math.min((w - 30) / cols, (h - 26) / 7) - 3));
            int gap = 3;
            int startX = 28;
            int startY = 8;
            int c = (mx - startX) / (cell + gap);
            int r = (my - startY) / (cell + gap);
            if (c < 0 || c >= cols || r < 0 || r >= 7) return null;
            LocalDate d = gridStart().plusDays(c * 7L + r);
            return d.isAfter(LocalDate.now()) ? null : d;
        }

        private void paintHeatmap(Graphics2D g2, int w, int h) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int cols = 12;
            int gap = 3;
            int cell = Math.max(10, Math.min(18, Math.min((w - 36) / cols, (h - 28) / 7) - gap));
            int startX = 28;
            int startY = 8;

            String[] dayLabels = {"M", "", "W", "", "F", "", "S"};
            g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 9.5f));
            g2.setColor(ThemeManager.getMutedTextColor());
            for (int r = 0; r < 7; r++) {
                if (!dayLabels[r].isEmpty()) {
                    g2.drawString(dayLabels[r], 8, startY + r * (cell + gap) + cell - 2);
                }
            }

            LocalDate start = gridStart();
            LocalDate today = LocalDate.now();
            boolean dark = ThemeManager.isDark();
            Color emptyCol = dark ? new Color(30, 41, 59) : new Color(236, 240, 245);

            for (int c = 0; c < cols; c++) {
                for (int r = 0; r < 7; r++) {
                    LocalDate d = start.plusDays(c * 7L + r);
                    if (d.isAfter(today)) continue;
                    long val = dateCounts.getOrDefault(d, 0L);
                    Color fill;
                    if (val <= 0) {
                        fill = emptyCol;
                    } else {
                        double ratio = val / (double) maxDayCount;
                        if (ratio < 0.25) fill = new Color(16, 185, 129, 85);
                        else if (ratio < 0.5) fill = new Color(16, 185, 129, 145);
                        else if (ratio < 0.75) fill = new Color(16, 185, 129, 205);
                        else fill = new Color(16, 185, 129);
                    }
                    int x = startX + c * (cell + gap);
                    int y = startY + r * (cell + gap);
                    g2.setColor(fill);
                    g2.fillRoundRect(x, y, cell, cell, 3, 3);
                    if (d.equals(hoveredDate)) {
                        g2.setColor(ThemeManager.getAccentColor());
                        g2.drawRoundRect(x, y, cell, cell, 3, 3);
                    }
                }
            }

            if (hoveredDate != null) {
                g2.setFont(ThemeManager.getUiFont(Font.BOLD, 10.5f));
                g2.setColor(ThemeManager.getTextColor());
                g2.drawString(hoveredDate + ": " + dateCounts.getOrDefault(hoveredDate, 0L) + " queries",
                        startX, startY + 7 * (cell + gap) + 14);
            }
        }
    }

    // -------------------------------------------------------------------------
    // 5. Live Engine Health & Cache Hit Gauge
    // -------------------------------------------------------------------------
    public static class EngineHealthGaugeChart extends JPanel {
        private final JLabel titleLbl = new JLabel();
        private final JLabel subLbl = new JLabel();

        private double cacheHitPct = -1.0; // -1 = N/A (e.g. SQLite/disconnected)
        private int activeSessions = 0;
        private int idleSessions = 0;
        private String engineLabel = "Disconnected";

        public EngineHealthGaugeChart() {
            setLayout(new BorderLayout(0, 8));
            setOpaque(false);
            setBorder(new EmptyBorder(12, 14, 12, 14));
            add(buildHeader("🩺 Engine Cache & Sessions", "Buffer cache hit ratio & live connections", titleLbl, subLbl), BorderLayout.NORTH);

            JComponent canvas = new JComponent() {
                {
                    setPreferredSize(new Dimension(520, 120));
                }

                @Override
                protected void paintComponent(Graphics g) {
                    paintEngineHealth((Graphics2D) g, getWidth(), getHeight());
                }
            };
            add(canvas, BorderLayout.CENTER);
        }

        public void updateEngineStats(String engine, double cacheHitPct, int activeSessions, int idleSessions) {
            this.engineLabel = (engine != null && !engine.isBlank()) ? engine : "Disconnected";
            this.cacheHitPct = cacheHitPct;
            this.activeSessions = Math.max(0, activeSessions);
            this.idleSessions = Math.max(0, idleSessions);
            if (cacheHitPct >= 0) {
                subLbl.setText(String.format("%s • Cache Hit: %.1f%% • %d total sessions",
                        engineLabel, cacheHitPct, this.activeSessions + this.idleSessions));
            } else {
                subLbl.setText(engineLabel + " • Embedded / local engine");
            }
            repaint();
        }

        public void applyThemeColors() {
            titleLbl.setForeground(ThemeManager.getTextColor());
            subLbl.setForeground(ThemeManager.getMutedTextColor());
            repaint();
        }

        private void paintEngineHealth(Graphics2D g2, int w, int h) {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Left: Semi-circle Cache Hit Gauge
            int arcSize = Math.min(130, Math.max(80, h - 14));
            int gx = 24;
            int gy = (h - arcSize) / 2 + 12;

            g2.setStroke(new BasicStroke(11f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.setColor(ThemeManager.isDark() ? new Color(45, 55, 72) : new Color(226, 232, 240));
            g2.draw(new Arc2D.Double(gx, gy, arcSize, arcSize, 0, 180, Arc2D.OPEN));

            if (cacheHitPct >= 0) {
                double pct = Math.max(0, Math.min(100, cacheHitPct));
                Color gaugeCol = pct >= 95 ? new Color(16, 185, 129)
                        : (pct >= 85 ? new Color(245, 158, 11) : new Color(239, 68, 68));
                g2.setColor(gaugeCol);
                g2.draw(new Arc2D.Double(gx, gy, arcSize, arcSize, 180, -(pct * 1.8), Arc2D.OPEN));
            }

            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 16f));
            g2.setColor(ThemeManager.getTextColor());
            String pctTxt = cacheHitPct >= 0 ? String.format("%.1f%%", cacheHitPct) : "N/A";
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(pctTxt, gx + arcSize / 2 - fm.stringWidth(pctTxt) / 2, gy + arcSize / 2 - 2);

            g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 10.5f));
            g2.setColor(ThemeManager.getMutedTextColor());
            String cap = "Cache Hit";
            FontMetrics fm2 = g2.getFontMetrics();
            g2.drawString(cap, gx + arcSize / 2 - fm2.stringWidth(cap) / 2, gy + arcSize / 2 + 14);

            // Right: Active vs Idle Sessions Stacked Bar
            int rx = gx + arcSize + 36;
            int rw = Math.max(120, w - rx - 24);
            int ry = h / 2 - 18;

            g2.setFont(ThemeManager.getUiFont(Font.BOLD, 12f));
            g2.setColor(ThemeManager.getTextColor());
            int totalSess = activeSessions + idleSessions;
            g2.drawString("Session Activity (" + totalSess + " total)", rx, ry);

            int barY = ry + 10;
            g2.setColor(ThemeManager.isDark() ? new Color(30, 41, 59) : new Color(236, 241, 248));
            g2.fillRoundRect(rx, barY, rw, 16, 8, 8);

            if (totalSess > 0) {
                int actW = (int) Math.round((activeSessions / (double) totalSess) * rw);
                if (activeSessions > 0 && actW < 8) actW = 8;
                int idleW = Math.max(0, rw - actW);

                g2.setColor(new Color(16, 185, 129));
                if (actW > 0) g2.fillRoundRect(rx, barY, actW, 16, 8, 8);

                g2.setColor(new Color(59, 130, 246, 170));
                if (idleW > 0) g2.fillRoundRect(rx + actW, barY, idleW, 16, 8, 8);
            }

            g2.setFont(ThemeManager.getUiFont(Font.PLAIN, 11f));
            g2.setColor(new Color(16, 185, 129));
            g2.drawString("● Active: " + activeSessions, rx, barY + 34);
            g2.setColor(new Color(59, 130, 246));
            g2.drawString("● Idle: " + idleSessions, rx + 105, barY + 34);
        }
    }
}
