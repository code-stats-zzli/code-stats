package com.omni.business.face.service;

import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class MergeOutputRegistry {

    private static final long TTL_MS = 2 * 60 * 60 * 1000L;
    private static final Map<String, Entry> MAP = new ConcurrentHashMap<>();

    private MergeOutputRegistry() {}

    public static String register(Path file) {
        if (file == null) return null;
        String token = UUID.randomUUID().toString().replace("-", "");
        MAP.put(token, new Entry(file.toAbsolutePath().normalize(), System.currentTimeMillis() + TTL_MS));
        cleanup();
        return token;
    }

    public static Path resolve(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        Entry e = MAP.get(token);
        if (e == null) return null;
        if (System.currentTimeMillis() > e.expireAt) {
            MAP.remove(token);
            return null;
        }
        return e.path;
    }

    private static void cleanup() {
        long now = System.currentTimeMillis();
        MAP.entrySet().removeIf(en -> now > en.getValue().expireAt);
    }

    private static class Entry {
        final Path path;
        final long expireAt;
        Entry(Path path, long expireAt) {
            this.path = path;
            this.expireAt = expireAt;
        }
    }
}