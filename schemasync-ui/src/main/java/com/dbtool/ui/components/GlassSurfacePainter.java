package com.dbtool.ui.components;

import com.dbtool.util.ThemeManager;

import javax.swing.SwingUtilities;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.Random;

/**
 * High-FPS procedural Glassmorphism renderer for SchemaSync's Frosted Glass
 * (diffused matte frost + subtle crystalline micro-grain) and Liquid Glass
 * (glossy crystal depth + specular top-half reflection + luminous rim highlights)
 * themes in both Dark and Light modes.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public final class GlassSurfacePainter {

    private static volatile TexturePaint darkFrostGrain;
    private static volatile TexturePaint lightFrostGrain;

    private GlassSurfacePainter() {}

    private static TexturePaint getFrostGrain(boolean dark) {
        if (dark) {
            if (darkFrostGrain == null) {
                darkFrostGrain = buildFrostGrainTexture(true);
            }
            return darkFrostGrain;
        } else {
            if (lightFrostGrain == null) {
                lightFrostGrain = buildFrostGrainTexture(false);
            }
            return lightFrostGrain;
        }
    }

    private static TexturePaint buildFrostGrainTexture(boolean dark) {
        int size = 64;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Random rnd = new Random(dark ? 20260411L : 20260412L);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int v = rnd.nextInt(256);
                int alpha;
                int rgb;
                if (dark) {
                    // Subtle icy white/blue micro-speckles on dark frost
                    alpha = (v > 200) ? 14 : (v > 140 ? 7 : 3);
                    rgb = (v > 180) ? 0x00E2F1FF : 0x0094A3B8;
                } else {
                    // Airy snow/ice grain on light frost
                    alpha = (v > 195) ? 26 : (v > 130 ? 12 : 4);
                    rgb = (v > 160) ? 0x00FFFFFF : 0x00CBD5E1;
                }
                img.setRGB(x, y, (alpha << 24) | rgb);
            }
        }
        return new TexturePaint(img, new Rectangle(0, 0, size, size));
    }

    /**
     * Paints the sharp desktop/custom wallpaper (or scenic backdrop) as the full-canvas background
     * behind frosted cards when Transparent Frosted Glass + Wallpaper Blur Backdrop are active.
     */
    public static void paintBackdropCanvas(Graphics2D g2, Component comp, int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (!ThemeManager.isTransparentFrostedTheme() || !ThemeManager.isWallpaperBackdropEnabled()) {
            return;
        }
        boolean dark = ThemeManager.isDarkMode();
        BufferedImage sharp = FrostedBackdropManager.getSharpBackdropIfReady(dark);
        if (sharp != null) {
            drawAlignedBackdropSlice(g2, comp, new Rectangle(0, 0, w, h), sharp);
            // Gentle atmospheric scrim so floating frosted cards pop cleanly
            g2.setColor(dark ? new Color(8, 14, 24, 92) : new Color(240, 247, 255, 72));
            g2.fillRect(0, 0, w, h);
        }
    }

    /**
     * Draws the aspect-fill ("cover") slice of {@code backdrop} aligned to {@code comp}'s position
     * within its root window so frosted glass cards align seamlessly with the backdrop behind them.
     */
    private static void drawAlignedBackdropSlice(Graphics2D g2, Component comp, Shape clipShape, BufferedImage backdrop) {
        if (backdrop == null) return;
        int rootW = 1280;
        int rootH = 720;
        int offsetX = 0;
        int offsetY = 0;

        if (comp != null) {
            Window root = SwingUtilities.getWindowAncestor(comp);
            if (root != null && root.getWidth() > 0 && root.getHeight() > 0) {
                rootW = root.getWidth();
                rootH = root.getHeight();
                Point p = SwingUtilities.convertPoint(comp, 0, 0, root);
                offsetX = p.x;
                offsetY = p.y;
            } else if (comp.getWidth() > 0 && comp.getHeight() > 0) {
                rootW = comp.getWidth();
                rootH = comp.getHeight();
            }
        }

        int imgW = backdrop.getWidth();
        int imgH = backdrop.getHeight();
        double scale = Math.max((double) rootW / imgW, (double) rootH / imgH);
        int drawW = Math.max(1, (int) Math.round(imgW * scale));
        int drawH = Math.max(1, (int) Math.round(imgH * scale));
        int drawX = (rootW - drawW) / 2 - offsetX;
        int drawY = (rootH - drawH) / 2 - offsetY;

        Shape oldClip = g2.getClip();
        if (clipShape != null) {
            g2.clip(clipShape);
        }
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(backdrop, drawX, drawY, drawW, drawH, null);
        g2.setClip(oldClip);
    }

    /**
     * Paints the top application header bar with either standard flat styling,
     * diffused Frosted Glass, Transparent Frosted Glass, or glossy Liquid Glass.
     */
    public static void paintHeaderBar(Graphics2D g2, int w, int h) {
        paintHeaderBar(g2, null, w, h);
    }

    public static void paintHeaderBar(Graphics2D g2, Component comp, int w, int h) {
        if (w <= 0 || h <= 0) return;
        ThemeManager.GlassStyle style = ThemeManager.getGlassStyle();
        boolean dark = ThemeManager.isDarkMode();

        if (style == ThemeManager.GlassStyle.NONE) {
            g2.setColor(dark ? new Color(18, 22, 31) : new Color(245, 248, 252));
            g2.fillRect(0, 0, w, h);
            g2.setColor(dark ? new Color(38, 48, 64) : new Color(220, 228, 238));
            g2.drawLine(0, h - 1, w, h - 1);
            return;
        }

        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        if (style == ThemeManager.GlassStyle.TRANSPARENT_FROSTED) {
            BufferedImage blurred = ThemeManager.isWallpaperBackdropEnabled()
                    ? FrostedBackdropManager.getBlurredBackdropIfReady(dark) : null;
            if (blurred != null) {
                drawAlignedBackdropSlice(g2, comp, new Rectangle(0, 0, w, h), blurred);
                g2.setColor(dark ? new Color(16, 24, 38, 168) : new Color(242, 248, 255, 192));
                g2.fillRect(0, 0, w, h);
            } else {
                g2.setPaint(new GradientPaint(
                        0, 0, dark ? new Color(22, 32, 48) : new Color(230, 241, 252),
                        w, 0, dark ? new Color(18, 28, 44) : new Color(220, 235, 250)
                ));
                g2.fillRect(0, 0, w, h);
            }
            g2.setPaint(getFrostGrain(dark));
            g2.fillRect(0, 0, w, h);
            g2.setColor(dark ? new Color(255, 255, 255, 58) : new Color(255, 255, 255, 225));
            g2.drawLine(0, 0, w, 0);
            g2.setColor(dark ? new Color(165, 210, 250, 75) : new Color(150, 186, 220, 195));
            g2.drawLine(0, h - 1, w, h - 1);
        } else if (style == ThemeManager.GlassStyle.FROSTED) {
            // Soft horizontal frosted mist gradient
            Color left = dark ? new Color(26, 36, 52) : new Color(226, 238, 250);
            Color mid = dark ? new Color(34, 46, 65) : new Color(239, 246, 253);
            Color right = dark ? new Color(28, 41, 58) : new Color(222, 236, 249);
            LinearGradientPaint grad = new LinearGradientPaint(
                    0, 0, w, h,
                    new float[]{0f, 0.5f, 1f},
                    new Color[]{left, mid, right}
            );
            g2.setPaint(grad);
            g2.fillRect(0, 0, w, h);

            // Soft ambient frost glow blobs
            RadialGradientPaint frostGlow = new RadialGradientPaint(
                    w * 0.22f, h * 0.1f, Math.max(120f, w * 0.35f),
                    new float[]{0f, 1f},
                    new Color[]{
                            dark ? new Color(125, 211, 252, 28) : new Color(255, 255, 255, 130),
                            dark ? new Color(125, 211, 252, 0) : new Color(255, 255, 255, 0)
                    }
            );
            g2.setPaint(frostGlow);
            g2.fillRect(0, 0, w, h);

            // Crystalline frosted micro-grain
            g2.setPaint(getFrostGrain(dark));
            g2.fillRect(0, 0, w, h);

            // Milky frosted top inner glow & bottom edge
            g2.setColor(dark ? new Color(255, 255, 255, 34) : new Color(255, 255, 255, 200));
            g2.drawLine(0, 0, w, 0);
            g2.setColor(dark ? new Color(148, 197, 238, 55) : new Color(165, 192, 219, 180));
            g2.drawLine(0, h - 1, w, h - 1);
        } else {
            // LIQUID GLASS: deep crystal gradient + glossy upper reflection band + specular rim
            Color top = dark ? new Color(20, 34, 56) : new Color(232, 244, 255);
            Color bottom = dark ? new Color(11, 19, 34) : new Color(210, 231, 250);
            g2.setPaint(new GradientPaint(0, 0, top, 0, h, bottom));
            g2.fillRect(0, 0, w, h);

            // Subtle sapphire/cyan aurora wash across header
            RadialGradientPaint aurora = new RadialGradientPaint(
                    w * 0.65f, 0f, Math.max(160f, w * 0.45f),
                    new float[]{0f, 1f},
                    new Color[]{
                            dark ? new Color(56, 189, 248, 38) : new Color(56, 189, 248, 36),
                            new Color(56, 189, 248, 0)
                    }
            );
            g2.setPaint(aurora);
            g2.fillRect(0, 0, w, h);

            // Glossy top-half specular glass sheen
            int sheenH = Math.max(1, h / 2);
            g2.setPaint(new GradientPaint(
                    0, 0, dark ? new Color(255, 255, 255, 38) : new Color(255, 255, 255, 185),
                    0, sheenH, dark ? new Color(255, 255, 255, 4) : new Color(255, 255, 255, 35)
            ));
            g2.fillRect(0, 0, w, sheenH);

            // Crisp luminous glass top highlight & bottom specular rim
            g2.setColor(dark ? new Color(186, 230, 253, 85) : new Color(255, 255, 255, 235));
            g2.drawLine(0, 0, w, 0);
            g2.setColor(dark ? new Color(56, 189, 248, 95) : new Color(125, 186, 232, 195));
            g2.drawLine(0, h - 1, w, h - 1);
        }
    }

    /**
     * Paints a rounded glass pill (used by SessionTabBar pills & connection status badge).
     */
    public static void paintGlassPill(Graphics2D g2, int w, int h, float arc, boolean active, boolean detached) {
        if (w <= 2 || h <= 2) return;
        ThemeManager.GlassStyle style = ThemeManager.getGlassStyle();
        boolean dark = ThemeManager.isDarkMode();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        RoundRectangle2D.Float shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc);

        if (style == ThemeManager.GlassStyle.FROSTED || style == ThemeManager.GlassStyle.TRANSPARENT_FROSTED) {
            Color fill;
            if (active && !detached) {
                fill = dark ? new Color(56, 92, 132, 175) : new Color(255, 255, 255, 215);
            } else if (detached) {
                fill = dark ? new Color(36, 48, 66, 130) : new Color(232, 242, 252, 155);
            } else {
                fill = dark ? new Color(40, 54, 74, 150) : new Color(244, 249, 255, 175);
            }
            g2.setColor(fill);
            g2.fill(shape);

            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(getFrostGrain(dark));
            g2.fillRect(0, 0, w, h);
            g2.setClip(oldClip);

            if (active && !detached) {
                g2.setColor(ThemeManager.getPrimaryActionColor());
                g2.setStroke(new BasicStroke(1.4f));
            } else if (detached) {
                g2.setColor(dark ? new Color(148, 163, 184, 140) : new Color(148, 163, 184, 180));
                g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{3f, 3f}, 0f));
            } else {
                g2.setColor(dark ? new Color(255, 255, 255, 48) : new Color(180, 204, 228, 200));
                g2.setStroke(new BasicStroke(1f));
            }
            g2.draw(shape);
        } else if (style == ThemeManager.GlassStyle.LIQUID) {
            Color topFill;
            Color botFill;
            if (active && !detached) {
                topFill = dark ? new Color(46, 96, 152, 210) : new Color(255, 255, 255, 235);
                botFill = dark ? new Color(22, 48, 84, 220) : new Color(214, 236, 255, 220);
            } else if (detached) {
                topFill = dark ? new Color(28, 42, 64, 150) : new Color(235, 245, 255, 165);
                botFill = dark ? new Color(18, 28, 44, 165) : new Color(218, 234, 248, 165);
            } else {
                topFill = dark ? new Color(34, 54, 82, 175) : new Color(248, 252, 255, 200);
                botFill = dark ? new Color(18, 30, 50, 190) : new Color(220, 236, 252, 195);
            }
            g2.setPaint(new GradientPaint(0, 0, topFill, 0, h, botFill));
            g2.fill(shape);

            // Glossy top specular highlight inside pill
            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(new GradientPaint(
                    0, 0, dark ? new Color(255, 255, 255, 58) : new Color(255, 255, 255, 200),
                    0, h * 0.55f, new Color(255, 255, 255, 0)
            ));
            g2.fillRect(0, 0, w, Math.max(1, h / 2));
            g2.setClip(oldClip);

            if (active && !detached) {
                g2.setColor(ThemeManager.getPrimaryActionColor());
                g2.setStroke(new BasicStroke(1.5f));
            } else if (detached) {
                g2.setColor(dark ? new Color(125, 211, 252, 110) : new Color(100, 149, 200, 180));
                g2.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{3f, 3f}, 0f));
            } else {
                g2.setColor(dark ? new Color(186, 230, 253, 75) : new Color(147, 197, 253, 195));
                g2.setStroke(new BasicStroke(1f));
            }
            g2.draw(shape);
        }
    }

    /**
     * Paints a rounded glass card/badge (used by Dashboard KPI & Health Dial widgets).
     */
    public static void paintGlassCard(Graphics2D g2, double x, double y, double w, double h, double arc) {
        paintGlassCard(g2, null, x, y, w, h, arc);
    }

    public static void paintGlassCard(Graphics2D g2, Component comp, double x, double y, double w, double h, double arc) {
        if (w <= 2 || h <= 2) return;
        ThemeManager.GlassStyle style = ThemeManager.getGlassStyle();
        boolean dark = ThemeManager.isDarkMode();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        RoundRectangle2D.Double shape = new RoundRectangle2D.Double(x, y, w, h, arc, arc);

        if (style == ThemeManager.GlassStyle.TRANSPARENT_FROSTED) {
            BufferedImage blurred = ThemeManager.isWallpaperBackdropEnabled()
                    ? FrostedBackdropManager.getBlurredBackdropIfReady(dark) : null;
            if (blurred != null) {
                drawAlignedBackdropSlice(g2, comp, shape, blurred);
                g2.setPaint(new GradientPaint(
                        (float) x, (float) y,
                        dark ? new Color(20, 30, 46, 188) : new Color(255, 255, 255, 218),
                        (float) (x + w), (float) (y + h),
                        dark ? new Color(12, 19, 32, 206) : new Color(238, 246, 255, 206)
                ));
                g2.fill(shape);
            } else {
                g2.setColor(dark ? new Color(26, 38, 56, 215) : new Color(245, 250, 255, 225));
                g2.fill(shape);
            }

            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(getFrostGrain(dark));
            g2.fill(shape);
            g2.setPaint(new GradientPaint(
                    (float) x, (float) y,
                    dark ? new Color(255, 255, 255, 28) : new Color(255, 255, 255, 125),
                    (float) x, (float) (y + h * 0.4),
                    new Color(255, 255, 255, 0)
            ));
            g2.fillRect((int) x, (int) y, (int) w, Math.max(1, (int) (h * 0.4)));
            g2.setClip(oldClip);

            // Luminous frosted glass rim matching translucent frosted glass cards
            g2.setPaint(new GradientPaint(
                    (float) x, (float) y,
                    dark ? new Color(255, 255, 255, 118) : new Color(255, 255, 255, 235),
                    (float) (x + w), (float) (y + h),
                    dark ? new Color(148, 197, 238, 62) : new Color(156, 192, 224, 200)
            ));
            g2.setStroke(new BasicStroke(1.1f));
            g2.draw(shape);
        } else if (style == ThemeManager.GlassStyle.FROSTED) {
            g2.setColor(dark ? new Color(36, 48, 66, 215) : new Color(246, 250, 255, 225));
            g2.fill(shape);
            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(getFrostGrain(dark));
            g2.fill(shape);
            g2.setClip(oldClip);
            g2.setColor(dark ? new Color(255, 255, 255, 45) : new Color(176, 202, 226, 210));
            g2.draw(shape);
        } else if (style == ThemeManager.GlassStyle.LIQUID) {
            g2.setPaint(new GradientPaint(
                    (float) x, (float) y,
                    dark ? new Color(28, 46, 74, 235) : new Color(255, 255, 255, 242),
                    (float) x, (float) (y + h),
                    dark ? new Color(15, 26, 44, 240) : new Color(224, 240, 254, 235)
            ));
            g2.fill(shape);
            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(new GradientPaint(
                    (float) x, (float) y, dark ? new Color(255, 255, 255, 42) : new Color(255, 255, 255, 195),
                    (float) x, (float) (y + h * 0.45), new Color(255, 255, 255, 0)
            ));
            g2.fillRect((int) x, (int) y, (int) w, Math.max(1, (int) (h * 0.45)));
            g2.setClip(oldClip);
            g2.setColor(dark ? new Color(125, 211, 252, 85) : new Color(147, 197, 253, 210));
            g2.draw(shape);
        } else {
            g2.setColor(dark ? new Color(30, 36, 52) : new Color(245, 247, 250));
            g2.fill(shape);
            g2.setColor(ThemeManager.getBorderColor());
            g2.draw(shape);
        }
    }

    /**
     * Paints the bottom status bar surface when a glass theme is active.
     */
    public static void paintStatusBar(Graphics2D g2, int w, int h) {
        paintStatusBar(g2, null, w, h);
    }

    public static void paintStatusBar(Graphics2D g2, Component comp, int w, int h) {
        if (w <= 0 || h <= 0) return;
        ThemeManager.GlassStyle style = ThemeManager.getGlassStyle();
        if (style == ThemeManager.GlassStyle.NONE) return;
        boolean dark = ThemeManager.isDarkMode();

        if (style == ThemeManager.GlassStyle.TRANSPARENT_FROSTED) {
            BufferedImage blurred = ThemeManager.isWallpaperBackdropEnabled()
                    ? FrostedBackdropManager.getBlurredBackdropIfReady(dark) : null;
            if (blurred != null) {
                drawAlignedBackdropSlice(g2, comp, new Rectangle(0, 0, w, h), blurred);
                g2.setColor(dark ? new Color(14, 22, 36, 175) : new Color(240, 247, 255, 198));
                g2.fillRect(0, 0, w, h);
            } else {
                g2.setPaint(new GradientPaint(
                        0, 0, dark ? new Color(22, 32, 48) : new Color(230, 240, 250),
                        w, 0, dark ? new Color(18, 28, 42) : new Color(222, 235, 248)
                ));
                g2.fillRect(0, 0, w, h);
            }
            g2.setPaint(getFrostGrain(dark));
            g2.fillRect(0, 0, w, h);
            g2.setColor(dark ? new Color(165, 210, 250, 70) : new Color(156, 190, 222, 195));
            g2.drawLine(0, 0, w, 0);
        } else if (style == ThemeManager.GlassStyle.FROSTED) {
            g2.setPaint(new GradientPaint(
                    0, 0, dark ? new Color(30, 41, 58) : new Color(233, 242, 252),
                    w, 0, dark ? new Color(24, 34, 48) : new Color(224, 236, 249)
            ));
            g2.fillRect(0, 0, w, h);
            g2.setPaint(getFrostGrain(dark));
            g2.fillRect(0, 0, w, h);
            g2.setColor(dark ? new Color(255, 255, 255, 34) : new Color(165, 192, 219, 190));
            g2.drawLine(0, 0, w, 0);
        } else {
            g2.setPaint(new GradientPaint(
                    0, 0, dark ? new Color(18, 31, 52) : new Color(228, 242, 255),
                    0, h, dark ? new Color(11, 19, 34) : new Color(210, 231, 250)
            ));
            g2.fillRect(0, 0, w, h);
            g2.setColor(dark ? new Color(56, 189, 248, 85) : new Color(125, 186, 232, 195));
            g2.drawLine(0, 0, w, 0);
        }
    }
}
