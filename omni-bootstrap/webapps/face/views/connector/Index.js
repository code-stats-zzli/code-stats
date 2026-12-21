/**
 * 连接器工作台（真实功能版）
 *
 * 1:1 复用 omni-dev/webapps/demo/connector 的真实页面逻辑与样式：
 *   - 左：四类已保存连接器（WEB / DATABASE / SSH / MAIL）
 *   - 中：选中即自动建会话 + 命令执行（SQL / SSH / WEB / MAIL）
 *   - 右：命令参考
 *   - 弹窗：目录树选型号 + 8 种认证策略 + 智能探测 + 连接测试 + 保存
 *
 * 采用 SimpleVue Component 生命周期外壳：template/style 来自真实 demo，
 * mounted() 时把真实逻辑挂到组件根节点（作用域化，避免多模块 id 冲突）。
 */
import template from './real/template.js';
import style from './real/style.js';
import './real/range.js';       // 加载 MucpRange 到 window（端口/主机范围展开）
import { mountConnector } from './real/connector.js';

function ensureGlobals() {
    if (!window.apiUrl) {
        window.apiUrl = function (p) {
            var ctx = window.CONTEXT_PATH || '';
            return p.charAt(0) === '/' ? ctx + p : ctx + '/' + p;
        };
    }
}

export const ConnectorModule = {
    name: 'face-connector-real',
    template: template,
    style: style,
    mounted() {
        ensureGlobals();
        const root = this.$el;
        try {
            this._real = mountConnector(root);
        } catch (e) {
            console.error('[Connector] 初始化失败:', e);
            const host = root.querySelector('.cn-group-list') || root;
            if (host) host.insertAdjacentHTML('afterbegin',
                '<div style="padding:12px;color:#d94848">连接器初始化失败：' +
                String(e && e.message ? e.message : e) + '</div>');
        }
    },
    beforeDestroy() {
        if (this._real && typeof this._real.destroy === 'function') {
            try { this._real.destroy(); } catch (e) { /* noop */ }
        }
    }
};
