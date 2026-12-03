package com.dbtool.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class ThemeManagerTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void isolatePreferences() {
        ThemeManager.setPreferencesFileForTesting(tempDir.resolve("ui_preferences.properties").toFile());
    }

    @AfterEach
    void restoreDefaultPreferencesFile() {
        ThemeManager.setPreferencesFileForTesting(null);
    }

    @Test
    void testThemePresetsAndAccentColors() {
        JButton dummyBtn = new JButton();

        ThemeManager.setPreset(ThemeManager.ThemePreset.EMERALD_DARK, dummyBtn);
        assertTrue(ThemeManager.isDarkMode());
        assertEquals(ThemeManager.ThemePreset.EMERALD_DARK, ThemeManager.getCurrentPreset());
        assertEquals(ThemeManager.ThemePreset.EMERALD_DARK.getAccentColor(), ThemeManager.getPrimaryActionColor());
        assertNotNull(ThemeManager.getZebraAlternateColor());
        assertNotNull(ThemeManager.getRowHoverColor());

        ThemeManager.setPreset(ThemeManager.ThemePreset.SOLAR_LIGHT, dummyBtn);
        assertFalse(ThemeManager.isDarkMode());
        assertEquals(ThemeManager.ThemePreset.SOLAR_LIGHT, ThemeManager.getCurrentPreset());

        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);
        assertTrue(ThemeManager.isDarkMode());
    }

    @Test
    void testUiScalingClamping() {
        JButton dummyBtn = new JButton();

        ThemeManager.setUiScaleFactor(1.1f, dummyBtn);
        assertEquals(1.1f, ThemeManager.getUiScaleFactor(), 0.01f);

        ThemeManager.setUiScaleFactor(2.0f, dummyBtn);
        assertEquals(1.35f, ThemeManager.getUiScaleFactor(), 0.01f);

        ThemeManager.setUiScaleFactor(0.5f, dummyBtn);
        assertEquals(0.85f, ThemeManager.getUiScaleFactor(), 0.01f);

        // Reset to 100%
        ThemeManager.setUiScaleFactor(1.0f, dummyBtn);
        assertEquals(1.0f, ThemeManager.getUiScaleFactor(), 0.01f);
    }

    @Test
    void testCompositeFontPreservesEmojiAndSymbolFallbacks() {
        JButton dummyBtn = new JButton("▶ Run Query 🔍 🏠 📐 🎨 ▾ ☰");
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);

        java.awt.Font buttonFont = UIManager.getFont("Button.font");
        assertNotNull(buttonFont);
        assertTrue(buttonFont.canDisplay('▶'), "Button.font must render play symbol ▶");
        assertTrue(buttonFont.canDisplay('▾'), "Button.font must render dropdown symbol ▾");
        assertTrue(buttonFont.canDisplay('☰'), "Button.font must render menu symbol ☰");
        assertTrue(buttonFont.canDisplay(0x1F50D), "Button.font must render magnifier emoji 🔍");
        assertTrue(buttonFont.canDisplay(0x1F3E0), "Button.font must render home emoji 🏠");

        java.awt.Font customUiFont = ThemeManager.getUiFont(java.awt.Font.BOLD, 12);
        assertNotNull(customUiFont);
        assertTrue(customUiFont.canDisplay('▶'), "ThemeManager.getUiFont must render play symbol ▶");
        assertTrue(customUiFont.canDisplay(0x1F50D), "ThemeManager.getUiFont must render magnifier emoji 🔍");
    }

    @Test
    void testTableGridSwitchesToLightBackgroundInSolarLightMode() {
        JButton dummyBtn = new JButton();
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);

        JTable table = new JTable(new Object[][]{{"Row1"}, {"Row2"}}, new String[]{"Col1"});
        com.dbtool.ui.components.SmartTableCellRenderer.install(table, c -> false, c -> false);
        JScrollPane scrollPane = new JScrollPane(table);
        TableRowUtilities.addRowNumbers(table, scrollPane);

        // Initially dark in Midnight Blue
        assertTrue(table.getBackground().getRed() < 50, "Table background should start dark in Midnight Blue");

        // Switch to Solar Daylight (Light Mode)
        ThemeManager.setPreset(ThemeManager.ThemePreset.SOLAR_LIGHT, dummyBtn);
        ThemeManager.syncComponentTreeThemeColors(scrollPane);

        assertEquals(255, table.getBackground().getRed(), "Table background must become white (255,255,255) in Light Mode");
        assertEquals(255, scrollPane.getViewport().getBackground().getRed(), "Viewport background must become white in Light Mode");

        java.awt.Component cell0 = table.getDefaultRenderer(Object.class)
                .getTableCellRendererComponent(table, "Row1", false, false, 0, 0);
        assertEquals(255, cell0.getBackground().getRed(), "Even row cell background must be white in Light Mode");

        java.awt.Component cell1 = table.getDefaultRenderer(Object.class)
                .getTableCellRendererComponent(table, "Row2", false, false, 1, 0);
        assertTrue(cell1.getBackground().getRed() >= 240, "Odd zebra row cell background must be light in Light Mode");

        // Restore default Midnight Blue
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);
    }

    @Test
    void testFrostedAndLiquidGlassThemesDarkAndLight() {
        JButton dummyBtn = new JButton();

        ThemeManager.ThemePreset[] glassPresets = {
                ThemeManager.ThemePreset.FROSTED_GLASS_DARK,
                ThemeManager.ThemePreset.FROSTED_GLASS_LIGHT,
                ThemeManager.ThemePreset.LIQUID_GLASS_DARK,
                ThemeManager.ThemePreset.LIQUID_GLASS_LIGHT
        };

        for (ThemeManager.ThemePreset preset : glassPresets) {
            ThemeManager.setPreset(preset, dummyBtn);
            assertEquals(preset, ThemeManager.getCurrentPreset());
            assertEquals(preset.isDark(), ThemeManager.isDarkMode());
            assertTrue(ThemeManager.isGlassTheme(), preset.name() + " must activate glass mode");
            assertEquals(preset.getGlassStyle(), ThemeManager.getGlassStyle());
            assertEquals(12, UIManager.getInt("Button.arc"), "Glass themes must use softer 12px rounded geometry");

            // Exercise GlassSurfacePainter across header, pill, card, and status bar without errors
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(320, 48, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g2 = img.createGraphics();
            try {
                com.dbtool.ui.components.GlassSurfacePainter.paintHeaderBar(g2, 320, 48);
                com.dbtool.ui.components.GlassSurfacePainter.paintGlassPill(g2, 160, 28, 16f, true, false);
                com.dbtool.ui.components.GlassSurfacePainter.paintGlassPill(g2, 160, 28, 16f, false, true);
                com.dbtool.ui.components.GlassSurfacePainter.paintGlassCard(g2, 2, 2, 140, 40, 12);
                com.dbtool.ui.components.GlassSurfacePainter.paintStatusBar(g2, 320, 28);
            } finally {
                g2.dispose();
            }
        }

        // Switching back to a standard theme disables glass mode cleanly
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);
        assertFalse(ThemeManager.isGlassTheme());
        assertEquals(ThemeManager.GlassStyle.NONE, ThemeManager.getGlassStyle());
        assertEquals(8, UIManager.getInt("Button.arc"));
    }

    private static double luminance(Color c) {
        return 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
    }

    @Test
    void testSwitchingBetweenLightGlassAndStandardDarkOrLightClearsAllStaleUiOverrides() {
        JButton dummyBtn = new JButton();

        // 1. Activate Light Glass, then switch to standard Dark (Midnight Blue)
        ThemeManager.setPreset(ThemeManager.ThemePreset.FROSTED_GLASS_LIGHT, dummyBtn);
        assertFalse(ThemeManager.isDarkMode());

        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);
        assertTrue(ThemeManager.isDarkMode());

        String[] keysToVerify = {
                "Panel.background",
                "Button.background",
                "Tree.background",
                "TabbedPane.background",
                "TextField.background",
                "TitlePane.background"
        };
        for (String key : keysToVerify) {
            Color c = UIManager.getColor(key);
            assertNotNull(c, key + " must resolve to a valid dark color");
            assertTrue(luminance(c) < 110,
                    key + " leaked light color (" + c + ") after switching from Light Glass to Dark!");
        }

        // 2. Activate Dark Glass, then switch to standard Light (Solar Daylight)
        ThemeManager.setPreset(ThemeManager.ThemePreset.LIQUID_GLASS_DARK, dummyBtn);
        assertTrue(ThemeManager.isDarkMode());

        ThemeManager.setPreset(ThemeManager.ThemePreset.SOLAR_LIGHT, dummyBtn);
        assertFalse(ThemeManager.isDarkMode());

        for (String key : keysToVerify) {
            Color c = UIManager.getColor(key);
            assertNotNull(c, key + " must resolve to a valid light color");
            assertTrue(luminance(c) > 180,
                    key + " leaked dark color (" + c + ") after switching from Dark Glass to Light!");
        }

        // Restore Midnight Blue
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, dummyBtn);
    }

    @Test
    void testThemePresetAndScalePersistAcrossAppRestart() {
        File prefFile = tempDir.resolve("persisted_ui.properties").toFile();
        ThemeManager.setPreferencesFileForTesting(prefFile);

        // User picks Liquid Glass (Light) and 110% zoom, then closes the app
        ThemeManager.setPreset(ThemeManager.ThemePreset.LIQUID_GLASS_LIGHT, null);
        ThemeManager.setUiScaleFactor(1.1f, null);
        assertTrue(prefFile.exists() && prefFile.length() > 0, "Theme preferences file must be written immediately");

        // Simulate a fresh JVM launch where in-memory defaults start at Midnight Blue / 100%
        ThemeManager.setPreferencesFileForTesting(tempDir.resolve("throwaway.properties").toFile());
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
        ThemeManager.setUiScaleFactor(1.0f, null);
        assertEquals(ThemeManager.ThemePreset.MIDNIGHT_BLUE, ThemeManager.getCurrentPreset());

        // Point back to saved file and run startup ThemeManager.init(null)
        ThemeManager.setPreferencesFileForTesting(prefFile);
        ThemeManager.init(null);

        assertEquals(ThemeManager.ThemePreset.LIQUID_GLASS_LIGHT, ThemeManager.getCurrentPreset(),
                "Most recently selected theme must be automatically restored on app reopen");
        assertFalse(ThemeManager.isDarkMode());
        assertEquals(ThemeManager.GlassStyle.LIQUID, ThemeManager.getGlassStyle());
        assertEquals(1.1f, ThemeManager.getUiScaleFactor(), 0.01f,
                "Saved UI zoom scale must also be restored on app reopen");
    }

    private static void layoutRecursively(Container container) {
        container.doLayout();
        for (Component child : container.getComponents()) {
            if (child instanceof Container c) {
                layoutRecursively(c);
            }
        }
    }

    @Test
    void testDashboardPanelAdaptsToEveryLightAndDarkTheme() {
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
        com.dbtool.panels.DashboardPanel dashboard = new com.dbtool.panels.DashboardPanel(
                null, null, null, null, null, null, null, null, null, null
        );
        dashboard.setSize(1200, 900);
        layoutRecursively(dashboard);

        ThemeManager.ThemePreset[] lightPresets = {
                ThemeManager.ThemePreset.SOLAR_LIGHT,
                ThemeManager.ThemePreset.FROSTED_GLASS_LIGHT,
                ThemeManager.ThemePreset.LIQUID_GLASS_LIGHT,
                ThemeManager.ThemePreset.TRANSPARENT_FROSTED_LIGHT
        };
        for (ThemeManager.ThemePreset light : lightPresets) {
            ThemeManager.setPreset(light, null);
            layoutRecursively(dashboard);
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(1200, 900, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            try {
                g2.setColor(UIManager.getColor("Panel.background"));
                g2.fillRect(0, 0, 1200, 900);
                dashboard.printAll(g2);
            } finally {
                g2.dispose();
            }
            // Sample hero card region (x=500, y=50 — clear background area of hero card)
            Color sampled = new Color(img.getRGB(500, 50));
            assertTrue(luminance(sampled) > 190,
                    "Dashboard hero card must render with a bright light surface in " + light.name() + ", got " + sampled);
        }

        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
    }

    @Test
    void testTransparentFrostedGlassDarkLightOpacityAndWallpaperBlurPersistence() throws Exception {
        File prefFile = tempDir.resolve("transparent_ui.properties").toFile();
        ThemeManager.setPreferencesFileForTesting(prefFile);

        // Create a temporary custom wallpaper PNG
        File customWallpaper = tempDir.resolve("custom_sky.png").toFile();
        java.awt.image.BufferedImage wallImg = new java.awt.image.BufferedImage(128, 72, java.awt.image.BufferedImage.TYPE_INT_RGB);
        Graphics2D wg = wallImg.createGraphics();
        wg.setColor(new Color(40, 90, 160));
        wg.fillRect(0, 0, 128, 72);
        wg.setColor(Color.WHITE);
        wg.fillRect(40, 20, 48, 32);
        wg.dispose();
        javax.imageio.ImageIO.write(wallImg, "png", customWallpaper);

        // Selecting <100% opacity while on a Dark solid theme auto-activates Transparent Frosted Glass (Dark)
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
        assertEquals(1.0f, ThemeManager.getEffectiveWindowOpacity(), 0.001f);

        ThemeManager.setWindowOpacity(0.82f, null);
        assertEquals(ThemeManager.ThemePreset.TRANSPARENT_FROSTED_DARK, ThemeManager.getCurrentPreset());
        assertTrue(ThemeManager.isTransparentFrostedTheme());
        assertEquals(0.82f, ThemeManager.getEffectiveWindowOpacity(), 0.001f);

        // Set custom wallpaper and verify Gaussian blur engine loads & blurs it
        ThemeManager.setWallpaperPath(customWallpaper.getAbsolutePath(), null);
        assertTrue(ThemeManager.isWallpaperBackdropEnabled());
        java.awt.image.BufferedImage sharp = com.dbtool.ui.components.FrostedBackdropManager.getSharpBackdrop(true);
        java.awt.image.BufferedImage blurred = com.dbtool.ui.components.FrostedBackdropManager.getBlurredBackdrop(true);
        assertNotNull(sharp);
        assertNotNull(blurred);
        assertEquals(sharp.getWidth(), blurred.getWidth());
        assertEquals(sharp.getHeight(), blurred.getHeight());
        assertTrue(com.dbtool.ui.components.FrostedBackdropManager.getActiveSourceLabel().contains("custom_sky.png"));

        // Verify painting all glass surfaces in Dark & Light Transparent Frosted Glass
        for (ThemeManager.ThemePreset preset : new ThemeManager.ThemePreset[]{
                ThemeManager.ThemePreset.TRANSPARENT_FROSTED_DARK,
                ThemeManager.ThemePreset.TRANSPARENT_FROSTED_LIGHT
        }) {
            ThemeManager.setPreset(preset, null);
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(320, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            Graphics2D g2 = img.createGraphics();
            try {
                com.dbtool.ui.components.GlassSurfacePainter.paintBackdropCanvas(g2, null, 320, 64);
                com.dbtool.ui.components.GlassSurfacePainter.paintHeaderBar(g2, null, 320, 48);
                com.dbtool.ui.components.GlassSurfacePainter.paintGlassCard(g2, null, 4, 4, 200, 48, 12);
                com.dbtool.ui.components.GlassSurfacePainter.paintStatusBar(g2, null, 320, 28);
            } finally {
                g2.dispose();
            }
        }

        // Save Light Transparent Frosted Glass at 0.82f and simulate full app restart
        ThemeManager.setPreset(ThemeManager.ThemePreset.TRANSPARENT_FROSTED_LIGHT, null);
        ThemeManager.setPreferencesFileForTesting(tempDir.resolve("other.properties").toFile());
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
        ThemeManager.setWindowOpacity(1.0f, null);
        ThemeManager.setWallpaperPath("", null);
        ThemeManager.setWallpaperBackdropEnabled(false, null);

        ThemeManager.setPreferencesFileForTesting(prefFile);
        ThemeManager.init(null);
        assertEquals(ThemeManager.ThemePreset.TRANSPARENT_FROSTED_LIGHT, ThemeManager.getCurrentPreset());
        assertEquals(0.82f, ThemeManager.getWindowOpacity(), 0.001f);
        assertEquals(0.82f, ThemeManager.getEffectiveWindowOpacity(), 0.001f);
        assertTrue(ThemeManager.isWallpaperBackdropEnabled());
        assertEquals(customWallpaper.getAbsolutePath(), ThemeManager.getWallpaperPath());

        // Switching back to standard solid theme restores 1.0f effective opacity cleanly
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
        assertEquals(1.0f, ThemeManager.getEffectiveWindowOpacity(), 0.001f);
        ThemeManager.setWallpaperPath("", null);
        ThemeManager.setWindowOpacity(0.88f, null);
        ThemeManager.setPreset(ThemeManager.ThemePreset.MIDNIGHT_BLUE, null);
    }
}
