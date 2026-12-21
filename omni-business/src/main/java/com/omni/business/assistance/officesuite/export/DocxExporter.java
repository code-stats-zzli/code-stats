package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.xwpf.usermodel.*;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Word 导出器：标题/段落/列表/表格/引用/代码 → docx。 */
@Component
public class DocxExporter implements DocExporter {
    static { ExporterRegistry.register(new DocxExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.DOCX; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) throws Exception {
        try (XWPFDocument word = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String font = req.getOptions().getFont();
            int size = req.getOptions().getFontSize();
            String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
            if (title != null && !title.isEmpty()) {
                XWPFParagraph tp = word.createParagraph();
                tp.setAlignment(ParagraphAlignment.CENTER);
                XWPFRun tr = tp.createRun();
                tr.setText(title);
                tr.setBold(true);
                tr.setFontSize(size + 8);
                tr.setFontFamily(font);
            }
            for (SuiteBlock b : doc.getBlocks()) {
                String type = b.getType() == null ? "paragraph" : b.getType().toLowerCase();
                switch (type) {
                    case "title":
                        break; // 已在顶部输出
                    case "heading":
                        XWPFParagraph hp = word.createParagraph();
                        XWPFRun hr = hp.createRun();
                        hr.setText(BlockSupport.text(b));
                        hr.setBold(true);
                        hr.setFontSize(Math.max(size, 12) + Math.max(0, 4 - b.getLevel()));
                        hr.setFontFamily(font);
                        break;
                    case "list":
                        for (String item : b.getItems()) {
                            XWPFParagraph lp = word.createParagraph();
                            lp.setStyle("ListParagraph");
                            XWPFRun lr = lp.createRun();
                            lr.setText("- " + item);
                            lr.setFontSize(size);
                            lr.setFontFamily(font);
                        }
                        break;
                    case "table":
                        writeTable(word, b, font, size);
                        break;
                    case "code":
                        XWPFParagraph cp = word.createParagraph();
                        XWPFRun cr = cp.createRun();
                        cr.setText(BlockSupport.text(b));
                        cr.setFontFamily("Consolas");
                        cr.setFontSize(size - 1);
                        break;
                    case "quote":
                        XWPFParagraph qp = word.createParagraph();
                        qp.setIndentationLeft(400);
                        XWPFRun qr = qp.createRun();
                        qr.setText("「" + BlockSupport.text(b) + "」");
                        qr.setItalic(true);
                        qr.setFontSize(size);
                        qr.setFontFamily(font);
                        break;
                    default:
                        XWPFParagraph pp = word.createParagraph();
                        XWPFRun pr = pp.createRun();
                        pr.setText(BlockSupport.text(b));
                        pr.setFontSize(size);
                        pr.setFontFamily(font);
                }
            }
            word.write(out);
            return ConvertResult.okBytes(FormatType.DOCX, out.toByteArray(), fileName(req, "docx"));
        }
    }

    private void writeTable(XWPFDocument word, SuiteBlock b, String font, int size) {
        int cols = BlockSupport.columns(b);
        if (cols == 0) return;
        List<List<String>> rows = b.getRows();
        XWPFTable table = word.createTable(rows.size(), cols);
        table.setInsideHBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "CCCCCC");
        table.setInsideVBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "CCCCCC");
        table.setBottomBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "CCCCCC");
        table.setTopBorder(XWPFTable.XWPFBorderType.SINGLE, 4, 0, "CCCCCC");
        for (int r = 0; r < rows.size(); r++) {
            for (int c = 0; c < cols; c++) {
                XWPFTableCell cell = table.getRow(r).getCell(c);
                cell.setText(BlockSupport.cell(rows.get(r), c));
                if (r == 0 && b.isHeaderRow()) {
                    for (XWPFParagraph p : cell.getParagraphs()) {
                        for (XWPFRun run : p.getRuns()) { run.setBold(true); run.setFontFamily(font); run.setFontSize(size); }
                    }
                }
            }
        }
    }

    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return (n.endsWith("." + ext) ? n : n + "." + ext);
    }
}
