package com.omni.business.assistance.repoarch.exporter;

import com.omni.business.assistance.repoarch.model.ArchGraph;
import com.omni.framework.util.JsonUtil;

/** JSON 导出：直接序列化统一数据结构，便于前端或二次加工消费。 */
public class JsonExporter implements GraphExporter {
    @Override public String format() { return "json"; }
    @Override public String export(ArchGraph graph) { return JsonUtil.toJson(graph); }
}
