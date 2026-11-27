package com.omni.business.assistance.transfer.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 下载/上传管理配置。
 * <p>全部字段使用 public + Jackson 直接序列化，持久化到 resources/transfer/config.json。</p>
 */
public class TransferConfig {

    /** 配置 id（多配置场景下的唯一标识） */
    public String id;
    /** 配置名称（界面下拉显示） */
    public String name = "";
    /** 绑定的 Web 连接器 id（执行时自动注入 key） */
    public String connectorId = "";
    public long createdAt;
    public long updatedAt;

    /** 工作目录（可多个，文件列表与上传扫描都基于这些目录） */
    public List<String> workDirs = new ArrayList<>(Arrays.asList("resources/download"));

    public Download download = new Download();
    public Upload upload = new Upload();
    public Schedule schedule = new Schedule();

    /** 请求参数：名/值 + 是否启用 */
    public static class Param {
        public boolean enabled = true;
        public String name = "";
        public String value = "";
        public Param() {}
        public Param(String name, String value) { this.name = name; this.value = value; }
    }

    /** 下载配置 */
    public static class Download {
        /** 下载地址（支持 {date} 占位符，按 timeFormat 替换） */
        public String url = "";
        /** 请求方式：GET / POST，默认 GET */
        public String method = "GET";
        /** 请求参数，默认写入请求体 */
        public List<Param> params = new ArrayList<>();
        /** 参数位置：body（默认，写入请求体） / query（拼到 URL 查询串） */
        public String paramPlacement = "body";
        /** 额外请求头（从 curl / HAR / Postman 识别导入） */
        public List<Param> headers = new ArrayList<>();
        /** 请求体类型：json / form / multipart / raw，空表示按默认 JSON 处理 */
        public String bodyType = "";
        /** 原始请求体（无法拆成键值参数时使用，如 XML / 自定义文本） */
        public String bodyRaw = "";
        /** 下载后保存的文件名；留空则用响应头/URL 推断 */
        public String filename = "";
        /** token 放在 header 还是 cookie */
        public String tokenPlacement = "header";
        public String tokenName = "Authorization";
        /** header 模式的前缀，如 "Bearer " */
        public String tokenPrefix = "Bearer ";
        public String token = "";
        /** 登录地址：401/失败时用账号密码换 token 再重试一次 */
        public String loginUrl = "";
        public String loginUsername = "";
        public String loginPassword = "";
        /** 登录响应中 token 的字段路径，如 token / data.token */
        public String loginTokenField = "token";
        /** 是否下载到按时间命名的子目录 */
        public boolean subDirEnabled = true;
        /** 子目录时间格式，默认文件名加时分秒 */
        public String timeFormat = "yyyyMMdd-HHmmss";
        /** 下载完成后清理旧文件 */
        public boolean cleanOldEnabled = true;
        public int keepDays = 7;
    }

    /** 上传配置 */
    public static class Upload {
        /** HTTP / EMAIL */
        public String mode = "HTTP";
        public String url = "";
        /** 请求方式：GET / POST，默认 POST */
        public String method = "POST";
        /** 请求参数，默认写入请求体（multipart 表单字段） */
        public List<Param> params = new ArrayList<>();
        /** 参数位置：body（默认，写入请求体） / query（拼到 URL 查询串） */
        public String paramPlacement = "body";
        /** 额外请求头（从 curl / HAR / Postman 识别导入）；multipart 的 Content-Type 会自动生成 */
        public List<Param> headers = new ArrayList<>();
        /** multipart 文件字段名 */
        public String fileField = "file";
        public String tokenPlacement = "header";
        public String tokenName = "Authorization";
        public String tokenPrefix = "Bearer ";
        public String token = "";
        public String loginUrl = "";
        public String loginUsername = "";
        public String loginPassword = "";
        public String loginTokenField = "token";

        /** 上传前压缩为 zip */
        public boolean zipEnabled = true;
        /** zip 加密密码，留空不加密 */
        public String zipPassword = "";
        /** 分卷大小（MB），0 表示不分卷 */
        public int splitSizeMb = 0;
        /** 只上传新文件/有变更的文件（按 大小+修改时间 记录） */
        public boolean skipUploaded = true;

        /** 上传规则：目录（相对工作目录或绝对路径）+ 通配符 */
        public List<Rule> rules = new ArrayList<>(Arrays.asList(new Rule()));

        public Email email = new Email();
    }

    /** 上传规则 */
    public static class Rule {
        public boolean enabled = true;
        /** 目录：相对工作目录，或绝对路径 */
        public String dir = "";
        /** 文件名通配符，多个用逗号分隔，如 *.pdf,*.docx；* 表示全部 */
        public String patterns = "*";
        /** 是否包含子目录 */
        public boolean recursive = true;
        public Rule() {}
        public Rule(String dir, String patterns) { this.dir = dir; this.patterns = patterns; }
    }

    /** 邮件配置 */
    public static class Email {
        public String host = "";
        public int port = 465;
        /** true=SSL(465)，false=明文/STARTTLS(25/587) */
        public boolean ssl = true;
        public boolean starttls = false;
        public String username = "";
        public String password = "";
        public String from = "";
        /** 收件人，多个用逗号分隔 */
        public String to = "";
        public String subject = "文件传输 {name}";
        public String body = "您好，附件为 {name}，请查收。";
        /** 单封邮件附件上限（MB） */
        public int maxAttachmentMb = 20;
        /** 分卷后发邮件前先合并 */
        public boolean mergeBeforeSend = true;
    }

    /** 定时调度 */
    public static class Schedule {
        public boolean enabled = false;
        public int intervalMinutes = 30;
        /** DOWNLOAD / UPLOAD / BOTH */
        public String action = "BOTH";
        /** true=到点只生成待确认任务 */
        public boolean requireConfirm = true;
    }
}
