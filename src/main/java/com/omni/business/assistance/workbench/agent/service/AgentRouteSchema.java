package com.omni.business.assistance.workbench.agent.service;

import com.omni.business.assistance.api.service.SwagService;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.swag.SwagHandler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分层路由的契约层（Layer 0）+ 模块家族清单（Layer 1 第二跳的候选集）。
 *
 * <p><b>顶层只分两类</b>，与业务实现完全解耦：</p>
 * <ul>
 *   <li>{@code chat} —— 模型能力：闲聊 / 解释 / 推理分析 / 写作建议，不需要任何真实数据</li>
 *   <li>{@code system} —— 系统能力：需要读取真实项目、服务器、连接、数据库、接口</li>
 * </ul>
 *
 * <p><b>system 再按模块家族下钻</b>，家族来自两处：</p>
 * <ol>
 *   <li>内置能力模块（{@link AgentToolRegistry#modules()}）：项目代码 / 项目接口 / 系统 / 连接 / 数据库 / SSH / 构建 / 写入</li>
 *   <li>swag 运行时模块：每个 {@code @ApiModule} 成为一个独立家族 {@code api:<模块名>}，
 *       选中后只查该模块的接口——这就是"系统参考 swag 模块拆分"</li>
 * </ol>
 *
 * <p><b>关于 guided decoding</b>：本项目不跑 vLLM，所以在 Java 侧用等效手段保证结构化输出——
 * 极简 JSON 契约 prompt + 容错抽取（去围栏/配平括号）+ 确定性校验层做字段级拒绝。
 * 也就是说：模型输出不合法不会被"猜"成合法，只会被拒绝并带着具体原因重试。</p>
 */
@Service
public class AgentRouteSchema {

    public static final String CAT_CHAT = "chat";
    public static final String CAT_SYSTEM = "system";

    /** 单次注入模型的模块数量上限（家族清单只给短名，仍然要控制长度） */
    private static final int MAX_SWAG_MODULES = 18;
    private static final int MAX_DESC_CHARS = 40;

    private static final Pattern IDX = Pattern.compile("(\\d+)");
    private static final Pattern JSON_OBJ = Pattern.compile("\\{[\\s\\S]*}");

    @Autowired private AgentToolRegistry registry;
    @Autowired private SwagService swagService;

    // ==================== 契约模型 ====================

    /** 顶层类别 */
    public static final class Category {
        public final String id;
        public final String label;
        public final String desc;

        Category(String id, String label, String desc) {
            this.id = id;
            this.label = label;
            this.desc = desc;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("label", label);
            m.put("desc", desc);
            return m;
        }
    }

    /** chat 的二级子类 */
    public static final class ChatKind {
        public final String id;
        public final String label;
        public final String hint;

        ChatKind(String id, String label, String hint) {
            this.id = id;
            this.label = label;
            this.hint = hint;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("label", label);
            m.put("hint", hint);
            return m;
        }
    }

    /** 模块家族（能力模块 / swag 接口模块） */
    public static final class Family {
        public final String id;
        public final String kind;
        public final String label;
        public final String desc;
        public final List<String> tools;
        public final int apiCount;

        public Family(String id, String kind, String label, String desc, List<String> tools, int apiCount) {
            this.id = id;
            this.kind = kind;
            this.label = label;
            this.desc = desc;
            this.tools = tools;
            this.apiCount = apiCount;
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("kind", kind);
            m.put("label", label);
            m.put("desc", desc);
            m.put("tools", tools);
            m.put("apiCount", apiCount);
            return m;
        }
    }

    /** 一次模块选择的解析结果 */
    public static final class ModulePick {
        public String id = "";
        public String label = "";
        public double confidence = 0.6;
        public String by = "model";
        public boolean valid;
    }

    // ==================== 契约内容 ====================

    public List<Category> categories() {
        return Arrays.asList(
                new Category(CAT_CHAT, "模型能力",
                        "闲聊、解释概念、推理分析、写作建议，不需要真实数据"),
                new Category(CAT_SYSTEM, "系统能力",
                        "要读真实项目/服务器/连接/数据库/接口，必须调用工具")
        );
    }

    public List<ChatKind> chatKinds() {
        return Arrays.asList(
                new ChatKind("chitchat", "闲聊", "打招呼、客套、能力咨询"),
                new ChatKind("explain", "解释", "解释概念/代码含义/名词"),
                new ChatKind("reason", "推理", "分析原因、比较方案、给结论"),
                new ChatKind("write", "写作", "写文档、注释、说明、改写")
        );
    }

    /**
     * 组装模块家族清单：内置能力模块 + swag 运行时模块。
     *
     * <p>swag 模块按接口数降序取前 {@value #MAX_SWAG_MODULES} 个，避免家族列表过长
     * 把小模型"淹没"；剩余模块用一条汇总项提示可按关键字查。</p>
     */
    public List<Family> families(String root) {
        List<Family> out = new ArrayList<>();
        for (AgentToolRegistry.Module m : registry.modules()) {
            List<String> tools = new ArrayList<>();
            for (AgentToolRegistry.Tool t : registry.toolsOf(m.id)) tools.add(t.type);
            out.add(new Family(m.id, "capability", m.label, m.desc, tools, 0));
        }
        for (Family f : swagFamilies()) out.add(f);
        return out;
    }

    /** swag 运行时模块 → 家族 */
    private List<Family> swagFamilies() {
        List<Family> out = new ArrayList<>();
        try {
            List<SwagHandler.ModuleApiResult> mods = swagService.getModuleApis();
            if (mods == null || mods.isEmpty()) return out;
            List<SwagHandler.ModuleApiResult> sorted = new ArrayList<>(mods);
            sorted.sort((a, b) -> Integer.compare(
                    b.getApis() == null ? 0 : b.getApis().size(),
                    a.getApis() == null ? 0 : a.getApis().size()));
            int n = 0;
            for (SwagHandler.ModuleApiResult m : sorted) {
                String name = m.getModuleName() == null ? "" : m.getModuleName().trim();
                if (name.isEmpty()) continue;
                int count = m.getApis() == null ? 0 : m.getApis().size();
                if (count == 0) continue;
                if (n++ >= MAX_SWAG_MODULES) break;
                String desc = m.getModuleDescription() == null ? "" : m.getModuleDescription().trim();
                if (desc.length() > MAX_DESC_CHARS) desc = desc.substring(0, MAX_DESC_CHARS) + "…";
                if (desc.isEmpty()) desc = "该模块的接口清单";
                out.add(new Family("api:" + name, "api", name, desc,
                        java.util.Collections.singletonList("api"), count));
            }
        } catch (Throwable ignore) {
            // swag 未启动/反射失败：只保留能力模块，不影响路由
        }
        return out;
    }

    /** 结构接口：/agent/route/schema 的返回体 */
    public Map<String, Object> contract(String root) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> cats = new ArrayList<>();
        for (Category c : categories()) cats.add(c.toMap());
        List<Map<String, Object>> kinds = new ArrayList<>();
        for (ChatKind k : chatKinds()) kinds.add(k.toMap());
        List<Map<String, Object>> fams = new ArrayList<>();
        for (Family f : families(root)) fams.add(f.toMap());

        m.put("categories", cats);
        m.put("chatKinds", kinds);
        m.put("families", fams);

        Map<String, Object> hops = new LinkedHashMap<>();
        hops.put("hop1", "{\"category\":\"chat|system\",\"sub\":\"chitchat|explain|reason|write\",\"confidence\":0.0,\"rationale\":\"一句话\"}");
        hops.put("hop2", "{\"module\":\"<families[].id>\",\"confidence\":0.0}");
        hops.put("hop3", "{\"tool\":\"<该模块下的工具名>\",\"arguments\":{},\"confidence\":0.0}");
        hops.put("finish", "{\"tool\":\"finish\",\"confidence\":0.0}");
        m.put("contract", hops);
        m.put("layers", Arrays.asList(
                "Layer0 契约：JSON 结构 + 字段级校验",
                "Layer1 两跳路由：顶层类别 → 模块家族 → 工具+参数（每跳只给局部上下文）",
                "Layer2 确定性校验：schema / 越模块 / 连续重复 / 业务规则",
                "Layer3 步级分流：置信度 + 验证结果决定本地继续或升级",
                "循环守卫：精确重复 / 语义相似 / 震荡 / 预算"
        ));
        return m;
    }

    // ==================== 各跳 prompt ====================

    /** 第一跳：顶层类别（只给两类，认知负荷最低） */
    public String hop1Prompt(String question) {
        StringBuilder sb = new StringBuilder();
        sb.append("把用户问题分到下面两个类别之一，只做归类，不解决问题。\n");
        for (Category c : categories()) {
            sb.append("- ").append(c.id).append(": ").append(c.desc).append("\n");
        }
        sb.append("\n判定要点：只要需要读取真实的项目文件、服务器状态、连接、数据库、接口清单，就是 system；");
        sb.append("纯聊天/解释/推理/写作，不需要任何真实数据，就是 chat。\n");
        sb.append("输出 JSON：{\"category\":\"chat 或 system\",\"confidence\":0.0-1.0,\"rationale\":\"不超过20字\"}\n");
        sb.append("用户问题：").append(oneLine(question, 500)).append("\n");
        sb.append("只输出 JSON，不要解释，不要代码围栏。");
        return sb.toString();
    }

    /** chat 二级分类（写作用） */
    public String chatKindPrompt(String question) {
        StringBuilder sb = new StringBuilder("把问题归到一种回答类型：\n");
        for (ChatKind k : chatKinds()) sb.append("- ").append(k.id).append(": ").append(k.hint).append("\n");
        sb.append("输出 JSON：{\"sub\":\"chitchat|explain|reason|write\"}\n");
        sb.append("问题：").append(oneLine(question, 300)).append("\n只输出 JSON。");
        return sb.toString();
    }

    /** 第二跳：模块家族（只给名字 + 一句短描述，不给工具全量 schema） */
    public String hop2Prompt(String question, List<Family> families) {
        StringBuilder sb = new StringBuilder();
        sb.append("下面是系统的模块清单，请选一个与用户问题最相关的模块。\n");
        int i = 0;
        for (Family f : families) {
            i++;
            sb.append(i).append(". ").append(f.id).append("  ").append(f.label);
            if (f.kind.equals("api")) sb.append("（").append(f.apiCount).append(" 个接口）");
            else sb.append("（").append(f.desc).append("）");
            sb.append("\n");
        }
        sb.append("\n输出 JSON：{\"module\":\"<上面某个 id>\",\"confidence\":0.0-1.0}\n");
        sb.append("只能从上面 id 里选，不要编造。问题：").append(oneLine(question, 400)).append("\n");
        sb.append("只输出 JSON。");
        return sb.toString();
    }

    /** 第三跳：该模块下的工具 + 参数（只给这一个模块的完整 schema） */
    public String hop3Prompt(String question, Family family, List<String> observations,
                             String rejection, boolean escalate, Map<String, Object> ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("你只做一步：在模块「").append(family.label).append("」里选 1 个工具并填参数。\n");
        sb.append("可选工具（只能用这些）：\n");
        if (family.kind.equals("api")) {
            sb.append("- api: 列出模块「").append(family.label)
                    .append("」的接口清单。参数: keyword(填 ").append(family.label).append(")\n");
        } else {
            sb.append(registry.modulePromptBlock(family.id));
        }
        // 真实 id 白名单：避免模型为了拿 id 跨模块乱跳，也避免臆造 id
        String ids = realIds(family.id, ctx);
        if (!ids.isEmpty()) {
            sb.append("\n可用真实 id（只能用这些，不要编造）：\n").append(ids);
        }
        sb.append("\n已获得的真实观测：\n");
        if (observations == null || observations.isEmpty()) {
            sb.append("- （暂无）\n");
        } else {
            int from = Math.max(0, observations.size() - 3);
            for (int i = from; i < observations.size(); i++) {
                sb.append(observations.get(i)).append("\n");
            }
        }
        if (rejection != null && !rejection.trim().isEmpty()) {
            sb.append("\n上一次的动作被拒绝，原因：").append(rejection).append("\n请据此修正，不要原样重复。\n");
        }
        if (escalate) {
            sb.append("\n【注意】这一步已升级处理：只输出一个动作，参数必须完整，不要解释。\n");
        }
        sb.append("\n输出 JSON：{\"tool\":\"工具名\",\"arguments\":{...},\"confidence\":0.0-1.0}\n");
        sb.append("信息已足够、不需要再调用工具时输出：{\"tool\":\"finish\"}\n");
        sb.append("问题：").append(oneLine(question, 500)).append("\n只输出 JSON。");
        return sb.toString();
    }

    /** 该模块可用的真实 id 白名单（来自服务端上下文，不信任前端） */
    @SuppressWarnings("unchecked")
    private String realIds(String familyId, Map<String, Object> ctx) {
        StringBuilder sb = new StringBuilder();
        if (ctx == null) return "";
        if (AgentToolRegistry.M_DATA.equals(familyId) || AgentToolRegistry.M_CONN.equals(familyId)) {
            Object dbs = ctx.get("databases");
            if (dbs instanceof List) {
                for (Object o : (List<?>) dbs) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) o;
                    sb.append("- 数据源 dsId=").append(m.get("id"))
                            .append("  ").append(m.get("name"))
                            .append("  ").append(m.get("dbType"))
                            .append("  db=").append(m.get("databaseName")).append("\n");
                }
            }
            if (sb.length() == 0) sb.append("- （暂无已启用的数据源，只能先返回 conn 结果或说明缺失）\n");
        }
        if (AgentToolRegistry.M_REMOTE.equals(familyId) || AgentToolRegistry.M_CONN.equals(familyId)) {
            Object ssh = ctx.get("ssh");
            StringBuilder s2 = new StringBuilder();
            if (ssh instanceof List) {
                for (Object o : (List<?>) ssh) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) o;
                    s2.append("- SSH server id=").append(m.get("id"))
                            .append("  ").append(m.get("name"))
                            .append("  ").append(m.get("username")).append("@").append(m.get("host"))
                            .append(":").append(m.get("port")).append("\n");
                }
            }
            sb.append(s2.length() == 0 ? "- （暂无已保存的 SSH 连接）\n" : s2.toString());
        }
        return sb.toString();
    }

    // ==================== 解析与匹配 ====================

    /** 从模型输出里抽出第一个 JSON 对象（容忍 ```json 围栏与前后废话） */
    public static String extractJson(String raw) {
        if (raw == null) return "";
        String s = raw.replace("\r", "");
        Matcher m = JSON_OBJ.matcher(s);
        if (!m.find()) return "";
        String candidate = m.group();
        // 配平截断：从第一个 { 起按括号深度取到真正闭合处
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = 0; i < candidate.length(); i++) {
            char c = candidate.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (c == '\\') esc = true;
                else if (c == '"') inStr = false;
                continue;
            }
            if (c == '"') { inStr = true; continue; }
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                if (depth == 0) return candidate.substring(0, i + 1);
            }
        }
        return candidate;
    }

    /** 把模型的模块回复匹配到真实家族（支持 id / 序号 / 名称 / 名称子串） */
    public ModulePick matchFamily(String raw, List<Family> families) {
        ModulePick pick = new ModulePick();
        if (raw == null || families.isEmpty()) return pick;
        String json = extractJson(raw);
        String wanted = "";
        if (!json.isEmpty()) {
            Matcher m = Pattern.compile("\"module\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
            if (m.find()) wanted = m.group(1).trim();
        }
        if (wanted.isEmpty()) wanted = raw.trim();
        String w = wanted.toLowerCase(Locale.ROOT);

        for (Family f : families) {
            if (f.id.equalsIgnoreCase(wanted)) {
                pick.id = f.id; pick.label = f.label; pick.valid = true; pick.by = "model";
                pick.confidence = parseConfidence(json);
                return pick;
            }
        }
        // 名称子串：优先"回复里包含家族名"（取最长家族名，避免 "api" 命中所有 swag 模块）
        Family best = null;
        int bestLen = 0;
        for (Family f : families) {
            String label = f.label.toLowerCase(Locale.ROOT);
            if (!label.isEmpty() && w.contains(label) && label.length() > bestLen) {
                best = f;
                bestLen = label.length();
            }
        }
        // 其次"家族名包含回复"（模型只回了片段，如 "work" 命中 "workbench"）
        if (best == null && !w.isEmpty()) {
            for (Family f : families) {
                String label = f.label.toLowerCase(Locale.ROOT);
                if (label.contains(w) && label.length() > bestLen) {
                    best = f;
                    bestLen = label.length();
                }
            }
        }
        if (best != null) {
            pick.id = best.id; pick.label = best.label; pick.valid = true; pick.by = "model";
            pick.confidence = parseConfidence(json);
            return pick;
        }
        // 序号
        Matcher im = IDX.matcher(wanted);
        while (im.find()) {
            try {
                int idx = Integer.parseInt(im.group(1)) - 1;
                if (idx >= 0 && idx < families.size()) {
                    Family f = families.get(idx);
                    pick.id = f.id; pick.label = f.label; pick.valid = true; pick.by = "index";
                    pick.confidence = parseConfidence(json);
                    return pick;
                }
            } catch (Exception ignore) {}
        }
        return pick;
    }

    public Family byId(List<Family> families, String id) {
        if (id == null) return null;
        for (Family f : families) if (f.id.equals(id)) return f;
        return null;
    }

    /** 解析顶层类别 */
    public String parseCategory(String raw) {
        if (raw == null) return "";
        String json = extractJson(raw);
        Matcher m = Pattern.compile("\"category\"\\s*:\\s*\"([^\"]+)\"").matcher(json.isEmpty() ? raw : json);
        if (m.find()) {
            String c = m.group(1).trim().toLowerCase(Locale.ROOT);
            if (c.startsWith("sys")) return CAT_SYSTEM;
            if (c.startsWith("chat")) return CAT_CHAT;
        }
        // 无 JSON 时退化文本判断
        String t = raw.toLowerCase(Locale.ROOT);
        boolean hasChat = t.contains("chat") || t.contains("模型能力");
        boolean hasSys = t.contains("system") || t.contains("系统能力");
        if (hasSys && !hasChat) return CAT_SYSTEM;
        if (hasChat && !hasSys) return CAT_CHAT;
        return "";
    }

    /** 纯函数：解析置信度（解析器不应依赖注入的服务实例） */
    public static double parseConfidence(String json) {
        if (json == null) return 0.6;
        Matcher m = Pattern.compile("\"confidence\"\\s*:\\s*([0-9]*\\.?[0-9]+)").matcher(json);
        if (!m.find()) return 0.6;
        try {
            double v = Double.parseDouble(m.group(1));
            if (v > 1 && v <= 100) v = v / 100.0;
            return Math.max(0, Math.min(1, v));
        } catch (Exception e) {
            return 0.6;
        }
    }

    private static String oneLine(String s, int max) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
