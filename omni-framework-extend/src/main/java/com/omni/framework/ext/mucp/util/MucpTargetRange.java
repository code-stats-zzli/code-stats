package com.omni.framework.ext.mucp.util;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * MUCP 目标范围解析：把逗号分隔的多段输入展开为主机/端口任务。
 *
 * <p>支持：单 IP / 域名、IPv4 起止区间、CIDR 网段；端口支持单值、
 * {@code A-B} 区间以及 {@code all}/{@code full}/{@code *}。
 * 与前端 {@code webapps/demo/mucp/js/range.js} 使用同一套规则。</p>
 */
public final class MucpTargetRange {

    public static final int MAX_HOSTS = 256;
    public static final int MAX_PORTS = 65535;
    public static final int MAX_TASKS = 65535;

    private MucpTargetRange() {}

    /** 主机表达式 → 去重后的主机列表。 */
    public static List<String> hosts(String expression) {
        Set<String> result = new LinkedHashSet<String>();
        for (String token : split(expression)) {
            String value = token.trim();
            int slash = value.indexOf('/');
            if (slash > 0) {
                result.addAll(expandCidr(value));
                continue;
            }
            int dash = value.indexOf('-');
            if (dash > 0 && isIpv4(value.substring(0, dash).trim())
                    && isIpv4(value.substring(dash + 1).trim())) {
                long start = ipToLong(value.substring(0, dash).trim());
                long end = ipToLong(value.substring(dash + 1).trim());
                if (end < start) throw new IllegalArgumentException("结束 IP 不能小于起始 IP: " + value);
                for (long i = start; i <= end; i++) result.add(longToIp(i));
                continue;
            }
            String host = normalizeHost(value);
            if (host.isEmpty()) throw new IllegalArgumentException("主机不能为空: " + token);
            result.add(host);
        }
        if (result.isEmpty()) throw new IllegalArgumentException("请填写探测目标");
        if (result.size() > MAX_HOSTS) {
            throw new IllegalArgumentException("主机数 " + result.size() + " 超过单次上限 " + MAX_HOSTS);
        }
        return new ArrayList<String>(result);
    }

    /** 端口表达式 → 升序去重端口列表。 */
    public static List<Integer> ports(String expression) {
        Set<Integer> result = new LinkedHashSet<Integer>();
        for (String token : split(expression)) {
            String value = token.trim().toLowerCase();
            if ("*".equals(value) || "all".equals(value) || "full".equals(value)) value = "1-65535";
            String[] parts = value.split("-", -1);
            if (parts.length == 1) {
                int port = parseInt(parts[0], "端口", 1, 65535);
                result.add(port);
            } else if (parts.length == 2) {
                int from = parseInt(parts[0], "端口", 1, 65535);
                int to = parseInt(parts[1], "端口", 1, 65535);
                if (from > to) throw new IllegalArgumentException("端口范围起始不能大于结束: " + token);
                for (int p = from; p <= to; p++) result.add(p);
            } else {
                throw new IllegalArgumentException("端口格式无效: " + token);
            }
        }
        if (result.isEmpty()) throw new IllegalArgumentException("请填写探测端口");
        if (result.size() > MAX_PORTS) {
            throw new IllegalArgumentException("端口数超过单次上限 " + MAX_PORTS);
        }
        List<Integer> list = new ArrayList<Integer>(result);
        java.util.Collections.sort(list);
        return list;
    }

    /** 主机 + 端口表达式 → 去重任务列表。 */
    public static List<Target> targets(String hostExpression, String portExpression) {
        List<String> hs = hosts(hostExpression);
        List<Integer> ps = ports(portExpression);
        List<Target> list = new ArrayList<Target>();
        for (String h : hs) {
            for (Integer p : ps) list.add(new Target(h, p));
        }
        if (list.size() > MAX_TASKS) {
            throw new IllegalArgumentException("任务量 " + list.size() + " 超过单次上限 " + MAX_TASKS);
        }
        return list;
    }

