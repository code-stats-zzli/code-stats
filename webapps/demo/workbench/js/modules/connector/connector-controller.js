/* ============================================================
 * OmniCode · modules/connector/connector-controller.js
 * 连接器功能域视图逻辑，含两部分：
 *  1) 配置弹层：数据库 / SSH 的新建、编辑、测试、保存
 *  2) 操作台（连接器模式）：左侧连接列表 + 中间 SQL 查询 / SSH 终端
 * 由 CONNECTOR_OPEN / CONNECTOR_PICK / MODE_CHANGED 事件驱动。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function ConnectorController() {
        this.current = 'database';       // 配置弹层当前 tab
        this.selected = { database: null, ssh: null }; // 编辑中的配置
        this.active = null;              // 操作台当前连接 {type, conn}
    }

    ConnectorController.prototype.init = function () {
        var self = this;

        // ---- 配置弹层事件 ----
        bus.on(E.CONNECTOR_OPEN, function (p) { self.openConfig(p && p.type ? p.type : 'database'); });
        U.qsa('[data-close="ocConnectorOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocConnectorOverlay').hidden = true; });
        });
        U.$('ocConnectorOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocConnectorOverlay')) U.$('ocConnectorOverlay').hidden = true;
        });
        U.qsa('.oc-ctab').forEach(function (tab) {
            tab.addEventListener('click', function () { self.switchConfigTab(tab.dataset.conn); });
        });
        U.$('ocDbForm').addEventListener('submit', function (e) { e.preventDefault(); self.save('database'); });
        U.$('ocSshForm').addEventListener('submit', function (e) { e.preventDefault(); self.save('ssh'); });
        U.$('ocDbTest').addEventListener('click', function () { self.test('database'); });
        U.$('ocSshTest').addEventListener('click', function () { self.test('ssh'); });

        // ---- 操作台事件 ----
        U.$('ocConnAdd').addEventListener('click', function () { self.openConfig(self.current); });
        U.$('ocConnEdit').addEventListener('click', function () {
            if (self.active) self.openConfig(self.active.type, self.active.conn);
        });
        // 右栏快速添加
        U.$('ocAddDbQuick').addEventListener('click', function () { self.openConfig('database'); });
        U.$('ocAddSshQuick').addEventListener('click', function () { self.openConfig('ssh'); });

        // SQL 操作
        U.$('ocSqlRun').addEventListener('click', function () { self.runSql(); });
        U.$('ocSqlEditor').addEventListener('keydown', function (e) {
            if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); self.runSql(); }
        });
        // SSH 操作
        U.$('ocSshRun').addEventListener('click', function () { self.runSsh(); });
        U.$('ocSshCmd').addEventListener('keydown', function (e) {
            if (e.key === 'Enter') self.runSsh();
        });

        // 数据加载后刷新列表；进入连接器模式时默认重新读取数据库/SSH 配置
        bus.on(E.CONNECTOR_PICK, function (p) { if (p && p.conn) self.pick(p.type, p.conn); });
        bus.on(E.BOOTSTRAP_OK, function () { self.renderAllLists(); });
        bus.on(E.MODE_CHANGED, function (p) {
            if (p && p.mode === 'connector') {
                // 默认读取最新配置并显示（不打断当前已选连接）
                S.connector.loadAll().then(function () { self.renderAllLists(); });
            }
        });
    };

    // ================= 配置弹层 =================

    ConnectorController.prototype.openConfig = function (type, conn) {
        U.$('ocConnectorOverlay').hidden = false;
        this.switchConfigTab(type || 'database');
        if (conn) {
            this.selected[type] = conn;
            U.fillForm(type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm'), conn);
        } else {
            this.selected[type] = null;
            (type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm')).reset();
        }
    };

    ConnectorController.prototype.switchConfigTab = function (type) {
        this.current = type;
        U.qsa('.oc-ctab').forEach(function (t) { t.classList.toggle('active', t.dataset.conn === type); });
        U.$('ocConnDatabase').hidden = type !== 'database';
        U.$('ocConnSsh').hidden = type !== 'ssh';
    };

    ConnectorController.prototype._formObject = function (type) {
        var form = type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm');
        var obj = U.formData(form);
        if (obj.port) obj.port = parseInt(obj.port, 10) || obj.port;
        var sel = this.selected[type];
        if (sel && sel.id != null) obj.id = sel.id;
        return obj;
    };

    ConnectorController.prototype.save = function (type) {
        var self = this;
        var obj = this._formObject(type);
        var promise = type === 'database' ? S.connector.saveDatabase(obj) : S.connector.saveSsh(obj);
        promise.then(function (d) {
            if (d && d.success === false) { U.toast('保存失败：' + (d.error || '未知错误')); return; }
            self.selected[type] = null;
            (type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm')).reset();
            self.renderAllLists();
            U.$('ocConnectorOverlay').hidden = true;
            U.toast((type === 'database' ? '数据库' : 'SSH') + '配置已保存');
        }).catch(function (e) { U.toast('保存异常：' + (e.message || e)); });
    };

    ConnectorController.prototype.test = function (type) {
        var obj = this._formObject(type);
        var promise = type === 'database' ? S.connector.testDatabase(obj) : S.connector.testSsh(obj);
        U.setStatus('正在测试连接…', true);
        promise.then(function (d) {
            var ok = d && d.success !== false;
            U.setStatus(ok ? '连接正常' : '连接失败', ok);
            U.toast(ok ? '连接测试成功' : '连接失败：' + ((d && d.error) || '请检查配置'));
        }).catch(function (e) {
            U.setStatus('连接失败', false);
            U.toast('测试异常：' + (e.message || e));
        });
    };

    // ================= 操作台 =================

    ConnectorController.prototype.renderAllLists = function () {
        var db = (store.get('connectors') || {}).database || [];
        var ssh = (store.get('connectors') || {}).ssh || [];

        // 中栏左侧连接列表
        U.$('ocConnSideList').innerHTML =
            this._section('数据库', db, 'database') + this._section('SSH', ssh, 'ssh') ||
            '<div class="oc-empty">暂无连接，点击 ＋ 新建</div>';

        // 右栏快速列表
        U.$('ocQuickDbList').innerHTML = db.length ? db.map(function (c) {
            return '<div class="oc-quick-item" data-type="database" data-id="' + U.escapeHtml(String(c.id)) + '">' +
                '<span class="oc-quick-dot"></span>' + U.escapeHtml(c.name || c.databaseName || '数据源') + '</div>';
        }).join('') : '<div class="oc-empty">暂无数据库</div>';
        U.$('ocQuickSshList').innerHTML = ssh.length ? ssh.map(function (c) {
            return '<div class="oc-quick-item" data-type="ssh" data-id="' + U.escapeHtml(String(c.id)) + '">' +
                '<span class="oc-quick-dot"></span>' + U.escapeHtml(c.name || 'SSH') + '</div>';
        }).join('') : '<div class="oc-empty">暂无 SSH</div>';

        this._bindPick();
    };

    ConnectorController.prototype._section = function (title, list, type) {
        if (!list.length) return '';
        var items = list.map(function (c) {
            var sub = type === 'database'
                ? ((c.dbType || 'db') + ' · ' + (c.databaseName || c.host || ''))
                : ((c.username || '') + '@' + (c.host || ''));
            return '<div class="oc-conn-nav-item" data-type="' + type + '" data-id="' + U.escapeHtml(String(c.id)) + '">' +
                '<span class="oc-conn-nav-ico">' + (type === 'database' ? '▤' : '▣') + '</span>' +
                '<span class="oc-conn-nav-text"><b>' + U.escapeHtml(c.name || (type === 'database' ? c.databaseName : 'SSH') || '连接') + '</b>' +
                '<small>' + U.escapeHtml(sub) + '</small></span></div>';
        }).join('');
        return '<div class="oc-conn-nav-group"><div class="oc-conn-nav-title">' + title + '</div>' + items + '</div>';
    };

    ConnectorController.prototype._bindPick = function () {
        var self = this;
        U.qsa('.oc-conn-nav-item').forEach(function (el) {
            el.addEventListener('click', function () {
                var type = el.dataset.type, id = el.dataset.id;
                var list = (store.get('connectors') || {})[type] || [];
                var conn = list.find(function (c) { return String(c.id) === String(id); });
                if (conn) self.pick(type, conn);
            });
        });
        U.qsa('.oc-quick-item').forEach(function (el) {
            el.addEventListener('click', function () {
                var type = el.dataset.type, id = el.dataset.id;
                var list = (store.get('connectors') || {})[type] || [];
                var conn = list.find(function (c) { return String(c.id) === String(id); });
                if (conn) { self.pick(type, conn); bus.emit(E.MODE_CHANGED, { mode: 'connector' }); }
            });
        });
    };

    /** 选中连接 → 在操作台显示连接信息与对应操作界面 */
    ConnectorController.prototype.pick = function (type, conn) {
        this.active = { type: type, conn: conn };
        store.set('activeConn', this.active, true);

        U.$('ocConnPlaceholder').hidden = true;
        U.$('ocConnWorkspace').hidden = false;
        U.$('ocConnDetailName').textContent = conn.name || conn.databaseName || (type === 'database' ? '数据库' : 'SSH');
        U.$('ocConnDetailMeta').textContent = type === 'database'
            ? (conn.dbType || '数据库') + ' · ' + (conn.host || '') + (conn.databaseName ? ' / ' + conn.databaseName : '')
            : (conn.username || '') + '@' + (conn.host || '') + ':' + (conn.port || '22');

        U.$('ocOpDatabase').hidden = type !== 'database';
        U.$('ocOpSsh').hidden = type !== 'ssh';

        // 高亮
        var self = this;
        U.qsa('.oc-conn-nav-item').forEach(function (el) {
            el.classList.toggle('is-active', el.dataset.type === type && String(el.dataset.id) === String(conn.id));
        });

        if (type === 'database') this._loadDbNames(conn);
        U.toast('已选择连接：' + U.$('ocConnDetailName').textContent);
    };

    ConnectorController.prototype._loadDbNames = function (conn) {
        var self = this;
        S.connector.listDatabases(conn.id).then(function (list) {
            var sel = U.$('ocSqlDb');
            if (Array.isArray(list)) {
                sel.innerHTML = list.map(function (db) {
                    return '<option value="' + U.escapeHtml(db) + '">' + U.escapeHtml(db) + '</option>';
                }).join('');
            } else {
                sel.innerHTML = '';
            }
        }).catch(function () { U.$('ocSqlDb').innerHTML = ''; });
    };

    ConnectorController.prototype.runSql = function () {
        if (!this.active || this.active.type !== 'database') { U.toast('请先选择数据库连接'); return; }
        var sql = U.$('ocSqlEditor').value.trim();
        if (!sql) { U.toast('请输入 SQL'); return; }
        var db = U.$('ocSqlDb').value;
        var dsId = this.active.conn.id;
        U.setStatus('执行 SQL…', true);
        var self = this;
        S.connector.sqlQuery(dsId, db, sql).then(function (d) {
            self._renderSqlResult(d);
            U.setStatus('SQL 完成', true);
            bus.emit(E.SQL_RESULT, d);
        }).catch(function (e) {
            U.toast('SQL 异常：' + (e.message || e));
            U.setStatus('SQL 失败', false);
        });
    };

    ConnectorController.prototype._renderSqlResult = function (d) {
        var tbody = U.qs('#ocSqlResult tbody');
        var rows = Array.isArray(d) ? d : (d && d.data) || [];
        var err = d && d.error;
        if (err) { tbody.innerHTML = '<tr><td class="oc-result-err">' + U.escapeHtml(err) + '</td></tr>'; return; }
        if (!rows.length) { tbody.innerHTML = '<tr><td class="oc-result-empty">查询完成，无返回行</td></tr>'; return; }
        var keys = Object.keys(rows[0]);
        var thead = U.qs('#ocSqlResult thead') || document.createElement('thead');
        thead.innerHTML = '<tr>' + keys.map(function (k) { return '<th>' + U.escapeHtml(k) + '</th>'; }).join('') + '</tr>';
        var table = U.$('ocSqlResult');
        if (!table.querySelector('thead')) table.insertBefore(thead, table.firstChild);
        tbody.innerHTML = rows.map(function (r) {
            return '<tr>' + keys.map(function (k) { return '<td>' + U.escapeHtml(String(r[k] == null ? '' : r[k])) + '</td>'; }).join('') + '</tr>';
        }).join('');
    };

    ConnectorController.prototype.runSsh = function () {
        if (!this.active || this.active.type !== 'ssh') { U.toast('请先选择 SSH 连接'); return; }
        var cmd = U.$('ocSshCmd').value.trim();
        if (!cmd) return;
        var id = this.active.conn.id;
        var term = U.$('ocSshTerminal');
        term.innerHTML += '<div class="oc-ssh-line"><span class="oc-ssh-prompt">$</span> ' + U.escapeHtml(cmd) + '</div>';
        U.$('ocSshCmd').value = '';
        U.setStatus('SSH 执行中…', true);
        var self = this;
        S.connector.sshExec(id, cmd).then(function (d) {
            var out = d && (d.output || (d.data && d.data.output) || d.result) || '';
            var err = d && d.success === false ? (d.error || '') : '';
            term.innerHTML += '<div class="oc-ssh-line oc-ssh-out">' + U.escapeHtml(String(out) + err) + '</div>';
            term.scrollTop = term.scrollHeight;
            U.setStatus('SSH 完成', d.success !== false);
            bus.emit(E.SSH_OUTPUT, { output: out });
        }).catch(function (e) {
            term.innerHTML += '<div class="oc-ssh-line oc-ssh-err">' + U.escapeHtml('执行异常：' + (e.message || e)) + '</div>';
            term.scrollTop = term.scrollHeight;
            U.setStatus('SSH 失败', false);
        });
    };

    OC.controllers.connector = new ConnectorController();
})(window.OC);
