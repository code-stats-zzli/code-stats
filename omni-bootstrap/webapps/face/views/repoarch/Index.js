/**
 * "仓库架构"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { repoArchApi } from '../_api/index.js';

export const RepoArchModule = createListModule({
    id: 'repoarch',
    title: "仓库架构",
    sub: "项目分析 / 依赖导出",
    icon: "🏗️",
    api: repoArchApi,
    columns: [
        { key: "name", label: "项目名" },
        { key: "path", label: "路径" },
        { key: "modules", label: "模块数" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
