/**
 * 项目文档（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';

export const DocsModule = createListModule({
    id: 'docs',
    title: "项目文档",
    sub: "设计与改造文档索引",
    icon: "📖",
    endpoint: '/',
    columns: [
        { key: "name", label: "文档名" },
        { key: "type", label: "类型" },
        { key: "size", label: "大小" },
        { key: "path", label: "路径" }
    ],
    search: { key: 'name', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
