package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTable;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.util.Units;

import java.awt.Color;
import java.awt.Rectangle;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** PPT 导出器：按块生成幻灯片，标题/表格各占一页，正文多块合并一页。 */
@Component
public class PptxExporter implements DocExporter {
    static { ExporterRegistry.register(new PptxExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.PPTX; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) throws Exception {
        try (XMLSlideShow ppt = new XMLSlideShow(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ppt.setPageSize(new java.awt.Dimension(1280, 720));
            String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
            // 封面
            XSLFSlide cover = ppt.createSlide();
            addTextBox(cover, title == null ? "演示文稿" : title, 80, 250, 1120, 100, 36, true, Color.DARK_GRAY);
            int fontsize = req.getOptions().getFontSize();
            for (SuiteBlock b : doc.getBlocks()) {
                String type = b.getType() == null ? "paragraph" : b.getType().toLowerCase();
                if ("title".equals(type)) continue;
                if ("table".equals(type)) {
                    addTableSlide(ppt, b, fontsize);
                    continue;
                }
                XSLFSlide slide = ppt.createSlide();
                String head = "heading".equals(type) ? BlockSupport.text(b) : "内容";
                addTextBox(slide, head, 60, 40, 1160, 70, "heading".equals(type) ? 26 : 22, true, Color.DARK_GRAY);
                String body = "heading".equals(type) ? "" : renderBody(b);
                if (!body.isEmpty()) addTextBox(slide, body, 60, 130, 1160, 520, fontsize + 6, false, Color.DARK_GRAY);
            }
            ppt.write(out);
            return ConvertResult.okBytes(FormatType.PPTX, out.toByteArray(), fileName(req, "pptx"));
        }
    }

    private void addTableSlide(XMLSlideShow ppt, SuiteBlock b, int fontsize) throws Exception {
        XSLFSlide slide = ppt.createSlide();
        addTextBox(slide, "表格", 60, 30, 1160, 60, 24, true, Color.DARK_GRAY);
        int cols = BlockSupport.columns(b);
        int rows = b.getRows().size();
        if (cols == 0 || rows == 0) return;
        XSLFTable table = slide.createTable(rows, cols);
        table.setAnchor(new Rectangle(60, 110, 1160, Math.min(560, rows * 44)));
        for (int r = 0; r < rows; r++) {
            table.setRowHeight(r, Units.toEMU(36));
            for (int c = 0; c < cols; c++) {
                table.getCell(r, c).setText(BlockSupport.cell(b.getRows().get(r), c));
            }
        }
    }

    private void addTextBox(XSLFSlide slide, String text, int x, int y, int w, int h,
                            int size, boolean bold, Color color) {
        XSLFTextBox box = slide.createTextBox();
        box.setAnchor(new Rectangle(x, y, w, h));
        box.clearText();
        org.apache.poi.xslf.usermodel.XSLFTextParagraph p = box.addNewTextParagraph();
        org.apache.poi.xslf.usermodel.XSLFTextRun run = p.addNewTextRun();
        run.setText(text == null ? "" : text);
        run.setFontSize(Double.valueOf(size));
        run.setBold(bold);
        run.setFontFamily("微软雅黑");
        run.setFontColor(color);
    }

    private String renderBody(SuiteBlock b) {
        switch (b.getType() == null ? "" : b.getType().toLowerCase()) {
            case "list":
                StringBuilder sb = new StringBuilder();
                for (String item : b.getItems()) sb.append("- ").append(item).append("\n");
                return sb.toString();
            case "code": case "quote":
                return BlockSupport.text(b);
            default:
                return BlockSupport.text(b);
        }
    }

    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "presentation";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }
}
