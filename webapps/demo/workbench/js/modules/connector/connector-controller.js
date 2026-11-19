/* ============================================================
 * OmniCode · modules/connector/connector-controller.js
 * 连接器功能域：
 *  1) 配置弹层：数据库 / SSH 的新建、编辑、测试、保存
 *  2) 左栏连接树（默认展开，数据库 / SSH 两组）
 *  3) 中栏操作台：数据库 SQL 查询 / SSH 远程命令（真实执行）
 *  4) 右栏命令操作：常见 SQL / SSH 命令，点击填入中栏操作台输入框
 * 由 CONNECTOR_OPEN / MODE_CHANGED / BOOTSTRAP_OK 事件驱动。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function ConnectorController() {
        this.current = 'database';       // 配置弹层当前 tab
        this.selected = { database: null, ssh: null }; // 编辑中的配置
        this.active = null;              // 当前操作连接 {type, conn}
        this._treeOpen = { database: true, ssh: true }; // 连接树分组默认展开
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

        // ---- 操作台事件（中栏保留）----
        U.$('ocConnEdit').addEventListener('click', function () {
            if (self.active) self.openConfig(self.active.type, self.active.conn);
        });
        var toAgent = U.$('ocConnToAgent');
        if (toAgent) toAgent.addEventListener('click', function () { self.sendToAgent(); });
        U.$('ocSqlRun').addEventListener('click', function () { self.runSql(); });
        U.$('ocSqlEditor').addEventListener('keydown', function (e) {
            if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); self.runSql(); }
        });
        U.$('ocSshRun').addEventListener('click', function () { self.runSsh(); });
        U.$('ocSshCmd').addEventListener('keydown', function (e) {
            if (e.key === 'Enter') { e.preventDefault(); self.runSsh(); }
        });

        // ---- 右栏命令操作 ----
        this._renderCommandLibrary();

        // 数据加载后刷新连接树；进入连接器模式时重新读取配置
        bus.on(E.BOOTSTRAP_OK, function () { self.renderConnTree(); });
        bus.on(E.MODE_CHANGED, function (p) {
            if (p && p.mode === 'connector') {
                S.connector.loadAll().then(function () { self.renderConnTree(); });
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
            self.renderConnTree();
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

    // ================= 左栏：连接树（默认展开） =================

    ConnectorController.prototype.renderConnTree = function () {
        var root = U.$('ocConnTree');
        if (!root) return;
        var self = this;
        var all = store.get('connectors') || {};
        var db = all.database || [];
        var ssh = all.ssh || [];
        if (!db.length && !ssh.length) {
            root.innerHTML = '<div class="oc-empty">暂无连接，点击分组内 ＋ 新建</div>';
            return;
        }
        root.innerHTML =
            this._treeGroup('database', '数据库', db) +
            this._treeGroup('ssh', 'SSH 服务器', ssh);

        U.qsa('.oc-ctree-group-head', root).forEach(function (head) {
            head.addEventListener('click', function () {
                var type = head.getAttribute('data-type');
                self._treeOpen[type] = !self._treeOpen[type];
                var body = head.nextElementSibling;
                var open = self._treeOpen[type];
                if (body) body.hidden = !open;
                head.classList.toggle('is-open', open);
            });
            head.classList.toggle('is-open', !!this._treeOpen[head.getAttribute('data-type')]);
        }, this);

        U.qsa('.oc-ctree-leaf', root).forEach(function (leaf) {
            leaf.addEventListener('click', function () {
                var type = leaf.getAttribute('data-type');
                var id = leaf.getAttribute('data-id');
                var list = (store.get('connectors') || {})[type] || [];
                var conn = list.find(function (c) { return String(c.id) === String(id); });
                if (conn) self.pick(type, conn);
            });
            if (leaf.getAttribute('data-id') === self._activeId()) leaf.classList.add('is-active');
        });

        U.qsa('.oc-ctree-add', root).forEach(function (btn) {
            btn.addEventListener('click', function (e) {
                e.stopPropagation();
                self.openConfig(btn.getAttribute('data-add'));
            });
        });
    };

    ConnectorController.prototype._treeGroup = function (type, title, list) {
        var items = list.map(function (c) {
            var sub = type === 'database'
                ? ((c.dbType || 'db') + ' · ' + (c.databaseName || c.host || ''))
                : ((c.username || '') + '@' + (c.host || ''));
            return '<div class="oc-ctree-leaf" data-type="' + type + '" data-id="' + U.escapeHtml(String(c.id)) + '">' +
                '<span class="oc-ctree-ico">' + (type === 'database' ? '▤' : '▣') + '</span>' +
                '<span class="oc-ctree-text"><b>' + U.escapeHtml(c.name || (type === 'database' ? c.databaseName : 'SSH') || '连接') + '</b>' +
                '<small>' + U.escapeHtml(sub) + '</small></span></div>';
        }).join('');
        return '<div class="oc-ctree-group">' +
            '<div class="oc-ctree-group-head" data-type="' + type + '">' +
                '<span class="oc-ctree-caret">▾</span>' + title +
                '<span class="oc-ctree-count">' + list.length + '</span>' +
                '<button class="oc-icon-btn oc-icon-btn-sm oc-ctree-add" data-add="' + type + '" title="新建">＋</button>' +
            '</div>' +
            '<div class="oc-ctree-body"' + (this._treeOpen[type] ? '' : ' hidden') + '>' + items + '</div>' +
        '</div>';
    };

    ConnectorController.prototype._activeId = function () {
        return this.active && this.active.conn ? String(this.active.conn.id) : '';
    };

    /** 把当前连接设为 Agent 执行目标，并回到对话 */
    ConnectorController.prototype.sendToAgent = function () {
        if (!this.active || !this.active.conn) { U.toast('请先选择一个连接'); return; }
        var id = String(this.active.conn.id);
        var target = this.active.type === 'database' ? ('db:' + id) : ('ssh:' + id);
        store.set('agentTarget', target, true);
        if (OC.controllers.agent) OC.controllers.agent.renderTargetInfo();
        bus.emit(E.MODE_CHANGED, { mode: 'chat', fromBus: true });
        U.toast('已设为 Agent 执行目标：' +
            (this.active.conn.name || this.active.conn.databaseName || this.active.conn.host || id));
        S.config.save();
    };

    /** 选中连接 → 中栏操作台显示对应操作界面 */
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

        U.qsa('.oc-ctree-leaf').forEach(function (leaf) {
            leaf.classList.toggle('is-active',
                leaf.getAttribute('data-type') === type && String(leaf.getAttribute('data-id')) === String(conn.id));
        });

        if (type === 'database') this._loadDbNames(conn);
        this._renderActiveBanner();
        U.toast('已选择连接：' + U.$('ocConnDetailName').textContent);
    };

    ConnectorController.prototype._loadDbNames = function (conn) {
        var sel = U.$('ocSqlDb');
        if (!sel) return;
        S.connector.listDatabases(conn.id).then(function (list) {
            if (Array.isArray(list)) {
                sel.innerHTML = list.map(function (db) {
                    return '<option value="' + U.escapeHtml(db) + '">' + U.escapeHtml(db) + '</option>';
                }).join('');
            } else { sel.innerHTML = ''; }
        }).catch(function () { sel.innerHTML = ''; });
    };

    // ================= 中栏操作台：SQL / SSH =================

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
        }).catch(function (e) {
            U.toast('SQL 异常：' + (e.message || e));
            U.setStatus('SQL 失败', false);
        });
    };

    ConnectorController.prototype._renderSqlResult = function (d) {
        var table = U.$('ocSqlResult');
        if (!table) return;
        var rows = Array.isArray(d) ? d : (d && d.data) || [];
        var err = d && d.error;
        var tbody = table.querySelector('tbody');
        if (!tbody) return;
        if (err) { tbody.innerHTML = '<tr><td class="oc-result-err">' + U.escapeHtml(err) + '</td></tr>'; return; }
        if (!rows.length) { tbody.innerHTML = '<tr><td class="oc-result-empty">查询完成，无返回行</td></tr>'; return; }
        var keys = Object.keys(rows[0]);
        var thead = table.querySelector('thead');
        if (thead) thead.innerHTML = '<tr>' + keys.map(function (k) { return '<th>' + U.escapeHtml(k) + '</th>'; }).join('') + '</tr>';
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
        S.connector.sshExec(id, cmd).then(function (d) {
            var out = (d && (d.output || (d.data && d.data.output) || d.result)) || '';
            var err = d && d.success === false ? (d.error || '') : '';
            term.innerHTML += '<div class="oc-ssh-line oc-ssh-out">' + U.escapeHtml(String(out) + err) + '</div>';
            term.scrollTop = term.scrollHeight;
            U.setStatus('SSH 完成', d.success !== false);
        }).catch(function (e) {
            term.innerHTML += '<div class="oc-ssh-line oc-ssh-err">' + U.escapeHtml('执行异常：' + (e.message || e)) + '</div>';
            term.scrollTop = term.scrollHeight;
            U.setStatus('SSH 失败', false);
        });
    };

    // ================= 右栏：命令操作 =================

    ConnectorController.prototype._renderCommandLibrary = function () {
        var self = this;
        var db = U.$('ocDbCmdList'), ssh = U.$('ocSshCmdList');
        if (db) {
            db.innerHTML = S.connector.dbCommands().map(function (c, i) {
                return '<button class="oc-cmd-item" data-type="database" data-i="' + i + '">' +
                    '<b>' + U.escapeHtml(c.label) + '</b><code>' + U.escapeHtml(c.cmd) + '</code></button>';
            }).join('');
            db.addEventListener('click', function (e) {
                var item = e.target.closest('.oc-cmd-item');
                if (item) self._useCommand('database', parseInt(item.getAttribute('data-i'), 10));
            });
        }
        if (ssh) {
            ssh.innerHTML = S.connector.sshCommands().map(function (c, i) {
                return '<button class="oc-cmd-item" data-type="ssh" data-i="' + i + '">' +
                    '<b>' + U.escapeHtml(c.label) + '</b><code>' + U.escapeHtml(c.cmd) + '</code></button>';
            }).join('');
            ssh.addEventListener('click', function (e) {
                var item = e.target.closest('.oc-cmd-item');
                if (item) self._useCommand('ssh', parseInt(item.getAttribute('data-i'), 10));
            });
        }
    };

    ConnectorController.prototype._renderActiveBanner = function () {
        var el = U.$('ocCmdActive');
        if (!el) return;
        if (!this.active || !this.active.conn) { el.textContent = '未选择连接 · 使用通用命令'; el.classList.remove('has-active'); return; }
        var c = this.active.conn;
        var name = c.name || c.databaseName || c.host || '连接';
        el.textContent = (this.active.type === 'database' ? '数据库' : 'SSH') + '：' + name;
        el.classList.add('has-active');
    };

    /** 点击命令 → 填入中栏操作台输入框（数据库→ocSqlEditor，SSH→ocSshCmd） */
    ConnectorController.prototype._useCommand = function (type, index) {
        var cmd = type === 'database'
            ? S.connector.dbCommands()[index]
            : S.connector.sshCommands()[index];
        if (!cmd) return;
        var target = type === 'database' ? U.$('ocSqlEditor') : U.$('ocSshCmd');
        if (target) { target.value = cmd.cmd; target.focus(); }
        // 若中栏尚未选中该类型连接，切到对应 pane 并提示
        if (!this.active || this.active.type !== type) {
            U.$('ocOpDatabase').hidden = type !== 'database';
            U.$('ocOpSsh').hidden = type !== 'ssh';
            U.toast('命令已填入，请先在左侧选择' + (type === 'database' ? '数据库' : 'SSH') + '连接');
        } else {
            U.toast('命令已填入操作台：' + cmd.label);
        }
    };

    OC.controllers.connector = new ConnectorController();
})(window.OC);
