/**
 * 开源组件（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';

export const OpenSourceModule = createListModule({
    id: 'opensource',
    title: "开源组件",
    sub: "依赖清单 / 许可证信息",
    icon: "📦",
    endpoint: '/',
    columns: [
        { key: "name", label: "组件名" },
        { key: "version", label: "版本" },
        { key: "license", label: "许可证" },
        { key: "type", label: "类型" }
    ],
    search: { key: 'name', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
