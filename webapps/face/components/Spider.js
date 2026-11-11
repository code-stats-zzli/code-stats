/**
 * 网页爬虫：iframe 保留原功能
 */
import { PageHeader } from './_PageHeader.js';

export const Spider = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🕷️ 网页爬虫" sub="CSDN 博客下载"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../spider/spider.html" class="spider-iframe" title="爬虫"></iframe>
            </div>
        </div>`,
    style: `.spider-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};