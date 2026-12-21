/**
 * 用户管理（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { authApi } from '../_api/index.js';

export const UserModule = createCrudModule({
    id: "user",
    title: "用户管理",
    sub: "用户信息 / 角色权限",
    icon: "👤",
    api: authApi,
    listKey2: 'users',
    saveKey: 'saveUser',
    deleteKey: 'deleteUser',
    columns: [
        { key: "username", label: "用户名" },
        { key: "roles", label: "角色" },
        { key: "enabled", label: "启用" },
        { key: "lastLogin", label: "最后登录" },
    ],
    fields: [
        { key: "username", label: "用户名", type: "text", required: true },
        { key: "password", label: "密码", type: "password", required: false },
        { key: "roles", label: "角色", type: "text", required: false },
        { key: "enabled", label: "启用", type: "select", required: false, options: [['true','启用'],['false','禁用']] },
    ],
    idKey: "id",
    searchKeys: ["username", "roles"],
    rowActions: [
        { key: "reset", label: "重置密码", apiKey: "resetPassword" },
    ],
    addLabel: "新增用户",
    emptyText: '暂无数据'
});
