/* 顶层连接器工作台：左侧四类目录 / 场景 / 系统类型，右侧配置 + MUCP 探测/建连/能力测试 */
(function (window, document) {
    'use strict';

    var API = (window.apiUrl ? window.apiUrl('/mucp/connector/api') : '/omni/mucp/connector/api');
    var currentCat = 'WEB';
    var currentScene = null;
    var currentSystem = null;
    var currentSessionId = null;
    var currentSavedId = '';   // 正在修改的已保存连接器 id；空表示新建
    var openCats = { WEB: true, DATABASE: true, SSH: false, MAIL: false };
    var openScenes = {};
    var listFilter = '';
    var savedAll = [];         // 四类全部已保存连接器

    var TYPE_LABEL = {
        WEB: { name: 'WEB', code: '网页 / 接口', connector: 'web-connector' },
        DATABASE: { name: 'DATABASE', code: '数据库', connector: 'database-connector' },
        SSH: { name: 'SSH', code: '远程终端', connector: 'ssh-connector' },
        MAIL: { name: 'MAIL', code: '邮箱', connector: 'mail-connector' }
    };

    /* 三类层级：四类连接器 → 场景 → MUCP 系统型号。key 对应 mucp-default.yml 的 system。 */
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

    /* 能力调用参数：点能力卡片上的「调用」即可从会话走数据面执行。 */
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
    function val(k) {
        var el = document.querySelector('[data-field="' + k + '"]');
        return el ? el.value.trim() : '';
    }
    function num(k) {
        var n = parseInt(val(k), 10);
        return isNaN(n) ? 0 : n;
    }
    function catDef(cat) {
        for (var i = 0; i < CATALOG.length; i++) if (CATALOG[i].cat === cat) return CATALOG[i];
        return CATALOG[0];
    }

    // ============ 视图切换：已保存列表 / 目录配置表单 ============
    function showListView() {
        $('cnListView').hidden = false;
        $('cnFormView').hidden = true;
        $('cnAddBtn').textContent = '+ 新增连接器';
        closeSession(true);
        loadSavedAll();
    }
    function showFormView(title) {
        $('cnListView').hidden = true;
        $('cnFormView').hidden = false;
        $('cnAddBtn').textContent = '+ 新增连接器';
        if (title) showResult(title, true, '连接器');
    }

    // ============ 已保存的四类连接器分组列表 ============
    function renderSavedGroups() {
        var kw = listFilter.trim().toLowerCase();
        var list = savedAll.filter(function (c) {
            if (!kw) return true;
            return [c.name, c.type, c.host, c.port, c.username, c.dbType].join(' ').toLowerCase().indexOf(kw) >= 0;
        });
        $('cnListCount').textContent = '共 ' + list.length + ' 个' +
            (kw ? '（已过滤，总 ' + savedAll.length + ' 个）' : '');
        $('cnGroupList').innerHTML = CATALOG.map(function (cat) {
            var items = list.filter(function (c) { return c.type === cat.cat; });
            var body = items.length ? items.map(function (c) {
                var idx = savedAll.indexOf(c);
                var meta = [c.host || '-', c.port ? ':' + c.port : '',
                    c.username ? ' · ' + c.username : '',
                    c.dbType ? ' · ' + c.dbType : '',
                    c.hasPassword ? ' · 已存凭证' : ''].join('');
                return '<div class="cn-saved-row">' +
                    '<div class="cn-saved-main"><div class="cn-saved-title">' + esc(c.name) +
                    '<span class="cn-chip">' + esc(c.type) + '</span></div>' +
                    '<div class="cn-saved-target">' + esc(meta) + '</div></div>' +
                    '<div class="cn-saved-ops">' +
                    '<button class="cn-btn" data-list-edit="' + idx + '">编辑</button>' +
                    '</div></div>';
            }).join('') : '<div class="cn-empty">该类暂无已保存连接器</div>';
            return '<section class="cn-group">' +
                '<div class="cn-group-head"><span class="cn-group-name">' + cat.label + '</span>' +
                '<span class="cn-group-code">' + esc(cat.sub) + '</span>' +
                '<span class="cn-group-count">' + items.length + '</span>' +
                '<button class="cn-group-add" data-list-add="' + cat.cat + '">+ 新增</button></div>' +
                '<div class="cn-group-body">' + body + '</div></section>';
        }).join('');

        Array.prototype.forEach.call($('cnGroupList').querySelectorAll('[data-list-edit]'), function (btn) {
            btn.addEventListener('click', function () {
                editFromList(savedAll[parseInt(btn.getAttribute('data-list-edit'), 10)]);
            });
        });
        Array.prototype.forEach.call($('cnGroupList').querySelectorAll('[data-list-add]'), function (btn) {
            btn.addEventListener('click', function () { newFromList(btn.getAttribute('data-list-add')); });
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

    function editFromList(item) {
        if (!item) return;
        closeSession(true);
        showFormView();
        currentSavedId = item.id || '';
        if (item.type !== currentCat) {
            for (var i = 0; i < CATALOG.length; i++) {
                if (CATALOG[i].cat === item.type) {
                    selectSystem(item.type, CATALOG[i].scenes[0], CATALOG[i].scenes[0].systems[0]);
                    break;
                }
            }
        }
        applyValues(item);
        showResult('已从列表载入：' + item.name + '（保存时覆盖原记录；密码不回显，需重新填写才能测试）', true, '本地连接器');
    }

    function newFromList(cat) {
        closeSession(true);
        currentSavedId = '';
        var c = catDef(cat || currentCat);
        selectSystem(c.cat, c.scenes[0], c.scenes[0].systems[0]);
        showFormView();
    }

    function applyValues(item) {
        var map = {
            name: item.name, ip: item.host, host: item.host, port: item.port,
            homeUrl: item.homeUrl, loginUrl: item.loginUrl,
            keyName: item.keyName, keyPrefix: item.keyPrefix, tokenField: item.tokenField,
            dbType: item.dbType, database: item.database, version: item.version,
            username: item.username, note: item.note
        };
        Object.keys(map).forEach(function (k) {
            var el = document.querySelector('[data-field="' + k + '"]');
            if (el && map[k] !== undefined && map[k] !== null) el.value = map[k];
        });
    }

    // ============ 接收 MUCP 探测页预填（经父页面转发） ============
    function applyProbePrefill(p) {
        if (!p) return;
        var cat = String(p.type || 'WEB').toUpperCase();
        var def = null;
        for (var i = 0; i < CATALOG.length; i++) if (CATALOG[i].cat === cat) def = CATALOG[i];
        if (!def) def = CATALOG[0];
        var scene = def.scenes[0], sys = scene.systems[0];
        // 尽量按探测出的系统型号匹配预制系统
        var systemKey = String(p.system || '').toLowerCase();
        for (var si = 0; si < def.scenes.length; si++) {
            for (var yi = 0; yi < def.scenes[si].systems.length; yi++) {
                var s = def.scenes[si].systems[yi];
                if (systemKey && (s.key === systemKey || systemKey.indexOf(s.key) >= 0 || s.key.indexOf(systemKey) >= 0)) {
                    scene = def.scenes[si]; sys = s; break;
                }
            }
        }
        closeSession(true);
        currentSavedId = '';
        selectSystem(def.cat, scene, sys);
        var values = Object.assign({}, sys.values || {}, {
            name: p.name || (def.cat + '_' + p.port),
            host: p.host, ip: p.host, port: p.port
        });
        if (def.cat === 'DATABASE' && p.system) values.dbType = defaultDbType(systemKey);
        applyValues(values);
        showFormView('已由 MUCP 端口探测预填：' + p.host + ':' + p.port +
            '（系统型号 ' + (p.system || '-') + '），确认信息后可直接探测 / 连接 / 保存');
    }

    function defaultDbType(systemKey) {
        if (/postgres/.test(systemKey)) return 'postgresql';
        if (/oracle/.test(systemKey)) return 'oracle';
        if (/sqlserver/.test(systemKey)) return 'sqlserver';
        if (/mongo/.test(systemKey)) return 'mongodb';
        if (/maria/.test(systemKey)) return 'mariadb';
        return 'mysql';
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

    // ============ 左侧三级树 ============
    function renderTree() {
        var html = CATALOG.map(function (c) {
            var catOpen = !!openCats[c.cat];
            var scenes = c.scenes.map(function (s, si) {
                var sceneKey = c.cat + '.' + si;
                var sceneOpen = catOpen && !!openScenes[sceneKey];
                var systems = s.systems.map(function (sys, yi) {
                    var active = currentCat === c.cat && currentScene === s && currentSystem === sys;
                    return '<button class="cn-system-row' + (active ? ' active' : '') + '" data-cat="' + c.cat +
                        '" data-scene="' + si + '" data-system="' + yi + '" title="' + esc(sys.name) + '">' +
                        '<span class="cn-dot"></span>' + esc(sys.name) +
                        '<span class="cn-system-hint">' + esc(sys.hint || '') + '</span></button>';
                }).join('');
                return '<div class="cn-scene-group">' +
                    '<button class="cn-scene-row' + (sceneOpen ? ' open' : '') + '" data-cat="' + c.cat +
                    '" data-scene-toggle="' + si + '"><span class="cn-arrow">▶</span>' +
                    '<span class="cn-scene-name">' + esc(s.name) + '</span>' +
                    '<span class="cn-scene-desc">' + esc(s.desc) + '</span></button>' +
                    (sceneOpen ? '<div class="cn-systems">' + systems + '</div>' : '') + '</div>';
            }).join('');
            return '<div class="cn-cat-group">' +
                '<button class="cn-cat-row' + (catOpen ? ' open' : '') + '" data-cat-toggle="' + c.cat + '">' +
                '<span class="cn-arrow">▶</span>' + esc(c.label) +
                '<span class="cn-cat-code">' + esc(c.sub) + '</span></button>' +
                (catOpen ? scenes : '') + '</div>';
        }).join('');
        $('typeTree').innerHTML = '<div class="cn-tree-list">' + html + '</div>';

        Array.prototype.forEach.call($('typeTree').querySelectorAll('[data-cat-toggle]'), function (el) {
            el.addEventListener('click', function () {
                var cat = el.getAttribute('data-cat-toggle');
                openCats[cat] = !openCats[cat];
                renderTree();
            });
        });
        Array.prototype.forEach.call($('typeTree').querySelectorAll('[data-scene-toggle]'), function (el) {
            el.addEventListener('click', function () {
                var key = el.getAttribute('data-cat') + '.' + el.getAttribute('data-scene-toggle');
                openScenes[key] = !openScenes[key];
                renderTree();
            });
        });
        Array.prototype.forEach.call($('typeTree').querySelectorAll('.cn-system-row'), function (el) {
            el.addEventListener('click', function () {
                var cat = el.getAttribute('data-cat');
                var scene = catDef(cat).scenes[parseInt(el.getAttribute('data-scene'), 10)];
                var sys = scene.systems[parseInt(el.getAttribute('data-system'), 10)];
                selectSystem(cat, scene, sys);
            });
        });
    }

    // ============ 右侧配置 ============
    function renderCrumb() {
        $('crumb').innerHTML = [currentCat, currentScene.name, currentSystem.name].map(function (part, i) {
            return '<span class="cn-crumb-item' + (i === 2 ? ' current' : '') + '">' + esc(part) + '</span>';
        }).join('<span class="cn-crumb-sep">›</span>');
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

    function renderForm(values) {
        var fields = FIELDS[currentCat] || [];
        $('formTitle').textContent = currentSystem.name + ' · 连接配置';
        $('systemTag').textContent = 'system=' + currentSystem.key;
        $('connectorTag').textContent = catDef(currentCat).connector;
        $('formDesc').textContent = '系统类型「' + currentSystem.key + '」由左侧目录选中，探测与建连均走 MUCP ' +
            catDef(currentCat).connector + '；明文凭证只进入进程内保险库。';
        $('formGrid').innerHTML = fields.map(function (f) {
            var id = 'f_' + f.k;
            var v = values && values[f.k] !== undefined ? values[f.k] : defaults(f.k);
            var cls = 'cn-field' + (f.wide ? ' wide' : '');
            var html = '<div class="' + cls + '"><label for="' + id + '">' + esc(f.label) + '</label>';
            if (f.type === 'select') {
                html += '<select id="' + id + '" data-field="' + f.k + '">' + f.options.map(function (o) {
                    return '<option value="' + esc(o[0]) + '"' + (o[0] === v ? ' selected' : '') + '>' +
                        esc(o[1]) + '</option>';
                }).join('') + '</select>';
            } else {
                html += '<input id="' + id + '" data-field="' + f.k + '" type="' + (f.type || 'text') +
                    '" value="' + esc(v) + '" placeholder="' + esc(f.ph || '') + '" autocomplete="off">';
            }
            return html + '</div>';
        }).join('');
    }

    function selectSystem(cat, scene, sys) {
        closeSession(true);
        currentSavedId = '';
        currentCat = cat;
        currentScene = scene;
        currentSystem = sys;
        openCats[cat] = true;
        openScenes[cat + '.' + catDef(cat).scenes.indexOf(scene)] = true;
        renderTree();
        renderCrumb();
        var legacy = !!sys.legacy;
        $('configCard').hidden = legacy;
        $('dbExample').hidden = !legacy;
        if (!legacy) renderForm(sys.values);
        $('resultBox').hidden = true;
        $('sessionCard').hidden = true;
        loadSaved();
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

    function fillFromSaved(item) {
        closeSession(true);
        if (item.type !== currentCat) {
            for (var i = 0; i < CATALOG.length; i++) {
                if (CATALOG[i].cat === item.type) {
                    selectSystem(item.type, CATALOG[i].scenes[0], CATALOG[i].scenes[0].systems[0]);
                    break;
                }
            }
        }
        // 放在 selectSystem 之后，避免被其重置逻辑清空
        currentSavedId = item.id || '';
        applyValues(item);
        showResult('已从本地连接器载入：' + item.name + '（保存时将覆盖原记录；密码不回显，需重新填写才能测试）', true, '本地连接器');
    }

    function showResult(text, ok, title) {
        var box = $('resultBox');
        box.hidden = false;
        box.className = 'cn-result ' + (ok ? 'ok' : 'err');
        $('resultTitle').textContent = title || '结果';
        $('resultText').textContent = typeof text === 'string' ? text : JSON.stringify(text, null, 2);
    }

    // ============ 请求体 ============
    function target() {
        var name = val('name') || (currentCat + '_' + (val('host') || val('ip') || 'local'));
        // 修改已保存项时透传其 id，新增时留空由后端生成
        var common = { name: name, id: currentSavedId, system: currentSystem.key };
        if (currentCat === 'WEB') {
            return Object.assign(common, { ip: val('ip'), port: num('port'), homeUrl: val('homeUrl'),
                loginUrl: val('loginUrl'), username: val('username'), password: val('password'),
                key: val('key'), keyName: val('keyName'), keyPrefix: val('keyPrefix'),
                tokenField: val('tokenField') });
        }
        if (currentCat === 'DATABASE') {
            return Object.assign(common, { host: val('host'), port: num('port'), dbType: val('dbType'),
                database: val('database'), username: val('username'), password: val('password'),
                version: val('version') });
        }
        if (currentCat === 'SSH') {
            return Object.assign(common, { host: val('host'), port: num('port'),
                username: val('username'), password: val('password') });
        }
        return Object.assign(common, { host: val('host'), port: num('port'),
            username: val('username'), password: val('password'), note: val('note') });
    }

    function saveForm() {
        var t = target();
        // id 随表单透传：非空即按原记录覆盖（修改），空则新增
        var form = { type: currentCat, id: t.id || '', name: t.name,
            host: t.ip || t.host || '', port: t.port,
            username: t.username || '', password: t.password || '' };
        if (currentCat === 'WEB') {
            form.homeUrl = t.homeUrl; form.loginUrl = t.loginUrl;
            form.key = t.key; form.keyName = t.keyName; form.keyPrefix = t.keyPrefix;
            form.tokenField = t.tokenField; form.serviceName = 'HTTP';
        } else if (currentCat === 'DATABASE') {
            form.dbType = t.dbType; form.database = t.database; form.version = t.version;
        } else if (currentCat === 'SSH') {
            form.osType = 'auto';
        } else {
            form.serviceName = 'MAIL'; form.protocol = 'imaps'; form.note = t.note;
        }
        return form;
    }

    function busy(on) {
        ['probeBtn', 'connectBtn', 'testBtn', 'saveBtn'].forEach(function (id) { $(id).disabled = on; });
    }

    // ============ MUCP 会话与能力测试 ============
    function renderSession(view) {
        currentSessionId = view.sessionId || null;
        $('sessionCard').hidden = false;
        $('sessionState').textContent = view.state || 'ACTIVE';
        $('sessionIdText').textContent = currentSessionId || '';
        var verified = view.verify && view.verify.capability;
        $('sessionMeta').innerHTML =
            '端点：<b>' + esc(view.endpoint || '') + '</b>　连接器：<b>' + esc(view.connector || '') +
            '</b>　系统型号：<b>' + esc(view.systemType || '') + '</b>　认证：<b>' +
            esc(view.authScheme || '') + '</b><br>' +
            '验证能力：<b>' + esc(verified || (view.verifyCapability || '-')) + '</b>　验证结果：<b>' +
            (view.verified ? '通过' : '未验证') + '</b>　创建时间：<b>' + esc(view.createdAt || '') + '</b>';

        var caps = view.capabilities || [];
        $('capList').innerHTML = caps.length ? caps.map(function (cap) {
            var params = CAP_PARAMS[cap] || [];
            var fields = params.map(function (p) {
                return '<input data-cap-param="' + esc(p.k) + '" value="' + esc(p.def) +
                    '" placeholder="' + esc(p.ph || p.k) + '" title="' + esc(p.k) + '">';
            }).join('');
            var verifiedTag = cap === verified ? '<span class="cn-cap-verified">已验证</span>' : '';
            return '<div class="cn-cap" data-cap="' + esc(cap) + '">' +
                '<div class="cn-cap-head"><span class="cn-cap-name">' + esc(cap) + '</span>' + verifiedTag +
                '<button class="cn-btn primary" data-cap-run="' + esc(cap) + '">调用</button></div>' +
                (fields ? '<div class="cn-cap-params">' + fields + '</div>' : '') + '</div>';
        }).join('') : '<div class="cn-empty">该会话没有可用能力</div>';

        Array.prototype.forEach.call($('capList').querySelectorAll('[data-cap-run]'), function (btn) {
            btn.addEventListener('click', function () { invoke(btn.getAttribute('data-cap-run'), btn); });
        });
        $('sessionCard').scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }

    async function invoke(capability, btn) {
        if (!currentSessionId) { showResult('没有活动会话，请先连接测试', false, '能力调用失败'); return; }
        var card = btn.closest('.cn-cap');
        var params = {};
        Array.prototype.forEach.call(card.querySelectorAll('[data-cap-param]'), function (input) {
            params[input.getAttribute('data-cap-param')] = input.value.trim();
        });
        btn.disabled = true;
        try {
            var data = await request('/invoke', { sessionId: currentSessionId,
                capability: capability, params: params });
            var out = card.querySelector('.cn-cap-out');
            if (!out) { out = document.createElement('pre'); out.className = 'cn-cap-out'; card.appendChild(out); }
            out.className = 'cn-cap-out' + (data.success === false ? ' err' : '');
            out.textContent = data.success ? JSON.stringify(data.data, null, 2) : (data.error || '调用失败');
        } catch (e) {
            showResult(e.message, false, capability + ' 调用失败');
        } finally { btn.disabled = false; }
    }

    async function closeSession(silent) {
        var id = currentSessionId;
        currentSessionId = null;
        $('sessionCard').hidden = true;
        if (!id) return;
        try { await request('/close', { sessionId: id }); }
        catch (e) { if (!silent) showResult(e.message, false, '关闭会话失败'); }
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

    async function connect() {
        busy(true);
        try {
            await closeSession(true);
            var data = await request('/connect', { type: currentCat, target: target() });
            showResult(data, true, 'MUCP 连接（已建会话）');
            renderSession(data);
        } catch (e) {
            currentSessionId = null;
            $('sessionCard').hidden = true;
            showResult(e.message, false, '连接失败');
        } finally { busy(false); }
    }

    async function test() {
        busy(true);
        try {
            await closeSession(true);
            var data = await request('/test', { type: currentCat, target: target() });
            showResult(data, true, 'MUCP 连接测试');
            renderSession(data);
        } catch (e) {
            currentSessionId = null;
            $('sessionCard').hidden = true;
            showResult(e.message, false, '连接测试失败');
        } finally { busy(false); }
    }

    async function save() {
        busy(true);
        try {
            var data = await request('/save', saveForm());
            showResult(data, true, currentSavedId ? '已更新本地连接器' : '已保存到本地连接器');
            currentSavedId = '';
            await loadSaved();
            await loadSavedAll();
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
    $('probeBtn').addEventListener('click', probe);
    $('connectBtn').addEventListener('click', connect);
    $('testBtn').addEventListener('click', test);
    $('saveBtn').addEventListener('click', save);
    $('cnAddBtn').addEventListener('click', function () { newFromList(currentCat); });
    $('listBackBtn').addEventListener('click', showListView);
    $('cnListSearch').addEventListener('input', function () {
        listFilter = this.value || '';
        renderSavedGroups();
    });
    $('refreshBtn').addEventListener('click', function () {
        loadSaved(); loadCatalog(); loadSavedAll();
    });
    window.addEventListener('message', function (ev) {
        var d = ev.data;
        if (!d || d.source !== 'mucp') return;
        if (d.action === 'add-connector' && d.payload) {
            try { applyProbePrefill(d.payload); }
            catch (e) { showResult('预填连接器失败：' + e.message, false, 'MUCP 探测'); }
        }
    });
    $('clearBtn').addEventListener('click', function () {
        closeSession(true);
        currentSavedId = '';
        renderForm(null);
        $('resultBox').hidden = true;
        $('sessionCard').hidden = true;
    });
    $('resultClose').addEventListener('click', function () { $('resultBox').hidden = true; });
    $('closeSessionBtn').addEventListener('click', function () {
        closeSession(false);
        showResult('MUCP 会话已关闭', true, '会话');
    });
    selectSystem('WEB', CATALOG[0].scenes[0], CATALOG[0].scenes[0].systems[0]);
    loadCatalog();
    showListView();
})(window, document);
