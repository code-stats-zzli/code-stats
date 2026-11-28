package com.omni.business.assistance.discover.model;

import java.util.UUID;

/**
 * 通用服务连接器记录：用于邮箱、FTP、SMB 等没有独立存储模型的类型。
 *
 * <p>Web / SSH / 数据库仍分别落到各自既有存储，保证现有功能可直接使用；
 * 其余类型统一存到这里，新增类型只需增加 ConnectorType 枚举值，无需改存储结构。</p>
 */
public class ServiceConnectorRecord {

    public String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    public String name = "";
    /** MAIL / FTP / SMB / RDP / MQ / CUSTOM */
    public String type = "CUSTOM";
    public String host = "";
    public int port;
    public String serviceName = "";
    public String username = "";
    /** SM4 密文，接口永不回显明文 */
    public String passwordEnc = "";
    /** 额外字段（JSON 字符串），如邮箱协议、数据库名等 */
    public String extra = "";
    public long createdAt = System.currentTimeMillis();
    public long updatedAt = System.currentTimeMillis();
}
