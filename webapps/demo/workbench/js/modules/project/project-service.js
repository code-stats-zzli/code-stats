/* ============================================================
 * OmniCode · services/project-service.js
 * 项目领域：项目 CRUD、磁盘驱动/目录浏览、按项目分组拉取会话。
 * 会话挂在项目下（sessions-{projectId}.json），按项目隔离。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, bus = OC.bus, E = OC.Events;

    OC.services.project = {
        /** 拉取项目列表 */
        list: function () {
            return http.get('/workbench/api/project/list').then(function (d) {
                var list = Array.isArray(d) ? d : (d && d.projects) || [];
                store.set('projectList', list, true);
                bus.emit(E.PROJECT_CHANGED, list);
                return list;
            });
        },

        /** 新增项目（校验磁盘目录存在） */
        add: function (path, name) {
            return http.post('/workbench/api/project/add', { path: path, name: name || '' }).then(function (d) {
                if (!d || d.success === false) throw new Error((d && d.error) || '新增项目失败');
                return OC.services.project.list().then(function () { return d.project; });
            });
        },

        /** 删除项目 */
        remove: function (id) {
            return http.post('/workbench/api/project/remove', { id: id }).then(function (d) {
                if (!d || d.success === false) throw new Error((d && d.error) || '删除项目失败');
                return OC.services.project.list().then(function () {
                    // 若删除的是当前项目，清空当前会话
                    var cur = store.get('currentProject');
                    if (cur && cur.id === id) {
                        store.set('currentProject', null, true);
                        store.set('sessions', []);
                        store.set('currentSession', null, true);
                        store.set('messages', []);
                        OC.bus.emit(E.SESSION_LIST_CHANGED, []);
                    }
                });
            });
        },

        /** 磁盘驱动列表（C:\ D:\ …） */
        drives: function () {
            return http.get('/workbench/api/project/drives').then(function (d) {
                return Array.isArray(d) ? d : (d && d.drives) || [];
            });
        },

        /** 列举磁盘目录（path 空 → 磁盘根） */
        dir: function (path) {
            return http.post('/workbench/api/project/dir', { path: path || '' }).then(function (d) {
                return Array.isArray(d) ? d : (d && d.items) || [];
            });
        },

        /** 按项目拉取会话 */
        sessions: function (projectId) {
            return http.post('/workbench/api/project/sessions', { projectId: projectId }).then(function (d) {
                var list = (d && d.success !== false && d.sessions) || [];
                return list;
            });
        },

        /** 当前项目 */
        current: function () {
            return store.get('currentProject') || null;
        },

        /** 切换当前项目：设置 + 隔离加载其会话 */
        select: function (project) {
            store.set('currentProject', project, true);
            store.set('sessions', [], true);
            store.set('currentSession', null, true);
            store.set('messages', [], true);
            bus.emit(E.PROJECT_CHANGED, store.get('projectList') || []);
            if (!project) {
                bus.emit(E.SESSION_LIST_CHANGED, []);
                return Promise.resolve();
            }
            return OC.services.project.sessions(project.id).then(function (list) {
                store.set('sessions', list, true);
                bus.emit(E.SESSION_LIST_CHANGED, list);
                return list;
            });
        }
    };
})(window.OC);
