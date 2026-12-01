package com.omni.business.assistance.discover.service;

import com.omni.business.assistance.discover.model.PresetGroup;
import com.omni.business.assistance.discover.model.PresetTarget;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 预置目标注册表：按服务类型分组维护常见目标，供前端目录树勾选。
 *
 * <p>分组固定为 6 类，新增预置项只需在静态块里加一行 {@code add(...)}；
 * 分组与叶子都保序（LinkedHashMap），前端按 {@code order} 排序展示。</p>
 *
 * <p>约定：</p>
 * <ul>
 *   <li>host=127.0.0.1 的项标记 {@code local=true}，前端显示「本机」标签；</li>
 *   <li>公网站点标记 {@code publicTarget=true}，只做端口与首页探测；</li>
 *   <li>id 全局唯一，前端提交 {@code presetIds[]} 即按 id 取记录。</li>
 * </ul>
 */
public final class PresetCatalog {

    public static final String CAT_DATABASE = "database";
    public static final String CAT_MAIL = "mail";
    public static final String CAT_WEB = "web";
    public static final String CAT_REMOTE = "remote";
    public static final String CAT_MIDDLEWARE = "middleware";
    public static final String CAT_FILE = "file";

    private static final Map<String, PresetGroup> GROUPS = new LinkedHashMap<>();
    private static final Map<String, PresetTarget> MAP = new LinkedHashMap<>();

