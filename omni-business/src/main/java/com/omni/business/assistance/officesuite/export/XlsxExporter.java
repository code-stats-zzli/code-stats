package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Excel 导出器：每个 table 块 → 一个 sheet；其余块 → 首个 sheet 的逐行文本。 */
@Component
public class XlsxExporter implements DocExporter {
    static { ExporterRegistry.register(new XlsxExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.XLSX; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle header = wb.createCellStyle();
            Font hf = wb.createFont();
            hf.setBold(true);
            header.setFont(hf);
            header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            int tableCount = 0;
            Sheet main = wb.createSheet(safeSheetName(doc.getTitle(), "Sheet1"));
            int rowIdx = 0;
            for (SuiteBlock b : doc.getBlocks()) {
                if (BlockSupport.is(b, "table")) {
                    Sheet sheet = tableCount == 0 ? main
                            : wb.createSheet(safeSheetName("表格" + (tableCount + 1), "Sheet" + (tableCount + 1)));
                    writeTable(sheet, b, header);
                    tableCount++;
                } else {
                    String line = renderLine(b);
                    if (!line.isEmpty()) {
                        Row row = main.createRow(rowIdx++);
                        row.createCell(0).setCellValue(line);
                    }
                }
            }
            if (tableCount == 0 && rowIdx == 0) {
                main.createRow(0).createCell(0).setCellValue(doc.getTitle());
            }
            wb.write(out);
            return ConvertResult.okBytes(FormatType.XLSX, out.toByteArray(), fileName(req, "xlsx"));
        }
    }

    private void writeTable(Sheet sheet, SuiteBlock b, CellStyle header) {
        List<List<String>> rows = b.getRows();
        for (int r = 0; r < rows.size(); r++) {
            Row row = sheet.createRow(r);
            for (int c = 0; c < rows.get(r).size(); c++) {
                Cell cell = row.createCell(c);
                cell.setCellValue(BlockSupport.cell(rows.get(r), c));
                if (r == 0 && b.isHeaderRow()) cell.setCellStyle(header);
            }
        }
        int cols = BlockSupport.columns(b);
        for (int c = 0; c < cols; c++) sheet.autoSizeColumn(c);
    }

    private String renderLine(SuiteBlock b) {
        switch (b.getType() == null ? "" : b.getType().toLowerCase()) {
            case "title": case "heading":
                return "#".repeat(Math.max(1, Math.min(6, b.getLevel()))) + " " + BlockSupport.text(b);
            case "list":
                return String.join("  |  ", b.getItems());
            case "code": case "quote":
                return BlockSupport.text(b);
            default:
                return BlockSupport.text(b);
        }
    }

    private String safeSheetName(String name, String fallback) {
        if (name == null || name.trim().isEmpty()) return fallback;
        return name.replaceAll("[\\\\/*?:\\ \\[\\]]", "_").substring(0, Math.min(31, name.length()));
    }

    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }
}
