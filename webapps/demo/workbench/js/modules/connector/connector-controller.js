/* ============================================================
 * omniCode · controllers/connector-controller.js
 * 负责：连接器弹层（数据库/SSH）、列表、配置保存、测试连接。
 * 由 composer 的「连接器」按钮通过事件触发打开。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, bus = OC.bus, S = OC.services;

    function ConnectorController() {
        this.current = 'database';
        this.selected = { database: null, ssh: null };
    }

    ConnectorController.prototype.init = function () {
        var self = this;
        bus.on('connector:open', function () { self.open(); });

        U.qsa('[data-close="ocConnectorOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocConnectorOverlay').hidden = true; });
        });
        U.$('ocConnectorOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocConnectorOverlay')) U.$('ocConnectorOverlay').hidden = true;
        });

        U.qsa('.oc-ctab').forEach(function (tab) {
            tab.addEventListener('click', function () { self.switchTab(tab.dataset.conn); });
        });

        U.$('ocDbForm').addEventListener('submit', function (e) {
            e.preventDefault();
            self.save('database');
        });
        U.$('ocSshForm').addEventListener('submit', function (e) {
            e.preventDefault();
            self.save('ssh');
        });
        U.$('ocDbTest').addEventListener('click', function () { self.test('database'); });
        U.$('ocSshTest').addEventListener('click', function () { self.test('ssh'); });
    };

    ConnectorController.prototype.open = function () {
        U.$('ocConnectorOverlay').hidden = false;
        this.switchTab('database');
        this.renderLists();
    };

    ConnectorController.prototype.switchTab = function (type) {
        this.current = type;
        U.qsa('.oc-ctab').forEach(function (t) { t.classList.toggle('active', t.dataset.conn === type); });
        U.$('ocConnDatabase').hidden = type !== 'database';
        U.$('ocConnSsh').hidden = type !== 'ssh';
    };

    ConnectorController.prototype.renderLists = function () {
        var self = this;
        var db = (store.get('connectors') || {}).database || [];
        var ssh = (store.get('connectors') || {}).ssh || [];

        U.$('ocDbList').innerHTML = db.length
            ? db.map(function (c) {
                return self._card('database', c, c.name || c.databaseName || '数据源',
                    (c.dbType || '') + ' · ' + (c.host || ''));
            }).join('')
            : '<span class="oc-conn-empty">暂无数据库配置，可在下方添加。</span>';

        U.$('ocSshList').innerHTML = ssh.length
            ? ssh.map(function (c) {
                return self._card('ssh', c, c.name || 'SSH',
                    (c.username || '') + '@' + (c.host || ''));
            }).join('')
            : '<span class="oc-conn-empty">暂无 SSH 配置，可在下方添加。</span>';

        var self2 = this;
        U.qsa('.oc-conn-card').forEach(function (card) {
            card.addEventListener('click', function () {
                var type = card.dataset.type;
                var idx = parseInt(card.dataset.idx, 10);
                var list = type === 'database' ? db : ssh;
                self2.selected[type] = list[idx];
                U.fillForm(type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm'), list[idx] || {});
                U.qsa('.oc-conn-card').forEach(function (c) { c.classList.remove('is-selected'); });
                card.classList.add('is-selected');
            });
        });
    };

    ConnectorController.prototype._card = function (type, conn, name, sub) {
        var ok = conn.lastTestOk || conn.status === 'ok' || conn.lastTestTime;
        return '<div class="oc-conn-card ' + (ok ? '' : 'is-bad') + '" data-type="' + type + '" ' +
            'data-idx="' + this._indexOf(type, conn) + '">' +
            '<span class="oc-conn-dot"></span><b>' + U.escapeHtml(name) + '</b>' +
            '<small>' + U.escapeHtml(sub || '') + '</small></div>';
    };

    ConnectorController.prototype._indexOf = function (type, conn) {
        var list = (store.get('connectors') || {})[type] || [];
        return list.indexOf(conn);
    };

    ConnectorController.prototype._formObject = function (type) {
        var form = type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm');
        var obj = U.formData(form);
        if (obj.port) obj.port = parseInt(obj.port, 10) || obj.port;
        var sel = this.selected[type];
        if (sel && (sel.id != null)) obj.id = sel.id;
        return obj;
    };

    ConnectorController.prototype.save = function (type) {
        var self = this;
        var obj = this._formObject(type);
        var promise = type === 'database' ? S.connector.saveDatabase(obj) : S.connector.saveSsh(obj);
        promise.then(function (d) {
            if (d && d.success === false) {
                U.toast('保存失败：' + (d.error || '未知错误'));
                return;
            }
            self.selected[type] = null;
            (type === 'database' ? U.$('ocDbForm') : U.$('ocSshForm')).reset();
            self.renderLists();
            U.toast((type === 'database' ? '数据库' : 'SSH') + '配置已保存');
        }).catch(function (e) {
            U.toast('保存异常：' + (e.message || e));
        });
    };

    ConnectorController.prototype.test = function (type) {
        var obj = this._formObject(type);
        var promise = type === 'database' ? S.connector.testDatabase(obj) : S.connector.testSsh(obj);
        U.setStatus('正在测试连接…', true);
        promise.then(function (d) {
            var ok = d && d.success !== false;
            U.setStatus(ok ? '连接正常' : '连接失败', ok);
            U.toast(ok ? '连接测试成功' : '连接失败：' + ((d && d.error) || '请检查配置'));
            if (ok) selfRender();
        }).catch(function (e) {
            U.setStatus('连接失败', false);
            U.toast('测试异常：' + (e.message || e));
        });
        function selfRender() {
            var c = OC.controllers.connector;
            c.renderLists();
        }
    };

    OC.controllers.connector = new ConnectorController();
})(window.OC);
