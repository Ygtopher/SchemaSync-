package com.dbtool.util;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import javax.swing.*;
import javax.swing.table.TableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class ExportUtil {

    private static final int EXCEL_MAX_CELL_CHARS = 32767;

    private static File ensureExtension(File file, String ext) {
        if (file == null) return null;
        String lower = file.getName().toLowerCase();
        String dotted = ext.startsWith(".") ? ext.toLowerCase() : "." + ext.toLowerCase();
        if (!lower.endsWith(dotted)) {
            return new File(file.getParentFile(), file.getName() + dotted);
        }
        return file;
    }

    public static void exportCsv(JTable table, java.awt.Component parent) {
        if (table == null || table.getModel() == null || table.getModel().getColumnCount() == 0) {
            JOptionPane.showMessageDialog(parent, "No query results to export. Run a SELECT query first.", "Nothing to Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("export.csv"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        File dest = ensureExtension(fc.getSelectedFile(), ".csv");
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(dest), StandardCharsets.UTF_8))) {
            TableModel m = table.getModel();
            // Header
            for (int c = 0; c < m.getColumnCount(); c++) {
                pw.print(escapeCsv(m.getColumnName(c)));
                if (c < m.getColumnCount() - 1) pw.print(",");
            }
            pw.println();
            // Rows
            for (int r = 0; r < m.getRowCount(); r++) {
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(r, c);
                    pw.print(escapeCsv(val == null ? "" : val.toString()));
                    if (c < m.getColumnCount() - 1) pw.print(",");
                }
                pw.println();
            }
            AppUsageTracker.recordExport("CSV");
            JOptionPane.showMessageDialog(parent, "Exported " + m.getRowCount() + " row(s) to " + dest.getName());
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(parent, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void exportExcel(JTable table, java.awt.Component parent) {
        if (table == null || table.getModel() == null || table.getModel().getColumnCount() == 0) {
            JOptionPane.showMessageDialog(parent, "No query results to export. Run a SELECT query first.", "Nothing to Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("export.xlsx"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        File dest = ensureExtension(fc.getSelectedFile(), ".xlsx");
        try {
            int rows = exportExcelToFile(table, dest);
            AppUsageTracker.recordExport("Excel");
            JOptionPane.showMessageDialog(parent, "Exported " + rows + " row(s) to " + dest.getName());
        } catch (Throwable ex) {
            JOptionPane.showMessageDialog(parent, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Writes the contents of a JTable's TableModel to an Excel (.xlsx) workbook using Apache POI SXSSF streaming.
     * Safely formats numbers/booleans, guards against Excel's 32,767-character cell limit, and disposes temp files.
     */
    public static int exportExcelToFile(JTable table, File destFile) throws IOException {
        TableModel m = table.getModel();
        SXSSFWorkbook wb = new SXSSFWorkbook(100);
        try {
            Sheet sheet = wb.createSheet("Data");
            // Header row
            Row header = sheet.createRow(0);
            CellStyle headerStyle = wb.createCellStyle();
            org.apache.poi.ss.usermodel.Font font = wb.createFont();
            font.setBold(true);
            headerStyle.setFont(font);
            for (int c = 0; c < m.getColumnCount(); c++) {
                Cell cell = header.createCell(c);
                String colName = m.getColumnName(c);
                cell.setCellValue(colName == null ? "" : colName);
                cell.setCellStyle(headerStyle);
            }
            // Data rows
            int rowCount = m.getRowCount();
            for (int r = 0; r < rowCount; r++) {
                Row row = sheet.createRow(r + 1);
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(r, c);
                    Cell cell = row.createCell(c);
                    if (val instanceof Number) {
                        double num = ((Number) val).doubleValue();
                        if (Double.isFinite(num)) {
                            cell.setCellValue(num);
                        } else {
                            cell.setCellValue(val.toString());
                        }
                    } else if (val instanceof Boolean) {
                        cell.setCellValue((Boolean) val);
                    } else if (val != null) {
                        String s = val.toString();
                        if (s.length() > EXCEL_MAX_CELL_CHARS) {
                            s = s.substring(0, EXCEL_MAX_CELL_CHARS - 3) + "...";
                        }
                        cell.setCellValue(s);
                    } else {
                        cell.setCellValue("");
                    }
                }
            }
            try (FileOutputStream fos = new FileOutputStream(destFile)) {
                wb.write(fos);
            }
            return rowCount;
        } finally {
            try { wb.dispose(); } catch (Throwable ignored) {}
            try { wb.close(); } catch (Throwable ignored) {}
        }
    }

    public static void copyToClipboard(JTable table) {
        TableModel m = table.getModel();
        StringBuilder sb = new StringBuilder();
        int[] rows = table.getSelectedRows();
        
        if (rows.length == 0) {
            // Rebuild for all rows
            for (int r = 0; r < m.getRowCount(); r++) {
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(r, c);
                    sb.append(val == null ? "" : val.toString());
                    if (c < m.getColumnCount() - 1) sb.append("\t");
                }
                sb.append("\n");
            }
        } else {
            for (int r : rows) {
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(table.convertRowIndexToModel(r), c);
                    sb.append(val == null ? "" : val.toString());
                    if (c < m.getColumnCount() - 1) sb.append("\t");
                }
                sb.append("\n");
            }
        }
        Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new StringSelection(sb.toString()), null);
        AppUsageTracker.recordExport("Clipboard");
        JOptionPane.showMessageDialog(null, "Copied to clipboard!");
    }

    public static void exportSqlInserts(JTable table, String tableName, java.awt.Component parent) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("inserts.sql"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        try (PrintWriter pw = new PrintWriter(new OutputStreamWriter(
                new FileOutputStream(fc.getSelectedFile()), StandardCharsets.UTF_8))) {
            TableModel m = table.getModel();
            
            // Format table name
            String[] tParts = tableName.split("\\.");
            StringBuilder quotedTable = new StringBuilder();
            for (int i = 0; i < tParts.length; i++) {
                quotedTable.append("\"").append(tParts[i]).append("\"");
                if (i < tParts.length - 1) quotedTable.append(".");
            }
            
            StringBuilder cols = new StringBuilder("(");
            for (int c = 0; c < m.getColumnCount(); c++) {
                String colName = m.getColumnName(c);
                if (colName.contains(".")) {
                    colName = colName.substring(colName.lastIndexOf(".") + 1);
                }
                cols.append("\"").append(colName.replace("\"", "\"\"")).append("\"");
                if (c < m.getColumnCount() - 1) cols.append(", ");
            }
            cols.append(")");
            for (int r = 0; r < m.getRowCount(); r++) {
                StringBuilder vals = new StringBuilder("(");
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(r, c);
                    if (val == null) vals.append("NULL");
                    else vals.append("'").append(val.toString().replace("'", "''")).append("'");
                    if (c < m.getColumnCount() - 1) vals.append(", ");
                }
                vals.append(")");
                pw.println("INSERT INTO " + quotedTable.toString() + " " + cols + " VALUES " + vals + ";");
            }
            AppUsageTracker.recordExport("SQL Inserts");
            JOptionPane.showMessageDialog(parent, "Exported INSERT statements to " + fc.getSelectedFile().getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void exportPdf(JTable table, java.awt.Component parent) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File("export.pdf"));
        if (fc.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        try {
            com.lowagie.text.Document document = new com.lowagie.text.Document(com.lowagie.text.PageSize.A4.rotate());
            com.lowagie.text.pdf.PdfWriter.getInstance(document, new java.io.FileOutputStream(fc.getSelectedFile()));
            document.open();

            TableModel m = table.getModel();
            com.lowagie.text.pdf.PdfPTable pdfTable = new com.lowagie.text.pdf.PdfPTable(m.getColumnCount());
            pdfTable.setWidthPercentage(100);

            float dataFontSize = Math.min(8f, Math.max(3f, 100f / m.getColumnCount()));
            float headerFontSize = dataFontSize + 1f;
            
            // Header row
            com.lowagie.text.Font headerFont = com.lowagie.text.FontFactory.getFont(com.lowagie.text.FontFactory.HELVETICA_BOLD, headerFontSize, java.awt.Color.WHITE);
            for (int c = 0; c < m.getColumnCount(); c++) {
                com.lowagie.text.pdf.PdfPCell cell = new com.lowagie.text.pdf.PdfPCell(new com.lowagie.text.Phrase(m.getColumnName(c), headerFont));
                cell.setBackgroundColor(new java.awt.Color(50, 80, 130));
                cell.setPadding(3);
                pdfTable.addCell(cell);
            }

            // Data rows
            com.lowagie.text.Font dataFont = com.lowagie.text.FontFactory.getFont(com.lowagie.text.FontFactory.HELVETICA, dataFontSize);
            for (int r = 0; r < m.getRowCount(); r++) {
                java.awt.Color rowBg = (r % 2 == 0) ? java.awt.Color.WHITE : new java.awt.Color(240, 240, 250);
                for (int c = 0; c < m.getColumnCount(); c++) {
                    Object val = m.getValueAt(r, c);
                    com.lowagie.text.pdf.PdfPCell cell = new com.lowagie.text.pdf.PdfPCell(new com.lowagie.text.Phrase(val == null ? "" : val.toString(), dataFont));
                    cell.setBackgroundColor(rowBg);
                    cell.setPadding(4);
                    pdfTable.addCell(cell);
                }
            }

            document.add(pdfTable);
            document.close();
            AppUsageTracker.recordExport("PDF");
            JOptionPane.showMessageDialog(parent, "Exported to " + fc.getSelectedFile().getName());
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(parent, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private static String escapeCsv(String s) {
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }
}
