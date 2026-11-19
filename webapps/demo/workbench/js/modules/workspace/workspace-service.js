/* ============================================================
 * OmniCode · services/workspace-service.js
 * 工作区领域：服务器目录树（本地 + SSH 统一）、当前工作区状态。
 * 供「项目 / 对话 / 开发」三入口与 Maven / JDK 路径选择共用。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, bus = OC.bus, E = OC.Events;

    OC.services.workspace = {
        /** 根节点：本地磁盘 / 项目目录 / 用户目录 / SSH 服务器 */
        roots: function () {
            return http.post('/workbench/api/workspace/roots', {}).then(function (d) {
                if (!d || d.success === false) return { local: [], ssh: [], projectRoot: '' };
                return d;
            });
        },

        /** 列举目录 {source, path} → {success, path, parent, items:[{name,path,directory}]} */
        list: function (source, path) {
            return http.post('/workbench/api/workspace/list', {
                source: source || 'local',
                path: path || ''
            });
        },

        /** 当前工作区 */
        current: function () {
            return store.get('workspace') || {
                source: 'local', path: '', name: '服务器项目目录'
            };
        },

        /** 设置当前工作区并持久化 */
        set: function (ws) {
            var value = {
                source: ws.source || 'local',
                path: ws.path || '',
                name: ws.name || OC.services.workspace.label(ws.source, ws.path)
            };
            store.set('workspace', value, true);
            bus.emit(E.WORKSPACE_CHANGED, value);
            OC.services.config.save();
            return value;
        },

        /** 来源展示名 */
        label: function (source, path) {
            if (!source || source === 'local') {
                var name = (path || '').replace(/[\\/]+$/, '').split(/[\\/]/).pop();
                return name || '服务器项目目录';
            }
            if (source.indexOf('ssh:') === 0) {
                var id = source.substring(4);
                var list = (store.get('connectors') || {}).ssh || [];
                var conn = list.filter(function (c) { return String(c.id) === String(id); })[0];
                if (conn) return conn.name || (conn.username + '@' + conn.host);
                return 'SSH 服务器';
            }
            return source;
        },

        /** 该来源是否可读写本地文件（IDE / 文件附件） */
        isLocal: function (source) {
            return !source || source === 'local';
        }
    };
})(window.OC);
