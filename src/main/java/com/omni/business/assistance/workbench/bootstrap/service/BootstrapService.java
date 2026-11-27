package com.omni.business.assistance.workbench.bootstrap.service;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.util.JsonUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** 引导功能域：一次性聚合会话/模型/用量/配置/能力元数据。 */
@Service
public class BootstrapService {

    @Autowired private WbStore store;

    public String bootstrap() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("sessions", new java.util.ArrayList<>());
        result.put("models", buildModels());
        result.put("usage", store.readUsage());
        result.put("config", store.readJsonObject(WbStore.CONFIG_FILE));
        result.put("capabilities", buildCapabilities());
        return JsonUtil.toJson(result);
    }

    private ArrayNode buildModels() {
        ArrayNode arr = store.mapper.createArrayNode();
        // 默认：本地免费 DeepSeek 1.5B（本机 Ollama 部署，无需联网、无费用）
        arr.add(model("ollama", "deepseek-r1:1.5b", "DeepSeek R1 1.5B · 本地", "本机免费部署 · 默认工作流模型", true));
        arr.add(model("ollama", "deepseek-r1:7b", "DeepSeek R1 7B · 本地", "本机免费部署 · 更强推理", false));
        // 思极智研网关模型：选择后走 /v1/chatStream，需配置 custom.api.key
        arr.add(model("ollama", "DeepSeek-V4-Flash-0731", "DeepSeek V4 Flash · 网关", "思极智研网关 · 在线快速推理", false));
        arr.add(model("deepseek", "deepseek-chat", "DeepSeek Chat · 云端", "DeepSeek 官网 API · 通用对话", false));
        arr.add(model("deepseek", "deepseek-reasoner", "DeepSeek R1 · 云端", "DeepSeek 官网 API · 深度推理", false));
        arr.add(model("custom", "custom", "自定义 API", "OpenAI 兼容接口地址与 Key", false));
        arr.add(model("project", "project", "项目助手", "内置知识库 + n-gram 降级（离线）", false));
        return arr;
    }

    private ObjectNode model(String backend, String value, String label, String desc, boolean isDefault) {
        ObjectNode o = store.mapper.createObjectNode();
        o.put("backend", backend);
        o.put("value", value);
        o.put("label", label);
        o.put("desc", desc);
        o.put("isDefault", isDefault);
        return o;
    }

    private ObjectNode buildCapabilities() {
        ObjectNode c = store.mapper.createObjectNode();
        c.put("chat", true);
        c.put("localExec", true);
        c.put("ssh", true);
        c.put("fileReadWrite", true);
        c.put("database", true);
        c.put("apiGateway", true);
        c.put("codeAnalysis", true);
        return c;
    }
}
