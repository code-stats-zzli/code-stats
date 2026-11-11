/**
 * 画图：iframe 保留原 diagram 页面
 */
import { PageHeader } from './_PageHeader.js';

export const Diagram = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🎨 SVG 画图" sub="拖拽绘制 / 导出 SVG/PNG"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../diagram/index.html" class="dg-iframe" title="画图"></iframe>
            </div>
        </div>`,
    style: `.dg-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};