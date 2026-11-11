/**
 * 系统管理：菜单 + 子面板（日志 / 集群 / SSH / 参数）
 * 使用 iframe 保留原系统管理页面功能
 */
import { PageHeader } from './_PageHeader.js';

export const Sys = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🖥️ 系统管理" sub="日志 / 集群 / SSH / 参数"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../sys/sys.html" class="sys-iframe" title="系统管理"></iframe>
            </div>
        </div>`,
    style: `.sys-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};