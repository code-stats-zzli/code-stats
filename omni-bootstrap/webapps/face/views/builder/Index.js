/**
 * 应用构建器（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';
import { workbenchApi } from '../_api/index.js';

export const BuilderModule = createListModule({
    id: 'builder',
    title: "应用构建器",
    sub: "可视化配置 / 代码生成",
    icon: "🧱",
    api: workbenchApi,
    columns: [
        { key: "name", label: "应用名" },
        { key: "type", label: "类型" },
        { key: "status", label: "状态" },
        { key: "updateTime", label: "更新时间" }
    ],
    search: { key: 'name', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
