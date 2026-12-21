/**
 * 数据立方体（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { cubeApi } from '../_api/index.js';

export const DataCubeModule = createCrudModule({
    id: "datacube",
    title: "数据立方体",
    sub: "Schema / 多维查询",
    icon: "🧊",
    api: cubeApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "type", label: "类型" },
        { key: "dimensions", label: "维度" },
        { key: "metrics", label: "指标" },
    ],
    fields: [
        { key: "name", label: "名称", type: "text", required: true },
        { key: "type", label: "类型", type: "text", required: false },
        { key: "sql", label: "查询SQL", type: "textarea", required: false },
    ],
    idKey: "id",
    searchKeys: ["name", "type"],
    rowActions: [
        { key: "query", label: "查询", apiKey: "query" },
    ],
    addLabel: "新建立方",
    emptyText: '暂无数据'
});
