/**
 * "项目分析"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { projectAnalysisApi } from '../_api/index.js';

export const ProjectAnalysisModule = createListModule({
    id: 'projectanalysis',
    title: "项目分析",
    sub: "项目列表 / 分析任务 / 结果",
    icon: "📁",
    api: projectAnalysisApi,
    columns: [
        { key: "name", label: "项目名" },
        { key: "path", label: "路径" },
        { key: "status", label: "状态" },
        { key: "updateTime", label: "更新时间" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
