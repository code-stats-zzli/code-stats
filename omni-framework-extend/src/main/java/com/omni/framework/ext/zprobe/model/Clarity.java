package com.omni.framework.ext.zprobe.model;

/** 认证明确性：决定走 L2 快路径 / L3 补照 / L4 尽力照。 */
public enum Clarity {
    EXPLICIT,
    SEMI_EXPLICIT,
    IMPLICIT,
    UNKNOWN
}
