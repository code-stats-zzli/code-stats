package com.omni.business.assistance.officesuite.export;

import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 导出器注册表：静态注册 + 懒加载类初始化。 */
@Component
public final class ExporterRegistry {
    private static final Map<SuiteFormat, DocExporter> EXPORTERS = new LinkedHashMap<>();

    public static void register(DocExporter e) { EXPORTERS.put(e.format(), e); }

    public static DocExporter get(SuiteFormat f) {
        if (f == null) return null;
        DocExporter e = EXPORTERS.get(f);
        if (e != null) return e;
        ensureLoaded();
        return EXPORTERS.get(f);
    }

    private static volatile boolean loaded = false;
    private static void ensureLoaded() {
        if (loaded) return;
        synchronized (ExporterRegistry.class) {
            if (loaded) return;
            try {
                Class.forName(DocxExporter.class.getName());
                Class.forName(XlsxExporter.class.getName());
                Class.forName(PptxExporter.class.getName());
                Class.forName(PdfExporter.class.getName());
                Class.forName(HtmlExporter.class.getName());
                Class.forName(MarkdownExporter.class.getName());
                Class.forName(TextExporter.class.getName());
            } catch (Throwable ignored) {}
            loaded = true;
        }
    }

    public static boolean supports(SuiteFormat f) { return get(f) != null; }
    public static Map<SuiteFormat, DocExporter> all() {
        ensureLoaded();
        return new LinkedHashMap<>(EXPORTERS);
    }
}
