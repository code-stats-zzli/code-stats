/**
 * API 发布（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { apiPublisherApi } from '../_api/index.js';

export const ApiPublisherModule = createCrudModule({
    id: "apipublisher",
    title: "API 发布",
    sub: "接口发布 / 网关路由",
    icon: "📢",
    api: apiPublisherApi,
    columns: [
        { key: "name", label: "接口名" },
        { key: "method", label: "方法" },
        { key: "path", label: "路径" },
        { key: "status", label: "状态" },
    ],
    fields: [
        { key: "name", label: "接口名", type: "text", required: true },
        { key: "method", label: "方法", type: "text", required: false },
        { key: "path", label: "路径", type: "text", required: true },
        { key: "description", label: "描述", type: "textarea", required: false },
    ],
    idKey: "id",
    searchKeys: ["name", "path"],
    rowActions: [
        { key: "publish", label: "发布", apiKey: "publish" },
    ],
    addLabel: "发布接口",
    emptyText: '暂无数据'
});
