/**
 * API 调试：使用 iframe 嵌入原页面（保留全部功能）
 */
import { PageHeader } from './_PageHeader.js';

export const ApiExplorer = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🔌 API 调试" sub="接口调试 / 自定义 API"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../apiexplorer/index.html" class="embed-iframe" title="API 调试"></iframe>
            </div>
        </div>`,
    style: `.embed-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};