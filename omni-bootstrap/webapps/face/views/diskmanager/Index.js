/**
 * "磁盘管理"（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂 + 统一 _api 层
 */
import { createListModule } from '../_shared/index.js';
import { diskApi } from '../_api/index.js';

export const DiskManagerModule = createListModule({
    id: 'diskmanager',
    title: "磁盘管理",
    sub: "磁盘根目录 / 文件浏览 / 空间占用",
    icon: "💽",
    api: diskApi,
    columns: [
        { key: "name", label: "盘符" },
        { key: "displayName", label: "显示名" },
        { key: "totalSpace", label: "总容量" },
        { key: "usableSpace", label: "可用空间" },
        { key: "usedSpace", label: "已用空间" },
        { key: "usagePercent", label: "使用率" }
    ],
    search: { key: 'path', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
