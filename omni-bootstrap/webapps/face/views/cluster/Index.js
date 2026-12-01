/**
 * "集群管理"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { clusterApi } from '../_api/index.js';

export const ClusterModule = createListModule({
    id: 'cluster',
    title: "集群管理",
    sub: "节点列表 / 运行状态",
    icon: "🖧",
    api: clusterApi,
    columns: [
        { key: "name", label: "节点名" },
        { key: "host", label: "主机" },
        { key: "role", label: "角色" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
