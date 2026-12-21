package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** PDF 导出器：自动嵌入中文字体（系统 TTF/OTF），逐块排版并自动分页。 */
@Component
public class PdfExporter implements DocExporter {
    static { ExporterRegistry.register(new PdfExporter()); }

    private static final String[] CJK_FONTS = {
            "C:/Windows/Fonts/simhei.ttf", "C:/Windows/Fonts/msyh.ttc", "C:/Windows/Fonts/simsun.ttc",
            "/System/Library/Fonts/PingFang.ttc", "/usr/share/fonts/truetype/wqy/wqy-microhei.ttc"
    };

    @Override public SuiteFormat format() { return SuiteFormat.PDF; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) throws Exception {
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDFont font = loadFont(pdf, req.getOptions().getFont());
            PDFont boldFont = font; // TTC 同一字族，粗体用 setFont 即可；字体本项目保持简洁
            Layout layout = new Layout(pdf, font, req.getOptions().getFontSize());
            String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
            if (title != null && !title.isEmpty()) {
                layout.newPageIfNeeded(60);
                layout.writeCentered(title, req.getOptions().getFontSize() + 10, boldFont);
                layout.space(16);
            }
            for (SuiteBlock b : doc.getBlocks()) {
                String type = b.getType() == null ? "paragraph" : b.getType().toLowerCase();
                switch (type) {
                    case "title": break;
                    case "heading":
                        layout.newPageIfNeeded(44);
                        layout.writeText(BlockSupport.text(b), Math.max(13, req.getOptions().getFontSize() + 2), boldFont, 16);
                        layout.space(6);
                        break;
                    case "list":
                        for (String item : b.getItems()) {
                            layout.newPageIfNeeded(24);
                            layout.writeText("- " + item, req.getOptions().getFontSize(), font, 12);
                        }
                        layout.space(6);
                        break;
                    case "table":
                        writeTable(layout, b, font, req.getOptions().getFontSize());
                        break;
                    case "code": case "quote":
                        layout.writeText(BlockSupport.text(b), req.getOptions().getFontSize() - 1, font, 8);
                        break;
                    default:
                        layout.writeText(BlockSupport.text(b), req.getOptions().getFontSize(), font, 6);
                }
            }
            layout.close();
            pdf.save(out);
            return ConvertResult.okBytes(FormatType.PDF, out.toByteArray(), fileName(req, "pdf"));
        }
    }

    private void writeTable(Layout layout, SuiteBlock b, PDFont font, int size) throws Exception {
        List<List<String>> rows = b.getRows();
        if (rows.isEmpty()) return;
        int cols = BlockSupport.columns(b);
        if (cols == 0) return;
        int[] widths = new int[cols];
        java.util.Arrays.fill(widths, Math.max(70, (int) (layout.contentWidth() / cols)));
        for (List<String> row : rows) {
            for (int c = 0; c < Math.min(cols, row.size()); c++) {
                widths[c] = Math.min(300, Math.max(widths[c], (int) Math.ceil(font.getStringWidth(BlockSupport.cell(row, c)) / 1000 * size) + 16));
            }
        }
        for (int r = 0; r < rows.size(); r++) {
            layout.newPageIfNeeded(size + 14);
            List<String> cells = new ArrayList<>();
            for (int c = 0; c < cols; c++) cells.add(BlockSupport.cell(rows.get(r), c));
            layout.writeRow(cells, widths, size, font, r == 0 && b.isHeaderRow());
        }
        layout.space(8);
    }

    private PDFont loadFont(PDDocument pdf, String preferred) {
        if (preferred != null && !preferred.isEmpty()) {
            PDFont f = tryLoad(pdf, preferred);
            if (f != null) return f;
        }
        for (String path : CJK_FONTS) {
            PDFont f = tryLoad(pdf, path);
            if (f != null) return f;
        }
        throw new IllegalStateException("未找到可用的中文字体，无法导出 PDF");
    }

    private PDFont tryLoad(PDDocument pdf, String path) {
        File file = new File(path);
        if (!file.isFile()) return null;
        try {
            // 用 File 重载：PDFBox 内部以 RandomAccessRead 管理，随 PDDocument 一起关闭
            return PDType0Font.load(pdf, file);
        } catch (Exception ignored) { return null; }
    }

    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }

    /** 简单排版器：维护当前页、y 坐标，文本按宽度折行，超界自动换页。 */
    private static class Layout {
        private final PDDocument pdf;
        private final PDFont font;
        private final int baseSize;
        private PDPage page;
        private PDPageContentStream cs;
        private float y;
        private static final float LEFT = 56, TOP = 56, BOTTOM = 56;

        Layout(PDDocument pdf, PDFont font, int baseSize) throws Exception {
            this.pdf = pdf; this.font = font; this.baseSize = baseSize;
            newPage();
        }

        private void newPage() throws Exception {
            if (cs != null) { cs.close(); }
            page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);
            cs = new PDPageContentStream(pdf, page);
            y = page.getMediaBox().getHeight() - TOP;
        }

        float contentWidth() { return page.getMediaBox().getWidth() - LEFT - BOTTOM; }

        void newPageIfNeeded(float need) throws Exception {
            if (y - need < BOTTOM) newPage();
        }

        void space(float pt) { y -= pt; }

        void writeCentered(String text, int size, PDFont f) throws Exception {
            float width = f.getStringWidth(text) / 1000 * size;
            float x = (page.getMediaBox().getWidth() - width) / 2;
            cs.beginText();
            cs.setFont(f, size);
            cs.newLineAtOffset(Math.max(LEFT, x), y - size);
            cs.showText(text);
            cs.endText();
            y -= size + 8;
        }

        void writeText(String text, int size, PDFont f, float gap) throws Exception {
            if (text == null || text.isEmpty()) { y -= gap; return; }
            for (String line : wrap(text, f, size, contentWidth())) {
                newPageIfNeeded(size + 6);
                cs.beginText();
                cs.setFont(f, size);
                cs.newLineAtOffset(LEFT, y - size);
                cs.showText(line);
                cs.endText();
                y -= size + 5;
            }
            y -= gap;
        }

        void writeRow(List<String> cells, int[] widths, int size, PDFont f, boolean header) throws Exception {
            float rowH = size + 12;
            cs.setStrokingColor(0.75f, 0.75f, 0.75f);
            float x = LEFT;
            for (int c = 0; c < cells.size(); c++) {
                String cell = clip(cells.get(c), f, size, widths[c] - 12);
                float cy = y - size;
                if (header) {
                    cs.setNonStrokingColor(0.93f, 0.93f, 0.93f);
                    cs.addRect(x, cy - 4, widths[c], rowH);
                    cs.fill();
                    cs.setNonStrokingColor(0, 0, 0);
                }
                cs.beginText();
                cs.setFont(f, size);
                cs.newLineAtOffset(x + 6, cy);
                cs.showText(cell);
                cs.endText();
                x += widths[c];
            }
            y -= rowH;
        }

        private List<String> wrap(String text, PDFont f, int size, float maxWidth) throws Exception {
            List<String> lines = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            for (char ch : text.toCharArray()) {
                if (ch == '\n') { lines.add(cur.toString()); cur.setLength(0); continue; }
                String candidate = cur.toString() + ch;
                if (!cur.isEmpty() && f.getStringWidth(candidate) / 1000 * size > maxWidth) {
                    lines.add(cur.toString());
                    cur.setLength(0);
                    cur.append(ch);
                } else cur.append(ch);
            }
            if (cur.length() > 0) lines.add(cur.toString());
            return lines.isEmpty() ? java.util.Collections.singletonList("") : lines;
        }

        private String clip(String s, PDFont f, int size, float maxWidth) throws Exception {
            if (s == null) return "";
            if (f.getStringWidth(s) / 1000 * size <= maxWidth) return s;
            StringBuilder sb = new StringBuilder();
            for (char ch : s.toCharArray()) {
                if (f.getStringWidth(sb.toString() + ch) / 1000 * size > maxWidth - 10) break;
                sb.append(ch);
            }
            return sb + "…";
        }

        void close() throws Exception {
            if (cs != null) { cs.close(); cs = null; }
        }
    }
}
