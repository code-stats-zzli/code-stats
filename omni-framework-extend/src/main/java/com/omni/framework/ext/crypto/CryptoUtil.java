package com.omni.framework.ext.crypto;

import org.bouncycastle.crypto.InvalidCipherTextException;
import org.bouncycastle.crypto.engines.SM2Engine;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECParameterSpec;
import org.bouncycastle.util.encoders.Hex;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * 统一加解密工具能力（无第三方业务依赖，仅 BouncyCastle）。
 *
 * <p>覆盖：摘要（MD5/SHA-1/224/256/384/512/SM3）、HMAC、对称（AES/DES/3DES/SM4，
 * ECB/CBC/GCM）、非对称（RSA/SM2）、编码（Base64/Hex/URL）、安全随机。</p>
 *
 * <p>所有"输入/输出"约定：</p>
 * <ul>
 *   <li>文本输入按 UTF-8；</li>
 *   <li>密钥/IV 支持三种输入格式：HEX、BASE64、RAW(UTF-8 文本)，由 caller 指定；</li>
 *   <li>加密结果输出 Base64（默认）或 HEX；解密时自动识别输入格式；</li>
 *   <li>非对称密钥以 PKCS#8(私钥) / X.509(公钥) 的 PEM 或 Base64 形式传递。</li>
 * </ul>
 */
public final class CryptoUtil {
    private static final SecureRandom RANDOM = new SecureRandom();
    public static final String BC = BouncyCastleProvider.PROVIDER_NAME;

