/**
 * "ZDB 嵌入式数据引擎"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { zdbApi } from '../_api/index.js';

export const ZdbModule = createListModule({
    id: 'zdb',
    title: "ZDB 数据引擎",
    sub: "库表浏览 / SQL / 持久化",
    icon: "🗃️",
    api: zdbApi,
    columns: [
        { key: "name", label: "表名" },
        { key: "rows", label: "行数" },
        { key: "columns", label: "列数" }
    ],
    search: { key: 'keyword', placeholder: '输入表名搜索...' },
    emptyText: '暂无数据表，请先初始化 zdb'
});
