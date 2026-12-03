package com.dbtool.ui.components;

import javax.swing.*;
import java.awt.*;
import java.io.File;

/**
 * Native OS file picker (Windows Explorer / macOS Finder / Linux native dialog)
 * for selecting a Frosted Glass backdrop image with full OS thumbnails,
 * Ctrl+Scroll icon/folder resizing, and Quick Access navigation.
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public final class WallpaperChooser {

    private WallpaperChooser() {}

    public static File chooseWallpaper(Component parent, String currentPath) {
        Window owner = (parent instanceof Window w) ? w : SwingUtilities.getWindowAncestor(parent);
        FileDialog fd = (owner instanceof Dialog d)
                ? new FileDialog(d, "Select Frosted Glass Backdrop Wallpaper", FileDialog.LOAD)
                : new FileDialog((owner instanceof Frame f) ? f : null, "Select Frosted Glass Backdrop Wallpaper", FileDialog.LOAD);

        File startDir = resolveInitialDirectory(currentPath);
        if (startDir != null) {
            fd.setDirectory(startDir.getAbsolutePath());
        }

        // Windows native FileDialog honors semicolon-separated glob via setFile()
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            fd.setFile("*.png;*.jpg;*.jpeg;*.bmp;*.webp;*.gif");
        }
        fd.setFilenameFilter((dir, name) -> isSupportedImageName(name));
        fd.setVisible(true);

        String chosenName = fd.getFile();
        String chosenDir = fd.getDirectory();
        if (chosenName == null || chosenDir == null) {
            return null;
        }

        File chosen = new File(chosenDir, chosenName);
        if (!chosen.isFile() || !isSupportedImageName(chosen.getName())) {
            JOptionPane.showMessageDialog(
                    owner,
                    "Please select a supported image file (.png, .jpg, .jpeg, .bmp, .webp, .gif).",
                    "Unsupported Backdrop File",
                    JOptionPane.WARNING_MESSAGE
            );
            return null;
        }
        return chosen;
    }

    private static File resolveInitialDirectory(String currentPath) {
        if (currentPath != null && !currentPath.isBlank()) {
            File prev = new File(currentPath.trim());
            if (prev.getParentFile() != null && prev.getParentFile().isDirectory()) {
                return prev.getParentFile();
            }
        }
        File pictures = new File(System.getProperty("user.home"), "Pictures");
        if (pictures.isDirectory()) {
            return pictures;
        }
        File home = new File(System.getProperty("user.home"));
        return home.isDirectory() ? home : null;
    }

    static boolean isSupportedImageName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase();
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".bmp") || lower.endsWith(".webp") || lower.endsWith(".gif");
    }
}
