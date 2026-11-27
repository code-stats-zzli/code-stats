/* Web 连接器控制器：CRUD + 测试连接拿 key */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;
    var editingId = null;

    function setVal(id, v) { var el = U.$(id); if (el) el.value = (v === null || v === undefined) ? '' : v; }
    function setChk(id, v) { var el = U.$(id); if (el) el.checked = !!v; }

    function fill(c) {
        editingId = c.id || null;
        setVal('cnName', c.name); setVal('cnIp', c.ip); setVal('cnPort', c.port || 0);
        setVal('cnAddress', c.address); setVal('cnLoginUrl', c.loginUrl);
        setVal('cnUser', c.loginUsername); setVal('cnPass', c.loginPassword);
        setVal('cnTokenField', c.tokenField || 'token');
        setVal('cnKeyName', c.keyName || 'Authorization');
        setVal('cnKeyPlacement', c.keyPlacement || 'header');
        setVal('cnKeyPrefix', c.keyPrefix === undefined ? 'Bearer ' : c.keyPrefix);
        setVal('cnKey', c.key);
        renderHeaders(c.headers || []);
        var t = U.$('cnEditorTitle'); if (t) t.textContent = '编辑连接器 · ' + (c.name || c.id);
    }

    function renderHeaders(headers) {
        var host = U.$('cnHeaders');
        if (!host) return;
        host.innerHTML = '';
        (headers || []).forEach(function (h) {
            var row = document.createElement('div');
            row.className = 'tr-param';
            row.innerHTML =
                '<label class="tr-check" title="启用"><input type="checkbox" class="header-enabled"></label>' +
                '<input type="text" class="tr-input header-name" placeholder="请求头名称">' +
                '<input type="text" class="tr-input header-value" placeholder="请求头值">' +
                '<button type="button" class="tr-btn tr-btn-ghost tr-btn-sm header-del">删除</button>';
            row.querySelector('.header-enabled').checked = h.enabled !== false;
            row.querySelector('.header-name').value = h.name || '';
            row.querySelector('.header-value').value = (h.value === null || h.value === undefined) ? '' : h.value;
            row.querySelector('.header-del').addEventListener('click', function () { row.remove(); });
            host.appendChild(row);
        });
    }

    function collectHeaders() {
        var out = [];
        U.qsa('#cnHeaders .tr-param').forEach(function (row) {
            var nameEl = row.querySelector('.header-name');
            var name = nameEl ? nameEl.value.trim() : '';
            if (!name) return;
            var valEl = row.querySelector('.header-value');
            out.push({ enabled: !!row.querySelector('.header-enabled').checked, name: name, value: valEl ? valEl.value : '' });
        });
        return out;
    }

    function reset() {
        editingId = null;
        fill({ name: '', ip: '', port: 0, address: '', loginUrl: '', tokenField: 'token',
            keyName: 'Authorization', keyPlacement: 'header', keyPrefix: 'Bearer ' });
        var t = U.$('cnEditorTitle'); if (t) t.textContent = '新增 / 编辑连接器';
        var r = U.$('cnTestResult'); if (r) r.innerHTML = '';
    }

    function collect() {
        var c = editingId ? (TR.store.get('connectors') || []).filter(function (x) { return x.id === editingId; })[0] : null;
        if (!c) c = {};
        c.id = editingId || '';
        c.name = U.val('cnName') || '未命名连接器';
        c.ip = U.val('cnIp');
        c.port = U.num('cnPort', 0);
        c.address = U.val('cnAddress');
        c.loginUrl = U.val('cnLoginUrl');
        c.loginUsername = U.val('cnUser');
        c.loginPassword = U.val('cnPass');
        c.tokenField = U.val('cnTokenField') || 'token';
        c.keyName = U.val('cnKeyName') || 'Authorization';
        c.keyPlacement = U.val('cnKeyPlacement') || 'header';
        c.keyPrefix = U.raw('cnKeyPrefix');
        c.key = U.val('cnKey');
        c.headers = collectHeaders();
        return c;
    }

    function selectedIds() {
        return U.qsa('#cnBody input.cn-check:checked').map(function (c) { return c.getAttribute('data-id'); });
    }

    function render(list) {
        var body = U.$('cnBody');
        if (!body) return;
        if (!list || !list.length) {
            body.innerHTML = '<tr class="tr-empty"><td colspan="6">暂无连接器</td></tr>';
            return;
        }
        body.innerHTML = list.map(function (c) {
            return '<tr data-id="' + U.esc(c.id) + '">' +
                '<td class="tr-check-cell"><input type="checkbox" class="cn-check" data-id="' + U.esc(c.id) + '"></td>' +
                '<td><b>' + U.esc(c.name || '(未命名)') + '</b></td>' +
                '<td>' + U.esc((c.ip || '') + (c.port ? ':' + c.port : '') + (c.address || '')) + '</td>' +
                '<td class="tr-ink-3">' + U.esc(c.loginUrl || '-') + '</td>' +
                '<td>' + (c.key ? '<span class="tr-badge SUCCESS">已获取</span>' : '<span class="tr-badge">未获取</span>') + '</td>' +
                '<td>' + U.time(c.lastTestAt) + '</td>' +
                '</tr>';
        }).join('');
        U.qsa('#cnBody tr[data-id]').forEach(function (row) {
            row.addEventListener('dblclick', function () {
                var c = (TR.store.get('connectors') || []).filter(function (x) { return x.id === row.getAttribute('data-id'); })[0];
                if (c) fill(c);
            });
        });
    }

    TR.controllers.connectors = {
        init: function () {
            var self = this;
            U.$('cnNew').addEventListener('click', reset);
            U.$('cnSave').addEventListener('click', function () {
                var c = collect();
                TR.services.connectors.save(c).then(function (r) {
                    U.toast(r.success ? '连接器已保存' : ('保存失败: ' + r.error), !r.success);
                    if (r.success) { editingId = r.connector.id; setVal('cnKey', r.connector.key); self.load(); }
                });
            });
            U.$('cnTest').addEventListener('click', function () {
                var c = collect();
                var btn = U.$('cnTest');
                btn.disabled = true; btn.textContent = '测试中…';
                TR.services.connectors.test(c).then(function (r) {
                    btn.disabled = false; btn.textContent = '测试连接并拿 key';
                    var el = U.$('cnTestResult');
                    if (r.success) {
                        if (r.key) setVal('cnKey', r.key);
                        el.innerHTML = '<span class="tr-badge SUCCESS">连接成功</span> ' + U.esc(r.message || '') + ' · ' + r.elapsedMs + 'ms';
                        if (r.connector) setVal('cnKey', r.connector.key || r.key);
                        U.toast('连接成功，已获取 key');
                    } else {
                        el.innerHTML = '<span class="tr-badge FAILED">失败</span> ' + U.esc(r.error || '未知错误');
                        U.toast('测试失败: ' + (r.error || '未知错误'), true);
                    }
                });
            });
            U.$('cnReset').addEventListener('click', reset);
            U.$('cnDelete').addEventListener('click', function () {
                var ids = selectedIds();
                if (!ids.length) { U.toast('请先勾选连接器'); return; }
                if (!window.confirm('确定删除所选 ' + ids.length + ' 个连接器？')) return;
                Promise.all(ids.map(function (id) { return TR.services.connectors.remove(id); })).then(function () {
                    U.toast('已删除'); self.load();
                });
            });
            U.$('cnCheckAll').addEventListener('change', function (e) {
                U.qsa('#cnBody .cn-check').forEach(function (c) { c.checked = e.target.checked; });
            });
            U.qsa('.tr-header-add').forEach(function (btn) {
                btn.addEventListener('click', function () {
                    if (btn.getAttribute('data-host') !== 'cnHeaders') return;
                    var host = U.$('cnHeaders');
                    if (host) renderHeaders([{ enabled: true, name: '', value: '' }].concat(collectHeaders()));
                });
            });
        },

        load: function () {
            return TR.services.connectors.list().then(function (r) {
                var list = (r && r.success) ? (r.connectors || []) : [];
                TR.store.set('connectors', list);
                render(list);
                var c = U.$('trConnectorCount'); if (c) c.textContent = '共 ' + list.length + ' 个';
                TR.bus.emit('connectors-loaded', list);
                return list;
            });
        },

        fill: fill,
        collect: collect,

        /** 把识别出的连接器字段合并到当前表单（不清空未识别字段） */
        apply: function (patch) {
            var c = collect();
            Object.keys(patch || {}).forEach(function (k) { c[k] = patch[k]; });
            fill(c);
        }
    };
})(window);
