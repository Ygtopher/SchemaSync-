package com.dbtool.core.export;

import com.dbtool.core.query.QueryResult;
import com.dbtool.core.query.RowData;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class ExcelExporter implements DataExporter {
    @Override
    public ExportFormat getFormat() { return ExportFormat.EXCEL_XLSX; }

    @Override
    public ExportResult export(QueryResult queryResult, File destinationFile, ExportOptions options) throws IOException {
        long start = System.currentTimeMillis();
        try (Workbook workbook = new SXSSFWorkbook(100)) {
            Sheet sheet = workbook.createSheet(options != null ? options.getTableName() : "Data");
            int rowIdx = 0;

            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            if (options == null || options.isIncludeHeaders()) {
                Row headerRow = sheet.createRow(rowIdx++);
                for (int i = 0; i < queryResult.getColumnNames().size(); i++) {
                    Cell cell = headerRow.createCell(i);
                    cell.setCellValue(queryResult.getColumnNames().get(i));
                    cell.setCellStyle(headerStyle);
                }
            }

            for (RowData r : queryResult.getRows()) {
                Row row = sheet.createRow(rowIdx++);
                for (int i = 0; i < r.size(); i++) {
                    Cell cell = row.createCell(i);
                    Object val = r.getValue(i);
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
                        if (s.length() > 32767) {
                            s = s.substring(0, 32764) + "...";
                        }
                        cell.setCellValue(s);
                    }
                }
            }

// Auto-size removed for performance

            try (FileOutputStream fos = new FileOutputStream(destinationFile)) {
                workbook.write(fos);
            }
        }
        return new ExportResult(destinationFile, queryResult.getRowCount(), destinationFile.length(), System.currentTimeMillis() - start);
    }
}
