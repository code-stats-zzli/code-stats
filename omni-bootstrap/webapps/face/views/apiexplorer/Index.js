/**
 * "API 探索器"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { apiExplorerApi } from '../_api/index.js';

export const ApiExplorerModule = createListModule({
    id: 'apiexplorer',
    title: "API 探索器",
    sub: "接口模块清单 / 定义详情",
    icon: "🔍",
    api: apiExplorerApi,
    columns: [
        { key: "name", label: "接口名" },
        { key: "method", label: "方法" },
        { key: "path", label: "路径" },
        { key: "module", label: "模块" }
    ],
    search: { key: 'module', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
