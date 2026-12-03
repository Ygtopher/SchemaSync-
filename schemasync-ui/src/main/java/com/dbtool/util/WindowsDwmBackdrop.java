package com.dbtool.util;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;

import java.awt.GraphicsEnvironment;
import java.awt.Window;

/**
 * Optional, best-effort Windows 10/11 DWM & Layered Window integration:
 * - Windows 11 DWM Acrylic (Frosted Glass & Transparent Frosted Glass) and Mica (Liquid Glass)
 * - Immersive Dark/Light titlebar synchronization
 * - Native WS_EX_LAYERED / SetLayeredWindowAttributes window translucency for Transparent Frosted Glass
 *   so users can see live desktop/windows behind SchemaSync without losing Aero Snap or native resizing.
 * Silently no-ops on unsupported OS/headless environments.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public final class WindowsDwmBackdrop {

    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_SYSTEMBACKDROP_TYPE = 38;

    private static final int DWMSBT_AUTO = 0;
    private static final int DWMSBT_NONE = 1;
    private static final int DWMSBT_MAINWINDOW = 2;      // Mica (Liquid Glass)
    private static final int DWMSBT_TRANSIENTWINDOW = 3; // Acrylic (Frosted Glass)

    private interface DwmApi extends Library {
        DwmApi INSTANCE = Native.load("dwmapi", DwmApi.class);
        int DwmSetWindowAttribute(HWND hwnd, int dwAttribute, Pointer pvAttribute, int cbAttribute);
    }

    private static final boolean IS_WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("win");

    private WindowsDwmBackdrop() {}

    public static void applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode) {
        applyToWindow(window, glassStyle, darkMode, ThemeManager.getEffectiveWindowOpacity());
    }

    public static void applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode, float effectiveOpacity) {
        if (window == null || !window.isDisplayable() || GraphicsEnvironment.isHeadless()) {
            return;
        }
        float clampedOpacity = Math.max(0.65f, Math.min(1.0f, effectiveOpacity));

        if (!IS_WINDOWS) {
            // Best-effort cross-platform fallback for undecorated frames on Linux/macOS
            try {
                if (window instanceof javax.swing.JFrame jf && jf.isUndecorated()) {
                    window.setOpacity(clampedOpacity);
                } else if (window instanceof javax.swing.JDialog jd && jd.isUndecorated()) {
                    window.setOpacity(clampedOpacity);
                }
            } catch (Throwable ignored) {
                // Ignore on non-translucent graphics devices
            }
            return;
        }

        try {
            Pointer ptr = Native.getWindowPointer(window);
            if (ptr == null) return;
            HWND hwnd = new HWND(ptr);

            // 1. Sync Windows 10/11 immersive dark/light titlebar
            try {
                IntByReference darkRef = new IntByReference(darkMode ? 1 : 0);
                DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, darkRef.getPointer(), 4);
            } catch (Throwable ignored) {}

            // 2. Apply Windows 11 DWM backdrop hint (Acrylic / Mica / None)
            try {
                int backdropType;
                if (glassStyle == ThemeManager.GlassStyle.FROSTED || glassStyle == ThemeManager.GlassStyle.TRANSPARENT_FROSTED) {
                    backdropType = DWMSBT_TRANSIENTWINDOW;
                } else if (glassStyle == ThemeManager.GlassStyle.LIQUID) {
                    backdropType = DWMSBT_MAINWINDOW;
                } else {
                    backdropType = DWMSBT_NONE;
                }
                IntByReference backdropRef = new IntByReference(backdropType);
                DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, DWMWA_SYSTEMBACKDROP_TYPE, backdropRef.getPointer(), 4);
            } catch (Throwable ignored) {}

            // 3. Apply or cleanly remove native Windows WS_EX_LAYERED see-through window opacity
            try {
                int exStyle = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE);
                boolean wantTranslucent = (glassStyle == ThemeManager.GlassStyle.TRANSPARENT_FROSTED && clampedOpacity < 0.995f);
                if (wantTranslucent) {
                    if ((exStyle & WinUser.WS_EX_LAYERED) == 0) {
                        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle | WinUser.WS_EX_LAYERED);
                    }
                    int alphaInt = Math.max(165, Math.min(255, Math.round(clampedOpacity * 255f)));
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) alphaInt, WinUser.LWA_ALPHA);
                } else if ((exStyle & WinUser.WS_EX_LAYERED) != 0) {
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) 255, WinUser.LWA_ALPHA);
                    User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle & ~WinUser.WS_EX_LAYERED);
                }
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
            // Silently ignore on restricted or non-DWM environments
        }
    }
}
