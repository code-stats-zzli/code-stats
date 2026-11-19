/* ============================================================
 * OmniCode · services/file-service.js
 * 文件领域：项目文件树、读取文件内容、附件管理（加入/移除上下文）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, U = OC.util, E = OC.Events;

    OC.services.file = {
        /** 服务器项目根目录信息（absolutePath / name） */
        rootInfo: function () {
            return http.get('/files/api/root?rootType=local').then(function (d) {
                return d && d.data ? d : (d && d.absolutePath ? { absolutePath: d.absolutePath, name: d.name } : {});
            });
        },

        /** 加载项目根目录文件列表 */
        loadProjects: function () {
            return http.get('/files/api/tree?rootType=local&path=').then(function (d) {
                var children = d.children || (d.data && d.data.children) || (Array.isArray(d) ? d : []);
                if (!Array.isArray(children)) children = [];
                store.set('projects', children);
                OC.bus.emit(E.PROJECT_CHANGED, children);
                return children;
            });
        },

        /** 加载指定目录的直接子节点（目录树懒加载） */
        loadChildren: function (path) {
            var q = '/files/api/tree?rootType=local&path=' + encodeURIComponent(path || '');
            return http.get(q).then(function (d) {
                var children = d.children || (d.data && d.data.children) || (Array.isArray(d) ? d : []);
                return Array.isArray(children) ? children : [];
            });
        },

        /** 列出 SSH 连接（用于工作区来源下拉） */
        sshConnections: function () {
            return http.get('/sys/api/ssh/connections').then(function (d) {
                var list = (d && d.success && d.data) || (d && d.data) || (Array.isArray(d) ? d : []);
                return Array.isArray(list) ? list : [];
            });
        },

        /** 加载 SSH 服务器目录（POST /sys/api/ssh/list {id,path}）→ 统一节点结构 */
        loadSshChildren: function (id, path) {
            return http.post('/sys/api/ssh/list', { id: id, path: path || '' }).then(function (d) {
                var list = (d && d.success && d.data) || (d && d.data) || (Array.isArray(d) ? d : []);
                if (!Array.isArray(list)) return [];
                return list.map(function (f) {
                    return {
                        name: f.name,
                        path: f.path,
                        type: f.directory ? 'directory' : 'file',
                        hasChildren: !!f.directory,
                        size: f.size
                    };
                });
            });
        },

        /** 常用入口文件 + 项目根文件，供选文件弹窗检索 */
        candidatePaths: function () {
            var roots = ['README.md', 'pom.xml', 'src/main/java/com/omni/Bootstrap.java',
                'src/main/resources/application.properties', 'webapps/demo/index.html'];
            (store.get('projects') || []).forEach(function (p) { roots.push(p.path || p.name); });
            return roots.filter(function (v, i, a) { return v && a.indexOf(v) === i; });
        },

        /** 读取文件并作为附件加入上下文（带截断） */
        attach: function (path) {
            return http.get('/files/api/read?path=' + encodeURIComponent(path)).then(function (d) {
                var content = d.content || '';
                if (content.length > OC.Const.MAX_ATTACH_CHARS) {
                    content = content.substring(0, OC.Const.MAX_ATTACH_CHARS) + '\n...(已截断)';
                }
                var attachments = store.get('attachments').slice();
                // 去重
                attachments = attachments.filter(function (a) { return a.path !== path; });
                attachments.push({ name: path, path: path, content: content });
                store.set('attachments', attachments, true);
                OC.bus.emit(E.CHIPS_CHANGED, attachments);
                OC.bus.emit(E.CONTEXT_CHANGED);
                return d;
            });
        },

        detach: function (index) {
            var attachments = store.get('attachments').slice();
            attachments.splice(index, 1);
            store.set('attachments', attachments, true);
            OC.bus.emit(E.CHIPS_CHANGED, attachments);
            OC.bus.emit(E.CONTEXT_CHANGED);
        }
    };
})(window.OC);
