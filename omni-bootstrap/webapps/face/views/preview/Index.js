/**
 * 预览中心（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + createListModule 通用列表工厂
 */
import { createListModule } from '../_shared/index.js';
import { webPreviewApi } from '../_api/index.js';

export const PreviewModule = createListModule({
    id: 'preview',
    title: "预览中心",
    sub: "页面 / 文档在线预览",
    icon: "👁️",
    api: webPreviewApi,
    columns: [
        { key: "name", label: "配置名" },
        { key: "url", label: "地址" },
        { key: "fakeIp", label: "伪造IP" },
        { key: "timeoutSeconds", label: "超时(秒)" },
        { key: "rewrite", label: "改写" }
    ],
    search: { key: 'keyword', placeholder: '输入关键词搜索...' },
    emptyText: '暂无数据'
});
