package com.omni.business.face.util;

import com.omni.business.face.config.SkillsConfig;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.yaml.snakeyaml.Yaml;

/**
 * Skills文件加载器
 * 读取classpath config.yaml -> skills配置；扫描skills目录，组装前置文本，用于合并文件头部
 */
public final class SkillsLoader {

    private SkillsLoader() {
    }

    /**
     * 从classpath config.yaml读取skills配置节点
     * @return SkillsConfig，读取失败返回默认配置
     */
    public static SkillsConfig loadSkillsConfig() {
        SkillsConfig defaultCfg = new SkillsConfig();
        try (InputStream is = SkillsLoader.class.getClassLoader().getResourceAsStream("config.yaml")) {
            if (is == null) {
                return defaultCfg;
            }
            Yaml yaml = new Yaml();
            Map<String, Object> root = yaml.load(is);
            if (root == null || !root.containsKey("skills")) {
                return defaultCfg;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> skillsMap = (Map<String, Object>) root.get("skills");
            SkillsConfig cfg = new SkillsConfig();
            if (skillsMap.containsKey("enabled")) {
                cfg.setEnabled(Boolean.TRUE.equals(skillsMap.get("enabled")));
            }
            if (skillsMap.containsKey("dir")) {
                cfg.setDir(String.valueOf(skillsMap.get("dir")));
            }
            if (skillsMap.containsKey("extensions")) {
                @SuppressWarnings("unchecked")
                List<String> exts = (List<String>) skillsMap.get("extensions");
                cfg.setExtensions(exts);
            }
            if (skillsMap.containsKey("recursive")) {
                cfg.setRecursive(Boolean.TRUE.equals(skillsMap.get("recursive")));
            }
            if (skillsMap.containsKey("prependToMergeFile")) {
                cfg.setPrependToMergeFile(Boolean.TRUE.equals(skillsMap.get("prependToMergeFile")));
            }
            if (skillsMap.containsKey("ignoreMissingDir")) {
                cfg.setIgnoreMissingDir(Boolean.TRUE.equals(skillsMap.get("ignoreMissingDir")));
            }
            return cfg;
        } catch (Exception e) {
            return defaultCfg;
        }
    }

    /**
     * 根据skills配置扫描目录，读取全部文件内容，组装前置文本块
     * @param cfg SkillsConfig
     * @return 组装好的skills前置内容；无文件/关闭返回空字符串
     */
    public static String buildPrependContent(SkillsConfig cfg) {
        if (!cfg.isEnabled() || !cfg.isPrependToMergeFile()) {
            return "";
        }
        Path skillsRoot = Paths.get(cfg.getDir()).toAbsolutePath().normalize();
        if (!Files.exists(skillsRoot)) {
            if (cfg.isIgnoreMissingDir()) {
                return "";
            }
            throw new RuntimeException("skills目录不存在: " + skillsRoot);
        }
        if (!Files.isDirectory(skillsRoot)) {
            return "";
        }
        List<String> acceptExts = cfg.getExtensions();
        if (acceptExts == null) {
            acceptExts = new ArrayList<>();
        }
        //统一小写，支持不带点
        List<String> suffixList = acceptExts.stream()
                .map(it -> {
                    String s = it.trim().toLowerCase();
                    if (!s.startsWith(".")) {
                        return "." + s;
                    }
                    return s;
                })
                .collect(Collectors.toList());

        List<Path> matchedFiles;
        try (Stream<Path> pathStream = cfg.isRecursive()
                ? Files.walk(skillsRoot, Integer.MAX_VALUE)
                : Files.list(skillsRoot)) {

            matchedFiles = pathStream
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String fn = p.getFileName().toString().toLowerCase();
                        return suffixList.stream().anyMatch(fn::endsWith);
                    })
                    .sorted()
                    .collect(Collectors.toList());
        } catch (Exception e) {
            if (cfg.isIgnoreMissingDir()) {
                return "";
            }
            throw new RuntimeException("遍历skills目录失败:" + skillsRoot, e);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("// ===================== SKILLS START =====================\n");
        for (Path file : matchedFiles) {
            try {
                sb.append("// ---- skills file: ").append(skillsRoot.relativize(file)).append(" ----\n");
                String content = Files.readString(file, StandardCharsets.UTF_8);
                sb.append(content);
                if (!content.endsWith("\n")) {
                    sb.append("\n");
                }
            } catch (Exception ignored) {
                //单个文件读取失败跳过
            }
        }
        sb.append("// ===================== SKILLS END   =====================\n\n");
        return sb.toString();
    }
}
