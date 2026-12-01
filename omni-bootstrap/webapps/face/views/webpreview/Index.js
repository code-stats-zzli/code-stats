/**
 * "网页预览"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { webPreviewApi } from '../_api/index.js';

export const WebPreviewModule = createListModule({
    id: 'webpreview',
    title: "网页预览",
    sub: "历史记录 / 页面快照",
    icon: "🌍",
    api: webPreviewApi,
    columns: [
        { key: "title", label: "标题" },
        { key: "url", label: "地址" },
        { key: "time", label: "时间" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
