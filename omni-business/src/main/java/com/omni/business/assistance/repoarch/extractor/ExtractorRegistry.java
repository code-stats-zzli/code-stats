package com.omni.business.assistance.repoarch.extractor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 提取器注册表：按文件扩展名分发到对应语言的正则提取器。
 * 新增语言只需在此注册，符合开放-封闭原则。
 */
public final class ExtractorRegistry {

    private static final Map<String, ImportExtractor> BY_LANG = new HashMap<>();
    private static final Map<String, String> EXT_LANG = new HashMap<>();

    static {
        // Java：import x.y.Z; / import static x.y.Z.m;
        reg("java", new RegexImportExtractor()
                .rule("^\\s*import\\s+(?:static\\s+)?([\\w.]+)\\s*;", 1));

        // JS / TS：import ... from 'x' / require('x') / import('x') / export ... from 'x'
        ImportExtractor js = new RegexImportExtractor()
                .rule("(?:import|export)[^;\\n]*?from\\s*['\"]([^'\"]+)['\"]", 1)
                .rule("\\brequire\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)", 1)
                .rule("\\bimport\\s*\\(\\s*['\"]([^'\"]+)['\"]\\s*\\)", 1)
                .rule("^\\s*import\\s*['\"]([^'\"]+)['\"]", 1);
        reg("js", js);
        reg("jsx", js);
        reg("ts", js);
        reg("tsx", js);
        reg("vue", js);

        // Python：import x.y / from x.y import z
        reg("py", new RegexImportExtractor()
                .rule("^\\s*from\\s+([\\w.]+)\\s+import\\s", 1)
                .rule("^\\s*import\\s+([\\w.]+)", 1));

        // Go：import "x" / import ( "x" ... )  —— 抓所有引号路径
        reg("go", new RegexImportExtractor()
                .rule("^\\s*(?:import\\s+)?[\\w.\\s]*\"([^\"]+)\"", 1)
                .rule("^\\s*import\\s+\"([^\"]+)\"", 1));

        // C / C++：#include <x> / "x"
        ImportExtractor c = new RegexImportExtractor()
                .rule("^\\s*#\\s*include\\s*[<\"]([^>\"]+)[>\"]", 1);
        reg("c", c);
        reg("cpp", c);
        reg("h", c);
        reg("hpp", c);

        // C#：using x.y;
        reg("cs", new RegexImportExtractor()
                .rule("^\\s*using\\s+([\\w.]+)\\s*;", 1));

        // PHP：use x\y; / require 'x' / include_once "x"
        reg("php", new RegexImportExtractor()
                .rule("^\\s*use\\s+([\\w\\\\]+)\\s*;", 1)
                .rule("\\b(?:require|include)(?:_once)?\\s*\\(?\\s*['\"]([^'\"]+)['\"]", 1));

        // Ruby：require 'x'
        reg("rb", new RegexImportExtractor()
                .rule("\\brequire(?:_relative)?\\s*['\"]([^'\"]+)['\"]", 1));

        // Rust：use x::y;
        reg("rs", new RegexImportExtractor()
                .rule("^\\s*use\\s+([\\w:]+)\\s*;", 1));

        // SQL：不提取 import（保留语言识别）
        reg("sql", new RegexImportExtractor());
    }

    private static void reg(String lang, ImportExtractor ex) {
        BY_LANG.put(lang, ex);
        EXT_LANG.put("." + lang, lang);
    }
    static {
        // 额外扩展名别名
        EXT_LANG.put(".mermaid", "js");
    }

    private ExtractorRegistry() {}

    /** 由文件名得到语言（lang id），非源码返回 null */
    public static String languageOf(String fileName) {
        String ext = extensionOf(fileName);
        return EXT_LANG.get(ext);
    }

    public static String extensionOf(String fileName) {
        int i = fileName.lastIndexOf('.');
        return i >= 0 ? fileName.substring(i).toLowerCase(Locale.ROOT) : "";
    }

    /** 提取导入目标；无匹配提取器返回空列表 */
    public static List<String> extract(String lang, String content) {
        ImportExtractor ex = BY_LANG.get(lang);
        return ex == null ? new ArrayList<>() : ex.extract(content);
    }

    /** 默认支持的扩展名（用于前端配置展示） */
    public static List<String> supportedExtensions() {
        return new ArrayList<>(EXT_LANG.keySet());
    }
}
