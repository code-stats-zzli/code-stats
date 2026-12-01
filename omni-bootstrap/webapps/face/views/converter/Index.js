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
        { key: "name", label: "转换类型" },
        { key: "sources", label: "源格式" },
        { key: "targets", label: "目标格式" },
        { key: "priority", label: "优先级" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
