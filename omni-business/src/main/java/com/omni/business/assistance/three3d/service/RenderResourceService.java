package com.omni.business.assistance.three3d.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;

import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 3D 统一渲染资源服务。
 *
 * <p>所有资源走统一磁盘 JSON 表入口：</p>
 * <ul>
 *   <li>{@code resources/database/render_engine_config.json}：渲染引擎配置；</li>
 *   <li>{@code resources/database/render_scene.json}：建模/数据场景定义。</li>
 * </ul>
 */
@Service
public class RenderResourceService {
    public static final String TABLE_ENGINE_CONFIG = "render_engine_config";
    public static final String TABLE_SCENE = "render_scene";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String DEFAULT_NAME = "default";
    private static final SimpleDateFormat TIME = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    /** 默认统一渲染引擎配置；前端所有模式都以此为基础合并。 */
    public Map<String, Object> defaultEngineConfig() {
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("version", 1);

        Map<String, Object> scene = new LinkedHashMap<>();
        scene.put("background", "#b9ceea");
        Map<String, Object> fog = new LinkedHashMap<>();
        fog.put("enabled", true);
        fog.put("color", "#b9ceea");
        fog.put("near", 22);
        fog.put("far", 70);
        scene.put("fog", fog);
        cfg.put("scene", scene);

        Map<String, Object> camera = new LinkedHashMap<>();
        camera.put("type", "perspective");
        camera.put("fov", 48);
        camera.put("near", 0.1);
        camera.put("far", 1000);
        camera.put("position", new int[]{14, 10, 18});
        camera.put("lookAt", new int[]{0, 0, 0});
        Map<String, Object> controls = new LinkedHashMap<>();
        controls.put("damping", 0.08);
        controls.put("autoRotate", false);
        controls.put("autoRotateSpeed", 1.2);
        camera.put("controls", controls);
        cfg.put("camera", camera);

        Map<String, Object> render = new LinkedHashMap<>();
        render.put("antialias", true);
        render.put("shadow", false);
        render.put("pixelRatioCap", 2);
        render.put("fpsCap", 60);
        cfg.put("render", render);

        Map<String, Object> helpers = new LinkedHashMap<>();
        Map<String, Object> grid = new LinkedHashMap<>();
        grid.put("enabled", true);
        grid.put("size", 40);
        grid.put("divisions", 20);
        grid.put("color", "#B9CEEA");
        grid.put("color2", "#b9ceea");
        grid.put("y", -3);
        helpers.put("grid", grid);
        Map<String, Object> axes = new LinkedHashMap<>();
        axes.put("enabled", false);
        axes.put("size", 5);
        helpers.put("axes", axes);
        cfg.put("helpers", helpers);

        List<Map<String, Object>> lights = new ArrayList<>();
        lights.add(light("ambient", "#ffffff", 1.0, null, null));
        Map<String, Object> dir = light("directional", "#ffffff", 1.3, null, new int[]{8, 14, 10});
        dir.put("castShadow", true);
        lights.add(dir);
        lights.add(light("point", "#b9ceea", 0.6, null, new int[]{-8, 6, -8}));
        cfg.put("lights", lights);
        return cfg;
    }