    static {
        group(CAT_DATABASE, "数据库", "\uD83D\uDDC4", "关系型 / NoSQL / 缓存 / 检索", 1);
        group(CAT_MAIL, "邮箱", "\u2709", "SMTP / IMAP / POP3，含 163、QQ、企业邮", 2);
        group(CAT_WEB, "Web 网站", "\uD83C\uDF10", "本机服务与常见公网站点", 3);
        group(CAT_REMOTE, "系统与远程", "\uD83D\uDD10", "SSH / RDP / SMB / VNC / WinRM", 4);
        group(CAT_MIDDLEWARE, "消息与中间件", "\uD83E\uDDE9", "Kafka / RabbitMQ / ZooKeeper / Nacos", 5);
        group(CAT_FILE, "文件与存储", "\uD83D\uDCC1", "FTP / Rsync / NFS / MinIO / HDFS", 6);

        // ==================== 数据库 ====================
        add(CAT_DATABASE, "mysql-local", "MySQL（本机）", "127.0.0.1", 3306, "tcp", "DATABASE", "MySQL",
                "默认本地实例，连接需账号密码");
        add(CAT_DATABASE, "mariadb-local", "MariaDB（本机）", "127.0.0.1", 3306, "tcp", "DATABASE", "MariaDB",
                "与 MySQL 同端口，按驱动选择");
        add(CAT_DATABASE, "oracle-local", "Oracle（本机）", "127.0.0.1", 1521, "tcp", "DATABASE", "Oracle",
                "默认本地实例，连接需账号密码");
        add(CAT_DATABASE, "postgresql-local", "PostgreSQL（本机）", "127.0.0.1", 5432, "tcp", "DATABASE", "PostgreSQL",
                "默认本地实例，连接需账号密码");
        add(CAT_DATABASE, "sqlserver-local", "SQL Server（本机）", "127.0.0.1", 1433, "tcp", "DATABASE", "SQL Server",
                "默认本地实例，连接需账号密码");
        add(CAT_DATABASE, "mongodb-local", "MongoDB（本机）", "127.0.0.1", 27017, "tcp", "DATABASE", "MongoDB",
                "默认端口，常无需认证");
        add(CAT_DATABASE, "redis-local", "Redis（本机）", "127.0.0.1", 6379, "tcp", "DATABASE", "Redis",
                "缓存实例，可能无需密码");
        add(CAT_DATABASE, "elasticsearch-local", "Elasticsearch（本机）", "127.0.0.1", 9200, "http", "DATABASE",
                "Elasticsearch", "REST 接口，需鉴权时用账号密码");
        add(CAT_DATABASE, "memcached-local", "Memcached（本机）", "127.0.0.1", 11211, "tcp", "DATABASE", "Memcached",
                "内存缓存，通常无认证");
        add(CAT_DATABASE, "clickhouse-local", "ClickHouse（本机）", "127.0.0.1", 8123, "http", "DATABASE",
                "ClickHouse", "HTTP 接口 8123，原生协议 9000");
        add(CAT_DATABASE, "db2-local", "DB2（本机）", "127.0.0.1", 50000, "tcp", "DATABASE", "IBM DB2",
                "默认实例端口");
        add(CAT_DATABASE, "dm-local", "达梦 DM8（本机）", "127.0.0.1", 5236, "tcp", "DATABASE", "达梦 DM8",
                "国产数据库默认端口");
        add(CAT_DATABASE, "kingbase-local", "人大金仓（本机）", "127.0.0.1", 54321, "tcp", "DATABASE", "KingBase",
                "国产数据库默认端口");
        add(CAT_DATABASE, "cassandra-local", "Cassandra（本机）", "127.0.0.1", 9042, "tcp", "DATABASE", "Cassandra",
                "CQL 原生端口");
        add(CAT_DATABASE, "neo4j-local", "Neo4j（本机）", "127.0.0.1", 7474, "http", "DATABASE", "Neo4j",
                "浏览器与 HTTP 接口");

        // ==================== 邮箱 ====================
        add(CAT_MAIL, "mail-163-imap", "163 邮箱 IMAP", "imap.163.com", 993, "tls", "MAIL", "163 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-163-smtp", "163 邮箱 SMTP", "smtp.163.com", 465, "tls", "MAIL", "163 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-163-pop3", "163 邮箱 POP3", "pop.163.com", 995, "tls", "MAIL", "163 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-qq-imap", "QQ 邮箱 IMAP", "imap.qq.com", 993, "tls", "MAIL", "QQ 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-qq-smtp", "QQ 邮箱 SMTP", "smtp.qq.com", 465, "tls", "MAIL", "QQ 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-qq-pop3", "QQ 邮箱 POP3", "pop.qq.com", 995, "tls", "MAIL", "QQ 邮箱",
                "需邮箱账号与授权码", true);
        add(CAT_MAIL, "mail-exmail-imap", "腾讯企业邮 IMAP", "imap.exmail.qq.com", 993, "tls", "MAIL", "腾讯企业邮",
                "需企业邮箱账号与密码", true);
        add(CAT_MAIL, "mail-exmail-smtp", "腾讯企业邮 SMTP", "smtp.exmail.qq.com", 465, "tls", "MAIL", "腾讯企业邮",
                "需企业邮箱账号与密码", true);
        add(CAT_MAIL, "mail-aliyun-imap", "阿里企业邮 IMAP", "imap.qiye.aliyun.com", 993, "tls", "MAIL", "阿里企业邮",
                "需企业邮箱账号与密码", true);
        add(CAT_MAIL, "mail-gmail-imap", "Gmail IMAP", "imap.gmail.com", 993, "tls", "MAIL", "Gmail",
                "需应用专用密码", true);
        add(CAT_MAIL, "mail-outlook-imap", "Outlook IMAP", "outlook.office365.com", 993, "tls", "MAIL", "Outlook 365",
                "需账号与应用密码", true);
        add(CAT_MAIL, "mail-local-smtp", "本机 SMTP", "127.0.0.1", 25, "tcp", "MAIL", "SMTP",
                "本机邮件服务，可能开放中继");
        add(CAT_MAIL, "mail-local-imap", "本机 IMAP", "127.0.0.1", 143, "tcp", "MAIL", "IMAP",
                "本机邮件服务");

        // ==================== Web 网站 ====================
        add(CAT_WEB, "web-local-80", "本机 HTTP 80", "127.0.0.1", 80, "http", "WEB", "HTTP",
                "本机 Web 服务默认端口");
        add(CAT_WEB, "web-local-443", "本机 HTTPS 443", "127.0.0.1", 443, "https", "WEB", "HTTPS",
                "本机 HTTPS 服务");
        add(CAT_WEB, "web-local-8080", "本机 8080", "127.0.0.1", 8080, "http", "WEB", "Tomcat / 网关",
                "Tomcat、Spring Boot、网关常用端口");
        add(CAT_WEB, "web-local-3000", "本机 3000", "127.0.0.1", 3000, "http", "WEB", "Node 前端",
                "Node / React / Next 开发端口");
        add(CAT_WEB, "web-local-5173", "本机 5173", "127.0.0.1", 5173, "http", "WEB", "Vite",
                "Vite 开发服务器默认端口");
        add(CAT_WEB, "web-local-8000", "本机 8000", "127.0.0.1", 8000, "http", "WEB", "Django / Python",
                "Python Web 常用端口");
        add(CAT_WEB, "web-baidu", "百度", "www.baidu.com", 443, "https", "WEB", "百度",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-github", "GitHub", "github.com", 443, "https", "WEB", "GitHub",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-taobao", "淘宝", "www.taobao.com", 443, "https", "WEB", "淘宝",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-jd", "京东", "www.jd.com", 443, "https", "WEB", "京东",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-zhihu", "知乎", "www.zhihu.com", 443, "https", "WEB", "知乎",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-bilibili", "哔哩哔哩", "www.bilibili.com", 443, "https", "WEB", "哔哩哔哩",
                "公开站点，只做端口与首页探测", true);
        add(CAT_WEB, "web-nginx", "Nginx 默认页", "127.0.0.1", 80, "http", "WEB", "Nginx",
                "Nginx 默认监听 80");
        add(CAT_WEB, "web-tomcat", "Tomcat 管理台", "127.0.0.1", 8080, "http", "WEB", "Tomcat",
                "Tomcat 默认 8080");
        add(CAT_WEB, "web-iis", "IIS 站点", "127.0.0.1", 80, "http", "WEB", "IIS",
                "Windows IIS 默认 80");

        // ==================== 系统与远程 ====================
        add(CAT_REMOTE, "ssh-local", "SSH（本机）", "127.0.0.1", 22, "tcp", "SSH", "OpenSSH",
                "本机 SSH，连接需账号或密钥");
        add(CAT_REMOTE, "rdp-local", "RDP 远程桌面（本机）", "127.0.0.1", 3389, "tcp", "RDP", "Windows RDP",
                "Windows 远程桌面");
        add(CAT_REMOTE, "telnet-local", "Telnet（本机）", "127.0.0.1", 23, "tcp", "CUSTOM", "Telnet",
                "明文远程登录，不建议开放");
        add(CAT_REMOTE, "vnc-local", "VNC（本机）", "127.0.0.1", 5900, "tcp", "CUSTOM", "VNC",
                "图形远程桌面");
        add(CAT_REMOTE, "winrm-local", "WinRM（本机）", "127.0.0.1", 5985, "http", "CUSTOM", "WinRM",
                "Windows 远程管理，5985 HTTP / 5986 HTTPS");
        add(CAT_REMOTE, "smb-local", "SMB 共享（本机）", "127.0.0.1", 445, "tcp", "SMB", "SMB",
                "Windows 文件共享");

        // ==================== 消息与中间件 ====================
        add(CAT_MIDDLEWARE, "kafka-local", "Kafka", "127.0.0.1", 9092, "tcp", "MQ", "Kafka",
                "Broker 默认端口");
        add(CAT_MIDDLEWARE, "rabbitmq-local", "RabbitMQ AMQP", "127.0.0.1", 5672, "tcp", "MQ", "RabbitMQ",
                "AMQP 协议端口");
        add(CAT_MIDDLEWARE, "rabbitmq-ui", "RabbitMQ 管理台", "127.0.0.1", 15672, "http", "WEB", "RabbitMQ",
                "管理界面，需账号密码");
        add(CAT_MIDDLEWARE, "zookeeper-local", "ZooKeeper", "127.0.0.1", 2181, "tcp", "CUSTOM", "ZooKeeper",
                "客户端连接端口");
        add(CAT_MIDDLEWARE, "rocketmq-local", "RocketMQ NameServer", "127.0.0.1", 9876, "tcp", "MQ", "RocketMQ",
                "NameServer 默认端口");
        add(CAT_MIDDLEWARE, "activemq-local", "ActiveMQ", "127.0.0.1", 61616, "tcp", "MQ", "ActiveMQ",
                "OpenWire 协议端口");
        add(CAT_MIDDLEWARE, "nacos-local", "Nacos", "127.0.0.1", 8848, "http", "WEB", "Nacos",
                "注册配置中心控制台");
        add(CAT_MIDDLEWARE, "consul-local", "Consul", "127.0.0.1", 8500, "http", "WEB", "Consul",
                "服务发现与配置");
        add(CAT_MIDDLEWARE, "etcd-local", "Etcd", "127.0.0.1", 2379, "tcp", "CUSTOM", "Etcd",
                "客户端通信端口");

        // ==================== 文件与存储 ====================
        add(CAT_FILE, "ftp-local", "FTP（本机）", "127.0.0.1", 21, "tcp", "FTP", "FTP",
                "文件传输，凭据明文传输");
        add(CAT_FILE, "sftp-local", "SFTP（本机）", "127.0.0.1", 22, "tcp", "FTP", "SFTP",
                "基于 SSH 的文件传输");
        add(CAT_FILE, "rsync-local", "Rsync（本机）", "127.0.0.1", 873, "tcp", "FTP", "Rsync",
                "同步服务默认端口");
        add(CAT_FILE, "nfs-local", "NFS（本机）", "127.0.0.1", 2049, "tcp", "CUSTOM", "NFS",
                "网络文件系统");
        add(CAT_FILE, "minio-local", "MinIO 控制台", "127.0.0.1", 9000, "http", "WEB", "MinIO",
                "对象存储，9000 API / 9001 控制台");
        add(CAT_FILE, "hdfs-local", "HDFS NameNode", "127.0.0.1", 50070, "http", "WEB", "HDFS",
                "Hadoop NameNode 页面");
    }

