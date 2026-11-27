(function () {
    'use strict';

    var API = window.apiUrl ? window.apiUrl('/transfer/api') : '/omni/transfer/api';
    var listEl = document.getElementById('wcList');
    var countEl = document.getElementById('wcCount');
    var statusEl = document.getElementById('wcStatus');
    var formTitle = document.getElementById('wcFormTitle');
    var deleteBtn = document.getElementById('wcDeleteBtn');

    var current = null;
    var connectors = [];

    function el(id) { return document.getElementById(id); }

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"]/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[m];
        });
    }

    function setStatus(text, kind) {
        statusEl.textContent = text || '';
        statusEl.className = 'wc-status' + (kind ? ' ' + kind : '');
    }

    function baseUrlOf(c) {
        var host = (c.ip || '').trim();
        if (!host) return c.address || '';
        if (!/^https?:\/\//.test(host)) host = 'http://' + host;
        if (c.port && !/:\d+/.test(host.replace(/^https?:\/\//, ''))) host += ':' + c.port;
        if (c.address) host += (c.address.charAt(0) === '/' ? '' : '/') + c.address;
        return host;
    }

    function render() {
        countEl.textContent = connectors.length;
        if (!connectors.length) {
            listEl.innerHTML = '<div class="wc-empty">暂无连接器，点击右上角「新增连接器」创建</div>';
            return;
        }
        listEl.innerHTML = connectors.map(function (c) {
            var ok = c.lastTestMessage && /成功|已获取/.test(c.lastTestMessage);
            var chips = '';
            if (c.loginUrl) chips += '<span class="wc-chip">登录地址</span>';
            if (c.key) chips += '<span class="wc-chip ok">已有 token</span>';
            chips += '<span class="wc-chip ' + (ok ? 'ok' : '') + '">' +
                esc(c.lastTestMessage || '未测试') + '</span>';
            return '<div class="wc-item' + (current && current.id === c.id ? ' active' : '') +
                '" data-id="' + esc(c.id) + '">' +
                '<div class="wc-item-top"><span class="wc-item-name">' + esc(c.name || c.id) + '</span></div>' +
                '<div class="wc-item-url">' + esc(baseUrlOf(c)) + '</div>' +
                '<div class="wc-item-meta">' + chips + '</div>' +
                '</div>';
        }).join('');
    }

    function fill(c) {
        current = c || null;
        el('wcId').value = c ? c.id : '';
        el('wcName').value = c ? (c.name || '') : '';
        el('wcIp').value = c ? (c.ip || '') : '';
        el('wcPort').value = c && c.port ? c.port : '';
        el('wcAddress').value = c ? (c.address || '') : '';
        el('wcLoginUrl').value = c ? (c.loginUrl || '') : '';
        el('wcUsername').value = c ? (c.loginUsername || '') : '';
        el('wcPassword').value = '';
        el('wcTokenField').value = c ? (c.tokenField || 'token') : 'token';
        el('wcKeyName').value = c ? (c.keyName || 'Authorization') : 'Authorization';
        el('wcKeyPlacement').value = c ? (c.keyPlacement || 'header') : 'header';
        el('wcKeyPrefix').value = c ? (c.keyPrefix || 'Bearer ') : 'Bearer ';
        el('wcHeaders').value = c && c.headers ? c.headers.filter(function (h) { return h && h.name; })
            .map(function (h) { return h.name + ': ' + (h.value || ''); }).join('\n') : '';
        formTitle.textContent = c ? ('编辑：' + (c.name || c.id)) : '新增连接器';
        deleteBtn.disabled = !c;
        setStatus('');
        render();
    }

    function parseHeaders() {
        var out = [];
        el('wcHeaders').value.split('\n').forEach(function (line) {
            var t = line.trim();
            if (!t) return;
            var idx = t.indexOf(':');
            if (idx <= 0) return;
            out.push({ enabled: true, name: t.slice(0, idx).trim(), value: t.slice(idx + 1).trim() });
        });
        return out;
    }

    function collect() {
        var body = {
            name: el('wcName').value.trim(),
            ip: el('wcIp').value.trim(),
            port: parseInt(el('wcPort').value, 10) || 0,
            address: el('wcAddress').value.trim(),
            loginUrl: el('wcLoginUrl').value.trim(),
            loginUsername: el('wcUsername').value.trim(),
            tokenField: el('wcTokenField').value.trim() || 'token',
            keyName: el('wcKeyName').value.trim() || 'Authorization',
            keyPlacement: el('wcKeyPlacement').value,
            keyPrefix: el('wcKeyPrefix').value,
            headers: parseHeaders()
        };
        if (current && current.id) {
            body.id = current.id;
            body.key = current.key || '';
            body.lastTestAt = current.lastTestAt || 0;
            body.lastTestMessage = current.lastTestMessage || '';
        }
        var pwd = el('wcPassword').value;
        if (pwd) body.loginPassword = pwd;
        else if (current && current.loginPassword) body.loginPassword = current.loginPassword;
        return body;
    }

    function load() {
        fetch(API + '/connectors', { credentials: 'same-origin' })
            .then(function (r) { return r.json(); })
            .then(function (data) {
                connectors = (data && data.connectors) || [];
                if (current && current.id) {
                    var found = connectors.filter(function (c) { return c.id === current.id; })[0];
                    current = found || null;
                }
                render();
            })
            .catch(function (e) {
                listEl.innerHTML = '<div class="wc-empty">加载失败：' + esc(e.message) + '</div>';
            });
    }

    function save(silent) {
        var body = collect();
        if (!body.name) { setStatus('请填写连接器名称', 'err'); return Promise.resolve(false); }
        return fetch(API + '/connectors/save', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify(body)
        }).then(function (r) { return r.json(); }).then(function (data) {
            if (!data.success) {
                setStatus(data.error || '保存失败', 'err');
                return false;
            }
            current = data.connector;
            if (!silent) setStatus('已保存', 'ok');
            load();
            try { window.parent.postMessage({ type: 'wa-connector-changed' }, '*'); } catch (e) {}
            return true;
        }).catch(function (e) {
            setStatus('保存失败：' + e.message, 'err');
            return false;
        });
    }

    function test() {
        var body = collect();
        if (!body.ip && !body.address && !body.loginUrl) {
            setStatus('请至少填写 IP / 根路径 / 登录地址', 'err');
            return;
        }
        setStatus('测试中…');
        fetch(API + '/connectors/test', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify(body)
        }).then(function (r) { return r.json(); }).then(function (data) {
            if (data.success) {
                setStatus(data.message || '连接成功', 'ok');
                if (data.connector) current = data.connector;
                save(true).then(function () { load(); });
            } else {
                setStatus(data.error || '测试失败', 'err');
            }
        }).catch(function (e) { setStatus('测试失败：' + e.message, 'err'); });
    }

    listEl.addEventListener('click', function (e) {
        var item = e.target.closest('.wc-item');
        if (!item) return;
        var id = item.getAttribute('data-id');
        var c = connectors.filter(function (x) { return x.id === id; })[0];
        if (c) fill(c);
    });

    el('wcNewBtn').addEventListener('click', function () { fill(null); });
    el('wcRefreshBtn').addEventListener('click', load);
    el('wcSaveBtn').addEventListener('click', function () { save(false); });
    el('wcTestBtn').addEventListener('click', test);
    deleteBtn.addEventListener('click', function () {
        if (!current || !current.id) return;
        if (!confirm('确定删除连接器「' + (current.name || current.id) + '」？')) return;
        fetch(API + '/connectors/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify({ id: current.id })
        }).then(function (r) { return r.json(); }).then(function () {
            fill(null);
            load();
            setStatus('已删除', 'ok');
        });
    });

    window.addEventListener('message', function (e) {
        if (e.data && e.data.type === 'wa-connector-changed') load();
    });

    load();
})();
