package com.omni.framework.ext.zprobe.guard;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 每目标令牌桶（简化实现）：默认每目标至少间隔 1 秒。 */
public final class RateLimiter {

    private final Map<String, Long> lastSeen = new ConcurrentHashMap<>();
    private final long minIntervalMs;

    public RateLimiter(long minIntervalMs) {
        this.minIntervalMs = Math.max(0, minIntervalMs);
    }

    public boolean acquire(String target) {
        if (minIntervalMs == 0) {
            return true;
        }
        long now = System.currentTimeMillis();
        Long last = lastSeen.get(target);
        if (last != null && now - last < minIntervalMs) {
            return false;
        }
        lastSeen.put(target, now);
        return true;
    }
}
