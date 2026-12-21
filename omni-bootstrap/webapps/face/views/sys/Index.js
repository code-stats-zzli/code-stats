/**
 * 系统管理（SimpleVue 标准组件 · CRUD 工厂版）
 * 按 demo 真实功能：列表 + 搜索 + 新增/编辑弹窗 + 删除 + 行操作，全部走真实 _api。
 */
import { createCrudModule } from '../_shared/CrudModule.js';
import { sysApi } from '../_api/index.js';

export const SysModule = createCrudModule({
    id: "sys",
    title: "系统管理",
    sub: "SSH 连接 / 系统参数 / 日志",
    icon: "⚙️",
    api: sysApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "host", label: "主机" },
        { key: "port", label: "端口" },
        { key: "username", label: "用户" },
    ],
    fields: [
        { key: "name", label: "名称", type: "text", required: true },
        { key: "host", label: "主机", type: "text", required: true },
        { key: "port", label: "端口", type: "number", required: false },
        { key: "username", label: "用户名", type: "text", required: false },
        { key: "password", label: "密码", type: "password", required: false },
    ],
    idKey: "id",
    searchKeys: ["name", "host"],
    rowActions: [
        { key: "exec", label: "执行命令", apiKey: "exec" },
        { key: "scan", label: "端口扫描", apiKey: "portScan" },
    ],
    addLabel: "新增 SSH 连接",
    emptyText: '暂无数据'
});
