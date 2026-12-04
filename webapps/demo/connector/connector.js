/* 顶层连接器工作台：四类连接器 → MUCP 探测 / 连接测试 / 本地保存 */
(function (window, document) {
    'use strict';

    var API = (window.apiUrl ? window.apiUrl('/mucp/connector/api') : '/omni/mucp/connector/api');
    var currentCat = 'WEB';
    var currentPreset = null;

    // ============ 常见连接类型（MUCP 目录里的系统型号） ============
    var PRESETS = {
        WEB: [
            { name: '通用 HTTP 站点', meta: 'generic-http · 匿名可达', values: {
                ip: '127.0.0.1', port: 8080, homeUrl: 'http://127.0.0.1:8080', loginUrl: '',
                username: '', password: '', authMode: 'none' } },
            { name: '表单登录站点', meta: 'form-cookie · 登录后取 Cookie', values: {
                ip: 'example.com', port: 443, homeUrl: 'https://example.com', loginUrl: '/login',
                username: '', password: '', authMode: 'form' } },
            { name: 'Bearer Token API', meta: 'token-header · Header 注入', values: {
                ip: 'api.example.com', port: 443, homeUrl: 'https://api.example.com', loginUrl: '',
                username: '', password: '', keyName: 'Authorization', keyPrefix: 'Bearer ', tokenField: 'token' } }
        ],
        DATABASE: [
            { name: 'MySQL 8.x', meta: 'jdbc:mysql · 3306 · SELECT 1 验证', values: {
                host: '127.0.0.1', port: 3306, dbType: 'mysql', database: 'test',
                username: 'root', password: '', version: '8.x' } },
            { name: 'PostgreSQL', meta: 'jdbc:postgresql · 5432', values: {
                host: '127.0.0.1', port: 5432, dbType: 'postgresql', database: 'postgres',
                username: 'postgres', password: '', version: '' } },
            { name: 'Oracle', meta: 'jdbc:oracle:thin · 1521', values: {
                host: '127.0.0.1', port: 1521, dbType: 'oracle', database: 'ORCL',
                username: '', password: '', version: '' } }
        ],
        SSH: [
            { name: 'Linux SSH（22）', meta: 'password 认证 · exec 验证', values: {
                host: '127.0.0.1', port: 22, username: 'root', password: '' } },
            { name: '自定义端口 SSH', meta: '非标准端口先探测再建连', values: {
                host: '', port: 2222, username: '', password: '' } }
        ],
        MAIL: [
            { name: '163 邮箱 IMAP', meta: 'mail-163 · imaps:993', values: {
                host: 'imap.163.com', port: 993, username: 'user@163.com', password: '' } },
            { name: '通用 IMAP', meta: 'generic-imaps · listMessages 验证', values: {
                host: '', port: 993, username: '', password: '' } }
        ]
    };

    var FIELDS = {
        WEB: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'ip', label: '主机 / 域名', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '80 / 443 / 8080', type: 'number' },
            { k: 'homeUrl', label: '首页 URL', ph: 'https://example.com', wide: true },
            { k: 'loginUrl', label: '登录地址', ph: '/login（可留空）' },
            { k: 'authMode', label: '认证方式', type: 'select', options: [['none', '匿名'], ['form', '表单登录'], ['token', 'Token']] },
            { k: 'username', label: '用户名', ph: '' },
            { k: 'password', label: '密码', ph: '', type: 'password' },
            { k: 'keyName', label: 'Token Header 名', ph: 'Authorization' },
            { k: 'keyPrefix', label: 'Token 前缀', ph: 'Bearer ' },
            { k: 'tokenField', label: 'Token 字段', ph: 'token' }
        ],
        DATABASE: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'dbType', label: '数据库类型', type: 'select', options: [['mysql', 'MySQL'], ['postgresql', 'PostgreSQL'], ['oracle', 'Oracle']] },
            { k: 'host', label: '主机', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '3306', type: 'number' },
            { k: 'database', label: '库名', ph: 'test' },
            { k: 'version', label: '驱动版本', ph: '8.x（可留空）' },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '', type: 'password' }
        ],
        SSH: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: '主机', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '22', type: 'number' },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '' , type: 'password' }
        ],
        MAIL: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: 'IMAP 主机', ph: 'imap.163.com' },
            { k: 'port', label: '端口', ph: '993', type: 'number' },
            { k: 'username', label: '邮箱账号', ph: 'user@163.com' },
            { k: 'password', label: '密码 / 授权码', ph: '', type: 'password' }
        ]
    };

    function $(id) { return document.getElementById(id); }
    function esc(v) {
        if (v === null || v === undefined) return '';
        return String(v).replace(/[&<>"']/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m];
        });
    }
    function val(k) {
        var el = document.querySelector('[data-field="' + k + '"]');
        return el ? el.value.trim() : '';
    }
    function num(k) {
        var n = parseInt(val(k), 10);
        return isNaN(n) ? 0 : n;
    }

    async function request(path, body) {
        var init = { credentials: 'same-origin', headers: { 'Content-Type': 'application/json' } };
        if (body !== undefined) init.method = 'POST';
        if (body !== undefined) init.body = JSON.stringify(body);
        var resp = await fetch(API + path, init);
        var data;
        try { data = await resp.json(); }
        catch (e) { throw new Error('响应不是 JSON（HTTP ' + resp.status + '）'); }
        if (!resp.ok || (data && data.success === false)) {
            throw new Error(data && (data.error && data.error.message || data.error) || ('HTTP ' + resp.status));
        }
        return data && data.data !== undefined ? data.data : data;
    }

    // ============ 渲染 ============
    function renderPresets() {
        var list = $('presetList');
        var items = PRESETS[currentCat] || [];
        list.innerHTML = items.map(function (p, i) {
            return '<div class="cn-preset' + (currentPreset === i ? ' active' : '') + '" data-preset="' + i + '">' +
                '<div class="cn-preset-name">' + esc(p.name) + '</div>' +
                '<div class="cn-preset-meta">' + esc(p.meta) + '</div></div>';
        }).join('');
        Array.prototype.forEach.call(list.querySelectorAll('.cn-preset'), function (el) {
            el.addEventListener('click', function () { applyPreset(parseInt(el.dataset.preset, 10)); });
        });
    }

    function renderForm(keepValues) {
        var old = {};
        if (keepValues) {
            (FIELDS[currentCat] || []).forEach(function (f) { old[f.k] = val(f.k); });
        }
        var fields = FIELDS[currentCat] || [];
        $('formTitle').textContent = currentCat + ' 连接配置';
        $('formGrid').innerHTML = fields.map(function (f) {
            var id = 'f_' + f.k;
            var v = old[f.k] !== undefined ? old[f.k] : (defaults(f.k));
            var cls = 'cn-field' + (f.wide ? ' wide' : '');
            var html = '<div class="' + cls + '"><label for="' + id + '">' + esc(f.label) + '</label>';
            if (f.type === 'select') {
                html += '<select id="' + id + '" data-field="' + f.k + '">' +
                    f.options.map(function (o) {
                        return '<option value="' + esc(o[0]) + '"' + (o[0] === v ? ' selected' : '') + '>' + esc(o[1]) + '</option>';
                    }).join('') + '</select>';
            } else {
                html += '<input id="' + id + '" data-field="' + f.k + '" type="' + (f.type || 'text') +
                    '" value="' + esc(v) + '" placeholder="' + esc(f.ph || '') + '" autocomplete="off">';
            }
            return html + '</div>';
        }).join('');
        $('dbExample').style.display = currentCat === 'DATABASE' ? 'flex' : 'none';
    }

    function defaults(k) {
        if (k === 'port') {
            if (currentCat === 'WEB') return '80';
            if (currentCat === 'DATABASE') return '3306';
            if (currentCat === 'SSH') return '22';
            if (currentCat === 'MAIL') return '993';
        }
        if (k === 'keyName') return 'Authorization';
        if (k === 'keyPrefix') return 'Bearer ';
        if (k === 'tokenField') return 'token';
        if (k === 'authMode') return 'none';
        return '';
    }

    function applyPreset(i) {
        var p = (PRESETS[currentCat] || [])[i];
        if (!p) return;
        currentPreset = i;
        renderForm(false);
        Object.keys(p.values).forEach(function (k) {
            var el = document.querySelector('[data-field="' + k + '"]');
            if (el) el.value = p.values[k];
        });
        renderPresets();
        showResult('已填充预设：' + p.name + '。明文密码仅用于本次 MUCP 测试，保存后不回显。', true, '预设');
    }

    function fillFromSaved(item) {
        renderForm(false);
        var map = {
            name: item.name,
            ip: item.host, host: item.host,
            port: item.port,
            homeUrl: item.homeUrl, loginUrl: item.loginUrl,
            dbType: item.dbType, database: item.database,
            username: item.username
        };
        Object.keys(map).forEach(function (k) {
            var el = document.querySelector('[data-field="' + k + '"]');
            if (el && map[k] !== undefined && map[k] !== null) el.value = map[k];
        });
        showResult('已从本地连接器载入：' + item.name + '（密码不回显，需重新填写才能测试）', true, '本地连接器');
    }

    function renderSaved(list) {
        $('savedCount').textContent = list.length;
        var el = $('savedList');
        if (!list.length) { el.innerHTML = '<div class="cn-empty">暂无已保存的连接器</div>'; return; }
        el.innerHTML = list.map(function (c, i) {
            var target = esc(c.host || '') + (c.port ? ':' + esc(c.port) : '');
            return '<div class="cn-item" data-saved="' + i + '">' +
                '<div class="cn-item-top"><span class="cn-item-name">' + esc(c.name) + '</span>' +
                '<span class="cn-chip">' + esc(c.type) + '</span></div>' +
                '<div class="cn-item-meta">' + target + (c.dbType ? ' · ' + esc(c.dbType) : '') +
                (c.hasPassword ? ' · 已保存凭证' : '') + '</div></div>';
        }).join('');
        Array.prototype.forEach.call(el.querySelectorAll('.cn-item'), function (node) {
            node.addEventListener('click', function () { fillFromSaved(list[parseInt(node.dataset.saved, 10)]); });
        });
    }

    function showResult(text, ok, title) {
        var box = $('resultBox');
        box.style.display = 'block';
        box.className = 'cn-result ' + (ok ? 'ok' : 'err');
        $('resultTitle').textContent = title || '结果';
        $('resultText').textContent = typeof text === 'string' ? text : JSON.stringify(text, null, 2);
    }

    // ============ 请求体 ============
    function target() {
        var name = val('name') || (currentCat + '_' + (val('host') || val('ip') || 'local'));
        if (currentCat === 'WEB') {
            return { name: name, ip: val('ip'), port: num('port'), homeUrl: val('homeUrl'),
                loginUrl: val('loginUrl'), username: val('username'), password: val('password'),
                keyName: val('keyName'), keyPrefix: val('keyPrefix'), tokenField: val('tokenField') };
        }
        if (currentCat === 'DATABASE') {
            return { host: val('host'), port: num('port'), dbType: val('dbType'), database: val('database'),
                username: val('username'), password: val('password'), version: val('version') };
        }
        if (currentCat === 'SSH') {
            return { host: val('host'), port: num('port'), username: val('username'), password: val('password') };
        }
        return { host: val('host'), port: num('port'), username: val('username'),
            password: val('password'), id: name };
    }

    function saveForm() {
        var t = target();
        var form = { type: currentCat, name: t.name, host: t.ip || t.host || '', port: t.port,
            username: t.username || '', password: t.password || '' };
        if (currentCat === 'WEB') {
            form.homeUrl = t.homeUrl; form.loginUrl = t.loginUrl;
            form.keyName = t.keyName; form.keyPrefix = t.keyPrefix;
            form.tokenField = t.tokenField; form.serviceName = 'HTTP';
        } else if (currentCat === 'DATABASE') {
            form.dbType = t.dbType; form.database = t.database; form.version = t.version;
        } else if (currentCat === 'SSH') {
            form.osType = 'auto';
        } else {
            form.serviceName = 'MAIL'; form.protocol = 'imaps';
        }
        return form;
    }

    function busy(on) {
        ['probeBtn', 'testBtn', 'saveBtn'].forEach(function (id) { $(id).disabled = on; });
    }

    // ============ 动作 ============
    async function probe() {
        busy(true);
        try {
            var data = await request('/probe', { type: currentCat, target: target() });
            showResult(data, true, 'MUCP 只读探测');
        } catch (e) { showResult(e.message, false, '探测失败'); }
        finally { busy(false); }
    }

    async function test() {
        busy(true);
        try {
            var data = await request('/test', { type: currentCat, target: target() });
            showResult(data, true, 'MUCP 连接测试');
            if (data && data.sessionId) {
                try { await request('/close', { sessionId: data.sessionId }); } catch (e) { /* 会话兜底回收 */ }
            }
        } catch (e) { showResult(e.message, false, '连接测试失败'); }
        finally { busy(false); }
    }

    async function save() {
        busy(true);
        try {
            var data = await request('/save', saveForm());
            showResult(data, true, '已保存到本地连接器');
            await loadSaved();
        } catch (e) { showResult(e.message, false, '保存失败'); }
        finally { busy(false); }
    }

    async function loadSaved() {
        try { renderSaved(await request('/saved?type=' + encodeURIComponent(currentCat))); }
        catch (e) { $('savedList').innerHTML = '<div class="cn-empty">加载失败：' + esc(e.message) + '</div>'; }
    }

    async function loadCatalog() {
        try {
            var data = await request('/types');
            var types = (data && data.types) || [];
            var badge = $('mucpStatus');
            badge.textContent = 'MUCP ' + types.length + ' 类连接器就绪';
            badge.className = 'cn-badge ok';
        } catch (e) {
            $('mucpStatus').textContent = 'MUCP 目录不可用：' + e.message;
            $('mucpStatus').className = 'cn-badge err';
        }
    }

    // ============ 绑定 ============
    Array.prototype.forEach.call($('catTabs').querySelectorAll('.hub-cat'), function (btn) {
        btn.addEventListener('click', function () {
            if (btn.dataset.cat === currentCat) return;
            currentCat = btn.dataset.cat;
            currentPreset = null;
            Array.prototype.forEach.call($('catTabs').querySelectorAll('.hub-cat'), function (b) {
                b.classList.toggle('active', b === btn);
            });
            renderPresets();
            renderForm(false);
            renderSaved([]);
            loadSaved();
            $('resultBox').style.display = 'none';
        });
    });

    $('probeBtn').addEventListener('click', probe);
    $('testBtn').addEventListener('click', test);
    $('saveBtn').addEventListener('click', save);
    $('clearBtn').addEventListener('click', function () { currentPreset = null; renderForm(false); renderPresets(); $('resultBox').style.display = 'none'; });
    $('resultClose').addEventListener('click', function () { $('resultBox').style.display = 'none'; });
    $('refreshBtn').addEventListener('click', function () { loadSaved(); loadCatalog(); });

    renderPresets();
    renderForm(false);
    loadCatalog();
    loadSaved();
})(window, document);
