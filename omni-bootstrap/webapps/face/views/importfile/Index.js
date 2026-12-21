/**
 * 文件导入（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { importApi } from '../_api/index.js';

export const ImportFileModule = createCrudModule({
    id: "importfile",
    title: "文件导入",
    sub: "导入任务 / 上传 / 执行",
    icon: "📥",
    api: importApi,
    columns: [
        { key: "name", label: "任务名" },
        { key: "file", label: "文件" },
        { key: "status", label: "状态" },
        { key: "time", label: "时间" },
    ],
    fields: [
        { key: "name", label: "任务名", type: "text", required: true },
        { key: "path", label: "文件路径", type: "text", required: true },
    ],
    idKey: "id",
    searchKeys: ["name", "file"],
    rowActions: [
        { key: "start", label: "执行", apiKey: "start" },
    ],
    addLabel: "新建导入任务",
    emptyText: '暂无数据'
});
