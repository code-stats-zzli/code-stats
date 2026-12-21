package com.omni.framework.ext.zprobe.guard;

/** 目标不在授权白名单内：直接拒绝，不发出任何探针字节。 */
public class UnauthorizedTargetException extends RuntimeException {
    public UnauthorizedTargetException(String target) {
        super("目标不在授权白名单内：" + target + "（请配置 zprobe.allow 的 CIDR）");
    }
}
