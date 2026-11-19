package com.omni.business.assistance.workbench.agent.service;

import com.omni.business.assistance.workbench.common.WbStore;
import com.omni.framework.spring.annotation.Autowired;
import com.omni.framework.spring.annotation.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * Layer 2：确定性校验层（纯代码，模型说"可以"不等于"可以"）。
 *
 * <p>ActionDraft 在触发任何副作用之前，必须依次通过四道检查；任何一道失败都把
 * 字段级原因作为 Rejection 回灌给模型，让它在下一轮修正，而不是笼统地"参数错误"。</p>
 *
 * <ol>
 *   <li><b>schema</b>：工具是否存在、参数键是否合法、必填是否齐全、值类型是否可序列化</li>
 *   <li><b>越模块</b>：工具是否属于模型选中的那个家族（只允许 conn 作为数据/远程的前置只读调用）</li>
 *   <li><b>连续重复</b>：同工具 + 同参数连续 3 次即拦截（结构化比较，不做字符串比较）</li>
 *   <li><b>业务规则</b>：id 必须来自服务端真实连接清单、SQL 不许静默改表、写文件需要权限、高危命令拦截</li>
 * </ol>
 *
 * <p>业务规则违规标记为 {@code hard}：直接终止该路径，不升级、不重试——
 * 这类错误重试再多次也不会变对，只会烧算力和时间。</p>
 */
@Service
public class AgentRouteValidator {

    /** 跨模块的前置只读工具：数据/远程模块允许先调 conn 拿真实 id */
    private static final Set<String> PREREQ = new LinkedHashSet<>(java.util.Arrays.asList("conn"));

    private static final Pattern TARGET = Pattern.compile("^(db|ssh)\\s*:\\s*[A-Za-z0-9_\\-.]+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DDL = Pattern.compile(
            "^\\s*(drop|truncate|alter|create|grant|revoke)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NO_WHERE = Pattern.compile(
            "^\\s*(delete|update)\\b[\\s\\S]*", Pattern.CASE_INSENSITIVE);

    /** 重复调用判定阈值 */
    private static final int REPEAT_LIMIT = 3;

    @Autowired private AgentToolRegistry registry;
    @Autowired private WbStore store;

    /** 校验结果 */
    public static final class Result {
        public boolean ok;
        public String tool = "";
        public String code = "";
        public String field = "";
        public String reason = "";
        /** 业务规则明确违规：终止路径，不升级不重试 */
        public boolean hard;
        public Map<String, Object> args = new LinkedHashMap<>();
        public String fingerprint = "";

        public String rejectionText() {
            return code + (field.isEmpty() ? "" : "[" + field + "]") + ": " + reason;
        }
    }

    public Result reject(String code, String field, String reason, boolean hard) {
        Result r = new Result();
        r.ok = false;
        r.code = code;
        r.field = field == null ? "" : field;
        r.reason = reason;
        r.hard = hard;
        return r;
    }

    /**
     * 校验一次动作草稿。
     *
     * @param familyId 模型选中的模块家族 id
     * @param tool     工具名
     * @param rawArgs  模型给出的参数草稿
     * @param ctx      服务端上下文（真实 ssh / 数据库清单、写入权限等）
     * @param recent   最近若干次成功的动作指纹（末尾为最新）
     */
    public Result validate(String familyId, String tool, Map<String, Object> rawArgs,
                           Map<String, Object> ctx, List<String> recent) {
        // 1) 工具存在
        if (tool == null || tool.trim().isEmpty()) {
            return reject("schema_error", "tool", "缺少工具名", false);
        }
        String type = tool.trim();
        AgentToolRegistry.Tool def = registry.find(type);
        if (def == null) {
            return reject("unknown_tool", "tool", "工具 " + type + " 不在注册表中", false);
        }

        // 2) 模块归属
        if (!inFamily(familyId, type)) {
            return reject("out_of_module", "tool",
                    "工具 " + type + " 不属于当前模块 " + familyId + "，请改用该模块内的工具", false);
        }

        // 3) schema：键 + 必填 + 类型
        Map<String, Object> args = new TreeMap<>();
        if (rawArgs != null) {
            for (Map.Entry<String, Object> e : rawArgs.entrySet()) {
                String k = e.getKey() == null ? "" : e.getKey().trim();
                if (k.isEmpty()) continue;
                if (!def.keys.contains(k)) {
                    return reject("unknown_field", k,
                            "工具 " + type + " 不接受参数 " + k + "，可用参数：" + String.join(",", def.keys), false);
                }
                Object v = e.getValue();
                if (v == null) continue;
                if (!(v instanceof String || v instanceof Number || v instanceof Boolean)) {
                    return reject("schema_error", k, "参数 " + k + " 必须是字符串/数字/布尔", false);
                }
                String sv = String.valueOf(v).trim();
                if (!sv.isEmpty()) args.put(k, sv);
            }
        }
        // 3.5) 可推导的默认值：唯一数据源 / 唯一 SSH 连接自动补齐
        //      小模型经常漏填 id，若在必填校验里直接拒绝，一次能成的事会变成"重试—升级—blocked"
        fillDefaults(type, args, ctx);
        for (String req : def.required) {
            Object v = args.get(req);
            if (v == null || String.valueOf(v).trim().isEmpty()) {
                return reject("missing_field", req, "工具 " + type + " 缺少必填参数 " + req, false);
            }
        }

        // 4) 连续重复（结构化比较：键排序 + 去空白）
        String fp = fingerprint(type, args);
        if (consecutiveCount(recent, fp) >= REPEAT_LIMIT) {
            Result r = reject("exact_repeat", "tool",
                    "同样的调用已连续出现 " + REPEAT_LIMIT + " 次，请换工具/换参数，或直接给出答案", false);
            r.fingerprint = fp;
            return r;
        }

        // 5) 业务规则
        Result biz = business(type, args, ctx);
        if (biz != null) return biz;

        // 6) 归一化：api 模块强制带上模块名作为 keyword，杜绝"查全部"绕过选范围
        normalize(familyId, args);

        Result ok = new Result();
        ok.ok = true;
        ok.tool = type;
        ok.args = args;
        ok.fingerprint = fp;
        return ok;
    }

