/**
 * "数据源发现"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { discoverApi } from '../_api/index.js';

export const DiscoverModule = createListModule({
    id: 'discover',
    title: "数据源发现",
    sub: "连接发现 / 扫描状态",
    icon: "🔎",
    api: discoverApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "type", label: "类型" },
        { key: "address", label: "地址" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
