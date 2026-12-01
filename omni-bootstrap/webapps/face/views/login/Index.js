/**
 * 登录管理（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';
import { sysApi } from '../_api/index.js';

export const LoginModule = createListModule({
    id: 'login',
    title: "登录管理",
    sub: "认证配置 / 会话状态",
    icon: "🔑",
    api: sysApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "type", label: "类型" },
        { key: "status", label: "状态" },
        { key: "time", label: "时间" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