    /**
     * 可推导的默认值：唯一数据源 / 唯一 SSH 连接自动补齐。
     * 参数来源只能是服务端真实配置（ctx），不是模型瞎填。
     */
    private void fillDefaults(String type, Map<String, Object> args, Map<String, Object> ctx) {
        if ("sql".equals(type) && str(args.get("dsId")).isEmpty()) {
            Set<String> real = ids(ctx, "databases");
            if (real.size() == 1) args.put("dsId", real.iterator().next());
        }
        if ("ssh".equals(type) && str(args.get("server")).isEmpty()) {
            String t = str(args.get("target"));
            if (t.startsWith("ssh:")) {
                args.put("server", t.substring(4));
            } else {
                Set<String> real = ids(ctx, "ssh");
                if (real.size() == 1) args.put("server", real.iterator().next());
            }
        }
    }

    /** 是否属于该模块（含唯一的前置只读例外） */
    private boolean inFamily(String familyId, String type) {
        if (familyId == null || familyId.isEmpty()) return true;
        String owner = registry.moduleOf(type);
        if (familyId.equals(owner)) return true;
        if (familyId.startsWith("api:")) return "api".equals(type);
        if (PREREQ.contains(type)
                && (AgentToolRegistry.M_DATA.equals(familyId) || AgentToolRegistry.M_REMOTE.equals(familyId))) {
            return true;
        }
        return false;
    }

