package com.omni.business.assistance.discover.service;

import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * 本机扫描：直接读取当前机器的监听端口，而不是对 127.0.0.1 做全端口盲扫。
 *
 * <p>思路：应用就跑在目标机器上，操作系统已经知道哪些端口在监听，
 * 直接 {@code netstat}/{@code ss} 解析一次即可秒级拿到结果，还能带上进程名，
 * 比 65535 个端口的 connect 探测又快又准。</p>
 *
 * <p>命令全部用固定参数数组执行（不经 shell），失败时回退到 127.0.0.1 主动探测常用端口。</p>
 */
public class LocalScanService {

    private static final Logger log = LoggerFactory.getLogger(LocalScanService.class);

    /** 命令超时，避免个别环境 netstat 卡死拖垮扫描 */
    private static final int CMD_TIMEOUT_SEC = 5;

    /** 读不到监听端口时的兜底探测端口 */
    private static final int[] FALLBACK_PORTS = {
            21, 22, 23, 25, 53, 80, 110, 143, 443, 445, 465, 587, 993, 995,
            1433, 1521, 2049, 2181, 2375, 3000, 3306, 3389, 5432, 5672, 5900,
            6379, 8080, 8443, 8848, 9000, 9092, 9200, 11211, 15672, 27017
    };

    private final PortScanner scanner = new PortScanner(64, 300);

    // ==================== 对外 ====================

