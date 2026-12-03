package com.dbtool.util;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.ptr.IntByReference;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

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

    private static final int RDW_INVALIDATE = 0x0001;
    private static final int RDW_ERASE = 0x0004;
    private static final int RDW_ALLCHILDREN = 0x0080;
    private static final int RDW_FRAME = 0x0400;

    private static final boolean IS_WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("win");

    private static final Map<Window, String> LAST_APPLIED_STATE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private WindowsDwmBackdrop() {}

    public static boolean applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode) {
        return applyToWindow(window, glassStyle, darkMode, ThemeManager.getEffectiveWindowOpacity());
    }

    /**
     * Applies Windows DWM dark/light titlebar, backdrop hint, and optional layered see-through opacity.
     *
     * @return {@code true} if a native window style or DWM attribute actually changed (signaling Swing
     *         to perform a full-frame dirty repaint so Direct3D surfaces never show blank regions).
     */
    public static boolean applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode, float effectiveOpacity) {
        if (window == null || !window.isDisplayable() || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        float clampedOpacity = Math.max(0.65f, Math.min(1.0f, effectiveOpacity));
        int alphaInt = Math.max(165, Math.min(255, Math.round(clampedOpacity * 255f)));
        boolean wantTranslucent = (glassStyle == ThemeManager.GlassStyle.TRANSPARENT_FROSTED && clampedOpacity < 0.995f);

        String stateKey = (glassStyle != null ? glassStyle.name() : "NONE")
                + "|" + darkMode + "|" + (wantTranslucent ? alphaInt : 255);
        if (stateKey.equals(LAST_APPLIED_STATE.get(window))) {
            return false;
        }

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
            LAST_APPLIED_STATE.put(window, stateKey);
            return false;
        }

        boolean nativeStyleFlipped = false;
        try {
            Pointer ptr = Native.getWindowPointer(window);
            if (ptr == null) return false;
            HWND hwnd = new HWND(ptr);

            // 1. Sync Windows 10/11 immersive dark/light titlebar
            try {
                IntByReference darkRef = new IntByReference(darkMode ? 1 : 0);
                DwmApi.INSTANCE.DwmSetWindowAttribute(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, darkRef.getPointer(), 4);
            } catch (Throwable ignored) {}

            // 2. Apply Windows 11 DWM backdrop hint (only when non-layered; avoids D3D surface conflicts)
            try {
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
            } catch (Throwable ignored) {}

            // 3. Apply or cleanly remove native Windows WS_EX_LAYERED see-through window opacity
            try {
                int exStyle = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE);
                boolean currentlyLayered = (exStyle & WinUser.WS_EX_LAYERED) != 0;
                if (wantTranslucent) {
                    if (!currentlyLayered) {
                        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle | WinUser.WS_EX_LAYERED);
                        nativeStyleFlipped = true;
                    }
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) alphaInt, WinUser.LWA_ALPHA);
                } else if (currentlyLayered) {
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) 255, WinUser.LWA_ALPHA);
                    User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle & ~WinUser.WS_EX_LAYERED);
                    nativeStyleFlipped = true;
                }
            } catch (Throwable ignored) {}

            // 4. Force Windows to flush non-client frame and client D3D surface when native style/backdrop changes
            try {
                if (nativeStyleFlipped) {
                    User32.INSTANCE.SetWindowPos(
                            hwnd, null, 0, 0, 0, 0,
                            WinUser.SWP_NOMOVE | WinUser.SWP_NOSIZE | WinUser.SWP_NOZORDER
                                    | WinUser.SWP_NOACTIVATE | WinUser.SWP_FRAMECHANGED
                    );
                }
                User32.INSTANCE.RedrawWindow(
                        hwnd, null, null,
                        new WinDef.DWORD(RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_FRAME)
                );
            } catch (Throwable ignored) {}

            LAST_APPLIED_STATE.put(window, stateKey);
            return true;
        } catch (Throwable ignored) {
            // Silently ignore on restricted or non-DWM environments
            return false;
        }
    }
}
