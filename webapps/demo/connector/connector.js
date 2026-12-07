/* 连接器工作台：左（四类已保存连接器）/ 中（配置与功能操作）/ 右（命令功能）+ 新增弹窗（目录树选配置） */
(function (window, document) {
    'use strict';

    var API = (window.apiUrl ? window.apiUrl('/mucp/connector/api') : '/omni/mucp/connector/api');
    var sessionId = null;
    var savedAll = [];
    var listFilter = '';
    var selectedId = '';
    var openCats = { WEB: true, DATABASE: true, SSH: false, MAIL: false };
    var openScenes = {};

    /* 中间面板与弹窗各自的作用域：prefix='' 中间；'modal' 弹窗 */
    var mainCtx = { prefix: '', cat: 'WEB', scene: null, system: null, savedId: '' };
    var modalCtx = { prefix: 'modal', cat: 'WEB', scene: null, system: null, savedId: '' };

    var CATALOG = [
        { cat: 'WEB', label: 'WEB', sub: '网页 / 接口', connector: 'web-connector', scenes: [
            { name: '网站访问', desc: '表单 / Cookie 会话', systems: [
                { key: 'generic-http', name: '通用 HTTP 站点', hint: '80 / 8080', values: {
                    ip: '127.0.0.1', port: 8080, homeUrl: 'http://127.0.0.1:8080', loginUrl: '',
                    username: '', password: '', authMode: 'none' } },
                { key: 'github', name: 'GitHub', hint: 'github.com', values: {
                    ip: 'github.com', port: 443, homeUrl: 'https://github.com', loginUrl: '/login',
                    username: '', password: '', authMode: 'form' } },
                { key: 'http-service', name: 'HTTP 服务', hint: '无认证', values: {
                    ip: '127.0.0.1', port: 8080, homeUrl: 'http://127.0.0.1:8080', loginUrl: '',
                    authMode: 'none' } }
            ] },
            { name: '接口调用', desc: 'Token / API Key', systems: [
                { key: 'token-header', name: 'Bearer Token API', hint: 'Header 注入', values: {
                    ip: 'api.example.com', port: 443, homeUrl: 'https://api.example.com',
                    authMode: 'token', keyName: 'Authorization', keyPrefix: 'Bearer ', tokenField: 'token' } },
                { key: 'api-key', name: 'API Key 服务', hint: 'api-key', values: {
                    ip: 'api.example.com', port: 443, homeUrl: 'https://api.example.com',
                    authMode: 'token', keyName: 'X-API-Key', keyPrefix: '', tokenField: 'apiKey' } }
            ] }
        ] },
        { cat: 'DATABASE', label: 'DATABASE', sub: '数据库', connector: 'database-connector', scenes: [
            { name: '关系型数据库', desc: 'JDBC + SELECT 1', systems: [
                { key: 'mysql', name: 'MySQL 8.x', hint: '3306', values: {
                    host: '127.0.0.1', port: 3306, dbType: 'mysql', database: 'test',
                    username: 'root', password: '', version: '8.x' } },
                { key: 'postgresql', name: 'PostgreSQL', hint: '5432', values: {
                    host: '127.0.0.1', port: 5432, dbType: 'postgresql', database: 'postgres',
                    username: 'postgres', password: '', version: '' } },
                { key: 'oracle', name: 'Oracle', hint: '1521', values: {
                    host: '127.0.0.1', port: 1521, dbType: 'oracle', database: 'ORCL',
                    username: '', password: '', version: '' } }
            ] },
            { name: '现有示例', desc: '原有连接管理页', systems: [
                { key: 'legacy', name: '数据库连接管理（原有）', hint: '内嵌页面', legacy: true }
            ] }
        ] },
        { cat: 'SSH', label: 'SSH', sub: '远程终端', connector: 'ssh-connector', scenes: [
            { name: '远程运维', desc: 'exec 验证', systems: [
                { key: 'linux', name: 'Linux SSH（22）', hint: 'password', values: {
                    host: '127.0.0.1', port: 22, username: 'root', password: '' } },
                { key: 'linux', name: '自定义端口 SSH', hint: '先探测', values: {
                    host: '', port: 2222, username: '', password: '' } }
            ] }
        ] },
        { cat: 'MAIL', label: 'MAIL', sub: '邮箱', connector: 'mail-connector', scenes: [
            { name: '邮件收取', desc: 'IMAPS + listMessages', systems: [
                { key: 'mail-163', name: '163 邮箱 IMAP', hint: 'imap.163.com', values: {
                    host: 'imap.163.com', port: 993, username: 'user@163.com', password: '' } },
                { key: 'generic-imaps', name: '通用 IMAP', hint: '993', values: {
                    host: '', port: 993, username: '', password: '' } }
            ] }
        ] }
    ];

    var FIELDS = {
        WEB: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'ip', label: '主机 / 域名', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '80 / 443 / 8080', type: 'number' },
            { k: 'homeUrl', label: '首页 URL', ph: 'https://example.com', wide: true },
            { k: 'loginUrl', label: '登录地址', ph: '/login（可留空）' },
            { k: 'authMode', label: '认证方式', type: 'select',
                options: [['none', '匿名'], ['form', '表单登录'], ['token', 'Token / API Key']] },
            { k: 'username', label: '用户名', ph: '' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' },
            { k: 'key', label: 'Token / API Key', ph: 'Token 模式下填写', type: 'password' },
            { k: 'keyName', label: 'Token Header 名', ph: 'Authorization' },
            { k: 'keyPrefix', label: 'Token 前缀', ph: 'Bearer ' },
            { k: 'tokenField', label: 'Token 响应字段', ph: 'token' }
        ],
        DATABASE: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'dbType', label: '数据库类型', type: 'select',
                options: [['mysql', 'MySQL'], ['mariadb', 'MariaDB'], ['postgresql', 'PostgreSQL'],
                    ['oracle', 'Oracle'], ['sqlserver', 'SQL Server'], ['mongodb', 'MongoDB']] },
            { k: 'host', label: '主机', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '3306', type: 'number' },
            { k: 'database', label: '库名', ph: 'test' },
            { k: 'version', label: '驱动版本', ph: '8.x（可留空）' },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' }
        ],
        SSH: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: '主机', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '22', type: 'number' },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' }
        ],
        MAIL: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: 'IMAP 主机', ph: 'imap.163.com' },
            { k: 'port', label: '端口', ph: '993', type: 'number' },
            { k: 'username', label: '邮箱账号', ph: 'user@163.com' },
            { k: 'password', label: '密码 / 授权码', ph: '留空表示不修改', type: 'password' },
            { k: 'note', label: '备注', ph: '' }
        ]
    };

    var CAP_PARAMS = {
        query: [{ k: 'sql', ph: 'SELECT 1', def: 'SELECT 1' }],
        exec: [{ k: 'command', ph: 'echo mucp-ok', def: 'echo mucp-ok' }],
        describe: [{ k: 'table', ph: '表名', def: '' }],
        download: [{ k: 'path', ph: '/etc/hosts', def: '/etc/hosts' }],
        listMessages: [{ k: 'folder', ph: 'INBOX', def: 'INBOX' }, { k: 'limit', ph: '5', def: '5' }],
        readMessage: [{ k: 'id', ph: '邮件 ID', def: '1' }],
        fetchPage: [], listApi: [], inspectParams: [], listTables: []
    };

    function $(id) { return document.getElementById(id); }
    function esc(v) {
        if (v === null || v === undefined) return '';
        return String(v).replace(/[&<>"']/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m];
        });
    }
    function ids(ctx) {
        return ctx.prefix === 'modal' ? {
            grid: 'modalFormGrid', title: 'modalFormTitle', desc: 'modalFormDesc',
            sysTag: 'modalSystemTag', connTag: 'modalConnectorTag', crumb: 'modalCrumb',
            result: 'modalResult', resultTitle: 'modalResultTitle', resultText: 'modalResultText'
        } : {
            grid: 'formGrid', title: 'formTitle', desc: 'formDesc',
            sysTag: 'systemTag', connTag: 'connectorTag', crumb: 'crumb',
            result: 'resultBox', resultTitle: 'resultTitle', resultText: 'resultText'
        };
    }
    function val(k, ctx) {
        var root = $(ids(ctx).grid);
        var el = root ? root.querySelector('[data-field="' + k + '"]') : null;
        return el ? el.value.trim() : '';
    }
    function num(k, ctx) {
        var n = parseInt(val(k, ctx), 10);
        return isNaN(n) ? 0 : n;
    }
    function catDef(cat) {
        for (var i = 0; i < CATALOG.length; i++) if (CATALOG[i].cat === cat) return CATALOG[i];
        return CATALOG[0];
    }
    function systemForItem(cat, item) {
        var def = catDef(cat);
        var want = '';
        if (cat === 'DATABASE' && item.dbType) want = String(item.dbType).toLowerCase();
        else if (cat === 'WEB' && /github/i.test(item.homeUrl || item.ip || '')) want = 'github';
        for (var si = 0; si < def.scenes.length; si++) {
            for (var yi = 0; yi < def.scenes[si].systems.length; yi++) {
                var s = def.scenes[si].systems[yi];
                if (want && s.key === want) return { scene: def.scenes[si], system: s };
            }
        }
        return { scene: def.scenes[0], system: def.scenes[0].systems[0] };
    }

    async function request(path, body) {
        var init = { credentials: 'same-origin', headers: { 'Content-Type': 'application/json' } };
        if (body !== undefined) { init.method = 'POST'; init.body = JSON.stringify(body); }
        var resp = await fetch(API + path, init);
        var data;
        try { data = await resp.json(); }
        catch (e) { throw new Error('响应不是 JSON（HTTP ' + resp.status + '）'); }
        if (!resp.ok || (data && data.success === false)) {
            var err = data && data.error;
            throw new Error((err && err.message) || err || ('HTTP ' + resp.status));
        }
        return data && data.data !== undefined ? data.data : data;
    }

    // ============ 左：四类已保存连接器 ============
    function renderSavedGroups() {
        var kw = listFilter.trim().toLowerCase();
        var list = savedAll.filter(function (c) {
            if (!kw) return true;
            return [c.name, c.type, c.host, c.port, c.username, c.dbType].join(' ').toLowerCase().indexOf(kw) >= 0;
        });
        $('cnListCount').textContent = list.length + ' / ' + savedAll.length;
        $('cnGroupList').innerHTML = CATALOG.map(function (cat) {
            var items = list.filter(function (c) { return c.type === cat.cat; });
            var body = items.length ? items.map(function (c) {
                var idx = savedAll.indexOf(c);
                var meta = [c.host || '-', c.port ? ':' + c.port : '',
                    c.username ? ' · ' + c.username : '', c.dbType ? ' · ' + c.dbType : ''].join('');
                return '<div class="cn-saved-row' + ((c.id && c.id === selectedId) ? ' active' : '') +
                    '" data-load="' + idx + '">' +
                    '<div class="cn-saved-title">' + esc(c.name) +
                    '<span class="cn-chip">' + esc(c.type) + '</span></div>' +
                    '<div class="cn-saved-target">' + esc(meta) + '</div></div>';
            }).join('') : '<div class="cn-empty">该类暂无已保存连接器</div>';
            return '<section class="cn-group">' +
                '<div class="cn-group-head"><span class="cn-group-name">' + cat.label + '</span>' +
                '<span class="cn-group-code">' + esc(cat.sub) + '</span>' +
                '<span class="cn-group-count">' + items.length + '</span>' +
                '<button class="cn-group-add" data-add="' + cat.cat + '">+ 新增</button></div>' +
                '<div class="cn-group-body">' + body + '</div></section>';
        }).join('');

        Array.prototype.forEach.call($('cnGroupList').querySelectorAll('[data-load]'), function (node) {
            node.addEventListener('click', function () {
                loadConnector(savedAll[parseInt(node.getAttribute('data-load'), 10)]);
            });
        });
        Array.prototype.forEach.call($('cnGroupList').querySelectorAll('[data-add]'), function (btn) {
            btn.addEventListener('click', function () { openModal(btn.getAttribute('data-add')); });
        });
    }

    async function loadSavedAll() {
        try {
            savedAll = await request('/saved');
            renderSavedGroups();
        } catch (e) {
            $('cnGroupList').innerHTML = '<div class="cn-empty">加载失败：' + esc(e.message) + '</div>';
        }
    }

    // ============ 中：载入选中连接器 ============
    function loadConnector(item) {
        if (!item) return;
        closeSession(true);
        selectedId = item.id || '';
        mainCtx.cat = item.type || 'WEB';
        mainCtx.savedId = selectedId;
        var found = systemForItem(mainCtx.cat, item);
        mainCtx.scene = found.scene;
        mainCtx.system = found.system;
        renderCrumb(mainCtx);
        renderForm(mainCtx, item);
        $('dbExample').hidden = true;
        $('configCard').hidden = false;
        $('resultBox').hidden = true;
        $('sessionCard').hidden = true;
        renderCommands([], null);
        renderSavedGroups();
        showResult(mainCtx, '已载入连接器：' + item.name +
            '（修改后点「保存」覆盖原记录；密码不回显，需重新填写才能测试）', true, '本地连接器');
    }

    function renderCrumb(ctx) {
        $(ids(ctx).crumb).innerHTML = [ctx.cat, ctx.scene.name, ctx.system.name].map(function (part, i) {
            return '<span class="cn-crumb-item' + (i === 2 ? ' current' : '') + '">' + esc(part) + '</span>';
        }).join('<span class="cn-crumb-sep">›</span>');
    }

    function defaults(ctx, k) {
        if (k === 'port') {
            if (ctx.cat === 'WEB') return '80';
            if (ctx.cat === 'DATABASE') return '3306';
            if (ctx.cat === 'SSH') return '22';
            if (ctx.cat === 'MAIL') return '993';
        }
        if (k === 'keyName') return 'Authorization';
        if (k === 'keyPrefix') return 'Bearer ';
        if (k === 'tokenField') return 'token';
        if (k === 'authMode') return 'none';
        return '';
    }

    function renderForm(ctx, values) {
        var id = ids(ctx);
        var fields = FIELDS[ctx.cat] || [];
        $(id.title).textContent = (values && values.name) ? values.name : (ctx.system ? ctx.system.name + ' · 连接配置' : '连接配置');
        $(id.sysTag).textContent = 'system=' + (ctx.system ? ctx.system.key : '-');
        $(id.connTag).textContent = catDef(ctx.cat).connector;
        $(id.desc).textContent = '系统型号「' + (ctx.system ? ctx.system.key : '-') +
            '」，探测与建连走 MUCP ' + catDef(ctx.cat).connector + '；明文凭证只在进程内使用。';
        $(id.grid).innerHTML = fields.map(function (f) {
            var v = values && values[f.k] !== undefined ? values[f.k] : defaults(ctx, f.k);
            var cls = 'cn-field' + (f.wide ? ' wide' : '');
            var html = '<div class="' + cls + '"><label>' + esc(f.label) + '</label>';
            if (f.type === 'select') {
                html += '<select data-field="' + f.k + '">' + f.options.map(function (o) {
                    return '<option value="' + esc(o[0]) + '"' + (o[0] === v ? ' selected' : '') + '>' +
                        esc(o[1]) + '</option>';
                }).join('') + '</select>';
            } else {
                html += '<input data-field="' + f.k + '" type="' + (f.type || 'text') +
                    '" value="' + esc(v) + '" placeholder="' + esc(f.ph || '') + '" autocomplete="off">';
            }
            return html + '</div>';
        }).join('');
    }

    function applyValues(ctx, item) {
        if (!item) return;
        Object.keys(item).forEach(function (k) {
            var el = $(ids(ctx).grid).querySelector('[data-field="' + k + '"]');
            if (el && item[k] !== undefined && item[k] !== null) el.value = item[k];
        });
    }

    // ============ 弹窗：目录树选类型 → 显示对应配置 ============
    function renderModalTree() {
        var box = $('modalTree');
        var html = CATALOG.map(function (c) {
            var catOpen = !!openCats[c.cat];
            var scenes = c.scenes.map(function (s, si) {
                var key = c.cat + '.' + si;
                var sceneOpen = catOpen && !!openScenes[key];
                var systems = s.systems.map(function (sys, yi) {
                    var active = modalCtx.cat === c.cat && modalCtx.scene === s && modalCtx.system === sys;
                    return '<button class="cn-system-row' + (active ? ' active' : '') +
                        '" data-mcat="' + c.cat + '" data-mscene="' + si + '" data-msystem="' + yi + '">' +
                        '<span class="cn-dot"></span>' + esc(sys.name) +
                        '<span class="cn-system-hint">' + esc(sys.hint || '') + '</span></button>';
                }).join('');
                return '<div class="cn-scene-group">' +
                    '<button class="cn-scene-row' + (sceneOpen ? ' open' : '') + '" data-mcat="' + c.cat +
                    '" data-mscene-toggle="' + si + '"><span class="cn-arrow">▶</span>' +
                    '<span class="cn-scene-name">' + esc(s.name) + '</span>' +
                    '<span class="cn-scene-desc">' + esc(s.desc) + '</span></button>' +
                    (sceneOpen ? '<div class="cn-systems">' + systems + '</div>' : '') + '</div>';
            }).join('');
            return '<div class="cn-cat-group">' +
                '<button class="cn-cat-row' + (catOpen ? ' open' : '') + '" data-mcat-toggle="' + c.cat + '">' +
                '<span class="cn-arrow">▶</span>' + esc(c.label) +
                '<span class="cn-cat-code">' + esc(c.sub) + '</span></button>' +
                (catOpen ? scenes : '') + '</div>';
        }).join('');
        box.innerHTML = html;

        Array.prototype.forEach.call(box.querySelectorAll('[data-mcat-toggle]'), function (el) {
            el.addEventListener('click', function () {
                var cat = el.getAttribute('data-mcat-toggle');
                openCats[cat] = !openCats[cat];
                renderModalTree();
            });
        });
        Array.prototype.forEach.call(box.querySelectorAll('[data-mscene-toggle]'), function (el) {
            el.addEventListener('click', function () {
                var key = el.getAttribute('data-mcat') + '.' + el.getAttribute('data-mscene-toggle');
                openScenes[key] = !openScenes[key];
                renderModalTree();
            });
        });
        Array.prototype.forEach.call(box.querySelectorAll('.cn-system-row'), function (el) {
            el.addEventListener('click', function () {
                var cat = el.getAttribute('data-mcat');
                var scene = catDef(cat).scenes[parseInt(el.getAttribute('data-mscene'), 10)];
                var sys = scene.systems[parseInt(el.getAttribute('data-msystem'), 10)];
                selectModalSystem(cat, scene, sys, sys.values);
            });
        });
    }

    function selectModalSystem(cat, scene, sys, values) {
        modalCtx.cat = cat;
        modalCtx.scene = scene;
        modalCtx.system = sys;
        modalCtx.savedId = '';
        openCats[cat] = true;
        openScenes[cat + '.' + catDef(cat).scenes.indexOf(scene)] = true;
        renderModalTree();
        renderCrumb(modalCtx);
        renderForm(modalCtx, values || (sys.values || {}));
        $('modalResult').hidden = true;
    }

    function openModal(cat, prefill) {
        modalCtx.savedId = '';
        var c = catDef(cat || 'WEB');
        var scene = c.scenes[0], sys = scene.systems[0], values = sys.values;
        if (prefill) {
            var found = systemForItem(c.cat, prefill);
            scene = found.scene;
            sys = found.system;
            values = Object.assign({}, sys.values || {}, prefill);
            if (c.cat === 'DATABASE' && prefill.system) values.dbType = defaultDbType(String(prefill.system).toLowerCase());
        }
        selectModalSystem(c.cat, scene, sys, values);
        $('modalNotice').hidden = !prefill;
        if (prefill) {
            $('modalNotice').textContent = 'MUCP 探测预填：' + (prefill.host || '') + ':' + (prefill.port || '') +
                '（系统型号 ' + (prefill.system || '-') + '），已按目录选中对应配置，可修改后保存。';
        }
        $('cnAddModal').hidden = false;
    }

    function closeModal() {
        $('cnAddModal').hidden = true;
    }

    function defaultDbType(systemKey) {
        if (/postgres/.test(systemKey)) return 'postgresql';
        if (/oracle/.test(systemKey)) return 'oracle';
        if (/sqlserver/.test(systemKey)) return 'sqlserver';
        if (/mongo/.test(systemKey)) return 'mongodb';
        if (/maria/.test(systemKey)) return 'mariadb';
        return 'mysql';
    }

    // ============ 请求体（按作用域） ============
    function target(ctx) {
        var name = val('name', ctx) || (ctx.cat + '_' + (val('host', ctx) || val('ip', ctx) || 'local'));
        var common = { name: name, id: ctx.savedId, system: ctx.system ? ctx.system.key : 'generic-http' };
        if (ctx.cat === 'WEB') {
            return Object.assign(common, { ip: val('ip', ctx), port: num('port', ctx), homeUrl: val('homeUrl', ctx),
                loginUrl: val('loginUrl', ctx), username: val('username', ctx), password: val('password', ctx),
                key: val('key', ctx), keyName: val('keyName', ctx), keyPrefix: val('keyPrefix', ctx),
                tokenField: val('tokenField', ctx) });
        }
        if (ctx.cat === 'DATABASE') {
            return Object.assign(common, { host: val('host', ctx), port: num('port', ctx), dbType: val('dbType', ctx),
                database: val('database', ctx), username: val('username', ctx), password: val('password', ctx),
                version: val('version', ctx) });
        }
        if (ctx.cat === 'SSH') {
            return Object.assign(common, { host: val('host', ctx), port: num('port', ctx),
                username: val('username', ctx), password: val('password', ctx) });
        }
        return Object.assign(common, { host: val('host', ctx), port: num('port', ctx),
            username: val('username', ctx), password: val('password', ctx), note: val('note', ctx) });
    }

    function saveForm(ctx) {
        var t = target(ctx);
        var form = { type: ctx.cat, id: t.id || '', name: t.name,
            host: t.ip || t.host || '', port: t.port,
            username: t.username || '', password: t.password || '' };
        if (ctx.cat === 'WEB') {
            form.homeUrl = t.homeUrl; form.loginUrl = t.loginUrl;
            form.key = t.key; form.keyName = t.keyName; form.keyPrefix = t.keyPrefix;
            form.tokenField = t.tokenField; form.serviceName = 'HTTP';
        } else if (ctx.cat === 'DATABASE') {
            form.dbType = t.dbType; form.database = t.database; form.version = t.version;
        } else if (ctx.cat === 'SSH') {
            form.osType = 'auto';
        } else {
            form.serviceName = 'MAIL'; form.protocol = 'imaps'; form.note = t.note;
        }
        return form;
    }

    function busy(ctx, on) {
        var list = ctx.prefix === 'modal'
            ? ['modalProbeBtn', 'modalConnectBtn', 'modalTestBtn', 'modalSaveBtn']
            : ['probeBtn', 'connectBtn', 'testBtn', 'saveBtn'];
        list.forEach(function (id) { $(id).disabled = on; });
    }

    function showResult(ctx, text, ok, title) {
        var id = ids(ctx);
        var box = $(id.result);
        box.hidden = false;
        box.className = 'cn-result ' + (ok ? 'ok' : 'err');
        $(id.resultTitle).textContent = title || '结果';
        $(id.resultText).textContent = typeof text === 'string' ? text : JSON.stringify(text, null, 2);
    }

    // ============ 会话与右侧命令功能 ============
    function renderSession(view) {
        sessionId = view.sessionId || null;
        $('sessionCard').hidden = false;
        $('sessionState').textContent = view.state || 'ACTIVE';
        $('sessionIdText').textContent = sessionId || '';
        var verified = view.verify && view.verify.capability;
        $('sessionMeta').innerHTML =
            '端点：<b>' + esc(view.endpoint || '') + '</b>　连接器：<b>' + esc(view.connector || '') +
            '</b>　系统型号：<b>' + esc(view.systemType || '') + '</b>　认证：<b>' +
            esc(view.authScheme || '') + '</b><br>' +
            '验证能力：<b>' + esc(verified || (view.verifyCapability || '-')) + '</b>　验证结果：<b>' +
            (view.verified ? '通过' : '未验证') + '</b>　创建时间：<b>' + esc(view.createdAt || '') + '</b>';
        renderCommands(view.capabilities || [], verified);
    }

    function renderCommands(caps, verified) {
        $('cmdHint').textContent = sessionId ? '会话已连接 · ' + caps.length + ' 项' : '连接后可调用';
        $('cmdList').innerHTML = caps.length ? caps.map(function (cap) {
            var params = CAP_PARAMS[cap] || [];
            var fields = params.map(function (p) {
                return '<input data-cap-param="' + esc(p.k) + '" value="' + esc(p.def) +
                    '" placeholder="' + esc(p.ph || p.k) + '" title="' + esc(p.k) + '">';
            }).join('');
            var tag = cap === verified ? '<span class="cn-cap-verified">已验证</span>' : '';
            return '<div class="cn-cap" data-cap="' + esc(cap) + '">' +
                '<div class="cn-cap-head"><span class="cn-cap-name">' + esc(cap) + '</span>' + tag +
                '<button class="cn-btn primary" data-cap-run="' + esc(cap) + '">调用</button></div>' +
                (fields ? '<div class="cn-cap-params">' + fields + '</div>' : '') + '</div>';
        }).join('') : '<div class="cn-empty">' +
            (sessionId ? '该会话没有可用命令' : '连接成功后显示可用命令（SQL / exec / 邮件 / 网页）') + '</div>';

        Array.prototype.forEach.call($('cmdList').querySelectorAll('[data-cap-run]'), function (btn) {
            btn.addEventListener('click', function () { invoke(btn.getAttribute('data-cap-run'), btn); });
        });
    }

    async function invoke(capability, btn) {
        if (!sessionId) { showResult(mainCtx, '没有活动会话，请先连接', false, '命令调用失败'); return; }
        var card = btn.closest('.cn-cap');
        var params = {};
        Array.prototype.forEach.call(card.querySelectorAll('[data-cap-param]'), function (input) {
            params[input.getAttribute('data-cap-param')] = input.value.trim();
        });
        btn.disabled = true;
        try {
            var data = await request('/invoke', { sessionId: sessionId, capability: capability, params: params });
            var out = card.querySelector('.cn-cap-out');
            if (!out) { out = document.createElement('pre'); out.className = 'cn-cap-out'; card.appendChild(out); }
            out.className = 'cn-cap-out';
            out.textContent = JSON.stringify(data, null, 2);
        } catch (e) {
            var out2 = card.querySelector('.cn-cap-out');
            if (!out2) { out2 = document.createElement('pre'); out2.className = 'cn-cap-out'; card.appendChild(out2); }
            out2.className = 'cn-cap-out err';
            out2.textContent = e.message;
        } finally { btn.disabled = false; }
    }

    async function closeSession(silent) {
        var id = sessionId;
        sessionId = null;
        $('sessionCard').hidden = true;
        renderCommands([], null);
        if (!id) return;
        try { await request('/close', { sessionId: id }); }
        catch (e) { if (!silent) showResult(mainCtx, e.message, false, '关闭会话失败'); }
    }

    // ============ 动作（按作用域） ============
    async function probe(ctx) {
        busy(ctx, true);
        try {
            var data = await request('/probe', { type: ctx.cat, target: target(ctx) });
            showResult(ctx, data, true, 'MUCP 只读探测');
        } catch (e) { showResult(ctx, e.message, false, '探测失败'); }
        finally { busy(ctx, false); }
    }

    async function connect(ctx) {
        busy(ctx, true);
        try {
            await closeSession(true);
            var data = await request('/connect', { type: ctx.cat, target: target(ctx) });
            showResult(ctx, data, true, 'MUCP 连接（已建会话）');
            renderSession(data);
        } catch (e) {
            renderCommands([], null);
            showResult(ctx, e.message, false, '连接失败');
        } finally { busy(ctx, false); }
    }

    async function test(ctx) {
        busy(ctx, true);
        try {
            await closeSession(true);
            var data = await request('/test', { type: ctx.cat, target: target(ctx) });
            showResult(ctx, data, true, 'MUCP 连接测试');
            renderSession(data);
        } catch (e) {
            renderCommands([], null);
            showResult(ctx, e.message, false, '连接测试失败');
        } finally { busy(ctx, false); }
    }

    async function save(ctx) {
        busy(ctx, true);
        try {
            var data = await request('/save', saveForm(ctx));
            var updated = ctx.savedId;
            ctx.savedId = '';
            showResult(ctx, data, true, updated ? '已更新本地连接器' : '已保存到本地连接器');
            await loadSavedAll();
            if (ctx.prefix === 'modal') {
                // 新增成功后关闭弹窗，并把新连接器载入中间面板
                var name = saveForm(ctx).name;
                for (var i = 0; i < savedAll.length; i++) {
                    if (savedAll[i].name === name) { loadConnector(savedAll[i]); break; }
                }
                closeModal();
            }
        } catch (e) { showResult(ctx, e.message, false, '保存失败'); }
        finally { busy(ctx, false); }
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
    $('probeBtn').addEventListener('click', function () { probe(mainCtx); });
    $('connectBtn').addEventListener('click', function () { connect(mainCtx); });
    $('testBtn').addEventListener('click', function () { test(mainCtx); });
    $('saveBtn').addEventListener('click', function () { save(mainCtx); });
    $('clearBtn').addEventListener('click', function () {
        closeSession(true);
        mainCtx.savedId = '';
        selectedId = '';
        renderForm(mainCtx, null);
        $('resultBox').hidden = true;
        renderSavedGroups();
    });
    $('cnAddBtn').addEventListener('click', function () { openModal(mainCtx.cat); });
    $('cnListSearch').addEventListener('input', function () { listFilter = this.value || ''; renderSavedGroups(); });
    $('refreshBtn').addEventListener('click', function () { loadCatalog(); loadSavedAll(); });
    $('resultClose').addEventListener('click', function () { $('resultBox').hidden = true; });
    $('closeSessionBtn').addEventListener('click', function () {
        closeSession(false);
        showResult(mainCtx, 'MUCP 会话已关闭', true, '会话');
    });

    $('modalClose').addEventListener('click', closeModal);
    $('modalCancelBtn').addEventListener('click', closeModal);
    $('modalProbeBtn').addEventListener('click', function () { probe(modalCtx); });
    $('modalConnectBtn').addEventListener('click', function () { connect(modalCtx); });
    $('modalTestBtn').addEventListener('click', function () { test(modalCtx); });
    $('modalSaveBtn').addEventListener('click', function () { save(modalCtx); });

    // MUCP 端口探测 → 打开新增弹窗并预填
    window.addEventListener('message', function (ev) {
        var d = ev.data;
        if (!d || d.source !== 'mucp' || d.action !== 'add-connector' || !d.payload) return;
        try { openModal(d.payload.type, d.payload); }
        catch (e) { showResult(mainCtx, '预填连接器失败：' + e.message, false, 'MUCP 探测'); }
    });

    // ============ 初始化 ============
    mainCtx.scene = CATALOG[0].scenes[0];
    mainCtx.system = CATALOG[0].scenes[0].systems[0];
    renderCrumb(mainCtx);
    renderForm(mainCtx, null);
    renderCommands([], null);
    loadCatalog();
    loadSavedAll();
})(window, document);
