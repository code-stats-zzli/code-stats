/**
 * "连接器管理"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { connectorApi } from '../_api/index.js';

export const ConnectorModule = createListModule({
    id: 'connector',
    title: "连接器管理",
    sub: "DB / SSH / Web / Mail 连接器",
    icon: "🔌",
    api: connectorApi,
    columns: [
        { key: "id", label: "ID" },
        { key: "type", label: "类型" },
        { key: "name", label: "名称" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入连接器名称搜索...' },
    emptyText: '暂无已保存的连接器'
});
