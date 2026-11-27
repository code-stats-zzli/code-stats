package com.omni.framework.spring.config;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

/**
 * 配置加载器。
 *
 * <p><b>唯一配置源：{@code src/main/resources/application.properties}（属性配置）</b></p>
 * <ul>
 *   <li>启动时先加载 classpath 内置的 application.properties 作为默认值；</li>
 *   <li>再读取项目源码目录下的 application.properties 覆盖，保证用户直接编辑属性文件即可生效；</li>
 *   <li>{@link #setProperty(String, String)} / {@link #setProperties(Map)} 写回同一个属性文件，
 *       并保留文件中已有的注释、空行与排版；</li>
 *   <li>不再使用 resources/others/system-params.json。</li>
 * </ul>
 */
public class ConfigLoader {
    private static final Logger log = LoggerFactory.getLogger(ConfigLoader.class);

    /** 用户可直接编辑的属性配置文件 */
    public static final Path CONFIG_FILE = Paths.get(System.getProperty("user.dir"),
            "src", "main", "resources", "application.properties").toAbsolutePath().normalize();

    private static final Properties props = new Properties();

    static {
        loadDefaults();
        loadConfigFile();
    }

    /** 属性配置文件路径 */
    public static Path getConfigFilePath() {
        return CONFIG_FILE;
    }

    /**
     * 兼容旧调用方：返回同一个属性配置文件路径。
     * @deprecated 配置源已改为 application.properties，请改用 {@link #getConfigFilePath()}
     */
    @Deprecated
    public static Path getJsonFilePath() {
        return CONFIG_FILE;
    }

    // ==================== 加载 ====================

    private static void loadDefaults() {
        try (InputStream is = ConfigLoader.class.getClassLoader()
                .getResourceAsStream("application.properties")) {
            if (is == null) {
                log.warn("classpath:application.properties 不存在，使用空默认配置");
                return;
            }
            try (Reader reader = new InputStreamReader(is, StandardCharsets.UTF_8)) {
                Properties p = new Properties();
                p.load(reader);
                synchronized (props) {
                    for (String name : p.stringPropertyNames()) {
                        props.setProperty(name, p.getProperty(name));
                    }
                }
            }
            log.info("已加载 classpath:application.properties 默认配置");
        } catch (Exception e) {
            log.warn("加载 classpath application.properties 失败", e);
        }
    }

    /** 加载项目源码目录下的属性配置（覆盖 classpath 默认值） */
    private static void loadConfigFile() {
        if (!Files.isRegularFile(CONFIG_FILE)) {
            log.warn("属性配置文件不存在: {}", CONFIG_FILE);
            return;
        }
        try (Reader reader = Files.newBufferedReader(CONFIG_FILE, StandardCharsets.UTF_8)) {
            Properties p = new Properties();
            p.load(reader);
            synchronized (props) {
                for (String name : p.stringPropertyNames()) {
                    props.setProperty(name, p.getProperty(name));
                }
            }
            log.info("已加载属性配置: {} ({} 项)", CONFIG_FILE, p.size());
        } catch (Exception e) {
            log.warn("加载属性配置失败: " + CONFIG_FILE, e);
        }
    }

    // ==================== 写入（保留注释与排版） ====================

    /**
     * 将内存配置写回 application.properties：
     * 已存在的 key 原地替换值，新增 key 追加到文件末尾，其余注释/空行/顺序保持不变。
     */
    public static synchronized void persistToProperties() {
        try {
            Path parent = CONFIG_FILE.getParent();
            if (parent != null) Files.createDirectories(parent);

            List<String> lines = new ArrayList<>();
            if (Files.isRegularFile(CONFIG_FILE)) {
                lines.addAll(Files.readAllLines(CONFIG_FILE, StandardCharsets.UTF_8));
            }

            Set<String> keys = new TreeSet<>();
            synchronized (props) {
                keys.addAll(props.stringPropertyNames());
            }
            Set<String> updated = new HashSet<>();

            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                for (String key : keys) {
                    if (updated.contains(key)) continue;
                    if (matchesKey(line, key)) {
                        String value;
                        synchronized (props) {
                            value = props.getProperty(key, "");
                        }
                        lines.set(i, key + "=" + escapeValue(value));
                        updated.add(key);
                        break;
                    }
                }
            }

            List<String> appended = new ArrayList<>();
            for (String key : keys) {
                if (updated.contains(key)) continue;
                String value;
                synchronized (props) {
                    value = props.getProperty(key, "");
                }
                appended.add(key + "=" + escapeValue(value));
            }
            if (!appended.isEmpty()) {
                if (!lines.isEmpty() && !lines.get(lines.size() - 1).trim().isEmpty()) {
                    lines.add("");
                }
                lines.add("# ======== 系统运行时配置（自动写入 application.properties） ========");
                lines.addAll(appended);
            }

            Path tmp = CONFIG_FILE.resolveSibling(CONFIG_FILE.getFileName() + ".tmp");
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, CONFIG_FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            log.error("写回属性配置失败: " + CONFIG_FILE, e);
        }
    }

    /** 兼容旧调用方；实际写入 application.properties */
    @Deprecated
    public static synchronized void persistToJson() {
        persistToProperties();
    }

    private static boolean matchesKey(String line, String key) {
        if (line == null || key == null) return false;
        String t = line.trim();
        if (t.isEmpty() || t.charAt(0) == '#' || t.charAt(0) == '!') return false;
        if (!t.startsWith(key)) return false;
        int i = key.length();
        while (i < t.length() && Character.isWhitespace(t.charAt(i))) i++;
        return i < t.length() && (t.charAt(i) == '=' || t.charAt(i) == ':');
    }

    private static String escapeValue(String v) {
        if (v == null) return "";
        StringBuilder sb = new StringBuilder(v.length());
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\f': sb.append("\\f"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    // ==================== 读取 ====================

    public static String getProperty(String key) {
        return props.getProperty(key);
    }

    public static String getProperty(String key, String defaultValue) {
        return props.getProperty(key, defaultValue);
    }

    // ==================== 运行时更新（内存 + 属性文件同步） ====================

    public static synchronized void setProperty(String key, String value) {
        if (key == null) return;
        if (value == null) value = "";
        props.setProperty(key, value);
        persistToProperties();
    }

    public static synchronized void setProperties(Map<String, String> map) {
        if (map == null || map.isEmpty()) return;
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (e.getKey() == null) continue;
            props.setProperty(e.getKey(), e.getValue() == null ? "" : e.getValue());
        }
        persistToProperties();
    }

    public static synchronized void reload() {
        props.clear();
        loadDefaults();
        loadConfigFile();
    }

    /** 当前已加载的配置项数量（便于调试） */
    public static int size() {
        synchronized (props) {
            return props.size();
        }
    }
}
