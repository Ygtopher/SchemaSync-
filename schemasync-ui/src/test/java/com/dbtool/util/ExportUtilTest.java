package com.dbtool.util;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Automated tests verifying Apache POI SXSSF Excel (.xlsx) export compatibility
 * inside schemasync-ui (guards against commons-compress version mismatch regressions).
 *
 * Created & Developed by: NSENGIYUMVA Christophe
 * Copyright (C) 2026 NSENGIYUMVA Christophe. All rights reserved.
 */
public class ExportUtilTest {

    @TempDir
    Path tempDir;

    @Test
    void testExportExcelToFileProducesValidReadableXlsx() throws Exception {
        DefaultTableModel model = new DefaultTableModel(new Object[]{"id", "name", "amount", "active", "notes"}, 0);
        String hugeBlob = "A".repeat(40000);
        model.addRow(new Object[]{1, "Alice", 125.50, true, "Normal note"});
        model.addRow(new Object[]{2, "Bob", 0.0, false, null});
        model.addRow(new Object[]{3, "Huge", 99, true, hugeBlob});

        JTable table = new JTable(model);
        File xlsxFile = tempDir.resolve("query_results.xlsx").toFile();

        int exportedRows = ExportUtil.exportExcelToFile(table, xlsxFile);
        assertEquals(3, exportedRows);
        assertTrue(xlsxFile.exists() && xlsxFile.length() > 0, "Exported .xlsx file must exist and be non-empty");

        try (FileInputStream fis = new FileInputStream(xlsxFile);
             XSSFWorkbook wb = new XSSFWorkbook(fis)) {
            Sheet sheet = wb.getSheet("Data");
            assertNotNull(sheet);
            assertEquals("id", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("name", sheet.getRow(0).getCell(1).getStringCellValue());

            Row r1 = sheet.getRow(1);
            assertEquals(1.0, r1.getCell(0).getNumericCellValue());
            assertEquals("Alice", r1.getCell(1).getStringCellValue());
            assertEquals(125.50, r1.getCell(2).getNumericCellValue());
            assertTrue(r1.getCell(3).getBooleanCellValue());

            Row r2 = sheet.getRow(2);
            assertEquals("", r2.getCell(4).getStringCellValue());

            Row r3 = sheet.getRow(3);
            String notes = r3.getCell(4).getStringCellValue();
            assertEquals(32767, notes.length(), "Over-limit strings must be safely truncated to Excel max cell length");
            assertTrue(notes.endsWith("..."));
        }
    }
}
