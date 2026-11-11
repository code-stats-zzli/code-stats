/**
 * 格式转换（转换 / 解压 / 压缩 三 Tab，均使用 iframe 保留原功能）
 */
import { PageHeader } from './_PageHeader.js';

export const Converter = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🔄 工具箱" sub="格式转换 / 解压 / 压缩"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../converter/index.html" class="conv-iframe" title="格式转换"></iframe>
            </div>
        </div>`,
    style: `.conv-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};