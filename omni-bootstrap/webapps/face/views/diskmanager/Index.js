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
        { key: "name", label: "路径" },
        { key: "total", label: "总容量" },
        { key: "used", label: "已用" },
        { key: "free", label: "可用" }
    ],
    search: { key: 'path', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据，请先配置或刷新'
});
