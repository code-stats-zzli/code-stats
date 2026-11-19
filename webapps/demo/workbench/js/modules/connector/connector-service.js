/* ============================================================
 * omniCode · services/connector-service.js
 * 连接器领域：数据库 / SSH 的列表、保存、测试，复用现有后端接口。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, E = OC.Events;

    OC.services.connector = {
        loadAll: function () {
            return Promise.all([this.loadDatabases(), this.loadSsh()]).then(function () {
                OC.bus.emit(E.CONTEXT_CHANGED);
            });
        },

        loadDatabases: function () {
            return http.get('/datasource/api/list').then(function (d) {
                var list = d.data || d.sources || (Array.isArray(d) ? d : []);
                if (!Array.isArray(list)) list = [];
                var c = store.get('connectors');
                c.database = list;
                store.set('connectors', c, true);
                return list;
            });
        },

        loadSsh: function () {
            return http.get('/sys/api/ssh/connections').then(function (d) {
                var list = (d && d.success && d.data) || (d && d.data) || (Array.isArray(d) ? d : []);
                if (!Array.isArray(list)) list = [];
                var c = store.get('connectors');
                c.ssh = list;
                store.set('connectors', c, true);
                return list;
            });
        },

        saveDatabase: function (form) {
            return http.post('/datasource/api/save', form).then(function (d) {
                if (d.success !== false) return OC.services.connector.loadDatabases();
                return d;
            });
        },

        saveSsh: function (form) {
            return http.post('/sys/api/ssh/connection/save', form).then(function (d) {
                if (d.success !== false) return OC.services.connector.loadSsh();
                return d;
            });
        },

        testDatabase: function (form) { return http.post('/datasource/api/test', form); },
        testSsh: function (form) { return http.post('/sys/api/ssh/connection/test', form); }
    };
})(window.OC);
