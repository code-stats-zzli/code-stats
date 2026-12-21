package com.omni.business.assistance.auth.service;

import com.omni.business.assistance.auth.model.AuthConfig;
import com.omni.business.assistance.auth.model.AuthTicket;
import com.omni.business.assistance.auth.model.AuthUser;
import com.omni.framework.ext.crypto.CryptoUtil;
import com.omni.framework.log.LoggerFactory;
import com.omni.framework.log.core.Logger;
import com.omni.framework.ext.resource.JsonTableStore;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 默认认证实现（业务层）：用户存 resources/user/user.json，密码 MD5(HEX) 落盘。
 * token 保存在内存并受 TTL 控制；页面导航额外写入同名 Cookie 以支持刷新。
 */
@Service
public class LocalJsonAuthProvider implements AuthProvider {
    private static final Logger log = LoggerFactory.getLogger(LocalJsonAuthProvider.class);
    private static final String GROUP = "user";
    private static final String TABLE = "user";
    private static final String DEFAULT_PASSWORD = "CodeStats@123456.com";
    public static final String DEFAULT_USERNAME = "admin";

    private static volatile AuthProvider INSTANCE;

    /** 供业务层过滤器获取当前认证实现 */
    public static AuthProvider current() { return INSTANCE; }

    private final ConcurrentHashMap<String, Long> tokens = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> tokenUsers = new ConcurrentHashMap<>();
    private volatile AuthConfig config;

    public LocalJsonAuthProvider() {
        INSTANCE = this;
        this.config = AuthConfig.load();
        ensureDefaults();
        log.info("业务认证模块已初始化：mode={}, runtimeMode={}, tokenName={}, 用户表={}",
                config.mode, config.runtimeMode, config.tokenName, JsonTableStore.tablePath(GROUP, TABLE));
    }

    // ==================== 初始化与用户读写 ====================

    private void ensureDefaults() {
        List<Map<String, Object>> rows = JsonTableStore.rows(GROUP, TABLE);
        boolean hasCodeStats = false;
        boolean hasOmni = false;
        AuthUser admin = null;
        for (Map<String, Object> r : rows) {
            String name = String.valueOf(r.get("username"));
            if ("codestats".equalsIgnoreCase(name)) hasCodeStats = true;
            if ("omni".equalsIgnoreCase(name)) hasOmni = true;
            if (DEFAULT_USERNAME.equalsIgnoreCase(name)) {
                admin = new AuthUser();
                admin.id = String.valueOf(r.get("id"));
                admin.passwordHash = String.valueOf(r.get("passwordHash") == null ? "" : r.get("passwordHash"));
                admin.role = String.valueOf(r.get("role") == null ? "" : r.get("role"));
            }
        }
        if (!hasCodeStats) {
            upsertUser("u-codestats", "codestats", "CodeStats", DEFAULT_PASSWORD,
                    AuthUser.ROLE_SUPER_ADMIN, "平台超级管理员（默认初始化）");
        }
        if (!hasOmni) {
            upsertUser("u-omni", "omni", "Omni", DEFAULT_PASSWORD,
                    AuthUser.ROLE_BUSINESS_ADMIN, "平台业务管理员（默认初始化）");
        }
        ensureAdmin(admin);
    }

