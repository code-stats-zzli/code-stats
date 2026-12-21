package com.omni.business.assistance.officesuite.convert;

import com.omni.business.assistance.officesuite.export.ExporterRegistry;
import com.omni.business.assistance.officesuite.model.*;
import com.omni.business.assistance.officesuite.parse.ParserRegistry;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.spring.annotation.Component;

/**
 * 转换编排：parse(源格式) → SuiteDoc → export(目标格式)。
 * <p>任意 supported 源 → 任意 supported 目标，无需两两实现。</p>
 */
@Component
public class DocumentConverter {

    /** 把已解析的 SuiteDoc 导出为目标格式 */
    public ConvertResult export(SuiteDoc doc, ExportRequest req) {
        SuiteFormat target = SuiteFormat.ofExt(req.getTarget());
        if (target == null) return ConvertResult.error("无效的目标格式: " + req.getTarget());
        if (!ExporterRegistry.supports(target)) return ConvertResult.error("不支持的导出格式: " + target.label);
        if (doc == null) doc = new SuiteDoc();
        // 元素直出场景：doc 无块时用请求里的元素数组（转换场景 doc 已带解析块）
        if (doc.getBlocks().isEmpty() && req.getBlocks() != null && !req.getBlocks().isEmpty()) {
            doc.setBlocks(req.getBlocks());
            if ((doc.getTitle() == null || doc.getTitle().isEmpty())) doc.setTitle(req.getTitle());
        }
        try {
            return ExporterRegistry.get(target).export(doc, req);
        } catch (Exception e) {
            return ConvertResult.error("导出失败: " + e.getMessage());
        }
    }

    /** 解析字节流为 SuiteDoc */
    public SuiteDoc parse(byte[] bytes, SuiteFormat source) throws Exception {
        if (source == null || !ParserRegistry.supports(source))
            throw new IllegalArgumentException("不支持的解析格式: " + (source == null ? "未知" : source.label));
        return ParserRegistry.get(source).parse(bytes);
    }

    /** 完整转换：先解析再导出 */
    public ConvertResult convert(byte[] bytes, SuiteFormat source, ExportRequest req) {
        if (source == null || !source.parseable) return ConvertResult.error("源格式不支持解析");
        try {
            SuiteDoc doc = parse(bytes, source);
            return export(doc, req);
        } catch (IllegalArgumentException e) {
            return ConvertResult.error(e.getMessage());
        } catch (Exception e) {
            return ConvertResult.error("解析失败: " + e.getMessage());
        }
    }
}