    private Map<String, Object> light(String type, String color, double intensity, Integer distance, int[] position) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("type", type);
        l.put("color", color);
        l.put("intensity", intensity);
        if (distance != null) l.put("distance", distance);
        if (position != null) l.put("position", position);
        return l;
    }

    public Map<String, Object> getEngineConfig(String name) {
        String key = name == null || name.trim().isEmpty() ? DEFAULT_NAME : name.trim();
        Map<String, Object> row = JsonTableStore.get(TABLE_ENGINE_CONFIG, "name", key, Map.class);
        if (row == null) return defaultEngineConfig();
        Object raw = row.get("config");
        if (raw instanceof String) return parseObject((String) raw, defaultEngineConfig());
        if (raw instanceof Map) return castMap(raw);
        return defaultEngineConfig();
    }

    public List<Map<String, Object>> listEngineConfigs() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE_ENGINE_CONFIG)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", row.get("name"));
            item.put("updatedAt", row.get("updatedAt"));
            out.add(item);
        }
        return out;
    }

    public Map<String, Object> saveEngineConfig(String name, Object config) {
        String key = name == null || name.trim().isEmpty() ? DEFAULT_NAME : name.trim();
        Map<String, Object> cfg = normalizeConfig(config);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", key);
        row.put("config", toJson(cfg));
        row.put("updatedAt", now());
        JsonTableStore.upsert(TABLE_ENGINE_CONFIG, "name", row);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", key);
        result.put("updatedAt", row.get("updatedAt"));
        return result;
    }

    public boolean deleteEngineConfig(String name) {
        if (name == null || DEFAULT_NAME.equals(name.trim())) return false;
        return JsonTableStore.delete(TABLE_ENGINE_CONFIG, "name", name.trim());
    }

    public Map<String, Object> saveScene(String id, String name, String mode, Object config) {
        String sceneId = id == null || id.trim().isEmpty() ? "scene-" + UUID.randomUUID().toString().substring(0, 8) : id.trim();
        Map<String, Object> cfg = normalizeConfig(config);
        Map<String, Object> existing = getScene(sceneId);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", sceneId);
        row.put("name", name == null || name.trim().isEmpty() ? sceneId : name.trim());
        row.put("mode", mode == null ? "model" : mode.trim());
        row.put("objectCount", countObjects(cfg));
        row.put("config", toJson(cfg));
        row.put("createdAt", existing != null && existing.get("createdAt") != null ? existing.get("createdAt") : now());
        row.put("updatedAt", now());
        JsonTableStore.upsert(TABLE_SCENE, "id", row);
        Map<String, Object> result = new LinkedHashMap<>(row);
        result.remove("config");
        return result;
    }

    public Map<String, Object> getScene(String id) {
        Map<String, Object> row = JsonTableStore.get(TABLE_SCENE, "id", id, Map.class);
        if (row == null) return null;
        Map<String, Object> result = new LinkedHashMap<>(row);
        Object raw = row.get("config");
        if (raw instanceof String) result.put("config", parseObject((String) raw, new LinkedHashMap<>()));
        return result;
    }

    public List<Map<String, Object>> listScenes() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> row : JsonTableStore.rows(TABLE_SCENE)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.get("id"));
            item.put("name", row.get("name"));
            item.put("mode", row.get("mode"));
            item.put("objectCount", row.get("objectCount"));
            item.put("updatedAt", row.get("updatedAt"));
            out.add(item);
        }
        out.sort((a, b) -> compareDesc(String.valueOf(b.get("updatedAt")), String.valueOf(a.get("updatedAt"))));
        return out;
    }

    public boolean deleteScene(String id) {
        return id != null && JsonTableStore.delete(TABLE_SCENE, "id", id.trim());
    }

    private static int compareDesc(String a, String b) {
        return a.compareTo(b);
    }

    private static int countObjects(Map<String, Object> cfg) {
        Object objects = cfg.get("objects");
        return objects instanceof List ? ((List<?>) objects).size() : 0;
    }

    private Map<String, Object> normalizeConfig(Object config) {
        if (config instanceof Map) return castMap(config);
        if (config instanceof String) return parseObject((String) config, new LinkedHashMap<>());
        throw new IllegalArgumentException("配置必须是 JSON 对象");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return new LinkedHashMap<>((Map<String, Object>) value);
    }

    private Map<String, Object> parseObject(String json, Map<String, Object> fallback) {
        try {
            JsonNode node = MAPPER.readTree(json);
            if (node == null || !node.isObject()) return fallback;
            return MAPPER.convertValue(node, Map.class);
        } catch (Exception e) {
            throw new IllegalArgumentException("配置 JSON 解析失败: " + e.getMessage(), e);
        }
    }

    private String toJson(Object value) {
        try { return MAPPER.writeValueAsString(value); }
        catch (Exception e) { throw new IllegalStateException("配置序列化失败", e); }
    }

    private String now() {
        synchronized (TIME) { return TIME.format(new Date()); }
    }
}
