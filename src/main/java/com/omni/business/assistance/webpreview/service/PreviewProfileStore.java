package com.omni.business.assistance.webpreview.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.omni.business.assistance.webpreview.model.PreviewProfile;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.spring.annotation.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** 网页预览配置存取：resources/webpreview/profiles.json */
@Service
public class PreviewProfileStore {

    private static final Logger log = LoggerFactory.getLogger(PreviewProfileStore.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final Path baseDir = Paths.get("resources", "webpreview");
    private final Path file = baseDir.resolve("profiles.json");
    private final List<PreviewProfile> profiles = Collections.synchronizedList(new ArrayList<>());
    private volatile boolean loaded;

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try { Files.createDirectories(baseDir); } catch (IOException ignored) {}
        if (Files.isRegularFile(file)) {
            try {
                List<PreviewProfile> list = MAPPER.readValue(file.toFile(),
                        MAPPER.getTypeFactory().constructCollectionType(List.class, PreviewProfile.class));
                if (list != null) profiles.addAll(list);
            } catch (Exception e) {
                log.warn("读取网页预览配置失败: {}", e.getMessage());
            }
        }
        if (profiles.isEmpty()) {
            PreviewProfile def = new PreviewProfile();
            def.id = "default";
            def.name = "默认预览";
            def.createdAt = def.updatedAt = System.currentTimeMillis();
            profiles.add(def);
            persist();
        }
    }

    public List<PreviewProfile> list() {
        ensureLoaded();
        synchronized (profiles) { return new ArrayList<>(profiles); }
    }

    public PreviewProfile get(String id) {
        ensureLoaded();
        synchronized (profiles) {
            for (PreviewProfile p : profiles) if (Objects.equals(p.id, id)) return p;
        }
        return null;
    }

    public PreviewProfile save(PreviewProfile in) {
        ensureLoaded();
        if (in == null) throw new IllegalArgumentException("配置为空");
        if (in.id == null || in.id.trim().isEmpty()) in.id = "p" + System.currentTimeMillis();
        long now = System.currentTimeMillis();
        if (in.createdAt == 0) in.createdAt = now;
        in.updatedAt = now;
        synchronized (profiles) {
            boolean replaced = false;
            for (int i = 0; i < profiles.size(); i++) {
                if (Objects.equals(profiles.get(i).id, in.id)) { profiles.set(i, in); replaced = true; break; }
            }
            if (!replaced) profiles.add(in);
        }
        persist();
        return in;
    }

    public boolean delete(String id) {
        ensureLoaded();
        synchronized (profiles) {
            boolean removed = profiles.removeIf(p -> Objects.equals(p.id, id));
            if (removed && profiles.isEmpty()) {
                PreviewProfile def = new PreviewProfile();
                def.id = "default"; def.name = "默认预览";
                def.createdAt = def.updatedAt = System.currentTimeMillis();
                profiles.add(def);
            }
        }
        persist();
        return true;
    }

    public Map<String, Object> importJson(String json) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            List<PreviewProfile> list = MAPPER.readValue(json,
                    MAPPER.getTypeFactory().constructCollectionType(List.class, PreviewProfile.class));
            if (list == null || list.isEmpty()) throw new IllegalArgumentException("配置列表为空");
            int n = 0;
            for (PreviewProfile p : list) { save(p); n++; }
            r.put("success", true);
            r.put("count", n);
            r.put("message", "已导入 " + n + " 套配置");
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", e.getMessage());
        }
        return r;
    }

    private void persist() {
        try {
            Files.createDirectories(baseDir);
            String json = MAPPER.writeValueAsString(list());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, json.getBytes(StandardCharsets.UTF_8));
            try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (Exception e) {
            log.warn("保存网页预览配置失败: {}", e.getMessage());
        }
    }
}