    static {
        if (Security.getProvider(BC) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    private CryptoUtil() {}

    // ==================== 格式编码 ====================

    public static String toBase64(byte[] data) {
        return Base64.getEncoder().encodeToString(data);
    }

    public static byte[] fromBase64(String s) {
        String t = s == null ? "" : s.trim();
        return Base64.getDecoder().decode(t.replaceAll("\\s", ""));
    }

    public static String toHex(byte[] data) {
        return Hex.toHexString(data);
    }

    public static byte[] fromHex(String s) {
        String t = s == null ? "" : s.trim().replaceAll("[\\s:-]", "");
        if ((t.length() & 1) != 0) throw new IllegalArgumentException("HEX 长度必须为偶数");
        return Hex.decode(t);
    }

    /** 自动识别：先看是否 HEX（偶数且仅 0-9a-fA-F），否则 Base64，最后按 UTF-8 文本 */
    public static byte[] decodeKey(String text, String format) {
        String t = text == null ? "" : text.trim();
        String f = format == null ? "AUTO" : format.toUpperCase();
        if ("HEX".equals(f)) return fromHex(t);
        if ("BASE64".equals(f)) return fromBase64(t);
        if ("RAW".equals(f) || "UTF8".equals(f)) return t.getBytes(StandardCharsets.UTF_8);
        // AUTO
        if (!t.isEmpty() && (t.length() & 1) == 0 && t.matches("[0-9a-fA-F]+")) return fromHex(t);
        try {
            return Base64.getDecoder().decode(t.replaceAll("\\s", ""));
        } catch (Exception e) {
            return t.getBytes(StandardCharsets.UTF_8);
        }
    }

    public static String urlEncode(String text) {
        try {
            return URLEncoder.encode(text == null ? "" : text, "UTF-8");
        } catch (Exception e) {
            return text == null ? "" : text;
        }
    }

    public static String urlDecode(String text) {
        try {
            return URLDecoder.decode(text == null ? "" : text, "UTF-8");
        } catch (Exception e) {
            return text == null ? "" : text;
        }
    }

    public static String bytesToOutput(byte[] data, String outputFormat) {
        return "HEX".equalsIgnoreCase(outputFormat) ? toHex(data) : toBase64(data);
    }

    // ==================== 摘要 ====================

    /** 支持 MD5/SHA-1/SHA-224/SHA-256/SHA-384/SHA-512/SM3 */
    public static String digest(String algorithm, byte[] data, String outputFormat) {
        String alg = normalizeDigest(algorithm);
        try {
            MessageDigest md = "SM3".equals(alg)
                    ? MessageDigest.getInstance("SM3", BC)
                    : MessageDigest.getInstance(alg);
            return bytesToOutput(md.digest(data), outputFormat);
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("不支持的摘要算法: " + algorithm, e);
        }
    }

    private static String normalizeDigest(String algorithm) {
        String a = (algorithm == null ? "MD5" : algorithm.trim()).toUpperCase().replace("-", "");
        switch (a) {
            case "MD5": return "MD5";
            case "SHA1": return "SHA-1";
            case "SHA224": return "SHA-224";
            case "SHA256": return "SHA-256";
            case "SHA384": return "SHA-384";
            case "SHA512": return "SHA-512";
            case "SM3": return "SM3";
            default: return algorithm == null ? "MD5" : algorithm.trim().toUpperCase();
        }
    }

    /** 支持 HmacMD5/HmacSHA1/HmacSHA256/HmacSHA512/HmacSM3 */
    public static String hmac(String algorithm, byte[] key, byte[] data, String outputFormat) {
        String alg = (algorithm == null ? "HmacSHA256" : algorithm.trim());
        String name = alg.toUpperCase().replace("-", "").replace("HMAC", "Hmac");
        if ("HMACSM3".equals(name)) name = "HmacSM3";
        try {
            Mac mac = Mac.getInstance(name, BC);
            mac.init(new SecretKeySpec(key, name));
            return bytesToOutput(mac.doFinal(data), outputFormat);
        } catch (NoSuchAlgorithmException | NoSuchProviderException e) {
            // 回退到默认 provider
            try {
                Mac mac = Mac.getInstance(name);
                mac.init(new SecretKeySpec(key, name));
                return bytesToOutput(mac.doFinal(data), outputFormat);
            } catch (Exception ex) {
                throw new IllegalArgumentException("不支持的 HMAC 算法: " + algorithm, ex);
            }
        } catch (InvalidKeyException e) {
            throw new IllegalArgumentException("HMAC 密钥无效: " + e.getMessage(), e);
        }
    }

    // ==================== 对称加密 ====================

    /** 生成对称密钥。algorithm: AES(16/24/32)/DES(8)/3DES(24)/SM4(16) */
    public static byte[] generateSymmetricKey(String algorithm, int keyBits) {
        String alg = (algorithm == null ? "AES" : algorithm.trim().toUpperCase());
        int bits = keyBits > 0 ? keyBits : defaultKeyBits(alg);
        byte[] key = new byte[bits / 8];
        RANDOM.nextBytes(key);
        // DES 奇偶校验位处理（JCE 要求）
        if ("DES".equals(alg)) fixDesParity(key);
        return key;
    }

    private static void fixDesParity(byte[] key) {
        for (int i = 0; i < key.length; i++) {
            int b = key[i] & 0xFE;
            b |= Integer.bitCount(b & 0xFF) % 2 == 0 ? 1 : 0;
            key[i] = (byte) b;
        }
    }

    private static int defaultKeyBits(String alg) {
        switch (alg) {
            case "DES": return 64;
            case "DES3":
            case "3DES": return 192;
            case "SM4": return 128;
            default: return 256;
        }
    }

    private static String jceName(String algorithm, String mode, String padding) {
        String alg = (algorithm == null ? "AES" : algorithm.trim().toUpperCase());
        if ("3DES".equals(alg)) alg = "DESede";
        String m = mode == null || mode.trim().isEmpty() ? "ECB" : mode.trim().toUpperCase();
        String p = padding == null || padding.trim().isEmpty() ? "PKCS5Padding" : padding.trim();
        // BC 中 SM4 的填充写作 PKCS7Padding；Java 的 PKCS5Padding 在 BC 下等价处理
        if ("SM4".equals(alg) && "PKCS5PADDING".equals(p.toUpperCase().replace("-", ""))) {
            p = "PKCS7Padding";
        }
        return alg + "/" + m + "/" + p;
    }

    /** 对称加密。mode: ECB/CBC/GCM；返回密文字节（GCM 时尾部附 16 字节 tag） */
    public static byte[] symmetricEncrypt(String algorithm, String mode, String padding,
                                          byte[] key, byte[] iv, byte[] plain) throws Exception {
        String alg = (algorithm == null ? "AES" : algorithm.trim().toUpperCase());
        String transformation = jceName(algorithm, mode, padding);
        Provider provider = "SM4".equals(alg) ? getBC() : null;
        Cipher cipher = provider != null
                ? Cipher.getInstance(transformation, provider)
                : Cipher.getInstance(transformation);
        SecretKeySpec keySpec = new SecretKeySpec(key, "SM4".equals(alg) ? "SM4" : ("3DES".equals(alg) || "DES3".equals(alg) ? "DESede" : alg));
        String m = mode == null || mode.trim().isEmpty() ? "ECB" : mode.trim().toUpperCase();
        if ("GCM".equals(m)) {
            GCMParameterSpec spec = new GCMParameterSpec(128, iv);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, spec);
        } else if ("CBC".equals(m) || "CFB".equals(m) || "OFB".equals(m) || "CTR".equals(m)) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new IvParameterSpec(iv));
        } else {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
        }
        return cipher.doFinal(plain);
    }

    /** 对称解密 */
    public static byte[] symmetricDecrypt(String algorithm, String mode, String padding,
                                          byte[] key, byte[] iv, byte[] cipherText) throws Exception {
        String alg = (algorithm == null ? "AES" : algorithm.trim().toUpperCase());
        String transformation = jceName(algorithm, mode, padding);
        Provider provider = "SM4".equals(alg) ? getBC() : null;
        Cipher cipher = provider != null
                ? Cipher.getInstance(transformation, provider)
                : Cipher.getInstance(transformation);
        SecretKeySpec keySpec = new SecretKeySpec(key, "SM4".equals(alg) ? "SM4" : ("3DES".equals(alg) || "DES3".equals(alg) ? "DESede" : alg));
        String m = mode == null || mode.trim().isEmpty() ? "ECB" : mode.trim().toUpperCase();
        if ("GCM".equals(m)) {
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));
        } else if ("CBC".equals(m) || "CFB".equals(m) || "OFB".equals(m) || "CTR".equals(m)) {
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new IvParameterSpec(iv));
        } else {
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
        }
        return cipher.doFinal(cipherText);
    }

    public static Provider getBC() {
        return Security.getProvider(BC);
    }

    /** 生成指定长度 IV（GCM 12 字节，其它 16 字节） */
    public static byte[] generateIv(String mode) {
        int len = "GCM".equalsIgnoreCase(mode) ? 12 : 16;
        byte[] iv = new byte[len];
        RANDOM.nextBytes(iv);
        return iv;
    }

    // ==================== RSA ====================

    /** 生成 RSA 密钥对，返回 PEM 文本 */
    public static Map<String, String> generateRsaKeyPair(int keySize) throws Exception {
        int bits = keySize >= 1024 ? keySize : 2048;
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(bits, RANDOM);
        KeyPair kp = gen.generateKeyPair();
        Map<String, String> m = new HashMap<>();
        m.put("publicKey", toPem("PUBLIC KEY", kp.getPublic().getEncoded()));
        m.put("privateKey", toPem("PRIVATE KEY", kp.getPrivate().getEncoded()));
        m.put("keySize", String.valueOf(bits));
        return m;
    }

    /** RSA 公钥加密 / 私钥解密 */
    public static byte[] rsaEncrypt(String publicKeyBase64, byte[] data) throws Exception {
        PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(fromPem(publicKeyBase64)));
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, pk);
        return c.doFinal(data);
    }

    public static byte[] rsaDecrypt(String privateKeyBase64, byte[] data) throws Exception {
        PrivateKey sk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(fromPem(privateKeyBase64)));
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.DECRYPT_MODE, sk);
        return c.doFinal(data);
    }

    /** RSA 私钥签名 / 公钥验签。algorithm: SHA256withRSA / SHA1withRSA ... */
    public static byte[] rsaSign(String privateKeyBase64, byte[] data, String signAlg) throws Exception {
        PrivateKey sk = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(fromPem(privateKeyBase64)));
        Signature s = Signature.getInstance(signAlg == null ? "SHA256withRSA" : signAlg);
        s.initSign(sk, RANDOM);
        s.update(data);
        return s.sign();
    }

    public static boolean rsaVerify(String publicKeyBase64, byte[] data, byte[] sig, String signAlg) throws Exception {
        PublicKey pk = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(fromPem(publicKeyBase64)));
        Signature s = Signature.getInstance(signAlg == null ? "SHA256withRSA" : signAlg);
        s.initVerify(pk);
        s.update(data);
        return s.verify(sig);
    }

    // ==================== SM2 ====================

    /** 生成 SM2 密钥对（PEM） */
    public static Map<String, String> generateSm2KeyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC", BC);
        gen.initialize(new java.security.spec.ECGenParameterSpec("sm2p256v1"), RANDOM);
        KeyPair kp = gen.generateKeyPair();
        Map<String, String> m = new HashMap<>();
        m.put("publicKey", toPem("PUBLIC KEY", kp.getPublic().getEncoded()));
        m.put("privateKey", toPem("PRIVATE KEY", kp.getPrivate().getEncoded()));
        m.put("keySize", "256");
        return m;
    }

    /** SM2 加密（C1C3C2，BC 默认） */
    public static byte[] sm2Encrypt(String publicKeyBase64, byte[] data) throws Exception {
        PublicKey pub = KeyFactory.getInstance("EC", BC).generatePublic(new X509EncodedKeySpec(fromPem(publicKeyBase64)));
        org.bouncycastle.jce.interfaces.ECPublicKey ecPub = (org.bouncycastle.jce.interfaces.ECPublicKey) pub;
        ECParameterSpec spec = ecPub.getParameters();
        ECDomainParameters domain = new ECDomainParameters(spec.getCurve(), spec.getG(), spec.getN(), spec.getH());
        ECPublicKeyParameters params = new ECPublicKeyParameters(ecPub.getQ(), domain);
        SM2Engine engine = new SM2Engine(SM2Engine.Mode.C1C3C2);
        engine.init(true, new ParametersWithRandom(params, RANDOM));
        return engine.processBlock(data, 0, data.length);
    }

    public static byte[] sm2Decrypt(String privateKeyBase64, byte[] cipher) throws Exception {
        PrivateKey priv = KeyFactory.getInstance("EC", BC).generatePrivate(new PKCS8EncodedKeySpec(fromPem(privateKeyBase64)));
        org.bouncycastle.jce.interfaces.ECPrivateKey ecPriv = (org.bouncycastle.jce.interfaces.ECPrivateKey) priv;
        ECParameterSpec spec = ecPriv.getParameters();
        ECDomainParameters domain = new ECDomainParameters(spec.getCurve(), spec.getG(), spec.getN(), spec.getH());
        ECPrivateKeyParameters params = new ECPrivateKeyParameters(ecPriv.getD(), domain);
        SM2Engine engine = new SM2Engine(SM2Engine.Mode.C1C3C2);
        engine.init(false, params);
        return engine.processBlock(cipher, 0, cipher.length);
    }

    /** SM2 签名（SM3withSM2），signature 为 r||s */
    public static byte[] sm2Sign(String privateKeyBase64, byte[] data) throws Exception {
        PrivateKey priv = KeyFactory.getInstance("EC", BC).generatePrivate(new PKCS8EncodedKeySpec(fromPem(privateKeyBase64)));
        Signature s = Signature.getInstance("SM3withSM2", BC);
        s.initSign(priv, RANDOM);
        s.update(data);
        return s.sign();
    }

    public static boolean sm2Verify(String publicKeyBase64, byte[] data, byte[] sig) throws Exception {
        PublicKey pub = KeyFactory.getInstance("EC", BC).generatePublic(new X509EncodedKeySpec(fromPem(publicKeyBase64)));
        Signature s = Signature.getInstance("SM3withSM2", BC);
        s.initVerify(pub);
        s.update(data);
        return s.verify(sig);
    }

    // ==================== PEM 辅助 ====================

    public static String toPem(String type, byte[] der) {
        String b64 = toBase64(der);
        StringBuilder sb = new StringBuilder();
        sb.append("-----BEGIN ").append(type).append("-----\n");
        for (int i = 0; i < b64.length(); i += 64) {
            sb.append(b64, i, Math.min(i + 64, b64.length())).append('\n');
        }
        sb.append("-----END ").append(type).append("-----");
        return sb.toString();
    }

    /** 接受 PEM 或裸 Base64 */
    public static byte[] fromPem(String pem) {
        String t = pem == null ? "" : pem.trim();
        if (t.contains("-----BEGIN")) {
            String body = t.replaceAll("-----BEGIN [^-]+-----", "")
                    .replaceAll("-----END [^-]+-----", "")
                    .replaceAll("\\s", "");
            return Base64.getDecoder().decode(body);
        }
        return Base64.getDecoder().decode(t.replaceAll("\\s", ""));
    }

    public static byte[] randomBytes(int len) {
        byte[] b = new byte[len];
        RANDOM.nextBytes(b);
        return b;
    }

    /** 从文本派生固定长度密钥（用于"默认密码→密钥"场景，SHA-256 摘要后截取） */
    public static byte[] deriveKey(String password, String algorithm) {
        String alg = (algorithm == null ? "AES" : algorithm.toUpperCase());
        int bits = defaultKeyBits(alg);
        byte[] hash;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            hash = md.digest(password.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            hash = password.getBytes(StandardCharsets.UTF_8);
        }
        byte[] key = new byte[bits / 8];
        System.arraycopy(hash, 0, key, 0, Math.min(key.length, hash.length));
        if ("DES".equals(alg)) fixDesParity(key);
        return key;
    }
}