    private PresetCatalog() {}

    private static void group(String id, String name, String icon, String desc, int order) {
        GROUPS.put(id, new PresetGroup(id, name, icon, desc, order));
    }

    private static void add(String categoryId, String id, String name, String host, int port,
                            String protocol, String serviceType, String product, String note) {
        add(categoryId, id, name, host, port, protocol, serviceType, product, note, false);
    }

    private static void add(String categoryId, String id, String name, String host, int port,
                            String protocol, String serviceType, String product, String note,
                            boolean publicTarget) {
        PresetGroup g = GROUPS.get(categoryId);
        if (g == null) return;
        PresetTarget t = new PresetTarget();
        t.id = id;
        t.name = name;
        t.categoryId = categoryId;
        t.category = g.name;
        t.host = host;
        t.port = port;
        t.protocol = protocol;
        t.serviceType = serviceType;
        t.product = product;
        t.note = note;
        t.publicTarget = publicTarget;
        t.local = "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host);
        g.items.add(t);
        MAP.put(id, t);
    }

    // ==================== 查询 ====================

    /** 扁平列表（可按分类 id 过滤） */
    public static List<PresetTarget> all(String categoryId) {
        if (categoryId == null || categoryId.trim().isEmpty()) return new ArrayList<>(MAP.values());
        String c = categoryId.trim();
        List<PresetTarget> out = new ArrayList<>();
        for (PresetTarget t : MAP.values()) {
            if (c.equalsIgnoreCase(t.categoryId)) out.add(t);
        }
        return out;
    }

