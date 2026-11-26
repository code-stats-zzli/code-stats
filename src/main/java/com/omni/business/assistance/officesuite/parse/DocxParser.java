package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.xwpf.usermodel.*;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

/** Word 解析器：段落、标题、表格、项目符号 → SuiteDoc。 */
@Component
public class DocxParser implements DocParser {
    static { ParserRegistry.register(new DocxParser()); }

    @Override public SuiteFormat format() { return SuiteFormat.DOCX; }

    @Override
    public SuiteDoc parse(byte[] bytes) throws Exception {
        SuiteDoc doc = new SuiteDoc();
        doc.setSourceFormat("docx");
        try (XWPFDocument word = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            StringBuilder title = new StringBuilder();
            // 段落与表格按文档顺序交替处理
            for (IBodyElement el : word.getBodyElements()) {
                if (el instanceof XWPFParagraph) {
                    XWPFParagraph p = (XWPFParagraph) el;
                    String text = p.getText().trim();
                    if (text.isEmpty()) continue;
                    String style = p.getStyle() == null ? "" : p.getStyle();
                    String num = style.toLowerCase();
                    if (num.contains("title") && title.length() == 0) {
                        title.append(text);
                        doc.add(SuiteBlock.title(text));
                    } else if (num.contains("heading") || num.contains("标题")) {
                        int level = parseLevel(style);
                        doc.add(SuiteBlock.heading(level, text));
                    } else if (p.getNumID() != null) {
                        // 列表项先聚合成一个 list 块
                        addOrMergeList(doc, text);
                    } else {
                        doc.add(SuiteBlock.paragraph(text));
                    }
                } else if (el instanceof XWPFTable) {
                    doc.add(readTable((XWPFTable) el));
                }
            }
            if (title.length() == 0) {
                List<XWPFParagraph> ps = word.getParagraphs();
                if (!ps.isEmpty()) title.append(ps.get(0).getText().trim());
            }
            doc.setTitle(title.toString());
            doc.getMeta().put("paragraphs", word.getParagraphs().size());
            doc.getMeta().put("tables", word.getTables().size());
        }
        return doc;
    }

    private void addOrMergeList(SuiteDoc doc, String text) {
        List<SuiteBlock> blocks = doc.getBlocks();
        if (!blocks.isEmpty() && "list".equals(blocks.get(blocks.size() - 1).getType())) {
            blocks.get(blocks.size() - 1).getItems().add(text);
        } else {
            List<String> items = new ArrayList<>();
            items.add(text);
            doc.add(SuiteBlock.list(items));
        }
    }

    private SuiteBlock readTable(XWPFTable table) {
        List<List<String>> rows = new ArrayList<>();
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) cells.add(cell.getText().trim());
            rows.add(cells);
        }
        boolean header = false;
        if (table.getRows().size() > 0) {
            header = table.getRows().get(0).isRepeatHeader();
        }
        return SuiteBlock.table(rows, header);
    }

    private int parseLevel(String style) {
        for (int i = 1; i <= 6; i++) {
            if (style.contains(" " + i) || style.contains("Heading " + i) || style.contains("标题 " + i)) return i;
        }
        return 1;
    }
}
