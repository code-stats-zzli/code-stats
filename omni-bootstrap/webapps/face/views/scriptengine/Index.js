/**
 * "脚本引擎"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { scriptApi } from '../_api/index.js';

export const ScriptEngineModule = createListModule({
    id: 'scriptengine',
    title: "脚本引擎",
    sub: "在线执行 Python / Java / JS",
    icon: "⚡",
    api: scriptApi,
    columns: [
        { key: "name", label: "脚本名" },
        { key: "language", label: "语言" },
        { key: "status", label: "状态" },
        { key: "duration", label: "耗时" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