    private void ensureAdmin(AuthUser existing) {
        String adminPassword = ConfigLoader.getProperty("auth.admin.password", DEFAULT_PASSWORD);
        if (adminPassword == null || adminPassword.isEmpty()) adminPassword = DEFAULT_PASSWORD;
        String expectedRole = config.isDev() ? AuthUser.ROLE_DEVELOPER : AuthUser.ROLE_SUPER_ADMIN;
        String expectedHash = config.isDev() ? "" : md5(adminPassword);
        String description = config.isDev()
                ? "开发模式内置管理员（无需密码）"
                : "部署模式内置管理员";

        if (existing == null) {
            upsertUser("u-admin", DEFAULT_USERNAME, "Administrator",
                    config.isDev() ? null : adminPassword, expectedRole, description);
            return;
        }
        // 从开发模式切到部署模式时补齐密码；开发模式则确保免密
        if (!expectedRole.equals(existing.role)
                || (config.isDev() && !existing.passwordHash.isEmpty())
                || (!config.isDev() && existing.passwordHash.isEmpty())) {
            Map<String, Object> row = new LinkedHashMap<>();
            long now = System.currentTimeMillis();
            AuthUser old = findById(existing.id);
            row.put("id", existing.id);
            row.put("username", DEFAULT_USERNAME);
            row.put("displayName", old == null ? "Administrator" : old.displayName);
            row.put("passwordHash", expectedHash);
            row.put("role", expectedRole);
            row.put("description", description);
            row.put("enabled", old == null || old.enabled);
            row.put("createdAt", old == null || old.createdAt == 0 ? now : old.createdAt);
            row.put("updatedAt", now);
            JsonTableStore.upsert(GROUP, TABLE, "id", row);
        }
    }

    private void upsertUser(String id, String username, String displayName, String password,
                            String role, String description) {
        Map<String, Object> row = new LinkedHashMap<>();
        long now = System.currentTimeMillis();
        row.put("id", id);
        row.put("username", username);
        row.put("displayName", displayName);
        row.put("passwordHash", md5(password));
        row.put("role", role);
        row.put("description", description);
        row.put("enabled", true);
        row.put("createdAt", now);
        row.put("updatedAt", now);
        JsonTableStore.upsert(GROUP, TABLE, "id", row);
    }

    private static String md5(String text) {
        if (text == null || text.isEmpty()) return "";
        return CryptoUtil.digest("MD5", text.getBytes(StandardCharsets.UTF_8), "HEX");
    }

    private AuthUser findUser(String username) {
        String name = username == null || username.trim().isEmpty() ? DEFAULT_USERNAME : username.trim();
        for (AuthUser u : JsonTableStore.list(GROUP, TABLE, AuthUser.class)) {
            if (name.equalsIgnoreCase(u.username)) return u;
        }
        return null;
    }

    private AuthUser findById(String id) {
        if (id == null) return null;
        for (AuthUser u : JsonTableStore.list(GROUP, TABLE, AuthUser.class)) {
            if (id.equals(u.id)) return u;
        }
        return null;
    }

    // ==================== AuthProvider 实现 ====================

    @Override
    public AuthTicket login(String username, String password) {
        AuthUser user = findUser(username);
        if (user == null || !user.enabled) return null;

        boolean developerFree = AuthUser.ROLE_DEVELOPER.equals(user.role)
                && (config.isDev() || config.developerNoPassword);
        if (!developerFree) {
            String hash = md5(password);
            String stored = user.passwordHash == null ? "" : user.passwordHash;
            if (stored.isEmpty() || !hash.equalsIgnoreCase(stored)) return null;
        }
        return issue(user);
    }

    @Override
    public AuthUser current(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        Long expires = tokens.get(token);
        if (expires == null) return null;
        if (expires < System.currentTimeMillis()) {
            tokens.remove(token);
            tokenUsers.remove(token);
            return null;
        }
        AuthUser user = findById(tokenUsers.get(token));
        if (user == null || !user.enabled) {
            tokens.remove(token);
            tokenUsers.remove(token);
            return null;
        }
        return user;
    }

    @Override
    public AuthTicket issue(AuthUser user) {
        String token = CryptoUtil.toHex(CryptoUtil.randomBytes(32));
        long expiresAt = System.currentTimeMillis() + config.ttlSeconds * 1000L;
        tokens.put(token, expiresAt);
        tokenUsers.put(token, user.id);
        AuthTicket ticket = new AuthTicket();
        ticket.token = token;
        ticket.expiresAt = expiresAt;
        ticket.mode = config.mode;
        ticket.tokenName = config.tokenName;
        ticket.runtimeMode = config.runtimeMode;
        ticket.user = user.toPublicMap();
        return ticket;
    }

