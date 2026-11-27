package com.omni.framework.crypto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * 密钥仓库：负责"默认密钥 / 系统配置密钥 / 新生成密钥"的统一管理。
 *
 * <p>存储位置：{@code user.dir/resources/others/crypto-keys.json}</p>
 * <pre>
 * {
 *   "activeId": "default-sm4",
 *   "keys": [
 *     {"id":"default-sm4","algorithm":"SM4","keyHex":"...","source":"DEFAULT","createdAt":"..."}
 *   ]
 * }
 * </pre>
 *
 * <p>设计要点：</p>
 * <ul>
 *   <li>首次启动自动生成一把默认 SM4 密钥并落盘，保证"开箱即用且重启不变"；</li>
 *   <li>支持新增密钥并切换 activeId；旧密钥不删除，保证历史密文仍可解；</li>
 *   <li>同步把 active 密钥写入 application.properties 的 crypto.sm4.key，供其它模块读取；</li>
 *   <li>数据库密码使用 {@code {SM4}...} 前缀标记，解密时自动选 active 密钥，
 *       也可用 {@code {SM4:id}} 指定具体密钥。</li>
 * </ul>
 */
public final class CryptoKeyStore {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path FILE = Paths.get(System.getProperty("user.dir"),
            "resources", "others", "crypto-keys.json").toAbsolutePath().normalize();

    /** 数据库密码密文前缀 */
    public static final String DB_PREFIX = "{SM4}";
    /** 指定密钥的密文前缀：{SM4:<id>} */
    public static final String DB_PREFIX_ID = "{SM4:";

    private static Map<String, Object> store;

    static {
        load();
    }

    private static synchronized void load() {
        try {
            if (Files.isRegularFile(FILE)) {
                byte[] data = Files.readAllBytes(FILE);
                if (data.length > 0) {
                    store = MAPPER.readValue(data, new TypeReference<Map<String, Object>>() {});
                }
            }
        } catch (Exception e) {
            // 文件损坏时不能让调用方崩溃，退化为内存态
        }
        if (store == null) {
            store = new LinkedHashMap<>();
            store.put("activeId", "");
            store.put("keys", new ArrayList<Map<String, Object>>());
        }
        ensureDefaultKey();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> keys() {
        Object k = store.get("keys");
        if (!(k instanceof List)) {
            k = new ArrayList<Map<String, Object>>();
            store.put("keys", k);
        }
        return (List<Map<String, Object>>) k;
    }

    private static synchronized void ensureDefaultKey() {
        if (!keys().isEmpty()) {
            String active = String.valueOf(store.getOrDefault("activeId", ""));
            boolean found = keys().stream().anyMatch(m -> active.equals(m.get("id")));
            if (found) return;
            // 兼容：activeId 丢失时取第一把
            Object first = keys().get(0).get("id");
            if (first != null) {
                store.put("activeId", String.valueOf(first));
                persist();
                return;
            }
        }
        // 默认密钥：固定种子派生，保证首次启动确定、跨实例可复现
        byte[] seed = "CodeStats::Default::SM4::Key::2026".getBytes(StandardCharsets.UTF_8);
        byte[] key = CryptoUtil.deriveKey(new String(seed, StandardCharsets.UTF_8), "SM4");
        addKey("default-sm4", "SM4", CryptoUtil.toHex(key), "DEFAULT", "系统默认密钥（首次启动生成）");
        setActive("default-sm4");
    }

    private static void persist() {
        try {
            Path parent = FILE.getParent();
            if (parent != null) Files.createDirectories(parent);
            Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            Files.write(tmp, MAPPER.writerWithDefaultPrettyPrinter().writeValueAsBytes(store));
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("保存密钥文件失败: " + e.getMessage(), e);
        }
    }

    /** 生成并新增一把密钥。algorithm: SM4/AES/DES/3DES */
    public static synchronized Map<String, Object> generateKey(String algorithm, String note) {
        String alg = algorithm == null || algorithm.trim().isEmpty() ? "SM4" : algorithm.trim().toUpperCase();
        int bits = "SM4".equals(alg) ? 128 : "DES".equals(alg) ? 64
                : ("3DES".equals(alg) || "DES3".equals(alg)) ? 192 : 256;
        byte[] key = CryptoUtil.generateSymmetricKey(alg, bits);
        String id = "k-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        Map<String, Object> m = addKey(id, alg, CryptoUtil.toHex(key), "GENERATED",
                note == null || note.trim().isEmpty() ? "手工生成" : note.trim());
        persist();
        return m;
    }

    private static Map<String, Object> addKey(String id, String alg, String keyHex, String source, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("algorithm", alg);
        m.put("keyHex", keyHex);
        m.put("source", source);
        m.put("note", note);
        m.put("createdAt", new Date().toString());
        keys().add(m);
        return m;
    }

