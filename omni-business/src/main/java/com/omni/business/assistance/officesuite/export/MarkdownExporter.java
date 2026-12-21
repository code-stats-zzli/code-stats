package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;

import java.util.List;

/** Markdown 导出器。 */
@Component
public class MarkdownExporter implements DocExporter {
    static { ExporterRegistry.register(new MarkdownExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.MARKDOWN; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) {
        StringBuilder sb = new StringBuilder();
        String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
        if (title != null && !title.isEmpty()) sb.append("# ").append(title).append("\n\n");
        for (SuiteBlock b : doc.getBlocks()) {
            switch (b.getType() == null ? "" : b.getType().toLowerCase()) {
                case "title": break;
                case "heading":
                    int lv = Math.max(1, Math.min(6, b.getLevel()));
                    sb.append("#".repeat(lv)).append(" ").append(BlockSupport.text(b)).append("\n\n");
                    break;
                case "list":
                    for (String item : b.getItems()) sb.append("- ").append(item).append("\n");
                    sb.append("\n");
                    break;
                case "table":
                    List<List<String>> rows = b.getRows();
                    if (!rows.isEmpty()) {
                        for (List<String> row : rows) {
                            sb.append("| ");
                            for (String c : row) sb.append(nullSafe(c)).append(" | ");
                            sb.append("\n");
                        }
                        if (b.isHeaderRow()) {
                            int cols = BlockSupport.columns(b);
                            sb.append("|");
                            for (int i = 0; i < cols; i++) sb.append(" --- |");
                            sb.append("\n");
                        }
                        sb.append("\n");
                    }
                    break;
                case "code":
                    sb.append("```\n").append(BlockSupport.text(b)).append("\n```\n\n");
                    break;
                case "quote":
                    sb.append("> ").append(BlockSupport.text(b)).append("\n\n");
                    break;
                default:
                    sb.append(BlockSupport.text(b)).append("\n\n");
            }
        }
        return ConvertResult.okText(FormatType.MARKDOWN, sb.toString(), fileName(req, "md"));
    }

    private String nullSafe(String s) { return s == null ? "" : s.replace("|", "\\|").replace("\n", " "); }
    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }
}
