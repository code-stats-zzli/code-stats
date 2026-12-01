/**
 * "系统管理"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { sysApi } from '../_api/index.js';

export const SysModule = createListModule({
    id: 'sys',
    title: "系统管理",
    sub: "SSH 连接 / 日志 / 系统参数",
    icon: "⚙️",
    api: sysApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "host", label: "主机" },
        { key: "port", label: "端口" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