    /** 从请求中收集显式 targets；没有则按 hosts/ports 表达式展开。 */
    @SuppressWarnings("unchecked")
    public static List<Target> fromRequest(java.util.Map<String, Object> req) {
        if (req == null) throw new IllegalArgumentException("请求体为空");
        Object rawTargets = req.get("targets");
        List<Target> list = new ArrayList<Target>();
        Set<String> seen = new LinkedHashSet<String>();
        if (rawTargets instanceof List) {
            for (Object item : (List<Object>) rawTargets) {
                if (!(item instanceof java.util.Map)) continue;
                java.util.Map<String, Object> t = (java.util.Map<String, Object>) item;
                String host = normalizeHost(str(t.get("host") == null ? t.get("ip") : t.get("host")));
                if (host.isEmpty()) continue;
                Object portValue = t.get("port") == null ? t.get("ports") : t.get("port");
                List<Integer> targetPorts = new ArrayList<Integer>();
                if (portValue instanceof List) {
                    for (Object p : (List<Object>) portValue) {
                        int port = toPort(p);
                        if (port > 0) targetPorts.add(port);
                    }
                } else {
                    int port = toPort(portValue);
                    if (port > 0) targetPorts.add(port);
                }
                for (Integer port : targetPorts) {
                    String key = host + ":" + port;
                    if (seen.add(key)) list.add(new Target(host, port));
                }
            }
        }
        if (list.isEmpty()) {
            list.addAll(targets(str(req.get("hosts")), str(req.get("ports"))));
        }
        if (list.isEmpty()) throw new IllegalArgumentException("未提供有效的探测目标");
        if (list.size() > MAX_TASKS) {
            throw new IllegalArgumentException("任务量 " + list.size() + " 超过单次上限 " + MAX_TASKS);
        }
        return list;
    }

    /** 单个目标。 */
    public static final class Target {
        private final String host;
        private final int port;

        public Target(String host, int port) {
            this.host = host;
            this.port = port;
        }

        public String host() { return host; }
        public int port() { return port; }
        public String endpoint() { return host + ":" + port; }

        @Override
        public String toString() { return endpoint(); }
    }

    private static List<String> expandCidr(String cidr) {
        String[] parts = cidr.split("/", -1);
        if (parts.length != 2 || parts[0].trim().isEmpty()) {
            throw new IllegalArgumentException("CIDR 格式错误，应为 192.168.1.0/24: " + cidr);
        }
        int prefix = parseInt(parts[1], "CIDR 前缀", 0, 32);
        long ip = ipToLong(parts[0].trim());
        long mask = prefix == 0 ? 0L : ((0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL);
        long network = ip & mask;
        long broadcast = network | (~mask & 0xFFFFFFFFL);
        long first = prefix >= 31 ? network : network + 1;
        long last = prefix >= 31 ? broadcast : broadcast - 1;
        List<String> out = new ArrayList<String>();
        for (long i = first; i <= last; i++) out.add(longToIp(i));
        if (out.size() > MAX_HOSTS) {
            throw new IllegalArgumentException("网段包含 " + out.size() + " 个地址，超过单次上限 " + MAX_HOSTS);
        }
        return out;
    }

    private static String normalizeHost(String raw) {
        String value = str(raw);
        if (value.isEmpty()) return "";
        value = value.replaceFirst("(?i)^https?://", "").replaceFirst("(?i)^tcp://", "")
                .replaceFirst("/.*$", "");
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            return end > 0 ? value.substring(1, end) : value;
        }
        int colon = value.lastIndexOf(':');
        if (colon > 0 && value.substring(colon + 1).matches("\\d+")) {
            value = value.substring(0, colon);
        }
        return value.trim();
    }

    private static boolean isIpv4(String value) {
        String[] p = value.split("\\.", -1);
        if (p.length != 4) return false;
        for (String s : p) {
            if (!s.matches("\\d+")) return false;
            int n = Integer.parseInt(s);
            if (n < 0 || n > 255) return false;
        }
        return true;
    }

    private static long ipToLong(String ip) {
        String[] p = ip.trim().split("\\.", -1);
        if (p.length != 4) throw new IllegalArgumentException("IPv4 格式错误: " + ip);
        long v = 0;
        for (String s : p) {
            if (!s.matches("\\d+")) throw new IllegalArgumentException("IPv4 格式错误: " + ip);
            int n = Integer.parseInt(s);
            if (n < 0 || n > 255) throw new IllegalArgumentException("IPv4 段超出 0-255: " + ip);
            v = (v << 8) | n;
        }
        return v & 0xFFFFFFFFL;
    }

    private static String longToIp(long v) {
        return ((v >>> 24) & 0xFF) + "." + ((v >>> 16) & 0xFF) + "."
                + ((v >>> 8) & 0xFF) + "." + (v & 0xFF);
    }

    private static int toPort(Object value) {
        if (value instanceof Number) return ((Number) value).intValue();
        try { return Integer.parseInt(String.valueOf(value).trim()); }
        catch (Exception e) { return 0; }
    }

    private static int parseInt(String text, String label, int min, int max) {
        String value = text == null ? "" : text.trim();
        if (!value.matches("\\d+")) throw new IllegalArgumentException(label + "格式无效: " + text);
        int n = Integer.parseInt(value);
        if (n < min || n > max) throw new IllegalArgumentException(label + "必须介于 " + min + "-" + max + ": " + text);
        return n;
    }

    private static String[] split(String expression) {
        if (expression == null || expression.trim().isEmpty()) return new String[0];
        return expression.trim().split("[\\s,，;；]+");
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
