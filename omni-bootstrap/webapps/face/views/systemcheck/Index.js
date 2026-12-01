/**
 * "系统自检"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { systemCheckApi } from '../_api/index.js';

export const SystemCheckModule = createListModule({
    id: 'systemcheck',
    title: "系统自检",
    sub: "检测项 / 运行结果 / 状态",
    icon: "🩺",
    api: systemCheckApi,
    columns: [
        { key: "name", label: "检测项" },
        { key: "icon", label: "图标" },
        { key: "enabled", label: "启用" },
        { key: "estimatedSeconds", label: "预计耗时(秒)" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
