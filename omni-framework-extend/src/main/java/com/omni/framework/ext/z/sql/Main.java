package com.omni.framework.ext.z.sql;

/**
 * 兼容入口：SQL 数据面板执行能力已整体迁入 com.omni.framework.ext.z.db.data，
 * 此类仅转发参数到统一实现，确保历史命令 java -cp com.omni.framework.ext.z.jar com.omni.framework.ext.z.sql.Main 继续可用。
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws Exception {
        com.omni.framework.ext.z.db.data.sql.ZsqlMain.main(args);
    }
}
