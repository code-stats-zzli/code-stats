/**
 * 可视化页面搭建器：iframe
 */
import { PageHeader } from './_PageHeader.js';

export const Builder = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🧱 页面搭建" sub="拖拽元素 / 导出 HTML/JSON"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../builder/index.html" class="bd-iframe" title="页面搭建"></iframe>
            </div>
        </div>`,
    style: `.bd-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};