package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;


/** PDF 解析器：PDFBox 抽取全文，按行归类为标题/段落。 */
@Component
public class PdfParser implements DocParser {
    static { ParserRegistry.register(new PdfParser()); }

    @Override public SuiteFormat format() { return SuiteFormat.PDF; }

    @Override
    public SuiteDoc parse(byte[] bytes) throws Exception {
        SuiteDoc doc = new SuiteDoc();
        doc.setSourceFormat("pdf");
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(pdf);
            String[] lines = text.split("\\r?\\n");
            int paragraphs = 0;
            for (String line : lines) {
                String s = line.trim();
                if (s.isEmpty()) continue;
                if (s.length() <= 40 && !s.endsWith("。") && !s.endsWith(".")) {
                    doc.add(SuiteBlock.heading(2, s));
                } else {
                    doc.add(SuiteBlock.paragraph(s));
                    paragraphs++;
                }
            }
            doc.setTitle(firstNonEmpty(lines));
            doc.getMeta().put("pages", pdf.getNumberOfPages());
            doc.getMeta().put("characters", text.length());
            doc.getMeta().put("paragraphs", paragraphs);
        }
        return doc;
    }

    private String firstNonEmpty(String[] lines) {
        if (lines != null) for (String l : lines) {
            String s = l.trim();
            if (!s.isEmpty()) return s;
        }
        return "PDF 文档";
    }
}
