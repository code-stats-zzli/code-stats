/**
 * 项目分析（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { projectAnalysisApi } from '../_api/index.js';

export const ProjectAnalysisModule = createCrudModule({
    id: "projectanalysis",
    title: "项目分析",
    sub: "项目列表 / 分析任务 / 结果",
    icon: "📁",
    api: projectAnalysisApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "path", label: "路径" },
        { key: "isDir", label: "目录" },
        { key: "children", label: "子项" },
    ],
    fields: [
        { key: "path", label: "项目路径", type: "text", required: true },
    ],
    idKey: "path",
    searchKeys: ["name", "path"],
    rowActions: [
        { key: "analyze", label: "分析", apiKey: "analyze" },
        { key: "result", label: "结果", apiKey: "result" },
    ],
    addLabel: "添加项目",
    emptyText: '暂无数据'
});