    /** 目录树：分组 + 组内叶子，组按 order 排序 */
    public static List<PresetGroup> tree() {
        List<PresetGroup> out = new ArrayList<>(GROUPS.values());
        out.sort((a, b) -> Integer.compare(a.order, b.order));
        return out;
    }

    /** 按名称 / 主机 / 端口 / 备注模糊搜索 */
    public static List<PresetTarget> search(String q) {
        if (q == null || q.trim().isEmpty()) return new ArrayList<>(MAP.values());
        String k = q.trim().toLowerCase();
        List<PresetTarget> out = new ArrayList<>();
        for (PresetTarget t : MAP.values()) {
            if (contains(t.name, k) || contains(t.host, k) || contains(t.product, k)
                    || contains(t.note, k) || String.valueOf(t.port).contains(k)) {
                out.add(t);
            }
        }
        return out;
    }

    public static PresetTarget get(String id) {
        return id == null ? null : MAP.get(id.trim());
    }

    public static List<PresetTarget> get(List<String> ids) {
        List<PresetTarget> out = new ArrayList<>();
        if (ids == null) return out;
        for (String id : ids) {
            PresetTarget t = get(id);
            if (t != null && !out.contains(t)) out.add(t);
        }
        return out;
    }

    /** 分组统计：id → 数量 */
    public static Map<String, Integer> counts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (PresetGroup g : GROUPS.values()) m.put(g.id, g.items.size());
        return m;
    }

    private static boolean contains(String s, String k) {
        return s != null && s.toLowerCase().contains(k);
    }

    /** 只读视图，便于测试 */
    public static List<PresetGroup> groups() {
        return Collections.unmodifiableList(new ArrayList<>(GROUPS.values()));
    }
}
