package com.dbtool.ui.components;

import com.dbtool.util.ThemeManager;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * High-FPS Gaussian-blurred backdrop engine for SchemaSync's Transparent Frosted Glass themes.
 *
 * Resolution order for the frosted backdrop source image:
 *  1. User-chosen custom wallpaper image ({@link ThemeManager#getWallpaperPath()})
 *  2. Auto-detected Windows Desktop Wallpaper (Registry / TranscodedWallpaper)
 *  3. Built-in procedural scenic backdrop (Starry Night Mountains for Dark, Soft Alpine Sky for Light)
 *
 * Performs a fast 3-pass separable box blur (Gaussian approximation) once per image load
 * and caches both the sharp backdrop and Gaussian-blurred frosted slice so runtime painting
 * stays locked at 60+ FPS with zero per-frame allocations.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public final class FrostedBackdropManager {

    private static final int MAX_BACKDROP_W = 768;
    private static final int MAX_BACKDROP_H = 432;
    private static final int MAX_BLUR_W = 384;
    private static final int MAX_BLUR_H = 216;
    private static final int BLUR_RADIUS = 10;

    private static volatile String cachedKey = null;
    private static volatile String loadingKey = null;
    private static volatile BufferedImage cachedSharp = null;
    private static volatile BufferedImage cachedBlurred = null;
    private static volatile String activeSourceLabel = "Built-in Scenic Backdrop";

    private static final ExecutorService BACKDROP_LOADER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SchemaSync-FrostedBackdropLoader");
        t.setDaemon(true);
        return t;
    });

    private FrostedBackdropManager() {}

    public static synchronized void invalidateCache() {
        cachedKey = null;
        loadingKey = null;
        cachedSharp = null;
        cachedBlurred = null;
    }

    public static String getActiveSourceLabel() {
        return activeSourceLabel;
    }

    private static String computeCacheKey(boolean dark) {
        String customPath = ThemeManager.getWallpaperPath();
        return (dark ? "D|" : "L|") + (customPath != null ? customPath : "");
    }

    /**
     * Loads and Gaussian-blurs the active backdrop asynchronously off the EDT,
     * running {@code onReady} on the EDT once the cached image is ready to paint.
     */
    public static void preloadAsync(boolean dark, Runnable onReady) {
        String key = computeCacheKey(dark);
        if (key.equals(cachedKey) && cachedSharp != null && cachedBlurred != null) {
            return;
        }
        synchronized (FrostedBackdropManager.class) {
            if (key.equals(cachedKey) && cachedSharp != null && cachedBlurred != null) {
                return;
            }
            if (key.equals(loadingKey)) {
                return;
            }
            loadingKey = key;
        }
        BACKDROP_LOADER.submit(() -> {
            try {
                ensureLoaded(dark);
            } finally {
                synchronized (FrostedBackdropManager.class) {
                    if (key.equals(loadingKey)) {
                        loadingKey = null;
                    }
                }
                if (onReady != null) {
                    SwingUtilities.invokeLater(onReady);
                }
            }
        });
    }

    /**
     * Non-blocking EDT-safe getter for live UI painting: returns immediately if cached,
     * otherwise triggers background loading and returns {@code null} for the current frame.
     */
    public static BufferedImage getSharpBackdropIfReady(boolean dark) {
        String key = computeCacheKey(dark);
        if (key.equals(cachedKey) && cachedSharp != null) {
            return cachedSharp;
        }
        preloadAsync(dark, ThemeManager::repaintAllVisibleWindows);
        return null;
    }

    /**
     * Non-blocking EDT-safe getter for live UI painting: returns immediately if cached,
     * otherwise triggers background loading and returns {@code null} for the current frame.
     */
    public static BufferedImage getBlurredBackdropIfReady(boolean dark) {
        String key = computeCacheKey(dark);
        if (key.equals(cachedKey) && cachedBlurred != null) {
            return cachedBlurred;
        }
        preloadAsync(dark, ThemeManager::repaintAllVisibleWindows);
        return null;
    }

    /**
     * Returns the sharp (or lightly softened) backdrop image used behind frosted cards (synchronous).
     */
    public static BufferedImage getSharpBackdrop(boolean dark) {
        ensureLoaded(dark);
        return cachedSharp;
    }

    /**
     * Returns the Gaussian-blurred backdrop image used inside frosted glass cards & bars (synchronous).
     */
    public static BufferedImage getBlurredBackdrop(boolean dark) {
        ensureLoaded(dark);
        return cachedBlurred;
    }

    /**
     * Best-effort detection of the current Windows Desktop Wallpaper file path.
     */
    public static String detectWindowsWallpaperPath() {
        if (!System.getProperty("os.name", "").toLowerCase().contains("win")) {
            return null;
        }
        try {
            String path = Advapi32Util.registryGetStringValue(
                    WinReg.HKEY_CURRENT_USER,
                    "Control Panel\\Desktop",
                    "WallPaper"
            );
            if (path != null && !path.isBlank()) {
                File f = new File(path.trim());
                if (f.exists() && f.isFile() && f.length() > 0) {
                    return f.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {}

        try {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                File transcoded = new File(appData, "Microsoft\\Windows\\Themes\\TranscodedWallpaper");
                if (transcoded.exists() && transcoded.isFile() && transcoded.length() > 0) {
                    return transcoded.getAbsolutePath();
                }
            }
        } catch (Throwable ignored) {}

        return null;
    }

    private static synchronized void ensureLoaded(boolean dark) {
        String customPath = ThemeManager.getWallpaperPath();
        String key = (dark ? "D|" : "L|") + (customPath != null ? customPath : "");
        if (key.equals(cachedKey) && cachedSharp != null && cachedBlurred != null) {
            return;
        }

        BufferedImage source = null;
        String label = dark ? "Starry Night Mountains (Built-in)" : "Alpine Frost Sky (Built-in)";

        // 1. User-selected custom image
        if (customPath != null && !customPath.isBlank()) {
            File f = new File(customPath.trim());
            if (f.exists() && f.isFile()) {
                source = tryReadImage(f);
                if (source != null) {
                    label = "Custom: " + f.getName();
                }
            }
        }

        // 2. Auto-detected Windows desktop wallpaper
        if (source == null) {
            String winWall = detectWindowsWallpaperPath();
            if (winWall != null) {
                source = tryReadImage(new File(winWall));
                if (source != null) {
                    label = "Windows Desktop Wallpaper";
                }
            }
        }

        // 3. Built-in procedural scenic backdrop (Starry Night / Soft Alpine Sky)
        if (source == null) {
            source = generateScenicBackdrop(MAX_BACKDROP_W, MAX_BACKDROP_H, dark);
        }

        BufferedImage scaledSharp = scaleToMax(source, MAX_BACKDROP_W, MAX_BACKDROP_H);
        BufferedImage scaledForBlur = scaleToMax(scaledSharp, MAX_BLUR_W, MAX_BLUR_H);
        BufferedImage blurred = applyFastGaussianBlur(scaledForBlur, BLUR_RADIUS);

        cachedSharp = scaledSharp;
        cachedBlurred = blurred;
        cachedKey = key;
        activeSourceLabel = label;
    }

    private static BufferedImage tryReadImage(File file) {
        try {
            return ImageIO.read(file);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static BufferedImage scaleToMax(BufferedImage src, int maxW, int maxH) {
        int sw = Math.max(1, src.getWidth());
        int sh = Math.max(1, src.getHeight());
        double scale = Math.min(1.0, Math.min((double) maxW / sw, (double) maxH / sh));
        int dw = Math.max(64, (int) Math.round(sw * scale));
        int dh = Math.max(64, (int) Math.round(sh * scale));

        BufferedImage out = new BufferedImage(dw, dh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = out.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(src, 0, 0, dw, dh, null);
        } finally {
            g2.dispose();
        }
        return out;
    }

    /**
     * 3-pass separable horizontal + vertical box blur (accurate O(N) Gaussian blur approximation).
     */
    static BufferedImage applyFastGaussianBlur(BufferedImage src, int radius) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[] in = src.getRGB(0, 0, w, h, null, 0, w);
        int[] tmp = new int[w * h];
        int[] out = new int[w * h];

        int r = Math.max(1, Math.min(radius, Math.min(w, h) / 4));
        System.arraycopy(in, 0, out, 0, in.length);

        for (int pass = 0; pass < 3; pass++) {
            boxBlurHorizontal(out, tmp, w, h, r);
            boxBlurVertical(tmp, out, w, h, r);
        }

        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        result.setRGB(0, 0, w, h, out, 0, w);
        return result;
    }

    private static void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int rowOffset = y * w;
            int sumR = 0, sumG = 0, sumB = 0;
            for (int i = -r; i <= r; i++) {
                int px = src[rowOffset + clamp(i, 0, w - 1)];
                sumR += (px >> 16) & 0xFF;
                sumG += (px >> 8) & 0xFF;
                sumB += px & 0xFF;
            }
            for (int x = 0; x < w; x++) {
                dst[rowOffset + x] = 0xFF000000 | ((sumR / div) << 16) | ((sumG / div) << 8) | (sumB / div);
                int addIdx = rowOffset + clamp(x + r + 1, 0, w - 1);
                int remIdx = rowOffset + clamp(x - r, 0, w - 1);
                int addPx = src[addIdx];
                int remPx = src[remIdx];
                sumR += ((addPx >> 16) & 0xFF) - ((remPx >> 16) & 0xFF);
                sumG += ((addPx >> 8) & 0xFF) - ((remPx >> 8) & 0xFF);
                sumB += (addPx & 0xFF) - (remPx & 0xFF);
            }
        }
    }

    private static void boxBlurVertical(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int sumR = 0, sumG = 0, sumB = 0;
            for (int i = -r; i <= r; i++) {
                int px = src[clamp(i, 0, h - 1) * w + x];
                sumR += (px >> 16) & 0xFF;
                sumG += (px >> 8) & 0xFF;
                sumB += px & 0xFF;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((sumR / div) << 16) | ((sumG / div) << 8) | (sumB / div);
                int addIdx = clamp(y + r + 1, 0, h - 1) * w + x;
                int remIdx = clamp(y - r, 0, h - 1) * w + x;
                int addPx = src[addIdx];
                int remPx = src[remIdx];
                sumR += ((addPx >> 16) & 0xFF) - ((remPx >> 16) & 0xFF);
                sumG += ((addPx >> 8) & 0xFF) - ((remPx >> 8) & 0xFF);
                sumB += (addPx & 0xFF) - (remPx & 0xFF);
            }
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    /**
     * Synthesizes a Starry Night Mountain (Dark) or Soft Alpine Sky (Light) scenic backdrop
     * inspired by classic frosted glass cards, used whenever no custom/OS wallpaper is present.
     */
    static BufferedImage generateScenicBackdrop(int w, int h, boolean dark) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            if (dark) {
                // Deep twilight starry sky gradient
                g2.setPaint(new LinearGradientPaint(
                        0, 0, w * 0.6f, h,
                        new float[]{0f, 0.45f, 0.78f, 1f},
                        new Color[]{
                                new Color(18, 35, 62),
                                new Color(36, 63, 98),
                                new Color(64, 96, 134),
                                new Color(10, 16, 28)
                        }
                ));
                g2.fillRect(0, 0, w, h);

                // Luminous horizon glow
                g2.setPaint(new RadialGradientPaint(
                        w * 0.52f, h * 0.42f, w * 0.55f,
                        new float[]{0f, 0.6f, 1f},
                        new Color[]{
                                new Color(147, 197, 253, 95),
                                new Color(56, 128, 198, 45),
                                new Color(15, 23, 42, 0)
                        }
                ));
                g2.fillRect(0, 0, w, h);

                // Crisp starfield
                Random rnd = new Random(20261203L);
                for (int i = 0; i < 420; i++) {
                    int sx = rnd.nextInt(w);
                    int sy = rnd.nextInt((int) (h * 0.72));
                    int alpha = 85 + rnd.nextInt(170);
                    int sz = (rnd.nextInt(12) == 0) ? 2 : 1;
                    g2.setColor(new Color(224, 242, 254, alpha));
                    g2.fillRect(sx, sy, sz, sz);
                }

                // Distant mountain silhouettes
                Path2D.Double ridgeFar = new Path2D.Double();
                ridgeFar.moveTo(0, h);
                ridgeFar.lineTo(0, h * 0.68);
                ridgeFar.lineTo(w * 0.16, h * 0.56);
                ridgeFar.lineTo(w * 0.34, h * 0.66);
                ridgeFar.lineTo(w * 0.55, h * 0.52);
                ridgeFar.lineTo(w * 0.76, h * 0.60);
                ridgeFar.lineTo(w * 0.92, h * 0.50);
                ridgeFar.lineTo(w, h * 0.58);
                ridgeFar.lineTo(w, h);
                ridgeFar.closePath();
                g2.setColor(new Color(14, 24, 40));
                g2.fill(ridgeFar);

                Path2D.Double ridgeNear = new Path2D.Double();
                ridgeNear.moveTo(0, h);
                ridgeNear.lineTo(0, h * 0.76);
                ridgeNear.lineTo(w * 0.22, h * 0.65);
                ridgeNear.lineTo(w * 0.44, h * 0.78);
                ridgeNear.lineTo(w * 0.68, h * 0.66);
                ridgeNear.lineTo(w * 0.88, h * 0.72);
                ridgeNear.lineTo(w, h * 0.64);
                ridgeNear.lineTo(w, h);
                ridgeNear.closePath();
                g2.setColor(new Color(8, 13, 24));
                g2.fill(ridgeNear);
            } else {
                // Airy daylight alpine sky + soft clouds + pastel ridges
                g2.setPaint(new LinearGradientPaint(
                        0, 0, w * 0.7f, h,
                        new float[]{0f, 0.48f, 0.85f, 1f},
                        new Color[]{
                                new Color(186, 222, 250),
                                new Color(219, 238, 254),
                                new Color(238, 246, 255),
                                new Color(196, 218, 240)
                        }
                ));
                g2.fillRect(0, 0, w, h);

                // Warm sunlit halo
                g2.setPaint(new RadialGradientPaint(
                        w * 0.28f, h * 0.22f, w * 0.48f,
                        new float[]{0f, 0.55f, 1f},
                        new Color[]{
                                new Color(255, 255, 255, 210),
                                new Color(224, 242, 254, 110),
                                new Color(255, 255, 255, 0)
                        }
                ));
                g2.fillRect(0, 0, w, h);

                // Soft pastel mountain ridges
                Path2D.Double ridgeFar = new Path2D.Double();
                ridgeFar.moveTo(0, h);
                ridgeFar.lineTo(0, h * 0.70);
                ridgeFar.lineTo(w * 0.20, h * 0.58);
                ridgeFar.lineTo(w * 0.46, h * 0.67);
                ridgeFar.lineTo(w * 0.72, h * 0.54);
                ridgeFar.lineTo(w, h * 0.63);
                ridgeFar.lineTo(w, h);
                ridgeFar.closePath();
                g2.setColor(new Color(166, 198, 228));
                g2.fill(ridgeFar);

                Path2D.Double ridgeNear = new Path2D.Double();
                ridgeNear.moveTo(0, h);
                ridgeNear.lineTo(0, h * 0.78);
                ridgeNear.lineTo(w * 0.28, h * 0.68);
                ridgeNear.lineTo(w * 0.58, h * 0.77);
                ridgeNear.lineTo(w * 0.85, h * 0.66);
                ridgeNear.lineTo(w, h * 0.72);
                ridgeNear.lineTo(w, h);
                ridgeNear.closePath();
                g2.setColor(new Color(142, 178, 214));
                g2.fill(ridgeNear);
            }
        } finally {
            g2.dispose();
        }
        return img;
    }
}
