/* ============================================================
 * OmniCode · services/session-service.js
 * 会话领域：bootstrap / 保存 / 删除 / 重命名。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, E = OC.Events, store = OC.store;

    OC.services.session = {
        bootstrap: function () {
            return http.get('/workbench/api/bootstrap').then(function (d) {
                if (d.success === false) throw new Error(d.error || '初始化失败');
                store.patch({
                    models: d.models || [],
                    usage: d.usage || {},
                    config: d.config || {}
                }, true);
                // 项目列表 & 会话：从项目接口加载
                return OC.services.project.list().then(function (projects) {
                    var curId = (store.get('config') || {}).currentProjectId;
                    var cur = null;
                    if (curId) {
                        projects.forEach(function (p) { if (p.id === curId) cur = p; });
                    }
                    if (!cur && projects.length) cur = projects[0];
                    if (cur) {
                        return OC.services.project.select(cur).then(function (sessions) {
                            store.patch({ sessions: sessions || [], currentProject: cur }, true);
                            OC.bus.emit(E.BOOTSTRAP_OK, d);
                            return d;
                        });
                    }
                    store.set('currentProject', null, true);
                    OC.bus.emit(E.BOOTSTRAP_OK, d);
                    return d;
                });
            });
        },

        list: function () {
            var p = OC.services.project.current() || {};
            return http.get('/workbench/api/session/list?projectId=' + encodeURIComponent(p.id || ''))
                .then(function (d) {
                    if (d.success !== false && d.sessions) {
                        store.set('sessions', d.sessions);
                        OC.bus.emit(E.SESSION_LIST_CHANGED, d.sessions);
                    }
                    return d;
                });
        },

        save: function (session) {
            // 强制挂到当前项目
            var p = OC.services.project.current();
            if (!p) return Promise.reject(new Error('请先选择项目'));
            var copy = {};
            for (var k in session) copy[k] = session[k];
            copy.projectId = p.id;
            return http.post('/workbench/api/session/save', { session: copy }).then(function (d) {
                if (d.success && d.session) {
                    var list = store.get('sessions').slice();
                    var idx = list.findIndex(function (s) { return s.id === d.session.id; });
                    if (idx >= 0) list[idx] = d.session; else list.unshift(d.session);
                    store.set('sessions', list, true);
                    store.set('currentSession', d.session, true);
                    OC.bus.emit(E.SESSION_LIST_CHANGED, list);
                    OC.bus.emit(E.SESSION_CHANGED, d.session);
                }
                return d;
            });
        },

        remove: function (id) {
            var p = OC.services.project.current();
            return http.post('/workbench/api/session/delete', { id: id, projectId: p && p.id })
                .then(function (d) {
                    var list = store.get('sessions').filter(function (s) { return s.id !== id; });
                    store.set('sessions', list);
                    OC.bus.emit(E.SESSION_LIST_CHANGED, list);
                    return d;
                });
        },

        rename: function (id, title) {
            var p = OC.services.project.current();
            return http.post('/workbench/api/session/rename', { id: id, title: title, projectId: p && p.id })
                .then(function (d) {
                    var list = store.get('sessions').map(function (s) {
                        if (s.id === id) { s.title = title; }
                        return s;
                    });
                    store.set('sessions', list);
                    if (store.get('currentSession') && store.get('currentSession').id === id) {
                        store.get('currentSession').title = title;
                        OC.bus.emit(E.SESSION_CHANGED, store.get('currentSession'));
                    }
                    return d;
                });
        }
    };
})(window.OC);
