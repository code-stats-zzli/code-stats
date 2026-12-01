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
        { key: "name", label: "函数名" },
        { key: "params", label: "参数" },
        { key: "description", label: "说明" },
        { key: "result", label: "示例结果" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
