package com.omni.business.assistance.workbench.agent.service;

import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 上下文预算：估算消息占用的 token，按模型上下文窗口自动压缩历史。
 *
 * <p>规则优先、零依赖：中文按每字约 1.6 token，英文按每 4 字符约 1 token 估算，
 * 误差在可接受范围，足以在"接近窗口"时提前压缩，避免 Ollama 静默截断 system 提示词。</p>
 */
@Service
public class TokenBudgetService {

    /** 默认上下文窗口（token），各后端可由配置覆盖 */
    private static final int DEFAULT_WINDOW = 8192;
    /** 触发压缩的水位线：用量的 75% */
    private static final double COMPACT_RATIO = 0.75;
    /** 压缩后目标水位线：窗口的 45% */
    private static final double TARGET_RATIO = 0.45;

    /**
     * 读取后端对应的上下文窗口。
     * 配置键：ai.context.window.{backend}，也可统一用 ai.context.window。
     */
    public int windowOf(String backend) {
        String key = "ai.context.window." + (backend == null ? "default" : backend);
        String v = ConfigLoader.getProperty(key, ConfigLoader.getProperty("ai.context.window", ""));
        if (v == null || v.trim().isEmpty()) return defaultWindow(backend);
        try {
            int n = Integer.parseInt(v.trim());
            return n > 0 ? n : defaultWindow(backend);
        } catch (NumberFormatException e) {
            return defaultWindow(backend);
        }
    }

    private int defaultWindow(String backend) {
        if ("deepseek".equalsIgnoreCase(backend)) return 65536;
        return DEFAULT_WINDOW;
    }

    /** 估算一组消息占用的 token */
    public int estimate(List<Map<String, String>> messages) {
        if (messages == null) return 0;
        int total = 0;
        for (Map<String, String> m : messages) {
            total += estimateText(m.get("content"));
            total += 4; // 每条消息的 role/分隔符开销
        }
        return total;
    }

    /** 估算单段文本的 token：CJK 每字约 1.6，其余每 4 字符约 1 */
    public int estimateText(String text) {
        if (text == null || text.isEmpty()) return 0;
        int cjk = 0, other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjk(c)) cjk++;
            else other++;
        }
        return (int) Math.ceil(cjk * 1.6 + other / 4.0);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF)
                || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0x3040 && c <= 0x30FF)
                || (c >= 0xAC00 && c <= 0xD7AF);
    }

    /**
     * 压缩历史：保留 system + 最新的若干条消息 + 当前轮的用户提问，
     * 把中间旧消息折叠成一条摘要，确保总量降到目标水位以下。
     *
     * @return 压缩结果（原样返回时 changed=false）
     */
    public CompactResult compact(List<Map<String, String>> messages, String backend) {
        int window = windowOf(backend);
        int used = estimate(messages);
        CompactResult r = new CompactResult();
        r.window = window;
        r.usedBefore = used;
        r.usedAfter = used;
        r.changed = false;
        r.messages = messages;
        if (used <= window * COMPACT_RATIO) return r;

        List<Map<String, String>> out = new ArrayList<>();
        if (messages == null || messages.isEmpty()) return r;

        // 1) system 消息必须原样保留在最前（这是能力清单与输出协议）
        int start = 0;
        Map<String, String> system = null;
        if ("system".equals(messages.get(0).get("role"))) {
            system = new LinkedHashMap<>(messages.get(0));
            start = 1;
        }

        int n = messages.size();
        // 2) 尾部保留：当前提问 + 最近一轮的问答（最多 4 条）
        int keep = Math.min(4, Math.max(0, n - start));
        int tailFrom = n - keep;

        if (system != null) out.add(system);

        // 3) 中间旧消息折叠为一条摘要
        if (tailFrom > start) {
            int folded = 0, foldedTokens = 0;
            for (int i = start; i < tailFrom; i++) {
                foldedTokens += estimateText(messages.get(i).get("content"));
                folded++;
            }
            Map<String, String> digest = new LinkedHashMap<>();
            digest.put("role", "user");
            digest.put("content", "[历史对话已压缩] 此前 " + folded +
                    " 条消息（约 " + foldedTokens + " token）已折叠。关键结论以最近一轮为准，不要重复执行已完成的命令。");
            out.add(digest);
        }
        for (int i = tailFrom; i < n; i++) {
            out.add(new LinkedHashMap<>(messages.get(i)));
        }

        r.messages = out;
        r.usedAfter = estimate(out);
        r.changed = true;

        // 4) 若压缩后仍超目标水位（system 本身过长），进一步裁剪 system 里的环境清单
        if (r.usedAfter > window * 0.85 && system != null) {
            Map<String, String> trimmed = new LinkedHashMap<>(system);
            trimmed.put("content", trimSystem(system.get("content"), (int) (window * TARGET_RATIO)));
            out.set(0, trimmed);
            r.usedAfter = estimate(out);
        }
        return r;
    }

    /** 裁剪 system 提示词：保留开头身份与结尾输出协议，中间能力清单按 token 预算截断 */
    private String trimSystem(String system, int budget) {
        if (system == null || system.isEmpty()) return "";
        if (estimateText(system) <= budget) return system;
        int marker = system.indexOf("【输出协议");
        String head = marker > 0 ? system.substring(0, marker) : system;
        String tail = marker > 0 ? system.substring(marker) : "";
        int headBudget = Math.max(200, budget - estimateText(tail) - 50);
        // 按字符逐步收敛 head
        while (head.length() > 40 && estimateText(head) > headBudget) {
            head = head.substring(0, head.length() - Math.max(40, head.length() / 10));
        }
        return head + "\n…（能力清单已按上下文预算裁剪）\n\n" + tail;
    }

    public static class CompactResult {
        public List<Map<String, String>> messages;
        public int window;
        public int usedBefore;
        public int usedAfter;
        public boolean changed;
    }
}
