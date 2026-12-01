/**
 * "格式转换"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { converterApi } from '../_api/index.js';

export const ConverterModule = createListModule({
    id: 'converter',
    title: "格式转换",
    sub: "数据 / 文本 / 图片格式互转",
    icon: "🔄",
    api: converterApi,
    columns: [
        { key: "name", label: "文件名" },
        { key: "fromType", label: "源格式" },
        { key: "toType", label: "目标格式" },
        { key: "status", label: "状态" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