    /**
     * 本机概况：主机名、平台、所有 IPv4 地址、监听端口。
     */
    public Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hostname", hostname());
        m.put("os", System.getProperty("os.name", "") + " " + System.getProperty("os.version", ""));
        m.put("addresses", addresses());
        List<Map<String, Object>> ports = listening();
        m.put("listening", ports);
        m.put("portCount", ports.size());
        m.put("source", source);
        return m;
    }

    /** 本机主机名 */
    public String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return System.getenv("COMPUTERNAME") != null ? System.getenv("COMPUTERNAME") : "localhost";
        }
    }

    /** 本机所有 IPv4 地址，127.0.0.1 固定排第一 */
    public List<Map<String, Object>> addresses() {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        addAddr(out, seen, "127.0.0.1", "lo", true);
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    addAddr(out, seen, a.getHostAddress(), ni.getName(), false);
                }
            }
        } catch (Exception e) {
            log.warn("枚举本机网卡失败: {}", e.getMessage());
        }
        return out;
    }

    private static void addAddr(List<Map<String, Object>> out, Set<String> seen,
                                String ip, String iface, boolean loopback) {
        if (!seen.add(ip)) return;
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("ip", ip);
        a.put("iface", iface);
        a.put("loopback", loopback);
        a.put("label", loopback ? "本机回环 127.0.0.1" : iface + " · " + ip);
        out.add(a);
    }

    /**
     * 本机监听端口（TCP）。返回 [{port, protocol, process, pid, address}]，按端口升序。
     */
    public List<Map<String, Object>> listening() {
        List<Map<String, Object>> list = osListening();
        if (!list.isEmpty()) {
            source = "os";
            return list;
        }
        source = "scan";
        log.warn("读取系统监听端口失败，回退为 127.0.0.1 主动探测");
        return fallbackScan();
    }

    /** 上一次 listening() 的数据来源：os（系统命令）/ scan（主动探测） */
    private String source = "";

    public String lastSource() {
        return source;
    }

    /** 本机监听端口号列表；读不到返回空 */
    public List<Integer> portNumbers() {
        List<Integer> out = new ArrayList<>();
        for (Map<String, Object> m : listening()) {
            Object p = m.get("port");
            if (p instanceof Number) out.add(((Number) p).intValue());
        }
        return out;
    }

    // ==================== 系统命令解析 ====================

    private List<Map<String, Object>> osListening() {
        String os = System.getProperty("os.name", "").toLowerCase();
        List<Map<String, Object>> list;
        if (os.contains("win")) {
            list = parseWindowsNetstat(run("netstat", "-ano", "-p", "tcp"));
            if (!list.isEmpty()) attachWindowsProcessNames(list);
        } else if (os.contains("mac")) {
            list = parseBsdNetstat(run("netstat", "-an", "-p", "tcp"));
        } else {
            list = parseSs(run("ss", "-ltnp"));
            if (list.isEmpty()) list = parseLinuxNetstat(run("netstat", "-ltnp"));
        }
        // 统一排序去重
        Map<Integer, Map<String, Object>> dedup = new LinkedHashMap<>();
        for (Map<String, Object> m : list) {
            int port = ((Number) m.get("port")).intValue();
            if (port <= 0) continue;
            Map<String, Object> old = dedup.get(port);
            // 优先保留带进程名 / 非回环的条目
            if (old == null || (isEmpty(old.get("process")) && !isEmpty(m.get("process")))) {
                dedup.put(port, m);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>(dedup.values());
        out.sort((a, b) -> Integer.compare(((Number) a.get("port")).intValue(),
                ((Number) b.get("port")).intValue()));
        return out;
    }

    /** Windows: TCP  0.0.0.0:135  0.0.0.0:0  LISTENING  1024 */
    List<Map<String, Object>> parseWindowsNetstat(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : lines(text)) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 4) continue;
            if (!"TCP".equalsIgnoreCase(t[0]) && !"TCPv6".equalsIgnoreCase(t[0])) continue;
            if (!"LISTENING".equalsIgnoreCase(t[t.length - 2])) continue;
            int port = portOf(t[1]);
            if (port <= 0) continue;
            Map<String, Object> m = entry(port, t[1], "", pidOf(t[t.length - 1]));
            out.add(m);
        }
        return out;
    }

    /** Linux netstat -ltnp: tcp  0  0 0.0.0.0:22  0.0.0.0:*  LISTEN  812/sshd */
    List<Map<String, Object>> parseLinuxNetstat(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : lines(text)) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 4) continue;
            if (!t[0].toLowerCase().startsWith("tcp")) continue;
            // 不同发行版 LISTEN 列位置不同，统一扫一遍 token
            if (!containsListen(t)) continue;
            int port = portOf(t[3]);
            if (port <= 0) continue;
            String proc = "";
            int pid = 0;
            String last = t[t.length - 1];
            int slash = last.indexOf('/');
            if (slash > 0) {
                pid = toInt(last.substring(0, slash));
                proc = last.substring(slash + 1);
            }
            out.add(entry(port, t[3], proc, pid));
        }
        return out;
    }

    /** Linux ss -ltnp: LISTEN 0 128 0.0.0.0:22 0.0.0.0:* users:(("sshd",pid=812,fd=3)) */
    List<Map<String, Object>> parseSs(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : lines(text)) {
            String s = line.trim();
            if (!s.startsWith("LISTEN")) continue;
            String[] t = s.split("\\s+");
            if (t.length < 4) continue;
            int port = portOf(t[3]);
            if (port <= 0) continue;
            String proc = "";
            int pid = 0;
            int qi = s.indexOf("users:(");
            if (qi > 0) {
                String part = s.substring(qi);
                int q1 = part.indexOf("((\"");
                if (q1 >= 0) {
                    int q2 = part.indexOf('"', q1 + 3);
                    if (q2 > q1) proc = part.substring(q1 + 3, q2);
                }
                int pi = part.indexOf("pid=");
                if (pi > 0) {
                    int end = pi + 4;
                    while (end < part.length() && Character.isDigit(part.charAt(end))) end++;
                    pid = toInt(part.substring(pi + 4, end));
                }
            }
            out.add(entry(port, t[3], proc, pid));
        }
        return out;
    }

    /** macOS netstat -an -p tcp: tcp46 0 0 *.22 *.* LISTEN */
    List<Map<String, Object>> parseBsdNetstat(String text) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String line : lines(text)) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 6) continue;
            if (!t[0].toLowerCase().startsWith("tcp")) continue;
            if (!"LISTEN".equalsIgnoreCase(t[t.length - 1])) continue;
            int port = portOf(t[3]);
            if (port <= 0) continue;
            out.add(entry(port, t[3], "", 0));
        }
        return out;
    }

    private void attachWindowsProcessNames(List<Map<String, Object>> list) {
        try {
            String text = run("tasklist", "/FO", "CSV", "/NH");
            if (isEmpty(text)) return;
            Map<Integer, String> names = new LinkedHashMap<>();
            for (String line : lines(text)) {
                // "chrome.exe","1234","Console","1","123,456 K"
                String[] cols = line.split("\",\"");
                if (cols.length < 2) continue;
                String name = cols[0].replace("\"", "").trim();
                int pid = toInt(cols[1].replace("\"", "").trim());
                if (pid > 0) names.put(pid, name);
            }
            for (Map<String, Object> m : list) {
                int pid = m.get("pid") instanceof Number ? ((Number) m.get("pid")).intValue() : 0;
                if (pid > 0 && names.containsKey(pid)) m.put("process", names.get(pid));
            }
        } catch (Exception e) {
            log.warn("读取 Windows 进程名失败: {}", e.getMessage());
        }
    }

    // ==================== 兜底主动探测 ====================

    private List<Map<String, Object>> fallbackScan() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int port : FALLBACK_PORTS) {
            if (scanner.canConnect("127.0.0.1", port, 250)) {
                out.add(entry(port, "127.0.0.1:" + port, "", 0));
            }
        }
        return out;
    }

    // ==================== 工具 ====================

    private static Map<String, Object> entry(int port, String address, String process, int pid) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("port", port);
        m.put("protocol", "TCP");
        m.put("address", address);
        m.put("process", process == null ? "" : process);
        m.put("pid", pid);
        return m;
    }

    /** 取地址串最后一段冒号后的端口，兼容 [::]:80 与 *.22 与 0.0.0.0:80 */
    static int portOf(String addr) {
        if (addr == null) return 0;
        String a = addr.trim();
        int i = a.lastIndexOf(':');
        if (i >= 0) a = a.substring(i + 1);
        else if (a.startsWith("*.")) a = a.substring(2);
        a = a.replaceAll("[^0-9]", "");
        return a.isEmpty() ? 0 : toInt(a);
    }

    private static boolean containsListen(String[] tokens) {
        for (String t : tokens) {
            if ("LISTEN".equalsIgnoreCase(t) || "LISTENING".equalsIgnoreCase(t)) return true;
        }
        return false;
    }

    private static int pidOf(String s) {
        return toInt(s == null ? "" : s.replaceAll("[^0-9]", ""));
    }

    private static int toInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean isEmpty(Object o) {
        return o == null || String.valueOf(o).trim().isEmpty();
    }

    private static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        for (String l : text.split("\\r?\\n")) {
            if (!l.trim().isEmpty()) out.add(l);
        }
        return out;
    }

    /** 执行固定参数命令，超时直接销毁并返回空串 */
    private String run(String... cmd) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(true);
            p = pb.start();
            StringBuilder sb = new StringBuilder();
            try (InputStream in = p.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append('\n');
                    if (sb.length() > 512 * 1024) break;
                }
            }
            if (!p.waitFor(CMD_TIMEOUT_SEC, TimeUnit.SECONDS)) {
                p.destroyForcibly();
            }
            return sb.toString();
        } catch (Exception e) {
            log.warn("执行命令失败 {}: {}", String.join(" ", cmd), e.getMessage());
            return "";
        } finally {
            if (p != null && p.isAlive()) p.destroyForcibly();
        }
    }
}
