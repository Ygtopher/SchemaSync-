package com.dbtool.util;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser;

import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.awt.Window;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Optional, best-effort Windows 10/11 native window integration:
 * - Native WS_EX_LAYERED / SetLayeredWindowAttributes window translucency for Transparent Frosted Glass
 *   so users can see live desktop/windows behind SchemaSync without losing Aero Snap or native resizing.
 *
 * Note: Intentionally avoids DwmSetWindowAttribute (DWMWA_SYSTEMBACKDROP_TYPE / DWMWA_USE_IMMERSIVE_DARK_MODE)
 * because FlatLaf's FlatNativeWindowBorder already manages the decorated titlebar WndProc, and external
 * DWM attribute calls conflict with Java2D rendering during live theme switches.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public final class WindowsDwmBackdrop {

    private static final boolean IS_WINDOWS =
            System.getProperty("os.name", "").toLowerCase().contains("win");

    private static final Map<Window, String> LAST_APPLIED_STATE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private WindowsDwmBackdrop() {}

    public static boolean applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode) {
        return applyToWindow(window, glassStyle, darkMode, ThemeManager.getEffectiveWindowOpacity());
    }

    /**
     * Applies Windows immersive dark/light titlebar and optional layered see-through opacity.
     *
     * @return {@code true} if WS_EX_LAYERED was toggled on/off (signaling Swing to schedule a clean
     *         Java2D repaint without Win32 RDW_ERASE).
     */
    public static boolean applyToWindow(Window window, ThemeManager.GlassStyle glassStyle, boolean darkMode, float effectiveOpacity) {
        if (window == null || !window.isDisplayable() || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        float clampedOpacity = Math.max(0.65f, Math.min(1.0f, effectiveOpacity));
        int alphaInt = Math.max(165, Math.min(255, Math.round(clampedOpacity * 255f)));
        boolean wantTranslucent = (glassStyle == ThemeManager.GlassStyle.TRANSPARENT_FROSTED && clampedOpacity < 0.995f);

        String stateKey = darkMode + "|" + (wantTranslucent ? alphaInt : 255);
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

        boolean layeredToggled = false;
        try {
            Pointer ptr = Native.getWindowPointer(window);
            if (ptr == null) return false;
            HWND hwnd = new HWND(ptr);

            // Apply or cleanly remove native Windows WS_EX_LAYERED see-through window opacity
            // (Skip DWMWA_* calls on FlatLaf-decorated JFrames so FlatNativeWindowBorder's WndProc is untouched)
            try {
                int exStyle = User32.INSTANCE.GetWindowLong(hwnd, WinUser.GWL_EXSTYLE);
                boolean currentlyLayered = (exStyle & WinUser.WS_EX_LAYERED) != 0;
                if (wantTranslucent) {
                    if (!currentlyLayered) {
                        User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle | WinUser.WS_EX_LAYERED);
                        layeredToggled = true;
                    }
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) alphaInt, WinUser.LWA_ALPHA);
                } else if (currentlyLayered) {
                    User32.INSTANCE.SetLayeredWindowAttributes(hwnd, 0, (byte) 255, WinUser.LWA_ALPHA);
                    User32.INSTANCE.SetWindowLong(hwnd, WinUser.GWL_EXSTYLE, exStyle & ~WinUser.WS_EX_LAYERED);
                    layeredToggled = true;
                }
            } catch (Throwable ignored) {}

            if (layeredToggled) {
                try {
                    Toolkit.getDefaultToolkit().sync();
                } catch (Throwable ignored) {}
            }

            LAST_APPLIED_STATE.put(window, stateKey);
            return layeredToggled;
        } catch (Throwable ignored) {
            // Silently ignore on restricted or non-DWM environments
            return false;
        }
    }
}
