package com.dbtool.util;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;
import com.formdev.flatlaf.util.FontUtils;

import javax.swing.*;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages global Look-and-Feel themes, accent presets, sleek scrollbar/splitter styling,
 * and dynamic UI font scaling across SchemaSync.
 */
public class ThemeManager {

    public enum GlassStyle {
        NONE,
        FROSTED,
        LIQUID,
        TRANSPARENT_FROSTED
    }

    public enum ThemePreset {
        MIDNIGHT_BLUE("🌌 Midnight Blue (Dark)", true, GlassStyle.NONE, new Color(56, 189, 248), new Color(18, 22, 31), new Color(24, 30, 42), new Color(38, 48, 64)),
        TOKYO_NIGHT("🌃 Tokyo Night (Dark)", true, GlassStyle.NONE, new Color(122, 162, 247), new Color(26, 27, 38), new Color(36, 40, 59), new Color(47, 53, 76)),
        DRACULA("🧛 Dracula Studio (Dark)", true, GlassStyle.NONE, new Color(189, 147, 249), new Color(40, 42, 54), new Color(52, 55, 70), new Color(68, 71, 90)),
        EMERALD_DARK("🌲 Emerald Studio (Dark)", true, GlassStyle.NONE, new Color(52, 211, 153), new Color(17, 24, 21), new Color(23, 33, 29), new Color(30, 44, 38)),
        OBSIDIAN_SLATE("🌑 Obsidian Slate (Dark)", true, GlassStyle.NONE, new Color(129, 140, 248), new Color(20, 20, 24), new Color(28, 28, 34), new Color(40, 40, 50)),
        CYBER_PURPLE("🔮 Cyber Amethyst (Dark)", true, GlassStyle.NONE, new Color(192, 132, 252), new Color(22, 18, 30), new Color(30, 25, 42), new Color(45, 36, 60)),
        SOLAR_LIGHT("☀️ Solar Daylight (Light)", false, GlassStyle.NONE, new Color(2, 132, 199), new Color(255, 255, 255), new Color(246, 248, 252), new Color(203, 213, 225)),

        // Glass & Frosted Glass Themes (Dark & Light)
        FROSTED_GLASS_DARK("❄️ Frosted Glass (Dark)", true, GlassStyle.FROSTED, new Color(125, 211, 252), new Color(27, 35, 48), new Color(34, 44, 59), new Color(56, 72, 94)),
        FROSTED_GLASS_LIGHT("❄️ Frosted Glass (Light)", false, GlassStyle.FROSTED, new Color(2, 132, 199), new Color(238, 244, 250), new Color(229, 238, 247), new Color(196, 214, 232)),
        LIQUID_GLASS_DARK("💎 Liquid Glass (Dark)", true, GlassStyle.LIQUID, new Color(56, 189, 248), new Color(14, 22, 36), new Color(21, 32, 52), new Color(44, 68, 102)),
        LIQUID_GLASS_LIGHT("💎 Liquid Glass (Light)", false, GlassStyle.LIQUID, new Color(14, 165, 233), new Color(245, 250, 255), new Color(233, 243, 253), new Color(184, 212, 238)),
        TRANSPARENT_FROSTED_DARK("🪟 Transparent Frosted Glass (Dark)", true, GlassStyle.TRANSPARENT_FROSTED, new Color(147, 197, 253), new Color(22, 31, 44), new Color(29, 41, 58), new Color(62, 82, 108)),
        TRANSPARENT_FROSTED_LIGHT("🪟 Transparent Frosted Glass (Light)", false, GlassStyle.TRANSPARENT_FROSTED, new Color(2, 132, 199), new Color(235, 243, 251), new Color(226, 237, 248), new Color(185, 206, 228));

        private final String displayName;
        private final boolean dark;
        private final GlassStyle glassStyle;
        private final Color accentColor;
        private final Color tableBg;
        private final Color tableAltRowBg;
        private final Color gridColor;

        ThemePreset(String displayName, boolean dark, GlassStyle glassStyle, Color accentColor, Color tableBg, Color tableAltRowBg, Color gridColor) {
            this.displayName = displayName;
            this.dark = dark;
            this.glassStyle = glassStyle;
            this.accentColor = accentColor;
            this.tableBg = tableBg;
            this.tableAltRowBg = tableAltRowBg;
            this.gridColor = gridColor;
        }

        public String getDisplayName() {
            return displayName;
        }

        public boolean isDark() {
            return dark;
        }

        public GlassStyle getGlassStyle() {
            return glassStyle;
        }

        public Color getAccentColor() {
            return accentColor;
        }

        public Color getTableBg() {
            return tableBg;
        }

        public Color getTableAltRowBg() {
            return tableAltRowBg;
        }

        public Color getGridColor() {
            return gridColor;
        }
    }

    private static boolean isDarkMode = true;
    private static Boolean lastInstalledLafDark = null;
    private static boolean lastAppliedGlassOverrides = false;
    private static ThemePreset currentPreset = ThemePreset.MIDNIGHT_BLUE;
    private static float uiScaleFactor = 1.0f;
    private static int baseFontSize = 13;
    private static float windowOpacity = 0.88f;
    private static boolean wallpaperBackdropEnabled = true;
    private static String wallpaperPath = "";

    private static final String PREF_KEY_THEME_PRESET = "theme.preset";
    private static final String PREF_KEY_UI_SCALE = "theme.uiScale";
    private static final String PREF_KEY_WINDOW_OPACITY = "theme.windowOpacity";
    private static final String PREF_KEY_WALLPAPER_ENABLED = "theme.wallpaperBackdropEnabled";
    private static final String PREF_KEY_WALLPAPER_PATH = "theme.wallpaperPath";
    private static File preferencesFile = new File(System.getProperty("user.home"), ".dbtool/ui_preferences.properties");
    private static volatile boolean preferencesLoaded = false;
    private static volatile boolean syncSaveForTesting = false;
    private static final Map<String, FontUIResource> COMPOSITE_FONT_CACHE = new ConcurrentHashMap<>();