    @Override
    public boolean logout(String token) {
        if (token == null) return false;
        tokenUsers.remove(token);
        return tokens.remove(token) != null;
    }

    @Override
    public List<Map<String, Object>> listUsers() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AuthUser u : JsonTableStore.list(GROUP, TABLE, AuthUser.class)) {
            out.add(u.toPublicMap());
        }
        return out;
    }

    @Override
    public Map<String, Object> saveUser(AuthUser input, String newPassword) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (input == null || input.username == null || input.username.trim().isEmpty()) {
            result.put("success", false);
            result.put("error", "用户名不能为空");
            return result;
        }
        String username = input.username.trim();
        for (AuthUser u : JsonTableStore.list(GROUP, TABLE, AuthUser.class)) {
            if (username.equalsIgnoreCase(u.username) && !username.equalsIgnoreCase(input.id)) {
                result.put("success", false);
                result.put("error", "用户名已存在：" + username);
                return result;
            }
        }
        long now = System.currentTimeMillis();
        String id = input.id == null || input.id.trim().isEmpty()
                ? "u-" + CryptoUtil.toHex(CryptoUtil.randomBytes(8)) : input.id.trim();
        AuthUser old = findById(id);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", id);
        row.put("username", username);
        row.put("displayName", input.displayName == null || input.displayName.trim().isEmpty()
                ? username : input.displayName.trim());
        row.put("role", input.role == null ? AuthUser.ROLE_USER : input.role);
        row.put("description", input.description == null ? "" : input.description);
        row.put("enabled", input.enabled);
        row.put("createdAt", old == null || old.createdAt == 0 ? now : old.createdAt);
        row.put("updatedAt", now);
        String hash = old == null ? "" : (old.passwordHash == null ? "" : old.passwordHash);
        if (newPassword != null && !newPassword.trim().isEmpty()) hash = md5(newPassword);
        row.put("passwordHash", hash);
        JsonTableStore.upsert(GROUP, TABLE, "id", row);
        result.put("success", true);
        result.put("user", findById(id).toPublicMap());
        return result;
    }

    @Override
    public boolean deleteUser(String id) {
        AuthUser target = findById(id);
        if (target == null) return false;
        if (AuthUser.ROLE_SUPER_ADMIN.equals(target.role)) {
            int superAdmins = 0;
            for (AuthUser u : JsonTableStore.list(GROUP, TABLE, AuthUser.class)) {
                if (AuthUser.ROLE_SUPER_ADMIN.equals(u.role) && u.enabled) superAdmins++;
            }
            if (superAdmins <= 1) return false;
        }
        return JsonTableStore.delete(GROUP, TABLE, "id", id);
    }

    @Override
    public List<Map<String, Object>> roles() {
        List<Map<String, Object>> list = new ArrayList<>();
        String[][] defs = {
                {AuthUser.ROLE_SUPER_ADMIN, "超级管理员", "全部权限，含用户与认证配置"},
                {AuthUser.ROLE_BUSINESS_ADMIN, "业务管理员", "业务模块管理权限"},
                {AuthUser.ROLE_USER, "普通用户", "常规功能使用权限"},
                {AuthUser.ROLE_DEVELOPER, "开发者", "无需密码即可登录，便于本地调试"}
        };
        for (String[] d : defs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", d[0]);
            m.put("name", d[1]);
            m.put("description", d[2]);
            m.put("noPassword", AuthUser.ROLE_DEVELOPER.equals(d[0]));
            list.add(m);
        }
        return list;
    }

    @Override
    public AuthConfig config() { return config; }

    @Override
    public void saveConfig(AuthConfig cfg) {
        if (cfg != null) cfg.save();
        this.config = AuthConfig.load();
        ensureAdmin(findUser(DEFAULT_USERNAME));
    }
}