    /** 业务规则：真实 id、SQL 安全、写权限、高危命令 */
    @SuppressWarnings("unchecked")
    private Result business(String type, Map<String, Object> args, Map<String, Object> ctx) {
        switch (type) {
            case "conntest": {
                String target = str(args.get("target")).replaceAll("\\s", "");
                if (!TARGET.matcher(target).matches()) {
                    return reject("business_rule", "target",
                            "target 必须是 db:<id> 或 ssh:<id>，收到：" + target, false);
                }
                String id = target.substring(target.indexOf(':') + 1);
                boolean isDb = target.toLowerCase(Locale.ROOT).startsWith("db:");
                Set<String> real = ids(ctx, isDb ? "databases" : "ssh");
                if (!real.isEmpty() && !real.contains(id)) {
                    return reject("business_rule", "target",
                            "id " + id + " 不在真实连接清单中（可用：" + String.join(",", real) + "）", true);
                }
                args.put("target", target);
                return null;
            }
            case "sql": {
                Set<String> real = ids(ctx, "databases");
                if (real.isEmpty()) {
                    return reject("business_rule", "dsId",
                            "当前没有已保存的数据库数据源，无法执行 SQL（SSH 连接不能用于数据库查询）", true);
                }
                String dsId = str(args.get("dsId"));
                // 只有一个数据源时自动补齐：小模型经常忘填 dsId，没必要因此判死
                if (dsId.isEmpty() && real.size() == 1) {
                    dsId = real.iterator().next();
                    args.put("dsId", dsId);
                }
                if (dsId.isEmpty()) {
                    return reject("missing_field", "dsId",
                            "必须指定 dsId，可用：" + String.join(",", real), false);
                }
                if (!real.contains(dsId)) {
                    return reject("business_rule", "dsId",
                            "数据源 " + dsId + " 不存在（可用：" + String.join(",", real) + "）", true);
                }
                String sql = str(args.get("sql")).trim();
                if (sql.isEmpty()) return reject("missing_field", "sql", "SQL 不能为空", false);
                if (DDL.matcher(sql).find()) {
                    return reject("business_rule", "sql", "拒绝执行结构变更/权限类语句（DDL），请改用查询", true);
                }
                if (NO_WHERE.matcher(sql).find() && !sql.toUpperCase(Locale.ROOT).contains(" WHERE ")) {
                    return reject("business_rule", "sql", "拒绝执行没有 WHERE 的 DELETE/UPDATE", true);
                }
                return null;
            }
            case "ssh": {
                String server = str(args.get("server"));
                if (server.isEmpty()) {
                    String t = str(args.get("target"));
                    if (t.startsWith("ssh:")) {
                        server = t.substring(4);
                        args.put("server", server);
                    }
                }
                Set<String> real = ids(ctx, "ssh");
                if (real.isEmpty()) {
                    return reject("business_rule", "server", "当前没有已保存的 SSH 连接", true);
                }
                if (server.isEmpty() && real.size() == 1) {
                    server = real.iterator().next();
                    args.put("server", server);
                }
                if (server.isEmpty()) {
                    return reject("missing_field", "server",
                            "必须指定 server，可用：" + String.join(",", real), false);
                }
                if (!real.contains(server)) {
                    return reject("business_rule", "server",
                            "SSH id " + server + " 不存在（可用：" + String.join(",", real) + "）", true);
                }
                return null;
            }
            case "write": {
                if (!Boolean.TRUE.equals(ctx == null ? null : ctx.get("allowWrite"))) {
                    return reject("business_rule", "path", "当前是只读模式，不允许写文件", true);
                }
                String path = str(args.get("path"));
                for (String seg : path.split("[/\\\\]")) {
                    if ("..".equals(seg)) {
                        return reject("business_rule", "path", "路径包含非法片段 ..", true);
                    }
                }
                return null;
            }
            case "exec": {
                String cmd = str(args.get("cmd"));
                String danger = store.checkDangerous(cmd);
                if (danger != null) {
                    return reject("business_rule", "cmd", "高危命令被拦截：" + danger, true);
                }
                return null;
            }
            case "search": {
                if (str(args.get("keyword")).trim().isEmpty()) {
                    return reject("missing_field", "keyword", "搜索必须给出关键字", false);
                }
                return null;
            }
            default:
                return null;
        }
    }

    private void normalize(String familyId, Map<String, Object> args) {
        if (familyId != null && familyId.startsWith("api:")) {
            // 走到 swag 模块就一定按该模块过滤，防止模型用"查全部"绕过选范围
            args.put("keyword", familyId.substring(4));
        }
    }

    /** 结构化指纹：工具 + 键排序后的参数（"123" 与 123 视为同一个） */
    public String fingerprint(String type, Map<String, Object> args) {
        StringBuilder sb = new StringBuilder(type);
        TreeMap<String, String> sorted = new TreeMap<>();
        if (args != null) {
            for (Map.Entry<String, Object> e : args.entrySet()) {
                String v = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim().replaceAll("\\s+", " ");
                if (!v.isEmpty()) sorted.put(e.getKey(), v);
            }
        }
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            sb.append("|").append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    /** 末尾连续相同指纹的个数 */
    private int consecutiveCount(List<String> recent, String fp) {
        if (recent == null || recent.isEmpty()) return 0;
        int n = 0;
        for (int i = recent.size() - 1; i >= 0; i--) {
            if (fp.equals(recent.get(i))) n++;
            else break;
        }
        return n;
    }

    @SuppressWarnings("unchecked")
    private Set<String> ids(Map<String, Object> ctx, String key) {
        Set<String> out = new LinkedHashSet<>();
        if (ctx == null) return out;
        Object o = ctx.get(key);
        if (!(o instanceof List)) return out;
        for (Object item : (List<?>) o) {
            if (!(item instanceof Map)) continue;
            Object id = ((Map<String, Object>) item).get("id");
            if (id != null) out.add(String.valueOf(id));
        }
        return out;
    }

    /** 供前端/调试：把一次校验失败渲染成一行 */
    public static String describe(Result r) {
        return r == null || r.ok ? "" : r.rejectionText();
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 预留：批量校验（一个 plan 内的多步） */
    public List<Result> validateAll(String familyId, List<Map<String, Object>> drafts,
                                    Map<String, Object> ctx) {
        List<Result> out = new ArrayList<>();
        List<String> recent = new ArrayList<>();
        for (Map<String, Object> d : drafts) {
            String tool = str(d.get("tool"));
            Map<String, Object> args = new LinkedHashMap<>();
            Object a = d.get("arguments");
            if (a instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) a).entrySet()) {
                    args.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            Result r = validate(familyId, tool, args, ctx, recent);
            out.add(r);
            if (r.ok) recent.add(r.fingerprint);
        }
        return out;
    }
}
