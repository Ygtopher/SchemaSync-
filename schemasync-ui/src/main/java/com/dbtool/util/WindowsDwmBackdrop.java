package com.dbtool.util;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.ptr.IntByReference;

import java.awt.GraphicsEnvironment;
import java.awt.Window;

/**
 * Optional, best-effort Windows 11 DWM backdrop integration (Acrylic for Frosted Glass,
 * Mica for Liquid Glass, plus Dark/Light immersive titlebar sync).
 * Silently no-ops on Windows 10, Linux, macOS, or headless environments.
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
        if (!IS_WINDOWS || window == null || !window.isDisplayable() || GraphicsEnvironment.isHeadless()) {
            return;
        }
        try {
            Pointer ptr = Native.getWindowPointer(window);
            if (ptr == null) return;
            HWND hwnd = new HWND(ptr);

            IntByReference darkRef = new IntByReference(darkMode ? 1 : 0);
            DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, darkRef.getPointer(), 4);

            int backdropType;
            if (glassStyle == ThemeManager.GlassStyle.FROSTED) {
                backdropType = DWMSBT_TRANSIENTWINDOW;
            } else if (glassStyle == ThemeManager.GlassStyle.LIQUID) {
                backdropType = DWMSBT_MAINWINDOW;
            } else {
                backdropType = DWMSBT_NONE;
            }
            IntByReference backdropRef = new IntByReference(backdropType);
            DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, DWMWA_SYSTEMBACKDROP_TYPE, backdropRef.getPointer(), 4);
        } catch (Throwable ignored) {
            // Silently ignore on Windows 10 or non-DWM environments
        }
    }
}
