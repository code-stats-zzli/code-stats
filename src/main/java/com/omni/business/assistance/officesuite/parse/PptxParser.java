package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteBlock;
import com.omni.business.assistance.officesuite.model.SuiteDoc;
import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;

import java.io.ByteArrayInputStream;
import java.util.List;

/** PPT 解析器：每页 → 标题块 + 文本块 + 表格块。 */
@Component
public class PptxParser implements DocParser {
    static { ParserRegistry.register(new PptxParser()); }

    @Override public SuiteFormat format() { return SuiteFormat.PPTX; }

    @Override
    public SuiteDoc parse(byte[] bytes) throws Exception {
        SuiteDoc doc = new SuiteDoc();
        doc.setSourceFormat("pptx");
        try (XMLSlideShow ppt = new XMLSlideShow(new ByteArrayInputStream(bytes))) {
            List<XSLFSlide> slides = ppt.getSlides();
            if (!slides.isEmpty()) doc.setTitle("演示文稿（" + slides.size() + " 页）");
            for (int i = 0; i < slides.size(); i++) {
                XSLFSlide slide = slides.get(i);
                doc.add(SuiteBlock.heading(2, "第 " + (i + 1) + " 页"));
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape) {
                        String text = ((XSLFTextShape) shape).getText().trim();
                        if (text.isEmpty()) continue;
                        doc.add(SuiteBlock.paragraph(text));
                    }
                }
            }
            doc.getMeta().put("slides", slides.size());
        }
        return doc;
    }
}
