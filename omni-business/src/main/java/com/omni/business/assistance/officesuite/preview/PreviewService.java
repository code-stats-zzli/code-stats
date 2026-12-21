package com.omni.business.assistance.officesuite.preview;

import com.omni.business.assistance.directory.service.DirectoryService;
import com.omni.business.assistance.officesuite.convert.DocumentConverter;
import com.omni.business.assistance.officesuite.model.*;
import com.omni.business.assistance.officesuite.parse.ParserRegistry;
import com.omni.framework.ext.converter.ConvertResult;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预览服务：统一走「文件字节 → SuiteDoc → HTML」链路。
 * <p>所有可预览格式先归一为 SuiteDoc，再由 HtmlExporter 生成自包含 HTML，
 * 前端用 iframe.srcdoc 渲染，无需任何第三方 JS 依赖。</p>
 * <p>纯文本类（html/md/txt）也构造成 SuiteDoc 的单个 block，保持一条链路。</p>
 */
@Service
public class PreviewService {
    @Autowired
    private DocumentConverter converter;

    @Autowired
    private DirectoryService directoryService;

    @Autowired
    private DiskBrowseService diskBrowseService;

    /** 支持预览的格式清单（能被归一为 SuiteDoc 的格式） */
    public List<Map<String, Object>> capabilities() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (SuiteFormat f : SuiteFormat.values()) {
            boolean previewable = ParserRegistry.supports(f) || isText(f);
            if (!previewable) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ext", f.ext);
            m.put("label", f.label);
            m.put("mode", ParserRegistry.supports(f) ? "parsed" : "text");
            list.add(m);
        }
        return list;
    }

    /**
     * 按目录路径读取文件并生成预览 HTML。
     * @param rootType 目录根类型：local/resources（项目内），或 disk:&lt;盘符&gt;（全磁盘）
     * @param path     相对 root 的路径（disk 模式下为相对磁盘根的路径）
     * @return 含 success / html / title / format / mode / blocks 的响应 Map
     */
    public Map<String, Object> preview(String rootType, String path) {
        if (path == null || path.trim().isEmpty()) return error("缺少 path 参数");
        String rt = (rootType == null || rootType.trim().isEmpty())
                ? DirectoryService.ROOT_TYPE_LOCAL : rootType;
        String ext = extOf(path);
        SuiteFormat fmt = SuiteFormat.ofExt(ext);
        if (fmt == null) return error("不支持预览的格式: " + ext);

        try {
            byte[] bytes = rt.startsWith("disk:")
                    ? diskBrowseService.readBytes(rt, path)
                    : directoryService.readFileBytes(rt, path);
            SuiteDoc doc;
            String mode;
            if (ParserRegistry.supports(fmt)) {
                // 二进制文档：字节 → SuiteDoc（统一中间模型）
                doc = converter.parse(bytes, fmt);
                mode = "parsed";
            } else if (isText(fmt)) {
                // 纯文本：UTF-8 文本 → SuiteDoc 单块，保持同一链路
                doc = textToDoc(new String(bytes, StandardCharsets.UTF_8), fmt, path);
                mode = "text";
            } else {
                return error("该格式暂不支持预览: " + fmt.label);
            }

            // SuiteDoc → HTML（复用现有导出器，自包含、内嵌 CSS）
            ExportRequest req = new ExportRequest();
            req.setTarget("html");
            req.setTitle(doc.getTitle());
            req.setFileName(baseNameOf(path) + ".html");
            ConvertResult htmlResult = converter.export(doc, req);
            if (!htmlResult.isSuccess()) return error("生成预览 HTML 失败: " + htmlResult.getMessage());

            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("html", htmlResult.getText());
            resp.put("title", doc.getTitle());
            resp.put("format", fmt.ext);
            resp.put("mode", mode);
            resp.put("blocks", doc.getBlocks().size());
            resp.put("meta", doc.getMeta());
            return resp;
        } catch (Exception e) {
            return error("预览失败: " + e.getMessage());
        }
    }

    /** 纯文本 → SuiteDoc：html 作为 code 块保留源；md/txt 作为 paragraph 逐行 */
    private SuiteDoc textToDoc(String text, SuiteFormat fmt, String path) {
        SuiteDoc doc = new SuiteDoc();
        doc.setSourceFormat(fmt.ext);
        doc.setTitle(baseNameOf(path));
        if (fmt == SuiteFormat.HTML) {
            // HTML 源码按 code 块展示，避免执行不可信脚本；保留纯文本语义
            doc.add(SuiteBlock.code(text));
        } else {
            String[] lines = text.split("\\r?\\n", -1);
            for (String line : lines) {
                String s = line.trim();
                if (!s.isEmpty()) doc.add(SuiteBlock.paragraph(s));
            }
        }
        doc.getMeta().put("characters", text.length());
        return doc;
    }

    private boolean isText(SuiteFormat f) {
        return f == SuiteFormat.HTML || f == SuiteFormat.MARKDOWN || f == SuiteFormat.TXT;
    }

    private String extOf(String path) {
        String n = path == null ? "" : path;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(dot + 1).toLowerCase() : "";
    }

    private String baseNameOf(String path) {
        String n = path == null ? "document" : path;
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        if (slash >= 0) n = n.substring(slash + 1);
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    private Map<String, Object> error(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return m;
    }
}
