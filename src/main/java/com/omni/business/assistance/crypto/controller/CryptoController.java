package com.omni.business.assistance.crypto.controller;

import com.omni.business.assistance.crypto.service.CryptoService;
import com.omni.business.assistance.crypto.service.DbPasswordService;
import com.omni.framework.crypto.CryptoKeyStore;
import com.omni.framework.crypto.CryptoUtil;
import com.omni.framework.spring.annotation.*;
import com.omni.framework.util.JsonUtil;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 加解密工具 API：/crypto/api/*
 *
 * <p>所有操作返回 {success:true/false, ...}；示例数据由 /algorithms 提供，前端直接渲染。</p>
 */
@Controller
@RequestMapping("/crypto/api")
public class CryptoController {

    @Autowired private CryptoService cryptoService;
    @Autowired private DbPasswordService dbPasswordService;

    @RequestMapping("/algorithms")
    @ResponseBody
    public String algorithms() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("groups", algorithmGroups());
        resp.put("defaults", defaults());
        return JsonUtil.toJson(resp);
    }

    @RequestMapping("/hash")
    @ResponseBody
    public String hash(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.hash(body)); }

    @RequestMapping("/hmac")
    @ResponseBody
    public String hmac(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.hmac(body)); }

    @RequestMapping("/symmetric/encrypt")
    @ResponseBody
    public String symmetricEncrypt(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.symmetricEncrypt(body)); }

    @RequestMapping("/symmetric/decrypt")
    @ResponseBody
    public String symmetricDecrypt(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.symmetricDecrypt(body)); }

    @RequestMapping("/symmetric/key")
    @ResponseBody
    public String symmetricKey(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.generateSymmetricKey(body)); }

    @RequestMapping("/asymmetric/keypair")
    @ResponseBody
    public String keyPair(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.generateKeyPair(body)); }

    @RequestMapping("/asymmetric/operation")
    @ResponseBody
    public String asymmetric(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.asymmetric(body)); }

    @RequestMapping("/encode")
    @ResponseBody
    public String encode(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.encode(body)); }

    @RequestMapping("/sm4")
    @ResponseBody
    public String sm4(@RequestBody Map<String, Object> body) { return JsonUtil.toJson(cryptoService.sm4(body)); }

    // ==================== 密钥管理 ====================

    @RequestMapping("/keys")
    @ResponseBody
    public String keys() {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("success", true);
        resp.put("keys", CryptoKeyStore.list());
        resp.put("activeId", CryptoKeyStore.activeId());
        resp.put("path", CryptoKeyStore.filePath().toAbsolutePath().toString());
        return JsonUtil.toJson(resp);
    }

    @RequestMapping("/keys/generate")
    @ResponseBody
    public String generateKey(@RequestBody Map<String, Object> body) {
        try {
            String alg = body == null ? "SM4" : String.valueOf(body.getOrDefault("algorithm", "SM4"));
            String note = body == null ? "" : String.valueOf(body.getOrDefault("note", ""));
            Map<String, Object> key = CryptoKeyStore.generateKey(alg, note);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", true);
            resp.put("key", key);
            resp.put("message", "已生成密钥 " + key.get("id") + "，需手动切换到 active 才生效");
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("生成密钥失败: " + e.getMessage());
        }
    }

    @RequestMapping("/keys/activate")
    @ResponseBody
    public String activateKey(@RequestBody Map<String, Object> body) {
        try {
            String id = body == null ? "" : String.valueOf(body.getOrDefault("id", ""));
            boolean ok = CryptoKeyStore.setActive(id);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", ok);
            resp.put("activeId", CryptoKeyStore.activeId());
            resp.put("message", ok ? "已切换当前密钥，同时写入 application.properties 的 crypto.sm4.key"
                    : "密钥 id 不存在: " + id);
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("切换密钥失败: " + e.getMessage());
        }
    }

    @RequestMapping("/keys/full")
    @ResponseBody
    public String fullKey(@RequestBody Map<String, Object> body) {
        try {
            String id = body == null ? "" : String.valueOf(body.getOrDefault("id", ""));
            String hex = CryptoKeyStore.fullKey(id);
            Map<String, Object> resp = new LinkedHashMap<>();
            resp.put("success", hex != null);
            resp.put("id", id);
            resp.put("keyHex", hex);
            if (hex != null) resp.put("keyBase64", CryptoUtil.toBase64(CryptoUtil.fromHex(hex)));
            return JsonUtil.toJson(resp);
        } catch (Exception e) {
            return err("读取密钥失败: " + e.getMessage());
        }
    }

    // ==================== 数据库密码 SM4 工具 ====================

    @RequestMapping("/db/inspect")
    @ResponseBody
    public String dbInspect() { return JsonUtil.toJson(dbPasswordService.inspect()); }

    @RequestMapping("/db/decrypt")
    @ResponseBody
    public String dbDecrypt() { return JsonUtil.toJson(dbPasswordService.decrypt()); }

    @RequestMapping("/db/newkey")
    @ResponseBody
    public String dbNewKey(@RequestBody Map<String, Object> body) {
        boolean encUser = body != null && Boolean.TRUE.equals(body.get("encryptUsername"));
        return JsonUtil.toJson(dbPasswordService.newKey(encUser));
    }

    @RequestMapping("/db/encrypt")
    @ResponseBody
    public String dbEncrypt() { return JsonUtil.toJson(dbPasswordService.encryptCurrent()); }

    private String err(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return JsonUtil.toJson(m);
    }

    // ==================== 示例数据 ====================

    private List<Map<String, Object>> algorithmGroups() {
        List<Map<String, Object>> groups = new ArrayList<>();
        groups.add(group("摘要算法", "hash", "不可逆，用于校验数据完整性/口令存储（建议加盐）", new String[]{
                "MD5", "SHA-1", "SHA-256", "SHA-512", "SM3（国密）"
        }, "Hello 加解密\n输出 HEX：MD5=... 、SHA-256=... 、SM3=..."));

        groups.add(group("HMAC 消息认证", "hmac", "带密钥的摘要，用于签名校验，防止篡改", new String[]{
                "HmacMD5", "HmacSHA1", "HmacSHA256", "HmacSHA512", "HmacSM3（国密）"
        }, "密钥(RAW)：my-secret\n消息：Hello\n输出 HEX"));

        groups.add(group("对称加密", "symmetric", "加解密同一密钥，速度快，适合大数据；SM4 为国密", new String[]{
                "AES（128/192/256）", "DES（56bit，已不安全）", "3DES（兼容老系统）", "SM4（国密，128bit）"
        }, "AES-256-CBC：密钥 64 位 HEX + IV 32 位 HEX\nSM4-CBC：密钥 32 位 HEX + IV 32 位 HEX"));

        groups.add(group("非对称加密", "asymmetric", "公钥加密/私钥解密；私钥签名/公钥验签；RSA 与 SM2", new String[]{
                "RSA（1024/2048/4096）", "SM2（国密，基于椭圆曲线）"
        }, "先「生成密钥对」→ 复制公钥/私钥 PEM\n加密：公钥 + 明文 → 密文；解密：私钥 + 密文 → 明文\n签名：私钥 + 原文 → 签名；验签：公钥 + 原文 + 签名"));

        groups.add(group("编码转换", "encode", "非加密，仅做格式转换（Base64/Hex/URL）", new String[]{
                "Base64", "HEX", "URL Encode"
        }, "Base64：明文↔Base64；URL：空格→+、中文→%xx"));

        groups.add(group("SM4 快捷工具", "sm4", "一键使用系统密钥（或指定密钥 id）加解密，密文带 {SM4} 标记", new String[]{
                "加密（当前密钥）", "解密（自动识别密钥 id）"
        }, "加密结果形如 {SM4:k-xxx}Base64...，可直接粘贴到解密框"));
        return groups;
    }

    private Map<String, Object> group(String name, String key, String desc, String[] items, String example) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("key", key);
        m.put("desc", desc);
        m.put("items", Arrays.asList(items));
        m.put("example", example);
        return m;
    }

    private Map<String, Object> defaults() {
        Map<String, Object> m = new LinkedHashMap<>();
        // 默认口令：SHA-256("CodeStats") 截取 16 字节作 SM4 密钥（演示用）
        byte[] sm4 = CryptoUtil.deriveKey("CodeStats", "SM4");
        m.put("defaultPassword", "CodeStats");
        m.put("defaultSm4KeyHex", CryptoUtil.toHex(sm4));
        m.put("defaultAesKeyHex", CryptoUtil.toHex(CryptoUtil.deriveKey("CodeStats", "AES")));
        m.put("defaultIvHex", CryptoUtil.toHex(CryptoUtil.deriveKey("CodeStats-IV-16bytes", "SM4")));
        m.put("systemKeyId", CryptoKeyStore.activeId());
        m.put("systemKeyPath", CryptoKeyStore.filePath().toAbsolutePath().toString());
        return m;
    }
}
