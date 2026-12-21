package com.omni.framework.ext.zprobe.model;

/** 探针副作用级别：ScopeGuard 据此决定是否需要显式授权。 */
public enum ProbeKind {
    /** 只读，不写任何字节（SSH/SMTP/MySQL 握手等主动问候）。 */
    PASSIVE_BANNER,
    /** 发只读命令，不改变服务端状态（Redis PING、Memcached version、HTTP GET）。 */
    ACTIVE_READ,
    /** 发握手包建立瞬态连接，不提交凭证（PostgreSQL Startup、LDAP anonymous bind、AMQP start）。 */
    ACTIVE_HANDSHAKE,
    /** 仅凭端口规则推断，未发任何字节。 */
    PORT_PRIOR,
    /** 来自离线回放样本，全程不联网。 */
    REPLAY
}
