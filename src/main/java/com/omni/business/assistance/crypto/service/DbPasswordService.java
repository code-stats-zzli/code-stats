package com.omni.business.assistance.crypto.service;

import com.omni.framework.crypto.CryptoKeyStore;
import com.omni.framework.crypto.CryptoUtil;
import com.omni.framework.spring.annotation.Service;
import com.omni.framework.spring.config.ConfigLoader;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 数据库密码 SM4 工具。
 *
 * <p>两种操作：</p>
 * <ol>
 *   <li><b>decrypt（默认）</b>：读取 application.properties 的 crypto.sm4.key(id)、db.username、db.password，
 *       若密码带 SM4 前缀则解密打印，明文则原样提示；</li>
 *   <li><b>newkey</b>：生成新密钥→设为 active→用新密钥加密 db.username/db.password→
 *       把密文写回 application.properties（唯一配置源）→打印新密钥与加密后的用户名/密码。
 *       历史密文仍可用旧密钥解密，防止误操作丢失。</li>
 * </ol>
 *
 * <p>注意：修改 db.password 后需重启服务（DataSourceUtils 静态初始化时读取一次）。</p>
 */
@Service
public class DbPasswordService {

    private Map<String, Object> ok(Object... kv) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        for (int i = 0; i + 1 < kv.length; i += 2) r.put(String.valueOf(kv[i]), kv[i + 1]);
        return r;
    }

    private Map<String, Object> err(String msg) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("error", msg);
        return r;
    }

    /** 读取当前配置与密钥状态（不改动任何数据） */
    public Map<String, Object> inspect() {
        Map<String, Object> r = ok();
        r.put("configPath", ConfigLoader.getConfigFilePath().toAbsolutePath().toString());
        r.put("keyStorePath", CryptoKeyStore.filePath().toAbsolutePath().toString());
        r.put("activeKeyId", CryptoKeyStore.activeId());
        r.put("configuredKeyId", ConfigLoader.getProperty("crypto.sm4.keyId", ""));
        r.put("configuredKey", mask(ConfigLoader.getProperty("crypto.sm4.key", "")));
        r.put("dbUsername", mask(ConfigLoader.getProperty("db.username", "")));
        r.put("dbPasswordRaw", mask(ConfigLoader.getProperty("db.password", "")));
        String raw = ConfigLoader.getProperty("db.password", "");
        r.put("dbPasswordEncrypted", CryptoKeyStore.isEncrypted(raw));
        if (CryptoKeyStore.isEncrypted(raw)) {
            try {
                r.put("dbPasswordDecrypted", CryptoKeyStore.sm4Decrypt(raw));
            } catch (Exception e) {
                r.put("dbPasswordDecrypted", "<解密失败: " + e.getMessage() + ">");
            }
        } else {
            r.put("dbPasswordDecrypted", raw);
        }
        return r;
    }

    /** 解密并返回明文（显式工具调用，打印到界面） */
    public Map<String, Object> decrypt() {
        try {
            Map<String, Object> r = ok();
            String user = ConfigLoader.getProperty("db.username", "");
            String pass = ConfigLoader.getProperty("db.password", "");
            r.put("activeKeyId", CryptoKeyStore.activeId());
            r.put("username", user);
            r.put("passwordEncrypted", CryptoKeyStore.isEncrypted(pass));
            r.put("passwordPlain", CryptoKeyStore.sm4Decrypt(pass));
            StringBuilder sb = new StringBuilder();
            sb.append("[SM4 工具] 读取配置: ").append(ConfigLoader.getConfigFilePath()).append('\n');
            sb.append("[SM4 工具] 当前密钥 id: ").append(CryptoKeyStore.activeId()).append('\n');
            sb.append("[SM4 工具] db.username = ").append(user).append('\n');
            sb.append("[SM4 工具] db.password 原文 = ").append(mask(pass)).append('\n');
            sb.append("[SM4 工具] db.password 解密 = ").append(CryptoKeyStore.sm4Decrypt(pass)).append('\n');
            r.put("console", sb.toString());
            return r;
        } catch (Exception e) {
            return err("解密失败: " + e.getMessage());
        }
    }

    /**
     * 生成新密钥并加密数据库用户名/密码，写回配置。
     * @param encryptUsername 是否同时加密用户名
     */
    public Map<String, Object> newKey(boolean encryptUsername) {
        try {
            String oldUser = ConfigLoader.getProperty("db.username", "");
            String oldPassPlain;
            try {
                oldPassPlain = CryptoKeyStore.sm4Decrypt(ConfigLoader.getProperty("db.password", ""));
            } catch (Exception e) {
                return err("旧密码解密失败，无法安全更新: " + e.getMessage());
            }

            // 1. 生成并激活新密钥
            Map<String, Object> key = CryptoKeyStore.generateKey("SM4", "db.password 专用新密钥");
            String newId = String.valueOf(key.get("id"));
            CryptoKeyStore.setActive(newId);

            // 2. 用新密钥加密用户名/密码
            String encPass = CryptoKeyStore.sm4Encrypt(oldPassPlain, newId);
            String encUser = encryptUsername ? CryptoKeyStore.sm4Encrypt(oldUser, newId) : oldUser;

            // 3. 写回系统配置（落盘）
            ConfigLoader.setProperty("db.password", encPass);
            if (encryptUsername) ConfigLoader.setProperty("db.username", encUser);

            Map<String, Object> r = ok();
            r.put("newKeyId", newId);
            r.put("newKeyHex", String.valueOf(key.get("keyHex")));
            r.put("newKeyBase64", CryptoUtil.toBase64(CryptoUtil.fromHex(String.valueOf(key.get("keyHex")))));
            r.put("encryptedUsername", encUser);
            r.put("encryptedPassword", encPass);
            r.put("usernameEncrypted", encryptUsername);
            r.put("restartRequired", true);
            StringBuilder sb = new StringBuilder();
            sb.append("[SM4 工具] 生成新密钥 id=").append(newId).append('\n');
            sb.append("[SM4 工具] 新密钥(HEX) = ").append(key.get("keyHex")).append('\n');
            sb.append("[SM4 工具] 新密钥(Base64) = ").append(r.get("newKeyBase64")).append('\n');
            sb.append("[SM4 工具] 加密前 db.username = ").append(oldUser).append('\n');
            sb.append("[SM4 工具] 加密后 db.username = ").append(encUser).append('\n');
            sb.append("[SM4 工具] 加密后 db.password = ").append(encPass).append('\n');
            sb.append("[SM4 工具] 已写入 ").append(ConfigLoader.getConfigFilePath()).append('\n');
            sb.append("[SM4 工具] ★ 请重启服务使新密码生效\n");
            r.put("console", sb.toString());
            return r;
        } catch (Exception e) {
            return err("生成新密钥失败: " + e.getMessage());
        }
    }

    /** 把当前明文密码用 active 密钥加密并写回配置（不换密钥） */
    public Map<String, Object> encryptCurrent() {
        try {
            String user = ConfigLoader.getProperty("db.username", "");
            String pass = ConfigLoader.getProperty("db.password", "");
            if (CryptoKeyStore.isEncrypted(pass)) {
                return ok("message", "db.password 已是密文，无需重复加密",
                        "encryptedPassword", pass, "changed", false);
            }
            String enc = CryptoKeyStore.sm4Encrypt(pass);
            ConfigLoader.setProperty("db.password", enc);
            Map<String, Object> r = ok();
            r.put("encryptedPassword", enc);
            r.put("activeKeyId", CryptoKeyStore.activeId());
            r.put("restartRequired", true);
            r.put("changed", true);
            r.put("console", "[SM4 工具] 已用当前密钥(" + CryptoKeyStore.activeId()
                    + ")加密 db.password 并写回配置: " + enc + "\n[SM4 工具] ★ 请重启服务使新密码生效\n");
            return r;
        } catch (Exception e) {
            return err("加密失败: " + e.getMessage());
        }
    }

    private static String mask(String s) {
        if (s == null) return "";
        if (s.length() <= 8) return s;
        return s.substring(0, 4) + "***" + s.substring(s.length() - 4);
    }
}