    /** 切换当前密钥（同时写入 application.properties 的 crypto.sm4.key / keyId） */
    public static synchronized boolean setActive(String id) {
        Map<String, Object> found = find(id);
        if (found == null) return false;
        store.put("activeId", id);
        persist();
        try {
            // 同步到系统配置，供其它模块/前端读取
            com.omni.framework.spring.config.ConfigLoader.setProperty("crypto.sm4.key", String.valueOf(found.get("keyHex")));
            com.omni.framework.spring.config.ConfigLoader.setProperty("crypto.sm4.keyId", id);
        } catch (Exception ignored) {
            // 配置写失败不影响密钥仓库本身
        }
        return true;
    }

    public static Map<String, Object> find(String id) {
        if (id == null) return null;
        for (Map<String, Object> m : keys()) {
            if (id.equals(m.get("id"))) return m;
        }
        return null;
    }

    /** 当前激活密钥字节（SM4 用途） */
    public static byte[] activeKey() {
        Map<String, Object> active = find(String.valueOf(store.getOrDefault("activeId", "")));
        if (active == null && !keys().isEmpty()) active = keys().get(0);
        if (active == null) throw new IllegalStateException("没有可用密钥");
        return CryptoUtil.fromHex(String.valueOf(active.get("keyHex")));
    }

    public static String activeId() {
        return String.valueOf(store.getOrDefault("activeId", ""));
    }

    /** 按 id 取密钥字节；找不到时回退 active */
    public static byte[] keyById(String id) {
        Map<String, Object> m = find(id);
        return m == null ? activeKey() : CryptoUtil.fromHex(String.valueOf(m.get("keyHex")));
    }

    /** 密钥列表（隐藏完整 keyHex，仅显示前后各 4 位，避免界面误粘贴泄露） */
    public static List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> m : keys()) {
            Map<String, Object> copy = new LinkedHashMap<>(m);
            String hex = String.valueOf(m.get("keyHex"));
            copy.put("keyHex", hex.length() <= 12 ? hex : hex.substring(0, 6) + "..." + hex.substring(hex.length() - 6));
            copy.put("active", String.valueOf(m.get("id")).equals(activeId()));
            out.add(copy);
        }
        out.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
        return out;
    }

    /** 完整密钥（仅在用户显式请求"查看/复制密钥"时返回） */
    public static String fullKey(String id) {
        Map<String, Object> m = find(id);
        if (m == null) return null;
        return String.valueOf(m.get("keyHex"));
    }

    public static Path filePath() {
        return FILE;
    }

    // ==================== SM4 密码编解码 ====================

    /**
     * 加密明文，输出带前缀的密文：{SM4}&lt;Base64&gt;（CBC + 随机 IV，IV 拼在密文前）。
     */
    public static String sm4Encrypt(String plain) {
        return sm4Encrypt(plain, activeId());
    }

    public static String sm4Encrypt(String plain, String keyId) {
        if (plain == null) return "";
        try {
            byte[] iv = CryptoUtil.generateIv("CBC");
            byte[] key = keyById(keyId);
            byte[] cipher = CryptoUtil.symmetricEncrypt("SM4", "CBC", "PKCS7Padding",
                    key, iv, plain.getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bos.write(iv);
            bos.write(cipher);
            return DB_PREFIX_ID + (keyId == null ? activeId() : keyId) + "}" + CryptoUtil.toBase64(bos.toByteArray());
        } catch (Exception e) {
            throw new IllegalStateException("SM4 加密失败: " + e.getMessage(), e);
        }
    }

    /**
     * 解密：识别 {SM4}&lt;Base64&gt; 或 {SM4:&lt;id&gt;}&lt;Base64&gt;；非密文原样返回。
     */
    public static String sm4Decrypt(String text) {
        if (text == null) return null;
        String t = text.trim();
        String keyId = activeId();
        String body;
        if (t.startsWith(DB_PREFIX_ID)) {
            int end = t.indexOf('}');
            if (end < 0) return t;
            keyId = t.substring(DB_PREFIX_ID.length(), end);
            body = t.substring(end + 1);
        } else if (t.startsWith(DB_PREFIX)) {
            body = t.substring(DB_PREFIX.length());
        } else {
            return t; // 明文，兼容历史配置
        }
        try {
            byte[] all = CryptoUtil.fromBase64(body);
            byte[] iv = Arrays.copyOfRange(all, 0, 16);
            byte[] cipher = Arrays.copyOfRange(all, 16, all.length);
            byte[] plain = CryptoUtil.symmetricDecrypt("SM4", "CBC", "PKCS7Padding",
                    keyById(keyId), iv, cipher);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("SM4 解密失败（密钥 id=" + keyId + "）: " + e.getMessage(), e);
        }
    }

    public static boolean isEncrypted(String text) {
        return text != null && (text.trim().startsWith(DB_PREFIX) || text.trim().startsWith(DB_PREFIX_ID));
    }
}
