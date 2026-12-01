/**
 * "办公套件"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { officeApi } from '../_api/index.js';

export const OfficeSuiteModule = createListModule({
    id: 'officesuite',
    title: "办公套件",
    sub: "Office 文件解析 / 转换 / 预览",
    icon: "📄",
    api: officeApi,
    columns: [
        { key: "name", label: "文件名" },
        { key: "type", label: "类型" },
        { key: "size", label: "大小" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
