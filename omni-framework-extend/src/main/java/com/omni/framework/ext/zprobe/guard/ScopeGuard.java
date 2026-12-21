package com.omni.framework.ext.zprobe.guard;

import java.util.List;

/** CIDR 白名单守卫：未命中直接抛异常，先于一切联网动作。 */
public final class ScopeGuard {

    private final List<String> cidrs;

    public ScopeGuard(List<String> cidrs) {
        this.cidrs = cidrs == null ? List.of() : List.copyOf(cidrs);
    }

    public boolean isEmpty() {
        return cidrs.isEmpty();
    }

    public void verify(String host, int port) {
        if (cidrs.isEmpty()) {
            return; // demo 回放模式默认不限制；live 模式由 starter 强制要求非空
        }
        long ip = ipv4(host);
        if (ip < 0) {
            throw new UnauthorizedTargetException(host + ":" + port);
        }
        for (String cidr : cidrs) {
            if (matches(ip, cidr)) {
                return;
            }
        }
        throw new UnauthorizedTargetException(host + ":" + port);
    }

    static boolean matches(long ip, String cidr) {
        String[] parts = cidr.trim().split("/");
        long network = ipv4(parts[0]);
        if (network < 0) {
            return false;
        }
        int bits = parts.length > 1 ? Integer.parseInt(parts[1]) : 32;
        if (bits < 0 || bits > 32) {
            return false;
        }
        long mask = bits == 0 ? 0 : (0xffffffffL << (32 - bits)) & 0xffffffffL;
        return (ip & mask) == (network & mask);
    }

    static long ipv4(String host) {
        if (host == null) {
            return -1;
        }
        String[] p = host.trim().split("\\.");
        if (p.length != 4) {
            return -1; // 主机名不做 DNS 解析，避免 SSRF 绕过
        }
        try {
            long value = 0;
            for (String s : p) {
                int n = Integer.parseInt(s);
                if (n < 0 || n > 255) {
                    return -1;
                }
                value = (value << 8) | n;
            }
            return value;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
