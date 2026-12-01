/**
 * "文件导入"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { importApi } from '../_api/index.js';

export const ImportFileModule = createListModule({
    id: 'importfile',
    title: "文件导入",
    sub: "导入任务 / 上传 / 执行",
    icon: "📥",
    api: importApi,
    columns: [
        { key: "name", label: "任务名" },
        { key: "file", label: "文件" },
        { key: "status", label: "状态" },
        { key: "time", label: "时间" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
