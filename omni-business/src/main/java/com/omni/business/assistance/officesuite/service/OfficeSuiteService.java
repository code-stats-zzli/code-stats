package com.omni.business.assistance.officesuite.service;

import com.omni.business.assistance.officesuite.convert.DocumentConverter;
import com.omni.business.assistance.officesuite.export.ExporterRegistry;
import com.omni.business.assistance.officesuite.model.*;
import com.omni.business.assistance.officesuite.parse.ParserRegistry;
import com.omni.common.converter.TempFileManager;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** OfficeSuite 门面服务：能力清单、解析、导出、转换、结果落盘。 */
@Service
public class OfficeSuiteService {
    @Autowired
    private DocumentConverter converter;

    /** 支持的格式清单（含 parse/export 能力标记） */
    public List<Map<String, Object>> capabilities() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SuiteFormat f : SuiteFormat.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ext", f.ext);
            m.put("label", f.label);
            m.put("parse", ParserRegistry.supports(f));
            m.put("export", ExporterRegistry.supports(f));
            list.add(m);
        }
        return list;
    }

    /** 解析：返回 SuiteDoc */
    public SuiteDoc parse(byte[] bytes, String sourceExt) throws Exception {
        SuiteFormat source = SuiteFormat.ofExt(sourceExt);
        if (source == null) throw new IllegalArgumentException("无效源格式: " + sourceExt);
        return converter.parse(bytes, source);
    }

    /** 导出（元素 → 文件）：返回落盘后的结果描述 */
    public Map<String, Object> export(ExportRequest req) throws Exception {
        SuiteDoc doc = new SuiteDoc();
        doc.setTitle(req.getTitle());
        doc.setBlocks(req.getBlocks());
        return store(converter.export(doc, req));
    }

    /** 转换（解析 → 导出）：返回落盘结果 + 解析摘要 */
    public Map<String, Object> convert(byte[] bytes, String sourceExt, ExportRequest req) throws Exception {
        SuiteFormat source = SuiteFormat.ofExt(sourceExt);
        if (source == null) return error("无效源格式: " + sourceExt);
        ConvertResult result = converter.convert(bytes, source, req);
        if (!result.isSuccess()) return error(result.getMessage());
        Map<String, Object> resp = store(result);
        try {
            SuiteDoc parsed = converter.parse(bytes, source);
            resp.put("parsed", summary(parsed));
        } catch (Exception ignored) {
            resp.put("parsed", null);
        }
        return resp;
    }

    /** 结果落盘为下载链接 */
    private Map<String, Object> store(ConvertResult result) throws Exception {
        if (result == null || !result.isSuccess()) return error(result == null ? "结果为空" : result.getMessage());
        String stored = TempFileManager.store(result);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("storedName", stored);
        m.put("fileName", result.getSuggestedFileName());
        m.put("targetType", result.getTargetType().ext);
        m.put("size", result.size());
        if (result.getText() != null) m.put("text", result.getText());
        m.put("downloadUrl", "/converter/api/download?name=" + java.net.URLEncoder.encode(stored, "UTF-8"));
        return m;
    }

    private Map<String, Object> summary(SuiteDoc doc) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", doc.getTitle());
        m.put("sourceFormat", doc.getSourceFormat());
        m.put("blocks", doc.getBlocks().size());
        m.put("meta", doc.getMeta());
        return m;
    }

    private Map<String, Object> error(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return m;
    }
}