    private static final String[] PRIMARY_FONT_KEYS = {
            "defaultFont",
            "Label.font",
            "Button.font",
            "ToggleButton.font",
            "CheckBox.font",
            "RadioButton.font",
            "ComboBox.font",
            "TextField.font",
            "PasswordField.font",
            "TextArea.font",
            "TabbedPane.font",
            "Table.font",
            "TableHeader.font",
            "Tree.font",
            "List.font",
            "Menu.font",
            "MenuItem.font",
            "CheckBoxMenuItem.font",
            "PopupMenu.font",
            "ToolTip.font",
            "TitledBorder.font"
    };

    /**
     * All UIDefaults keys customized by Glass themes. Cleared before every
     * Look-and-Feel switch so developer-level overrides never leak when
     * transitioning between Glass and standard Dark/Light themes.
     */
    private static final String[] GLASS_UI_KEYS = {
            "Panel.background",
            "RootPane.background",
            "OptionPane.background",
            "ToolBar.background",
            "MenuBar.background",
            "SplitPane.background",
            "TabbedPane.background",
            "TabbedPane.contentAreaColor",
            "TabbedPane.selectedBackground",
            "Button.background",
            "Button.hoverBackground",
            "Button.borderColor",
            "ToggleButton.background",
            "TextField.background",
            "ComboBox.background",
            "ComboBox.buttonBackground",
            "PopupMenu.background",
            "PopupMenu.borderColor",
            "PopupMenu.arc",
            "Menu.background",
            "MenuItem.background",
            "CheckBoxMenuItem.background",
            "Tree.background",
            "List.background",
            "Component.borderColor",
            "Separator.foreground",
            "TitlePane.background",
            "TitlePane.inactiveBackground",
            "ScrollBar.track"
    };

    public interface ThemeChangeListener {
        void onThemeChanged(boolean isDark);
    }

    private static final List<ThemeChangeListener> listeners = new CopyOnWriteArrayList<>();

