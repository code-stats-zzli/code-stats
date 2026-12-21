package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;

import java.util.List;

/** HTML 导出器：生成自包含 HTML（内嵌 CSS，可离线打开）。 */
@Component
public class HtmlExporter implements DocExporter {
    static { ExporterRegistry.register(new HtmlExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.HTML; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">");
        sb.append("<title>").append(esc(doc.getTitle())).append("</title><style>");
        sb.append("body{font-family:").append(req.getOptions().getFont())
          .append(",sans-serif;max-width:860px;margin:40px auto;padding:0 24px;color:#222;line-height:1.7}")
          .append("h1{text-align:center}h2,h3{border-bottom:1px solid #eee;padding-bottom:6px}")
          .append("pre{background:#f6f6f6;padding:12px;border-radius:6px;overflow:auto}")
          .append("blockquote{border-left:3px solid #B9CEEA;padding-left:12px;color:#555}")
          .append("table{border-collapse:collapse;width:100%;margin:12px 0}")
          .append("td,th{border:1px solid #ddd;padding:7px 10px}th{background:#f2f4ff}")
          .append("</style></head><body>");
        String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
        if (title != null && !title.isEmpty()) sb.append("<h1>").append(esc(title)).append("</h1>");
        for (SuiteBlock b : doc.getBlocks()) {
            switch (b.getType() == null ? "" : b.getType().toLowerCase()) {
                case "title": break;
                case "heading":
                    int lv = Math.max(2, Math.min(6, b.getLevel()));
                    sb.append("<h").append(lv).append(">").append(esc(BlockSupport.text(b))).append("</h").append(lv).append(">");
                    break;
                case "list":
                    sb.append("<ul>");
                    for (String item : b.getItems()) sb.append("<li>").append(esc(item)).append("</li>");
                    sb.append("</ul>");
                    break;
                case "table":
                    sb.append("<table>");
                    List<List<String>> rows = b.getRows();
                    for (int r = 0; r < rows.size(); r++) {
                        String tag = (r == 0 && b.isHeaderRow()) ? "th" : "td";
                        sb.append("<tr>");
                        for (String c : rows.get(r)) sb.append("<").append(tag).append(">").append(esc(c)).append("</").append(tag).append(">");
                        sb.append("</tr>");
                    }
                    sb.append("</table>");
                    break;
                case "code":
                    sb.append("<pre>").append(esc(BlockSupport.text(b))).append("</pre>");
                    break;
                case "quote":
                    sb.append("<blockquote>").append(esc(BlockSupport.text(b))).append("</blockquote>");
                    break;
                default:
                    sb.append("<p>").append(esc(BlockSupport.text(b))).append("</p>");
            }
        }
        sb.append("</body></html>");
        return ConvertResult.okText(FormatType.HTML, sb.toString(), fileName(req, "html"));
    }

    private String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }
}
