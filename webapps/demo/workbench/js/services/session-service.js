/* ============================================================
 * omniCode · services/session-service.js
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
                    sessions: d.sessions || [],
                    models: d.models || [],
                    usage: d.usage || {},
                    config: d.config || {}
                }, true);
                OC.bus.emit(E.BOOTSTRAP_OK, d);
                return d;
            });
        },

        list: function () {
            return http.get('/workbench/api/session/list').then(function (d) {
                if (d.success !== false && d.sessions) {
                    store.set('sessions', d.sessions);
                    OC.bus.emit(E.SESSION_LIST_CHANGED, d.sessions);
                }
                return d;
            });
        },

        save: function (session) {
            return http.post('/workbench/api/session/save', { session: session }).then(function (d) {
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
            return http.post('/workbench/api/session/delete', { id: id }).then(function (d) {
                var list = store.get('sessions').filter(function (s) { return s.id !== id; });
                store.set('sessions', list);
                OC.bus.emit(E.SESSION_LIST_CHANGED, list);
                return d;
            });
        },

        rename: function (id, title) {
            return http.post('/workbench/api/session/rename', { id: id, title: title }).then(function (d) {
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
