/**
 * "网页爬虫"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { spiderApi } from '../_api/index.js';

export const SpiderModule = createListModule({
    id: 'spider',
    title: "网页爬虫",
    sub: "文章采集 / 任务状态 / 导出",
    icon: "🕷️",
    api: spiderApi,
    columns: [
        { key: "title", label: "标题" },
        { key: "url", label: "链接" },
        { key: "source", label: "来源" },
        { key: "publishTime", label: "发布时间" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
