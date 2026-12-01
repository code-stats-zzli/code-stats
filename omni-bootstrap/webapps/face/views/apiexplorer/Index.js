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
        { key: "moduleName", label: "模块名" },
        { key: "moduleDescription", label: "说明" },
        { key: "apis", label: "接口列表" }
    ],
    search: { key: 'module', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
