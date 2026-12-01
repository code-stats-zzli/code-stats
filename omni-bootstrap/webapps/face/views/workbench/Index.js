/**
 * "工作台"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { workbenchApi } from '../_api/index.js';

export const WorkbenchModule = createListModule({
    id: 'workbench',
    title: "工作台",
    sub: "项目 / 会话 / 配置 / 用量",
    icon: "🛠️",
    api: workbenchApi,
    columns: [
        { key: "name", label: "项目名" },
        { key: "shortName", label: "简称" },
        { key: "path", label: "路径" },
        { key: "updatedAt", label: "更新时间" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
