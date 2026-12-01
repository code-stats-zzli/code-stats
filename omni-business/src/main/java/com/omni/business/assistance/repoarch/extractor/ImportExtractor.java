package com.omni.business.assistance.repoarch.extractor;

import java.util.List;

/**
 * 导入语句提取器：有意的取舍——用正则而非完整 AST，牺牲精度换取轻量与速度。
 * 每种语言实现一个；只依赖 JDK 标准库。
 */
public interface ImportExtractor {
    /** 返回提取到的原始导入目标（模块名 / 包名 / 相对路径） */
    List<String> extract(String content);
}
