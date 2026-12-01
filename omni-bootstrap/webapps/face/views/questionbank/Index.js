/**
 * "题库管理"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { questionApi } from '../_api/index.js';

export const QuestionBankModule = createListModule({
    id: 'questionbank',
    title: "题库管理",
    sub: "题目检索 / 合并 / OCR / 导出",
    icon: "📚",
    api: questionApi,
    columns: [
        { key: "question", label: "题目" },
        { key: "type", label: "类型" },
        { key: "answer", label: "答案" },
        { key: "source", label: "来源" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
