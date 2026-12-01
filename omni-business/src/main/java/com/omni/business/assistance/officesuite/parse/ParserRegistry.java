package com.omni.business.assistance.officesuite.parse;

import com.omni.business.assistance.officesuite.model.SuiteFormat;
import com.omni.framework.spring.annotation.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 解析器注册表：由各解析器静态注册，避免依赖 IoC 扫描顺序。 */
@Component
public final class ParserRegistry {
    private static final Map<SuiteFormat, DocParser> PARSERS = new LinkedHashMap<>();

    public static void register(DocParser parser) {
        PARSERS.put(parser.format(), parser);
    }

    public static DocParser get(SuiteFormat format) {
        if (format == null) return null;
        DocParser p = PARSERS.get(format);
        if (p != null) return p;
        // 懒加载：确保类被引用时完成静态注册
        ensureLoaded();
        return PARSERS.get(format);
    }

    private static volatile boolean loaded = false;
    private static void ensureLoaded() {
        if (loaded) return;
        synchronized (ParserRegistry.class) {
            if (loaded) return;
            try {
                Class.forName(DocxParser.class.getName());
                Class.forName(XlsxParser.class.getName());
                Class.forName(PptxParser.class.getName());
                Class.forName(PdfParser.class.getName());
            } catch (Throwable ignored) {}
            loaded = true;
        }
    }

    public static boolean supports(SuiteFormat format) { return get(format) != null; }

    public static Map<SuiteFormat, DocParser> all() {
        ensureLoaded();
        return new LinkedHashMap<>(PARSERS);
    }
}
