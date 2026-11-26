package com.omni.business.assistance.repoarch.extractor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通用正则提取器：一组 (pattern, group) 规则，命中即取指定捕获组。
 * 各语言通过构造时传入规则集复用本类，避免重复代码。
 */
public class RegexImportExtractor implements ImportExtractor {

    private final List<Rule> rules = new ArrayList<>();

    public static class Rule {
        final Pattern pattern;
        final int group;
        public Rule(String regex, int group) {
            this.pattern = Pattern.compile(regex, Pattern.MULTILINE);
            this.group = group;
        }
    }

    public RegexImportExtractor rule(String regex, int group) {
        rules.add(new Rule(regex, group));
        return this;
    }

    @Override
    public List<String> extract(String content) {
        Set<String> found = new LinkedHashSet<>();
        if (content == null || content.isEmpty()) return new ArrayList<>();
        for (Rule r : rules) {
            Matcher m = r.pattern.matcher(content);
            while (m.find()) {
                if (r.group > m.groupCount()) continue;
                String v = m.group(r.group);
                if (v != null && !v.trim().isEmpty()) found.add(v.trim());
            }
        }
        return new ArrayList<>(found);
    }
}
