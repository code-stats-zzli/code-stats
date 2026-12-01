/**
 * "数据立方体"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { cubeApi } from '../_api/index.js';

export const DataCubeModule = createListModule({
    id: 'datacube',
    title: "数据立方体",
    sub: "Schema / 多维查询",
    icon: "🧊",
    api: cubeApi,
    columns: [
        { key: "name", label: "名称" },
        { key: "type", label: "类型" },
        { key: "dimensions", label: "维度" },
        { key: "metrics", label: "指标" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
