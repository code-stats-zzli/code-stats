package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.PresetTarget;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预置目标目录：常见网站、数据库、邮箱等。
 *
 * <p>公网目标标记 publicTarget=true，前端只做地址/端口提示，不默认深度爬取。</p>
 */
public final class PresetCatalog {

    private static final Map<String, PresetTarget> MAP = new LinkedHashMap<>();

    static {
        add("baidu", "百度", "网站", "www.baidu.com", 443, "https", "WEB",
                "公开站点，只做端口与首页探测", true);
        add("github", "GitHub", "代码托管", "github.com", 443, "https", "WEB",
                "公开站点，只做端口与首页探测", true);
        add("mysql-local", "MySQL（本机）", "数据库", "127.0.0.1", 3306, "tcp", "DATABASE",
                "默认本地实例，连接需账号密码", false);
        add("oracle-local", "Oracle（本机）", "数据库", "127.0.0.1", 1521, "tcp", "DATABASE",
                "默认本地实例，连接需账号密码", false);
        add("redis-local", "Redis（本机）", "缓存", "127.0.0.1", 6379, "tcp", "DATABASE",
                "默认本地实例，可能无需密码", false);
        add("ssh-local", "SSH（本机）", "系统服务", "127.0.0.1", 22, "tcp", "SSH",
                "本地 SSH，连接需账号或密钥", false);
        add("mail-163-imap", "163 邮箱 IMAP", "邮箱", "imap.163.com", 993, "tls", "MAIL",
                "需邮箱账号与授权码", true);
        add("mail-163-smtp", "163 邮箱 SMTP", "邮箱", "smtp.163.com", 465, "tls", "MAIL",
                "需邮箱账号与授权码", true);
        add("mail-qq-imap", "QQ 邮箱 IMAP", "邮箱", "imap.qq.com", 993, "tls", "MAIL",
                "需邮箱账号与授权码", true);
        add("mail-qq-smtp", "QQ 邮箱 SMTP", "邮箱", "smtp.qq.com", 465, "tls", "MAIL",
                "需邮箱账号与授权码", true);
    }

    private PresetCatalog() {}

    private static void add(String id, String name, String category, String host, int port,
                            String protocol, String serviceType, String note, boolean publicTarget) {
        PresetTarget t = new PresetTarget();
        t.id = id;
        t.name = name;
        t.category = category;
        t.host = host;
        t.port = port;
        t.protocol = protocol;
        t.serviceType = serviceType;
        t.note = note;
        t.publicTarget = publicTarget;
        MAP.put(id, t);
    }

    public static List<PresetTarget> all() {
        return new ArrayList<>(MAP.values());
    }

    public static PresetTarget get(String id) {
        return id == null ? null : MAP.get(id.trim());
    }
}
