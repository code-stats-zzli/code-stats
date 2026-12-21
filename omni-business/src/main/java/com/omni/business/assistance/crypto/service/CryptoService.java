package com.omni.business.assistance.crypto.service;

import com.omni.framework.ext.crypto.CryptoKeyStore;
import com.omni.framework.ext.crypto.CryptoUtil;
import com.omni.framework.spring.annotation.Service;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 加解密工具门面：把 {@link CryptoUtil} 的能力封装成"输入 Map → 输出 Map"，供 Controller 使用。
 *
 * <p>统一约定：所有请求参数从 Map 取，输出 key 稳定，便于前端 controller 统一渲染。</p>
 */
@Service
public class CryptoService {

    private static String s(Map<String, Object> m, String key, String def) {
        Object v = m == null ? null : m.get(key);
        return v == null ? def : String.valueOf(v);
    }

    private static byte[] data(Map<String, Object> m, String key) {
        return s(m, key, "").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] keyBytes(Map<String, Object> m, String key, String defFormat) {
        return CryptoUtil.decodeKey(s(m, key, ""), s(m, key + "Format", defFormat));
    }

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

    // ==================== 摘要 ====================

    public Map<String, Object> hash(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "MD5");
            String out = s(req, "outputFormat", "HEX");
            String hex = CryptoUtil.digest(alg, data(req, "text"), out);
            return ok("algorithm", alg, "result", hex, "outputFormat", out);
        } catch (Exception e) {
            return err("摘要失败: " + e.getMessage());
        }
    }

    public Map<String, Object> hmac(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "HmacSHA256");
            String out = s(req, "outputFormat", "HEX");
            byte[] key = keyBytes(req, "key", "RAW");
            String result = CryptoUtil.hmac(alg, key, data(req, "text"), out);
            return ok("algorithm", alg, "result", result, "outputFormat", out);
        } catch (Exception e) {
            return err("HMAC 失败: " + e.getMessage());
        }
    }

    // ==================== 对称 ====================

    public Map<String, Object> symmetricEncrypt(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "AES");
            String mode = s(req, "mode", "ECB");
            String padding = s(req, "padding", "PKCS5Padding");
            String out = s(req, "outputFormat", "BASE64");
            byte[] key = keyBytes(req, "key", "HEX");
            byte[] iv = ("ECB".equalsIgnoreCase(mode)) ? new byte[0] : keyBytes(req, "iv", "HEX");
            byte[] cipher = CryptoUtil.symmetricEncrypt(alg, mode, padding, key, iv, data(req, "text"));
            String result = CryptoUtil.bytesToOutput(cipher, out);
            String ivOut = iv.length == 0 ? "" : CryptoUtil.bytesToOutput(iv, out);
            return ok("algorithm", alg, "mode", mode, "padding", padding,
                    "result", result, "iv", ivOut, "outputFormat", out);
        } catch (Exception e) {
            return err("加密失败: " + e.getMessage());
        }
    }

    public Map<String, Object> symmetricDecrypt(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "AES");
            String mode = s(req, "mode", "ECB");
            String padding = s(req, "padding", "PKCS5Padding");
            String in = s(req, "inputFormat", "BASE64");
            byte[] key = keyBytes(req, "key", "HEX");
            byte[] iv = ("ECB".equalsIgnoreCase(mode)) ? new byte[0] : keyBytes(req, "iv", "HEX");
            byte[] cipher = CryptoUtil.decodeKey(s(req, "text", ""), in);
            byte[] plain = CryptoUtil.symmetricDecrypt(alg, mode, padding, key, iv, cipher);
            return ok("algorithm", alg, "result", new String(plain, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return err("解密失败: " + e.getMessage());
        }
    }

    public Map<String, Object> generateSymmetricKey(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "AES");
            int bits = parseInt(s(req, "bits", "256"), 256);
            byte[] key = CryptoUtil.generateSymmetricKey(alg, bits);
            byte[] iv = CryptoUtil.generateIv(s(req, "mode", "CBC"));
            return ok("algorithm", alg, "key", CryptoUtil.toHex(key),
                    "keyBase64", CryptoUtil.toBase64(key), "bits", bits,
                    "iv", CryptoUtil.toHex(iv), "ivBase64", CryptoUtil.toBase64(iv));
        } catch (Exception e) {
            return err("生成密钥失败: " + e.getMessage());
        }
    }

    // ==================== 非对称 ====================

    public Map<String, Object> generateKeyPair(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "RSA");
            Map<String, String> kp = "SM2".equalsIgnoreCase(alg)
                    ? CryptoUtil.generateSm2KeyPair()
                    : CryptoUtil.generateRsaKeyPair(parseInt(s(req, "bits", "2048"), 2048));
            return ok("algorithm", alg, "publicKey", kp.get("publicKey"),
                    "privateKey", kp.get("privateKey"), "keySize", kp.get("keySize"));
        } catch (Exception e) {
            return err("生成密钥对失败: " + e.getMessage());
        }
    }

    public Map<String, Object> asymmetric(Map<String, Object> req) {
        try {
            String alg = s(req, "algorithm", "RSA");
            String op = s(req, "operation", "ENCRYPT");
            boolean sm2 = "SM2".equalsIgnoreCase(alg);
            byte[] input = data(req, "text");
            String pub = s(req, "publicKey", "");
            String pri = s(req, "privateKey", "");
            String out = s(req, "outputFormat", "BASE64");
            Object result;
            if ("ENCRYPT".equalsIgnoreCase(op)) {
                byte[] r = sm2 ? CryptoUtil.sm2Encrypt(pub, input) : CryptoUtil.rsaEncrypt(pub, input);
                result = CryptoUtil.bytesToOutput(r, out);
            } else if ("DECRYPT".equalsIgnoreCase(op)) {
                byte[] cipher = CryptoUtil.decodeKey(s(req, "text", ""), s(req, "inputFormat", "BASE64"));
                byte[] r = sm2 ? CryptoUtil.sm2Decrypt(pri, cipher) : CryptoUtil.rsaDecrypt(pri, cipher);
                result = new String(r, StandardCharsets.UTF_8);
            } else if ("SIGN".equalsIgnoreCase(op)) {
                byte[] r = sm2 ? CryptoUtil.sm2Sign(pri, input)
                        : CryptoUtil.rsaSign(pri, input, s(req, "signAlgorithm", "SHA256withRSA"));
                result = CryptoUtil.bytesToOutput(r, out);
            } else if ("VERIFY".equalsIgnoreCase(op)) {
                byte[] sign = CryptoUtil.decodeKey(s(req, "signature", ""), s(req, "inputFormat", "BASE64"));
                boolean v = sm2 ? CryptoUtil.sm2Verify(pub, input, sign)
                        : CryptoUtil.rsaVerify(pub, input, sign, s(req, "signAlgorithm", "SHA256withRSA"));
                return ok("algorithm", alg, "operation", op, "verified", v,
                        "result", v ? "验签通过" : "验签失败");
            } else {
                return err("未知操作: " + op);
            }
            return ok("algorithm", alg, "operation", op, "result", result);
        } catch (Exception e) {
            return err("非对称运算失败: " + e.getMessage());
        }
    }

    // ==================== 编码 ====================

    public Map<String, Object> encode(Map<String, Object> req) {
        try {
            String op = s(req, "operation", "ENCODE");
            String codec = s(req, "codec", "BASE64");
            String text = s(req, "text", "");
            String result;
            boolean encode = "ENCODE".equalsIgnoreCase(op);
            if ("HEX".equalsIgnoreCase(codec)) {
                result = encode ? CryptoUtil.toHex(text.getBytes(StandardCharsets.UTF_8))
                        : new String(CryptoUtil.fromHex(text), StandardCharsets.UTF_8);
            } else if ("URL".equalsIgnoreCase(codec)) {
                result = encode ? CryptoUtil.urlEncode(text) : CryptoUtil.urlDecode(text);
            } else {
                result = encode ? CryptoUtil.toBase64(text.getBytes(StandardCharsets.UTF_8))
                        : new String(CryptoUtil.fromBase64(text), StandardCharsets.UTF_8);
            }
            return ok("codec", codec, "operation", op, "result", result);
        } catch (Exception e) {
            return err("编码失败: " + e.getMessage());
        }
    }

    /** SM4 通用加解密（使用密钥仓库的 active 密钥或指定 keyId） */
    public Map<String, Object> sm4(Map<String, Object> req) {
        try {
            String op = s(req, "operation", "ENCRYPT");
            String text = s(req, "text", "");
            String keyId = s(req, "keyId", "");
            String out = s(req, "outputFormat", "BASE64");
            Object result;
            if ("DECRYPT".equalsIgnoreCase(op)) {
                result = CryptoKeyStore.sm4Decrypt(text);
            } else {
                // 输出裸密文（Base64(IV+cipher)），不含 keyId；keyId 只决定用哪把密钥加密
                result = keyId.isEmpty() ? CryptoKeyStore.sm4Encrypt(text)
                        : CryptoKeyStore.sm4Encrypt(text, keyId);
            }
            return ok("operation", op, "result", result, "activeKeyId", CryptoKeyStore.activeId());
        } catch (Exception e) {
            return err("SM4 运算失败: " + e.getMessage());
        }
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }
}
