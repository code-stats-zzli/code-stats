package com.omni.business.assistance.repoarch.exporter;

import com.omni.business.assistance.repoarch.model.ArchGraph;

/** 导出器接口：把统一的 ArchGraph 渲染为某种格式文本。 */
public interface GraphExporter {
    /** 格式标识：mermaid / graphviz / json / html */
    String format();
    String export(ArchGraph graph);
}
