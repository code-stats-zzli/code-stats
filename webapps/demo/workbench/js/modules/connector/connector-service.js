/* ============================================================
 * OmniCode · services/connector-service.js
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
        testSsh: function (form) { return http.post('/sys/api/ssh/connection/test', form); },

        /** 删除连接 */
        deleteDatabase: function (id) { return http.post('/datasource/api/delete', { id: id }); },
        deleteSsh: function (id) { return http.post('/sys/api/ssh/connection/delete', { id: id }); },

        /** 数据库：列出该数据源下的库名（Array<string>） */
        listDatabases: function (dsId) {
            return http.get('/dbclient/api/databases?dsId=' + encodeURIComponent(dsId));
        },

        /** 数据库：执行自定义 SQL，返回行数据数组 */
        sqlQuery: function (dsId, db, sql) {
            return http.post('/dbclient/api/sqlQuery?dsId=' + encodeURIComponent(dsId), { db: db, sql: sql });
        },

        /** SSH：执行远程命令 */
        sshExec: function (id, cmd) {
            return http.post('/sys/api/ssh/exec', { id: id, cmd: cmd });
        },

        /** 常见数据库命令模板（点击写入输入框，由对话编排执行） */
        dbCommands: function () {
            return [
                { label: '查询版本', cmd: 'SELECT DATABASE() AS db, VERSION() AS version;' },
                { label: '显示所有表', cmd: 'SHOW TABLES;' },
                { label: '查看表结构', cmd: 'DESC your_table;' },
                { label: '统计行数', cmd: 'SELECT COUNT(*) FROM your_table;' },
                { label: '查询前 20 条', cmd: 'SELECT * FROM your_table LIMIT 20;' },
                { label: '列出数据库', cmd: 'SHOW DATABASES;' }
            ];
        },

        /** SSH 常用命令模板 */
        sshCommands: function () {
            return [
                { label: '当前路径', cmd: 'pwd' },
                { label: '列出文件', cmd: 'ls -lah' },
                { label: '磁盘占用', cmd: 'df -h' },
                { label: '内存使用', cmd: 'free -m' },
                { label: '系统负载', cmd: 'top -bn1 | head -20' },
                { label: '监听端口', cmd: 'ss -tlnp || netstat -tlnp' }
            ];
        },

        /** 把命令 + 当前连接上下文拼成一条需求文本 */
        buildCommandPrompt: function (type, cmd, active) {
            var head = '请在 OmniCode 中帮我执行以下' + (type === 'database' ? '数据库 SQL' : 'SSH 命令') + '：';
            var ctx = '';
            if (active && active.type === type && active.conn) {
                var c = active.conn;
                var name = c.name || c.databaseName || c.host || '连接';
                ctx = '\n\n使用已选连接「' + name + '」，需要时调用连接器能力执行并解释结果。';
            }
            return head + '\n```' + (type === 'database' ? 'sql' : 'bash') + '\n' + cmd + '\n```' + ctx;
        }
    };
})(window.OC);
