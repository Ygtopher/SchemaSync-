package com.dbtool.util;

import javax.swing.*;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;

public class TableTooltipUtil {
    private static final String HEADER_MENU_ATTACHED_KEY = "TableTooltipUtil.headerContextMenuAttached";

    public static void copyToClipboard(String text) {
        if (text == null) return;
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    public static void attachHeaderTooltips(JTable table) {
        JTableHeader header = table.getTableHeader();
        if (header != null) {
            header.addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    int colIndex = header.columnAtPoint(e.getPoint());
                    if (colIndex >= 0) {
                        int modelIndex = table.convertColumnIndexToModel(colIndex);
                        TableModel m = table.getModel();
                        if (m instanceof TypedTableModel) {
                            String type = ((TypedTableModel) m).getColumnType(modelIndex);
                            if (type != null) {
                                header.setToolTipText(m.getColumnName(modelIndex) + " (" + type + ")");
                                return;
                            }
                        }
                    }
                    header.setToolTipText(null);
                }
            });
            attachHeaderContextMenu(table);
        }
    }

    public static void attachHeaderContextMenu(JTable table) {
        JTableHeader header = table.getTableHeader();
        if (header == null || Boolean.TRUE.equals(header.getClientProperty(HEADER_MENU_ATTACHED_KEY))) {
            return;
        }
        header.putClientProperty(HEADER_MENU_ATTACHED_KEY, Boolean.TRUE);

        header.addMouseListener(new MouseAdapter() {
            private void maybeShow(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                int viewCol = header.columnAtPoint(e.getPoint());
                if (viewCol < 0 || viewCol >= table.getColumnCount()) return;

                String colName = table.getColumnName(viewCol);
                if (colName == null) return;

                JPopupMenu menu = new JPopupMenu();
                JMenuItem copyColItem = new JMenuItem("Copy Column Name (\"" + colName + "\")");
                copyColItem.addActionListener(ev -> copyToClipboard(colName));
                menu.add(copyColItem);

                if (table.getColumnCount() > 1) {
                    JMenuItem copyAllColsItem = new JMenuItem("Copy All Column Names");
                    copyAllColsItem.addActionListener(ev -> {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < table.getColumnCount(); i++) {
                            if (i > 0) sb.append(", ");
                            sb.append(table.getColumnName(i));
                        }
                        copyToClipboard(sb.toString());
                    });
                    menu.add(copyAllColsItem);
                }

                menu.show(header, e.getX(), e.getY());
            }

            @Override public void mousePressed(MouseEvent e) { maybeShow(e); }
            @Override public void mouseReleased(MouseEvent e) { maybeShow(e); }
        });
    }
}
