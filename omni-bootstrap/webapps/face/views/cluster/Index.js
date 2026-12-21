/**
 * 集群管理（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { clusterApi } from '../_api/index.js';

export const ClusterModule = createCrudModule({
    id: "cluster",
    title: "集群管理",
    sub: "节点列表 / 运行状态",
    icon: "🖧",
    api: clusterApi,
    columns: [
        { key: "nodeId", label: "节点ID" },
        { key: "role", label: "角色" },
        { key: "state", label: "状态" },
        { key: "host", label: "主机" },
        { key: "port", label: "端口" },
        { key: "jdkVersion", label: "JDK" },
    ],
    fields: [
        { key: "host", label: "主机", type: "text", required: true },
        { key: "port", label: "端口", type: "number", required: true },
        { key: "role", label: "角色", type: "text", required: false },
    ],
    idKey: "nodeId",
    searchKeys: ["nodeId", "host", "role"],
    rowActions: [
        { key: "status", label: "状态", apiKey: "status" },
    ],
    addLabel: "添加节点",
    emptyText: '暂无数据'
});