    public static void addThemeChangeListener(ThemeChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeThemeChangeListener(ThemeChangeListener listener) {
        listeners.remove(listener);
    }

    public static boolean isDarkMode() {
        return isDarkMode;
    }

    public static ThemePreset getCurrentPreset() {
        return currentPreset;
    }

    public static GlassStyle getGlassStyle() {
        return currentPreset != null ? currentPreset.getGlassStyle() : GlassStyle.NONE;
    }

    public static boolean isGlassTheme() {
        return getGlassStyle() != GlassStyle.NONE;
    }

    public static boolean isTransparentFrostedTheme() {
        return getGlassStyle() == GlassStyle.TRANSPARENT_FROSTED;
    }

    public static float getWindowOpacity() {
        return windowOpacity;
    }

    /**
     * Returns the live window opacity applied to native frames: uses the user's configured
     * transparency when a Transparent Frosted Glass theme is active, and 1.0f (solid) otherwise.
     */
    public static float getEffectiveWindowOpacity() {
        return isTransparentFrostedTheme() ? windowOpacity : 1.0f;
    }

    public static boolean isWallpaperBackdropEnabled() {
        return wallpaperBackdropEnabled;
    }

    public static String getWallpaperPath() {
        return wallpaperPath;
    }

    public static float getUiScaleFactor() {
        return uiScaleFactor;
    }

    public static boolean isDarkTheme(Component c) {
        if (c != null && c.getBackground() != null) {
            Color bg = c.getBackground();
            double luma = (0.299 * bg.getRed() + 0.587 * bg.getGreen() + 0.114 * bg.getBlue());
            return luma < 128;
        }
        return isDarkMode;
    }

    public static boolean isDark() {
        return isDarkMode();
    }

    public static Color getAccentColor() {
        return getPrimaryActionColor();
    }

    public static Color getTextColor() {
        Color fg = UIManager.getColor("Label.foreground");
        if (fg != null) return fg;
        return isDarkMode() ? new Color(241, 245, 249) : new Color(15, 23, 42);
    }

    public static Color getBorderColor() {
        Color bc = UIManager.getColor("Component.borderColor");
        if (bc != null) return bc;
        return isDarkMode() ? new Color(51, 65, 85) : new Color(226, 232, 240);
    }

    public static Font getMonospaceFont(int style, int size) {
        return new Font(Font.MONOSPACED, style, (int) (size * getUiScaleFactor()));
    }

    public static Color getPrimaryActionColor() {
        return currentPreset != null ? currentPreset.getAccentColor()
                : (isDarkMode ? new Color(100, 181, 246) : new Color(0, 102, 180));
    }

    public static Color getSuccessColor() {
        return isDarkMode ? new Color(74, 222, 128) : new Color(22, 163, 74);
    }

    public static Color getDangerColor() {
        return isDarkMode ? new Color(248, 113, 113) : new Color(220, 38, 38);
    }

    public static Color getErrorColor() {
        return getDangerColor();
    }

    public static Color getMutedTextColor() {
        return isDarkMode ? new Color(156, 163, 175) : new Color(107, 114, 128);
    }

    public static Color getTableBackgroundColor() {
        return currentPreset != null ? currentPreset.getTableBg()
                : (isDarkMode ? new Color(18, 22, 31) : Color.WHITE);
    }

    public static Color getTableGridColor() {
        return currentPreset != null ? currentPreset.getGridColor()
                : (isDarkMode ? new Color(38, 48, 64) : new Color(203, 213, 225));
    }

    public static Color getHeaderBackgroundColor() {
        GlassStyle gs = getGlassStyle();
        if (gs == GlassStyle.FROSTED) {
            return isDarkMode ? new Color(36, 47, 64) : new Color(224, 236, 248);
        }
        if (gs == GlassStyle.TRANSPARENT_FROSTED) {
            return isDarkMode ? new Color(28, 40, 58) : new Color(221, 235, 249);
        }
        if (gs == GlassStyle.LIQUID) {
            return isDarkMode ? new Color(20, 33, 54) : new Color(224, 240, 255);
        }
        return isDarkMode ? new Color(26, 32, 44) : new Color(241, 245, 249);
    }

    public static Color getHeaderForegroundColor() {
        return isDarkMode ? new Color(230, 240, 252) : new Color(20, 34, 52);
    }

    public static Color getZebraAlternateColor() {
        return currentPreset != null ? currentPreset.getTableAltRowBg()
                : (isDarkMode ? new Color(28, 32, 42) : new Color(246, 248, 252));
    }

    public static Color getRowHoverColor() {
        GlassStyle gs = getGlassStyle();
        if (gs == GlassStyle.FROSTED || gs == GlassStyle.TRANSPARENT_FROSTED) {
            return isDarkMode ? new Color(50, 68, 92) : new Color(214, 232, 248);
        }
        if (gs == GlassStyle.LIQUID) {
            return isDarkMode ? new Color(34, 58, 92) : new Color(208, 233, 255);
        }
        return isDarkMode ? new Color(45, 58, 78) : new Color(226, 238, 255);
    }

    public static void toggleTheme(Component toggleButton) {
        if (isDarkMode) {
            setPreset(ThemePreset.SOLAR_LIGHT, toggleButton);
        } else {
            setPreset(ThemePreset.MIDNIGHT_BLUE, toggleButton);
        }
    }

    public static void setPreset(ThemePreset preset, Component toggleButton) {
        if (preset == null) return;
        currentPreset = preset;
        isDarkMode = preset.isDark();
        preferencesLoaded = true;
        savePreferencesAsync();
        applyTheme(toggleButton);
    }

    public static void setUiScaleFactor(float scaleFactor, Component toggleButton) {
        uiScaleFactor = Math.max(0.85f, Math.min(1.35f, scaleFactor));
        preferencesLoaded = true;
        savePreferencesAsync();
        applyTheme(toggleButton);
    }

    /**
     * Sets the live see-through window opacity for Transparent Frosted Glass themes (65%–100%).
     * If a value below 100% is chosen while on a solid theme, automatically switches to the
     * matching Dark/Light Transparent Frosted Glass preset for immediate visual feedback.
     */
    public static void setWindowOpacity(float opacity, Component toggleButton) {
        windowOpacity = Math.max(0.65f, Math.min(1.0f, opacity));
        preferencesLoaded = true;
        if (windowOpacity < 0.995f && !isTransparentFrostedTheme()) {
            currentPreset = isDarkMode ? ThemePreset.TRANSPARENT_FROSTED_DARK : ThemePreset.TRANSPARENT_FROSTED_LIGHT;
            isDarkMode = currentPreset.isDark();
        }
        savePreferencesAsync();
        applyTheme(toggleButton);
    }

    public static void setWallpaperBackdropEnabled(boolean enabled, Component toggleButton) {
        wallpaperBackdropEnabled = enabled;
        preferencesLoaded = true;
        savePreferencesAsync();
        applyTheme(toggleButton);
    }

    public static void setWallpaperPath(String path, Component toggleButton) {
        wallpaperPath = (path != null) ? path.trim() : "";
        preferencesLoaded = true;
        com.dbtool.ui.components.FrostedBackdropManager.invalidateCache();
        if (!wallpaperPath.isEmpty()) {
            wallpaperBackdropEnabled = true;
            if (!isTransparentFrostedTheme()) {
                currentPreset = isDarkMode ? ThemePreset.TRANSPARENT_FROSTED_DARK : ThemePreset.TRANSPARENT_FROSTED_LIGHT;
                isDarkMode = currentPreset.isDark();
            }
        }
        savePreferencesAsync();
        applyTheme(toggleButton);
    }

    public static void chooseCustomWallpaper(Component parent, Component toggleButton) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Select Frosted Glass Backdrop Wallpaper");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                "Images (*.png, *.jpg, *.jpeg, *.bmp, *.webp)", "png", "jpg", "jpeg", "bmp", "webp"));
        if (wallpaperPath != null && !wallpaperPath.isBlank()) {
            File prev = new File(wallpaperPath);
            if (prev.getParentFile() != null && prev.getParentFile().exists()) {
                chooser.setCurrentDirectory(prev.getParentFile());
            }
        }
        if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            setWallpaperPath(chooser.getSelectedFile().getAbsolutePath(), toggleButton);
        }
    }

    /**
     * Redirects UI theme preference persistence for isolated unit tests.
     * Passing {@code null} restores the default {@code ~/.dbtool/ui_preferences.properties} location.
     */
    public static synchronized void setPreferencesFileForTesting(File file) {
        preferencesFile = (file != null)
                ? file
                : new File(System.getProperty("user.home"), ".dbtool/ui_preferences.properties");
        syncSaveForTesting = (file != null);
        preferencesLoaded = false;
    }

    private static final java.util.concurrent.ExecutorService PREF_SAVER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "SchemaSync-PrefSaver");
                t.setDaemon(true);
                return t;
            });

    /**
     * Schedules asynchronous persistence of theme preferences so theme switching never blocks the EDT.
     */
    public static void savePreferencesAsync() {
        if (syncSaveForTesting) {
            savePreferences();
        } else {
            PREF_SAVER.submit(ThemeManager::savePreferences);
        }
    }

    /**
     * Persists the active theme preset, UI zoom factor, and transparent frosted glass settings to disk
     * synchronously (used on window close and in unit tests).
     */
    public static synchronized void savePreferences() {
        try {
            File target = preferencesFile;
            if (target == null) return;
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            Properties props = new Properties();
            if (target.exists()) {
                try (InputStreamReader reader = new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8)) {
                    props.load(reader);
                } catch (Exception ignored) {
                    // Overwrite corrupt properties cleanly
                }
            }
            props.setProperty(PREF_KEY_THEME_PRESET, (currentPreset != null ? currentPreset : ThemePreset.MIDNIGHT_BLUE).name());
            props.setProperty(PREF_KEY_UI_SCALE, String.valueOf(uiScaleFactor));
            props.setProperty(PREF_KEY_WINDOW_OPACITY, String.valueOf(windowOpacity));
            props.setProperty(PREF_KEY_WALLPAPER_ENABLED, String.valueOf(wallpaperBackdropEnabled));
            props.setProperty(PREF_KEY_WALLPAPER_PATH, wallpaperPath != null ? wallpaperPath : "");
            try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(target), StandardCharsets.UTF_8)) {
                props.store(writer, "SchemaSync UI Appearance Preferences");
            }
        } catch (Exception ex) {
            System.err.println("Warning: Failed to save theme preferences: " + ex.getMessage());
        }
    }

    /**
     * Loads persisted theme preset, UI zoom factor, and transparent frosted glass settings on first initialization.
     */
    public static synchronized void loadPreferencesIfNeeded() {
        if (preferencesLoaded) return;
        preferencesLoaded = true;
        File target = preferencesFile;
        if (target == null || !target.exists() || target.length() == 0) return;

        Properties props = new Properties();
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(target), StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (Exception ex) {
            System.err.println("Warning: Failed to load theme preferences: " + ex.getMessage());
            return;
        }

        String presetName = props.getProperty(PREF_KEY_THEME_PRESET);
        if (presetName != null && !presetName.isBlank()) {
            try {
                ThemePreset loaded = ThemePreset.valueOf(presetName.trim());
                currentPreset = loaded;
                isDarkMode = loaded.isDark();
            } catch (IllegalArgumentException ignored) {
                // Keep default preset if an obsolete preset name was saved
            }
        }

        String scaleStr = props.getProperty(PREF_KEY_UI_SCALE);
        if (scaleStr != null && !scaleStr.isBlank()) {
            try {
                float loadedScale = Float.parseFloat(scaleStr.trim());
                if (!Float.isNaN(loadedScale) && !Float.isInfinite(loadedScale)) {
                    uiScaleFactor = Math.max(0.85f, Math.min(1.35f, loadedScale));
                }
            } catch (NumberFormatException ignored) {
                // Keep default scale
            }
        }

        String opacityStr = props.getProperty(PREF_KEY_WINDOW_OPACITY);
        if (opacityStr != null && !opacityStr.isBlank()) {
            try {
                float loadedOpacity = Float.parseFloat(opacityStr.trim());
                if (!Float.isNaN(loadedOpacity) && !Float.isInfinite(loadedOpacity)) {
                    windowOpacity = Math.max(0.65f, Math.min(1.0f, loadedOpacity));
                }
            } catch (NumberFormatException ignored) {}
        }

        String wallEnabledStr = props.getProperty(PREF_KEY_WALLPAPER_ENABLED);
        if (wallEnabledStr != null && !wallEnabledStr.isBlank()) {
            wallpaperBackdropEnabled = Boolean.parseBoolean(wallEnabledStr.trim());
        }

        String wallPathStr = props.getProperty(PREF_KEY_WALLPAPER_PATH);
        if (wallPathStr != null) {
            wallpaperPath = wallPathStr.trim();
            com.dbtool.ui.components.FrostedBackdropManager.invalidateCache();
        }
    }

    public static void showThemePopupMenu(Component invoker, Component toggleButton) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem header = new JMenuItem("🎨 Appearance & Accent Theme");
        header.setEnabled(false);
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        menu.add(header);
        menu.addSeparator();

        for (ThemePreset preset : ThemePreset.values()) {
            if (preset.getGlassStyle() == GlassStyle.NONE) {
                JCheckBoxMenuItem item = new JCheckBoxMenuItem(preset.getDisplayName(), preset == currentPreset);
                item.addActionListener(e -> SwingUtilities.invokeLater(() -> setPreset(preset, toggleButton)));
                menu.add(item);
            }
        }

        menu.addSeparator();
        JMenuItem glassHeader = new JMenuItem("✨ Glass & Frosted Effects");
        glassHeader.setEnabled(false);
        glassHeader.setFont(glassHeader.getFont().deriveFont(Font.BOLD));
        menu.add(glassHeader);

        for (ThemePreset preset : ThemePreset.values()) {
            if (preset.getGlassStyle() != GlassStyle.NONE) {
                JCheckBoxMenuItem item = new JCheckBoxMenuItem(preset.getDisplayName(), preset == currentPreset);
                item.addActionListener(e -> SwingUtilities.invokeLater(() -> setPreset(preset, toggleButton)));
                menu.add(item);
            }
        }

        menu.addSeparator();
        JMenu transparencyMenu = new JMenu("🪟 Transparency & Glass Backdrop");
        JMenu opacityMenu = new JMenu("See-Through Window Opacity (" + Math.round(windowOpacity * 100) + "%)");
        float[] opacities = {0.75f, 0.82f, 0.88f, 0.94f, 1.0f};
        String[] opacityLabels = {
                "75% (Ultra See-Through)",
                "82% (Strong See-Through)",
                "88% (Balanced Glass — Default)",
                "94% (Subtle See-Through)",
                "100% (Solid / Opaque)"
        };
        for (int i = 0; i < opacities.length; i++) {
            final float op = opacities[i];
            boolean active = Math.abs(windowOpacity - op) < 0.025f;
            JCheckBoxMenuItem opItem = new JCheckBoxMenuItem(opacityLabels[i], active);
            opItem.addActionListener(e -> SwingUtilities.invokeLater(() -> setWindowOpacity(op, toggleButton)));
            opacityMenu.add(opItem);
        }
        transparencyMenu.add(opacityMenu);
        transparencyMenu.addSeparator();

        JCheckBoxMenuItem backdropToggle = new JCheckBoxMenuItem("🌌 Frosted Wallpaper Blur Backdrop", wallpaperBackdropEnabled);
        backdropToggle.addActionListener(e -> SwingUtilities.invokeLater(() -> setWallpaperBackdropEnabled(backdropToggle.isSelected(), toggleButton)));
        transparencyMenu.add(backdropToggle);

        JMenuItem pickWallpaperItem = new JMenuItem("🖼️ Choose Custom Backdrop Image...");
        pickWallpaperItem.addActionListener(e -> chooseCustomWallpaper(invoker, toggleButton));
        transparencyMenu.add(pickWallpaperItem);

        JMenuItem autoWallpaperItem = new JMenuItem("🖥️ Use Desktop Wallpaper / Scenic (Auto)");
        autoWallpaperItem.setEnabled(wallpaperPath != null && !wallpaperPath.isBlank());
        autoWallpaperItem.addActionListener(e -> SwingUtilities.invokeLater(() -> setWallpaperPath("", toggleButton)));
        transparencyMenu.add(autoWallpaperItem);

        menu.add(transparencyMenu);

        menu.addSeparator();
        JMenuItem scaleHeader = new JMenuItem("🔍 Interface Zoom / Font Scale");
        scaleHeader.setEnabled(false);
        scaleHeader.setFont(scaleHeader.getFont().deriveFont(Font.BOLD));
        menu.add(scaleHeader);

        float[] scales = {0.9f, 1.0f, 1.1f, 1.25f};
        String[] labels = {"90% (Compact)", "100% (Default)", "110% (Comfortable)", "125% (Large HD)"};
        for (int i = 0; i < scales.length; i++) {
            final float sc = scales[i];
            boolean active = Math.abs(uiScaleFactor - sc) < 0.03f;
            JCheckBoxMenuItem scaleItem = new JCheckBoxMenuItem(labels[i], active);
            scaleItem.addActionListener(e -> SwingUtilities.invokeLater(() -> setUiScaleFactor(sc, toggleButton)));
            menu.add(scaleItem);
        }

        menu.show(invoker, 0, invoker.getHeight());
    }

    public static void init(Component toggleButton) {
        loadPreferencesIfNeeded();
        applyTheme(toggleButton);
    }

    private static void clearGlassUiDefaults() {
        for (String key : GLASS_UI_KEYS) {
            UIManager.put(key, null);
        }
    }

    private static void applyTheme(Component toggleButton) {
        try {
            boolean polarityChanged = (lastInstalledLafDark == null || lastInstalledLafDark != isDarkMode);
            boolean needGlassReset = lastAppliedGlassOverrides && (polarityChanged || getGlassStyle() == GlassStyle.NONE);

            // Reset any prior Glass developer-default overrides before installing/updating LAF
            if (needGlassReset || polarityChanged) {
                clearGlassUiDefaults();
            }

            if (polarityChanged || needGlassReset) {
                // Reinstall FlatLaf base defaults only when Dark<->Light flips or leaving a Glass theme
                // (avoids expensive full-LAF UIDefaults reconstruction on Dark->Dark or Light->Light switches).
                if (isDarkMode) {
                    UIManager.setLookAndFeel(new FlatMacDarkLaf());
                } else {
                    UIManager.setLookAndFeel(new FlatMacLightLaf());
                }
                lastInstalledLafDark = isDarkMode;
            }

            if (isDarkMode) {
                UIManager.put("ScrollBar.thumb", new ColorUIResource(new Color(95, 105, 125)));
                UIManager.put("ScrollBar.hoverThumb", new ColorUIResource(new Color(140, 155, 180)));
                UIManager.put("ScrollBar.pressedThumb", new ColorUIResource(currentPreset.getAccentColor()));
                UIManager.put("ScrollBar.track", new ColorUIResource(new Color(22, 25, 32)));
                if (toggleButton instanceof AbstractButton ab) ab.setText("🎨 Theme ▾");
            } else {
                UIManager.put("ScrollBar.thumb", new ColorUIResource(new Color(165, 175, 190)));
                UIManager.put("ScrollBar.hoverThumb", new ColorUIResource(new Color(115, 125, 145)));
                UIManager.put("ScrollBar.pressedThumb", new ColorUIResource(currentPreset.getAccentColor()));
                UIManager.put("ScrollBar.track", new ColorUIResource(new Color(245, 247, 250)));
                if (toggleButton instanceof AbstractButton ab) ab.setText("🎨 Theme ▾");
            }
            lastAppliedGlassOverrides = (getGlassStyle() != GlassStyle.NONE);

            // Sleek modern borderless pill scrollbars (8px, no clunky arrow buttons)
            UIManager.put("ScrollBar.width", 9);
            UIManager.put("ScrollBar.showButtons", false);
            UIManager.put("ScrollBar.thumbArc", 999);
            UIManager.put("ScrollBar.trackArc", 999);
            UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));

            // Sleek thin split-pane dividers (6px with subtle grip)
            UIManager.put("SplitPane.dividerSize", 6);
            UIManager.put("SplitPane.centerOneTouchButtons", true);
            UIManager.put("SplitPane.oneTouchButtonSize", 14);
            UIManager.put("SplitPane.oneTouchButtonOffset", 4);
            UIManager.put("SplitPaneDivider.style", "grip");

            // Modern rounded corners for buttons, inputs, and tabs (softer geometry for Glass themes)
            GlassStyle gs = getGlassStyle();
            int arc = (gs != GlassStyle.NONE) ? 12 : 8;
            UIManager.put("Button.arc", arc);
            UIManager.put("Button.margin", new Insets(4, 12, 4, 12));
            UIManager.put("Component.arc", arc);
            UIManager.put("TextComponent.arc", arc);
            UIManager.put("TextComponent.margin", new Insets(3, 8, 3, 8));
            UIManager.put("CheckBox.arc", 5);

            // Glassmorphism surface palette overrides when Frosted Glass, Transparent Frosted Glass, or Liquid Glass is active
            if (gs == GlassStyle.FROSTED) {
                ColorUIResource panelBg = new ColorUIResource(isDarkMode ? new Color(30, 40, 55) : new Color(233, 241, 249));
                ColorUIResource controlBg = new ColorUIResource(isDarkMode ? new Color(41, 55, 75) : new Color(246, 250, 255));
                ColorUIResource controlHover = new ColorUIResource(isDarkMode ? new Color(54, 72, 98) : new Color(255, 255, 255));
                ColorUIResource borderCol = new ColorUIResource(isDarkMode ? new Color(84, 108, 138) : new Color(180, 202, 224));
                ColorUIResource popupBg = new ColorUIResource(isDarkMode ? new Color(34, 46, 64) : new Color(244, 249, 254));
                applyGlassUiDefaults(panelBg, controlBg, controlHover, borderCol, popupBg,
                        isDarkMode ? new Color(46, 66, 94) : new Color(214, 232, 248));
            } else if (gs == GlassStyle.TRANSPARENT_FROSTED) {
                ColorUIResource panelBg = new ColorUIResource(isDarkMode ? new Color(22, 31, 45) : new Color(232, 241, 250));
                ColorUIResource controlBg = new ColorUIResource(isDarkMode ? new Color(35, 49, 70) : new Color(247, 251, 255));
                ColorUIResource controlHover = new ColorUIResource(isDarkMode ? new Color(48, 67, 94) : new Color(255, 255, 255));
                ColorUIResource borderCol = new ColorUIResource(isDarkMode ? new Color(110, 140, 176) : new Color(168, 196, 224));
                ColorUIResource popupBg = new ColorUIResource(isDarkMode ? new Color(26, 38, 56) : new Color(244, 249, 255));
                applyGlassUiDefaults(panelBg, controlBg, controlHover, borderCol, popupBg,
                        isDarkMode ? new Color(44, 68, 100) : new Color(210, 231, 250));
            } else if (gs == GlassStyle.LIQUID) {
                ColorUIResource panelBg = new ColorUIResource(isDarkMode ? new Color(16, 26, 44) : new Color(235, 245, 255));
                ColorUIResource controlBg = new ColorUIResource(isDarkMode ? new Color(26, 42, 68) : new Color(250, 253, 255));
                ColorUIResource controlHover = new ColorUIResource(isDarkMode ? new Color(38, 62, 98) : new Color(255, 255, 255));
                ColorUIResource borderCol = new ColorUIResource(isDarkMode ? new Color(72, 114, 162) : new Color(156, 198, 238));
                ColorUIResource popupBg = new ColorUIResource(isDarkMode ? new Color(20, 34, 56) : new Color(246, 251, 255));
                applyGlassUiDefaults(panelBg, controlBg, controlHover, borderCol, popupBg,
                        isDarkMode ? new Color(30, 58, 96) : new Color(206, 232, 255));
            }

            // TabbedPane modern polish (VS Code / DataGrip styling)
            UIManager.put("TabbedPane.tabArc", gs != GlassStyle.NONE ? 10 : 6);
            UIManager.put("TabbedPane.cardTabArc", gs != GlassStyle.NONE ? 10 : 6);
            UIManager.put("TabbedPane.tabHeight", Math.round(35 * uiScaleFactor));
            UIManager.put("TabbedPane.tabInsets", new Insets(6, 12, 6, 12));
            UIManager.put("TabbedPane.showTabSeparators", true);
            UIManager.put("TabbedPane.hasFullBorder", false);
            UIManager.put("TabbedPane.underlineColor", new ColorUIResource(currentPreset.getAccentColor()));
            UIManager.put("TabbedPane.underlineHeight", gs != GlassStyle.NONE ? 3 : 2);
            UIManager.put("TabbedPane.hoverColor", new ColorUIResource(isDarkMode ? new Color(255, 255, 255, gs != GlassStyle.NONE ? 22 : 12) : new Color(14, 165, 233, gs != GlassStyle.NONE ? 22 : 14)));
            if (gs == GlassStyle.NONE) {
                UIManager.put("TabbedPane.selectedBackground", new ColorUIResource(isDarkMode ? new Color(34, 43, 62) : new Color(224, 238, 255)));
            }
            UIManager.put("Component.focusColor", new ColorUIResource(currentPreset.getAccentColor()));

            // Unified Windows 10/11 title pane
            UIManager.put("TitlePane.unifiedBackground", true);
            UIManager.put("MenuItem.selectionBackground", new ColorUIResource(currentPreset.getAccentColor()));
            UIManager.put("MenuItem.selectionForeground", new ColorUIResource(Color.WHITE));

            // TablePlus-style table polish (MUST use ColorUIResource so Swing updates existing JTables on theme switch!)
            ColorUIResource tableBg = new ColorUIResource(currentPreset.getTableBg());
            ColorUIResource tableFg = new ColorUIResource(isDarkMode ? new Color(241, 245, 249) : new Color(15, 23, 42));
            ColorUIResource tableAltBg = new ColorUIResource(currentPreset.getTableAltRowBg());
            ColorUIResource gridCol = new ColorUIResource(currentPreset.getGridColor());
            ColorUIResource selBg = new ColorUIResource(isDarkMode ? new Color(30, 74, 130) : new Color(191, 219, 254));
            ColorUIResource selFg = new ColorUIResource(isDarkMode ? Color.WHITE : new Color(15, 23, 42));
            ColorUIResource headerBg = new ColorUIResource(getHeaderBackgroundColor());
            ColorUIResource headerFg = new ColorUIResource(getHeaderForegroundColor());

            UIManager.put("Table.showHorizontalLines", true);
            UIManager.put("Table.showVerticalLines", true);
            UIManager.put("Table.rowHeight", Math.round(26 * uiScaleFactor));
            UIManager.put("Table.cellMargins", new Insets(3, 8, 3, 8));
            UIManager.put("Table.gridColor", gridCol);
            UIManager.put("Table.background", tableBg);
            UIManager.put("Table.foreground", tableFg);
            UIManager.put("Table.alternateRowColor", tableAltBg);
            UIManager.put("Table.selectionBackground", selBg);
            UIManager.put("Table.selectionForeground", selFg);
            UIManager.put("TableHeader.height", Math.round(30 * uiScaleFactor));
            UIManager.put("TableHeader.background", headerBg);
            UIManager.put("TableHeader.foreground", headerFg);
            UIManager.put("TableHeader.bottomSeparatorColor", new ColorUIResource(currentPreset.getAccentColor()));
            UIManager.put("Viewport.background", tableBg);
            UIManager.put("ScrollPane.background", tableBg);

            // Apply UI Font Scale if needed
            applyFontScaling();

            // Ensure smooth dropdown & popup behavior on Ubuntu/Linux (X11/Wayland)
            JPopupMenu.setDefaultLightWeightPopupEnabled(true);
            UIManager.put("ComboBox.maximumRowCount", 14);
            UIManager.put("PopupMenu.consumeEventOnClose", false);
            UIManager.put("ComboBox.showPopupOnNavigation", false);

            // Pre-warm blurred backdrop off-EDT if switching to Transparent Frosted Glass
            if (isTransparentFrostedTheme() && isWallpaperBackdropEnabled()) {
                com.dbtool.ui.components.FrostedBackdropManager.preloadAsync(isDarkMode, ThemeManager::repaintAllVisibleWindows);
            }

            // FlatLaf.updateUI() already updates every Swing window's UI tree once (avoid double updateComponentTreeUI!)
            com.dbtool.ui.components.UiIconFactory.clearCache();
            FlatLaf.updateUI();

            boolean anyNativeStyleChanged = false;
            for (Window window : Window.getWindows()) {
                if (!window.isDisplayable()) continue;
                syncComponentTreeThemeColors(window);
                if (WindowsDwmBackdrop.applyToWindow(window, getGlassStyle(), isDarkMode, getEffectiveWindowOpacity())) {
                    anyNativeStyleChanged = true;
                }
            }

            // Notify theme listeners AFTER Swing's component tree UI refresh so custom panels
            // (DashboardPanel, SplineAreaChartPanel, StatusBar, etc.) apply their final theme state cleanly.
            for (ThemeChangeListener l : listeners) {
                try {
                    l.onThemeChanged(isDarkMode);
                } catch (Exception ex) {
                    ex.printStackTrace();
                }
            }

            // Let Swing coalesce the repaint on the EDT instead of blocking synchronously with paintDirtyRegions()
            for (Window window : Window.getWindows()) {
                if (window.isDisplayable() && window.isVisible()) {
                    window.repaint();
                }
            }
            if (anyNativeStyleChanged) {
                SwingUtilities.invokeLater(ThemeManager::repaintAllVisibleWindows);
            }
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    /**
     * Schedules a clean full-window repaint across all visible windows (used after minimize/restore
     * or WS_EX_LAYERED native style transitions).
     */
    public static void repaintAllVisibleWindows() {
        for (Window window : Window.getWindows()) {
            if (!window.isDisplayable() || !window.isVisible()) continue;
            if (window instanceof RootPaneContainer rpc && rpc.getRootPane() != null) {
                JRootPane rp = rpc.getRootPane();
                RepaintManager.currentManager(rp).markCompletelyDirty(rp);
                rp.repaint();
            }
            window.repaint();
        }
    }

    private static void applyGlassUiDefaults(ColorUIResource panelBg,
                                             ColorUIResource controlBg,
                                             ColorUIResource controlHover,
                                             ColorUIResource borderCol,
                                             ColorUIResource popupBg,
                                             Color selectedTabBg) {
        UIManager.put("Panel.background", panelBg);
        UIManager.put("RootPane.background", panelBg);
        UIManager.put("OptionPane.background", panelBg);
        UIManager.put("ToolBar.background", panelBg);
        UIManager.put("MenuBar.background", panelBg);
        UIManager.put("SplitPane.background", panelBg);
        UIManager.put("TabbedPane.background", panelBg);
        UIManager.put("TabbedPane.contentAreaColor", borderCol);
        UIManager.put("TabbedPane.selectedBackground", new ColorUIResource(selectedTabBg));
        UIManager.put("Button.background", controlBg);
        UIManager.put("Button.hoverBackground", controlHover);
        UIManager.put("Button.borderColor", borderCol);
        UIManager.put("ToggleButton.background", controlBg);
        UIManager.put("TextField.background", controlBg);
        UIManager.put("ComboBox.background", controlBg);
        UIManager.put("ComboBox.buttonBackground", controlBg);
        UIManager.put("PopupMenu.background", popupBg);
        UIManager.put("PopupMenu.borderColor", borderCol);
        UIManager.put("PopupMenu.arc", 12);
        UIManager.put("Menu.background", popupBg);
        UIManager.put("MenuItem.background", popupBg);
        UIManager.put("CheckBoxMenuItem.background", popupBg);
        UIManager.put("Tree.background", new ColorUIResource(currentPreset.getTableBg()));
        UIManager.put("List.background", new ColorUIResource(currentPreset.getTableBg()));
        UIManager.put("Component.borderColor", borderCol);
        UIManager.put("Separator.foreground", borderCol);
        UIManager.put("TitlePane.background", panelBg);
        UIManager.put("TitlePane.inactiveBackground", panelBg);
        UIManager.put("ScrollBar.track", panelBg);
    }

    /**
     * Recursively synchronizes JTable, JTableHeader, and JViewport theme colors across
     * live component hierarchies when switching between Dark and Light modes.
     */
    public static void syncComponentTreeThemeColors(Component c) {
        if (c == null) return;
        if (c instanceof JTable) {
            JTable table = (JTable) c;
            table.setBackground(new ColorUIResource(getTableBackgroundColor()));
            table.setForeground(new ColorUIResource(isDarkMode ? new Color(241, 245, 249) : new Color(15, 23, 42)));
            table.setShowGrid(true);
            table.setShowHorizontalLines(true);
            table.setShowVerticalLines(true);
            table.setIntercellSpacing(new Dimension(1, 1));
            table.setGridColor(new ColorUIResource(getTableGridColor()));
            table.setSelectionBackground(new ColorUIResource(isDarkMode ? new Color(30, 74, 130) : new Color(191, 219, 254)));
            table.setSelectionForeground(new ColorUIResource(isDarkMode ? Color.WHITE : new Color(15, 23, 42)));
            table.setRowHeight(Math.max(24, Math.round(26 * uiScaleFactor)));
            JTableHeader header = table.getTableHeader();
            if (header != null) {
                header.setBackground(new ColorUIResource(getHeaderBackgroundColor()));
                header.setForeground(new ColorUIResource(getHeaderForegroundColor()));
                header.repaint();
            }
            table.repaint();
        } else if (c instanceof JScrollPane) {
            JScrollPane sp = (JScrollPane) c;
            sp.setBackground(new ColorUIResource(getTableBackgroundColor()));
            if (sp.getViewport() != null) {
                sp.getViewport().setBackground(new ColorUIResource(getTableBackgroundColor()));
            }
            if (sp.getRowHeader() != null) {
                sp.getRowHeader().setBackground(new ColorUIResource(getHeaderBackgroundColor()));
                if (sp.getRowHeader().getView() != null) {
                    sp.getRowHeader().getView().setBackground(new ColorUIResource(getHeaderBackgroundColor()));
                    sp.getRowHeader().getView().repaint();
                }
            }
        } else if (c instanceof JViewport) {
            JViewport vp = (JViewport) c;
            Component view = vp.getView();
            if (view instanceof JTable) {
                vp.setBackground(new ColorUIResource(getTableBackgroundColor()));
            }
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) {
                syncComponentTreeThemeColors(child);
            }
        }
    }

    /**
     * Returns a cached composite UI font that preserves OS emoji and symbol fallback chains
     * (Segoe UI Emoji / Segoe UI Symbol / Apple Color Emoji / Noto Emoji) without querying
     * OS font tables repeatedly during theme switches.
     */
    public static Font getUiFont(int style, int size) {
        int scaled = Math.max(10, Math.round(size * uiScaleFactor));
        Font base = UIManager.getFont("defaultFont");
        String family = base != null ? base.getFamily() : "Segoe UI";
        return getCachedCompositeFont(family, style, scaled);
    }

    private static FontUIResource getCachedCompositeFont(String family, int style, int size) {
        String key = family + "|" + style + "|" + size;
        return COMPOSITE_FONT_CACHE.computeIfAbsent(key,
                k -> new FontUIResource(FontUtils.getCompositeFont(family, style, size)));
    }

    public static Font getUiFont(int style, float size) {
        return getUiFont(style, Math.round(size));
    }

    public static JSeparator createToolbarSeparator() {
        JSeparator sep = new JSeparator(JSeparator.VERTICAL);
        sep.setPreferredSize(new Dimension(1, 18));
        sep.setMaximumSize(new Dimension(1, 22));
        sep.setForeground(new Color(100, 116, 139, 90));
        return sep;
    }

    private static void applyFontScaling() {
        int scaledSize = Math.max(11, Math.round(baseFontSize * uiScaleFactor));
        Font defaultFont = UIManager.getFont("defaultFont");
        String baseFamily = defaultFont != null ? defaultFont.getFamily() : "Segoe UI";
        FontUIResource plainFont = getCachedCompositeFont(baseFamily, Font.PLAIN, scaledSize);
        UIManager.put("defaultFont", plainFont);

        // Update only core Swing component font keys using the cached composite font
        // instead of iterating all ~1,400 lazy UIDefaults entries on every theme switch.
        for (String key : PRIMARY_FONT_KEYS) {
            if ("defaultFont".equals(key)) continue;
            UIManager.put(key, plainFont);
        }
    }
}
