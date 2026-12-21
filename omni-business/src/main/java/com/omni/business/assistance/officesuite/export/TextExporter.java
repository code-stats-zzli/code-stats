package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.*;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.ext.converter.FormatType;
import com.omni.framework.spring.annotation.Component;

/** 纯文本导出器。 */
@Component
public class TextExporter implements DocExporter {
    static { ExporterRegistry.register(new TextExporter()); }

    @Override public SuiteFormat format() { return SuiteFormat.TXT; }

    @Override
    public ConvertResult export(SuiteDoc doc, ExportRequest req) {
        StringBuilder sb = new StringBuilder();
        String title = doc.getTitle() != null && !doc.getTitle().isEmpty() ? doc.getTitle() : req.getTitle();
        if (title != null && !title.isEmpty()) sb.append(title).append("\n\n");
        for (SuiteBlock b : doc.getBlocks()) {
            switch (b.getType() == null ? "" : b.getType().toLowerCase()) {
                case "title": break;
                case "heading":
                    sb.append(BlockSupport.text(b)).append("\n");
                    sb.append("─".repeat(Math.min(40, BlockSupport.text(b).length()))).append("\n");
                    break;
                case "list":
                    for (String item : b.getItems()) sb.append("  - ").append(item).append("\n");
                    break;
                case "table":
                    for (java.util.List<String> row : b.getRows()) sb.append(String.join(" | ", row)).append("\n");
                    break;
                default:
                    sb.append(BlockSupport.text(b)).append("\n");
            }
            sb.append("\n");
        }
        return ConvertResult.okText(FormatType.TXT, sb.toString(), fileName(req, "txt"));
    }

    private String fileName(ExportRequest req, String ext) {
        String n = req.getFileName() != null && !req.getFileName().isEmpty() ? req.getFileName() : req.getTitle();
        if (n == null || n.isEmpty()) n = "document";
        return n.endsWith("." + ext) ? n : n + "." + ext;
    }
}
