/**
 * 架构图（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';
import { threeApi } from '../_api/index.js';

export const DiagramModule = createListModule({
    id: 'diagram',
    title: "架构图",
    sub: "调用链 / 模块拓扑 / 类依赖",
    icon: "🕸️",
    api: threeApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "type", label: "类型" },
        { key: "nodes", label: "节点数" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
