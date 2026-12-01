/**
 * "表达式引擎"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { expressionApi } from '../_api/index.js';

export const ExpressionModule = createListModule({
    id: 'expression',
    title: "表达式引擎",
    sub: "内置函数 / 表达式求值",
    icon: "🧮",
    api: expressionApi,
    columns: [
        { key: "category", label: "分类" },
        { key: "title", label: "标题" },
        { key: "desc", label: "说明" },
        { key: "functions", label: "函数列表" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
