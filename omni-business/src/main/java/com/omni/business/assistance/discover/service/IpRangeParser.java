package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.DiscoverRequest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 扫描目标解析：单个 IP/域名、CIDR 网段、起止 IP。
 *
 * <p>网段展开上限 {@link #MAX_HOSTS}（默认 256，即 /24），
 * 超限直接拒绝并提示缩小范围，避免一次扫描打爆内网或拖垮进程。</p>
 */
public final class IpRangeParser {

    public static final int MAX_HOSTS = 256;

    private IpRangeParser() {}

    public static List<String> parse(DiscoverRequest req) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        if (req == null) throw new IllegalArgumentException("请求为空");

        String mode = req.mode == null ? "ip" : req.mode.trim().toLowerCase();
        if ("range".equals(mode)) {
            String cidr = safe(req.cidr);
            if (!cidr.isEmpty()) {
                set.addAll(expandCidr(cidr));
            } else {
                set.addAll(expandRange(safe(req.startIp), safe(req.endIp)));
            }
        } else {
            String target = safe(req.target);
            if (!target.isEmpty()) set.add(target);
        }

        List<String> list = new ArrayList<>(set);
        if (list.isEmpty()) throw new IllegalArgumentException("未提供有效的扫描目标");
        return list;
    }

    /** 192.168.1.0/24 → 192.168.1.1 ... 192.168.1.254 */
    public static List<String> expandCidr(String cidr) {
        int slash = cidr.indexOf('/');
        if (slash < 0) throw new IllegalArgumentException("CIDR 格式错误，应为 192.168.1.0/24");
        String ip = cidr.substring(0, slash).trim();
        int prefix;
        try {
            prefix = Integer.parseInt(cidr.substring(slash + 1).trim());
        } catch (Exception e) {
            throw new IllegalArgumentException("CIDR 前缀错误: " + cidr);
        }
        if (prefix < 0 || prefix > 32) throw new IllegalArgumentException("CIDR 前缀必须在 0-32: " + cidr);

        long ipLong = ipToLong(ip);
        long mask = prefix == 0 ? 0L : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long network = ipLong & mask;
        long broadcast = network | (~mask & 0xFFFFFFFFL);
        long first = prefix >= 31 ? network : network + 1;
        long last = prefix >= 31 ? broadcast : broadcast - 1;
        long count = last - first + 1;
        if (count > MAX_HOSTS) {
            throw new IllegalArgumentException("网段包含 " + count + " 个地址，超过单次上限 "
                    + MAX_HOSTS + "，请缩小范围（如改用 /24）");
        }
        List<String> out = new ArrayList<>();
        for (long i = first; i <= last; i++) out.add(longToIp(i));
        return out;
    }

    public static List<String> expandRange(String startIp, String endIp) {
        if (startIp.isEmpty() || endIp.isEmpty()) throw new IllegalArgumentException("起止 IP 不能为空");
        long s = ipToLong(startIp);
        long e = ipToLong(endIp);
        if (e < s) throw new IllegalArgumentException("结束 IP 不能小于起始 IP");
        long count = e - s + 1;
        if (count > MAX_HOSTS) {
            throw new IllegalArgumentException("范围包含 " + count + " 个地址，超过单次上限 " + MAX_HOSTS);
        }
        List<String> out = new ArrayList<>();
        for (long i = s; i <= e; i++) out.add(longToIp(i));
        return out;
    }

    public static long ipToLong(String ip) {
        String[] p = ip.trim().split("\\.");
        if (p.length != 4) throw new IllegalArgumentException("IPv4 格式错误: " + ip);
        long v = 0;
        for (String s : p) {
            int n;
            try {
                n = Integer.parseInt(s);
            } catch (Exception e) {
                throw new IllegalArgumentException("IPv4 格式错误: " + ip);
            }
            if (n < 0 || n > 255) throw new IllegalArgumentException("IPv4 段超出 0-255: " + ip);
            v = (v << 8) | n;
        }
        return v & 0xFFFFFFFFL;
    }

    public static String longToIp(long v) {
        return ((v >> 24) & 0xFF) + "." + ((v >> 16) & 0xFF) + "." + ((v >> 8) & 0xFF) + "." + (v & 0xFF);
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
