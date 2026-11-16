package com.omni.business.face.ide;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * WEB-IDE 配置持久化：运行配置 / JDK·Maven 配置。
 *
 * 存储路径：
 *   ${user.home}/.omni/ide/run-config.properties
 *   ${user.home}/.omni/ide/jdk-maven.properties
 *
 * 使用 JDK 内置 Properties，零外部依赖。
 * 如需改用项目的 config.yaml 体系，替换 load/save 内部实现即可，对外 API 不变。
 */
public final class IdeConfigStore {

    private static final Path DIR = Paths.get(System.getProperty("user.home"), ".omni", "ide");
    private static final Path RUN_FILE = DIR.resolve("run-config.properties");
    private static final Path JDK_FILE = DIR.resolve("jdk-maven.properties");

    private static final List<String> RUN_KEYS = Arrays.asList(
            "mainClass", "vmArgs", "programArgs", "env", "workDir");
    private static final List<String> JDK_KEYS = Arrays.asList(
            "javaHome", "mavenHome", "settingsXml", "localRepo", "mavenOpts");

    private IdeConfigStore() {}

    // ---------------- 运行配置 ----------------
    public static Map<String, Object> loadRunConfig() {
        return load(RUN_FILE, RUN_KEYS);
    }

    public static void saveRunConfig(Map<String, Object> cfg) {
        save(RUN_FILE, cfg);
    }

    // ---------------- JDK / Maven 配置 ----------------
    public static Map<String, Object> loadJdkMaven() {
        return load(JDK_FILE, JDK_KEYS);
    }

    public static void saveJdkMaven(Map<String, Object> cfg) {
        save(JDK_FILE, cfg);
    }

    // ---------------- 内部 ----------------
    private static Map<String, Object> load(Path file, List<String> keys) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (int i = 0; i < keys.size(); i++) out.put(keys.get(i), "");
        if (!Files.isRegularFile(file)) return out;

        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(r);
            for (int i = 0; i < keys.size(); i++) {
                String k = keys.get(i);
                String v = p.getProperty(k);
                if (v != null) out.put(k, v);
            }
        } catch (IOException ignored) {
            // 文件损坏时返回默认空值
        }
        return out;
    }

    private static void save(Path file, Map<String, Object> cfg) {
        try {
            Files.createDirectories(DIR);
            Properties p = new Properties();
            for (Map.Entry<String, Object> e : cfg.entrySet()) {
                if (e.getValue() == null) continue;
                p.setProperty(e.getKey(), String.valueOf(e.getValue()));
            }
            try (Writer w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                p.store(w, "omni IDE config");
            }
        } catch (IOException ex) {
            throw new RuntimeException("save config failed: " + ex.getMessage(), ex);
        }
    }
}

