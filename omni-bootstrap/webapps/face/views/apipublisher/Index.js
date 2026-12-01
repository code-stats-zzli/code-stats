/**
 * "API 发布"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { apiPublisherApi } from '../_api/index.js';

export const ApiPublisherModule = createListModule({
    id: 'apipublisher',
    title: "API 发布",
    sub: "接口发布 / 网关路由",
    icon: "📢",
    api: apiPublisherApi,
    columns: [
        { key: "name", label: "接口名" },
        { key: "method", label: "方法" },
        { key: "path", label: "路径" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
