/**
 * 用户管理（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';
import { sysApi } from '../_api/index.js';

export const UserModule = createListModule({
    id: 'user',
    title: "用户管理",
    sub: "用户信息 / 权限配置",
    icon: "👤",
    api: sysApi,
    columns: [
        { key: "name", label: "用户名" },
        { key: "role", label: "角色" },
        { key: "status", label: "状态" },
        { key: "lastLogin", label: "最后登录" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
