/* 连接器工作台：左（四类连接器列表）/ 中（OmniCode 风格命令执行）/ 右（命令参考）+ 新增/修改弹窗 */
export function mountConnector(root) {
    'use strict';
    var _listeners = [];
    function _on(target, evt, fn) { target.addEventListener(evt, fn); _listeners.push([target, evt, fn]); }
    var _origWinAdd = window.addEventListener.bind(window);
    window.addEventListener = function (evt, fn, opt) { _listeners.push([window, evt, fn]); return _origWinAdd(evt, fn, opt); };
    function destroy() {
        _listeners.forEach(function (x) { try { x[0].removeEventListener(x[1], x[2]); } catch (e) {} });
        window.addEventListener = _origWinAdd;
    }

    var API = (window.apiUrl ? window.apiUrl('/mucp/connector/api') : '/omni/mucp/connector/api');
    var sessionId = null;
    var sessionOwnerKey = '';    // 当前会话归属的连接器（切换连接器时自动重建）
    var currentItem = null;      // 中间栏当前选中的已保存连接器
    var selectedId = '';
    var savedAll = [];
    var listFilter = '';
    var openCats = { WEB: true, DATABASE: true, SSH: false, MAIL: false };
    var openScenes = {};

    // 弹窗作用域：详细信息表单只在弹窗内
    var modalCtx = { prefix: 'modal', cat: 'WEB', scene: null, system: null, savedId: '' };

    var CATALOG = [
        { cat: 'WEB', label: 'WEB', sub: '网页 / 接口', connector: 'web-connector', scenes: [
            { name: '网站访问', desc: '表单 / Cookie 会话', systems: [
                { key: 'generic-http', name: '通用 HTTP 站点', hint: '内置 · 可选', builtin: true, values: {
                    ip: '127.0.0.1', port: 8080, homeUrl: 'http://127.0.0.1:8080', loginUrl: '',
                    username: '', password: '', authMode: 'none' } },
                { key: 'github', name: 'GitHub', hint: '内置 · 可选', builtin: true, values: {
                    ip: 'github.com', port: 443, homeUrl: 'https://github.com', loginUrl: '/login',
                    username: '', password: '', authMode: 'form' } },
                { key: 'http-service', name: 'HTTP 服务', hint: '内置 · 可选', builtin: true, values: {
                    ip: '127.0.0.1', port: 8080, homeUrl: 'http://127.0.0.1:8080', loginUrl: '',
                    authMode: 'none' } },
                { key: 'custom-web', name: '自定义 WEB', hint: '可编辑', custom: true, values: {
                    ip: '', port: 80, homeUrl: '', loginUrl: '', username: '', password: '', authMode: 'none' } }
            ] },
            { name: '接口调用', desc: 'Token / API Key', systems: [
                { key: 'token-header', name: 'Bearer Token API', hint: '内置 · 可选', builtin: true, values: {
                    ip: 'api.example.com', port: 443, homeUrl: 'https://api.example.com',
                    authMode: 'token', keyName: 'Authorization', keyPrefix: 'Bearer ', tokenField: 'token' } },
                { key: 'api-key', name: 'API Key 服务', hint: '内置 · 可选', builtin: true, values: {
                    ip: 'api.example.com', port: 443, homeUrl: 'https://api.example.com',
                    authMode: 'token', keyName: 'X-API-Key', keyPrefix: '', tokenField: 'apiKey' } },
                { key: 'custom-api', name: '自定义接口', hint: '可编辑', custom: true, values: {
                    ip: '', port: 443, homeUrl: '', authMode: 'token', keyName: 'Authorization',
                    keyPrefix: 'Bearer ', tokenField: 'token' } }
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
                { key: 'custom', name: '自定义端口 SSH', hint: '先探测', values: {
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

    // ==================== MUCP 内置 7 种认证策略 + CAS 扩展 ====================
    // 7 种与 DefaultAuthStrategies 注册一致：FORM_COOKIE / TOKEN_HEADER / BASIC /
    // API_KEY / PASSWORD / IMAP_PASSWORD / NONE。CAS 是 mucp v2 认证状态机新增的
    // 第 8 种多步授权流（走 /cas/verify 六步握手，不走普通表单探测）。
    // 每种策略列清「凭证怎么拿 / 放哪个字段」以及该策略实际需要的配置项；
    // 切换策略时只渲染对应字段，字段与后端策略参数一一对应。
    var AUTH_STRATEGIES = [
        { id: 'form-cookie', name: 'FORM_COOKIE', label: '表单登录 → Cookie 会话',
          scheme: 'Cookie',
          desc: 'POST 登录表单，从响应 Set-Cookie 取会话凭证（常规网站）。',
          obtain: '向站点管理员申请账号/密码；登录页地址从站点登录入口获取。',
          place: '账号填「用户名」、密码填「密码」、「登录地址」填登录页 URL；站点表单字段名特殊时改「用户名字段名 / 密码字段名」。',
          fields: [
            { k: 'loginUrl', label: '登录地址', ph: '/login 或完整 URL', wide: true },
            { k: 'username', label: '用户名', ph: '登录账号' },
            { k: 'password', label: '密码', ph: '登录密码', type: 'password' },
            { k: 'usernameField', label: '用户名字段名', ph: 'username' },
            { k: 'passwordField', label: '密码字段名', ph: 'password' },
            { k: 'headerName', label: 'Cookie 头名', ph: '留空用默认 Cookie' }
          ] },
        { id: 'token-header', name: 'TOKEN_HEADER', label: '表单登录 → 响应体 Token',
          scheme: 'Bearer',
          desc: 'POST 登录表单，只从响应体取 token，用 Bearer 头携带（API 站点）。',
          obtain: '向 API 提供方申请账号/密码；token 由登录接口在响应 JSON 中返回。',
          place: '账号密码填「用户名 / 密码」、「登录地址」填鉴权接口；返回的 token 键名填「Token 响应字段」，携带头名填「Token 头名」（默认 Authorization）。',
          fields: [
            { k: 'loginUrl', label: '登录/鉴权地址', ph: '/api/login', wide: true },
            { k: 'username', label: '用户名', ph: '登录账号' },
            { k: 'password', label: '密码', ph: '登录密码', type: 'password' },
            { k: 'tokenField', label: 'Token 响应字段', ph: 'token' },
            { k: 'headerName', label: 'Token 头名', ph: 'Authorization' }
          ] },
        { id: 'basic', name: 'BASIC', label: 'HTTP Basic 认证',
          scheme: 'Basic',
          desc: '每次请求带 Authorization: Basic <base64(用户:密码)>，一次握手无独立登录。',
          obtain: '向服务端申请 Basic 账号/密码（常见于网关、设备后台）。',
          place: '账号填「用户名」、密码填「密码」；头名默认 Authorization，一般不用改。',
          fields: [
            { k: 'username', label: '用户名', ph: 'Basic 账号' },
            { k: 'password', label: '密码', ph: 'Basic 密码', type: 'password' },
            { k: 'headerName', label: 'Authorization 头名', ph: 'Authorization' }
          ] },
        { id: 'api-key', name: 'API_KEY', label: 'API Key 头',
          scheme: 'ApiKey',
          desc: '凭证本身就是 Key，无需登录请求、无过期，直接放进指定 Header。',
          obtain: '在服务商控制台创建 API Key 并复制（通常仅显示一次）。',
          place: 'Key 填「API Key」，头名填「Key 头名」（如 X-API-Key / Authorization）。',
          fields: [
            { k: 'key', label: 'API Key', ph: '粘贴 API Key', type: 'password', wide: true },
            { k: 'headerName', label: 'Key 头名', ph: 'X-API-Key' }
          ] },
        { id: 'password', name: 'PASSWORD', label: '密码直连（数据库 / SSH）',
          scheme: 'Password',
          desc: '建连即认证，没有独立登录请求；凭证由驱动在协议握手时交给原生客户端。',
          obtain: '向 DBA / 系统管理员申请数据库或 SSH 账号密码。',
          place: '账号填「用户名」、密码填「密码」；WEB 场景少用，此策略主要为统一目录而列。',
          fields: [
            { k: 'username', label: '用户名', ph: '账号' },
            { k: 'password', label: '密码', ph: '密码', type: 'password' }
          ] },
        { id: 'imap-password', name: 'IMAP_PASSWORD', label: '邮箱密码（IMAP）',
          scheme: 'Password',
          desc: '邮件协议握手时认证，与 PASSWORD 同一实现，仅策略 id 不同。',
          obtain: '在邮箱设置里开启 IMAP 并生成「授权码」（163/QQ 等用授权码代替登录密码）。',
          place: '邮箱账号填「用户名」、授权码填「密码」。',
          fields: [
            { k: 'username', label: '邮箱账号', ph: 'user@163.com' },
            { k: 'password', label: '密码 / 授权码', ph: 'IMAP 授权码', type: 'password' }
          ] },
        { id: 'cas', name: 'CAS', label: 'CAS 单点登录（v2 六步状态机）',
          scheme: 'ServiceTicket',
          desc: 'CAS 2.0 纯 HTTP 六步握手（登录页→动态字段→凭证→ticket→serviceValidate 校验→业务会话），由 v2 认证状态机驱动。',
          obtain: '向 CAS 管理员申请：CAS 登录地址、serviceValidate 校验地址、受保护业务地址；账号密码为 CAS 统一身份凭证。',
          place: '「演示模式」填 demo 即可零依赖体验；真实模式填 CAS 登录地址 / 校验地址 / 业务地址，账号密码填 CAS 凭证。',
          fields: [
            { k: 'casLoginUrl', label: 'CAS 登录地址', ph: 'https://cas.example.com/cas/login（演示填 demo）', wide: true },
            { k: 'casValidateUrl', label: 'serviceValidate 校验地址', ph: 'https://cas.example.com/cas/serviceValidate', wide: true },
            { k: 'serviceUrl', label: '受保护业务地址', ph: 'https://app.example.com/profile', wide: true },
            { k: 'username', label: '用户名', ph: 'CAS 账号' },
            { k: 'password', label: '密码', ph: 'CAS 密码', type: 'password' },
            { k: 'captchaField', label: '验证码字段名', ph: 'captcha（留空用默认）' },
            { k: 'captcha', label: '本次模拟验证码挑战', type: 'select',
                options: [['false', '否（自动完成六步）'], ['true', '是（挂起待补答）']] }
          ] },
        { id: 'none', name: 'NONE', label: '无认证（匿名）',
          scheme: 'None',
          desc: '不附带任何凭证，直接访问（公开站点/匿名接口）。',
          obtain: '无需凭证。',
          place: '无需填写凭证，保持默认即可。',
          fields: [] }
    ];

    function strategyById(id) {
        for (var i = 0; i < AUTH_STRATEGIES.length; i++) {
            if (AUTH_STRATEGIES[i].id === id) return AUTH_STRATEGIES[i];
        }
        return AUTH_STRATEGIES[0];
    }

    var FIELDS = {
        // WEB 通用字段（所有策略都要）；认证相关字段由所选策略的 fields 动态提供
        WEB: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'ip', label: '主机 / 域名（支持多段）', ph: '127.0.0.1, 192.168.1.1-192.168.1.20', wide: true },
            { k: 'port', label: '端口（支持范围）', ph: '80 或 22,80,8000-8100,1-60000', wide: true },
            { k: 'homeUrl', label: '首页 URL', ph: 'https://example.com', wide: true }
        ],
        DATABASE: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'dbType', label: '数据库类型', type: 'select',
                options: [['mysql', 'MySQL'], ['mariadb', 'MariaDB'], ['postgresql', 'PostgreSQL'],
                    ['oracle', 'Oracle'], ['sqlserver', 'SQL Server'], ['mongodb', 'MongoDB']] },
            { k: 'host', label: '主机（支持多段）', ph: '127.0.0.1, 10.0.0.1-10.0.0.20', wide: true },
            { k: 'port', label: '端口（支持范围）', ph: '3306 或 3306,5432,8000-8100', wide: true },
            { k: 'database', label: '库名', ph: 'test' },
            { k: 'version', label: '驱动版本', ph: '8.x（可留空）' },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' }
        ],
        SSH: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: '主机（支持多段）', ph: '127.0.0.1, 192.168.1.1-192.168.1.20', wide: true },
            { k: 'port', label: '端口（支持范围）', ph: '22 或 22,2222,8000-8100', wide: true },
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' }
        ],
        MAIL: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'host', label: 'IMAP 主机（支持多段）', ph: 'imap.163.com, 127.0.0.1', wide: true },
            { k: 'port', label: '端口（支持范围）', ph: '993 或 993,995,8000-8100', wide: true },
            { k: 'username', label: '邮箱账号', ph: 'user@163.com' },
            { k: 'password', label: '密码 / 授权码', ph: '留空表示不修改', type: 'password' },
            { k: 'note', label: '备注', ph: '' }
        ]
    };

    // 命令能力：标签 / 参数（第一项用中间主输入框 execEditor，其余用 execParams）
    var CAP_LABELS = {
        query: 'SQL 查询', listTables: '列出数据表', describe: '查看表结构',
        exec: '执行命令', download: '下载文件',
        fetchPage: '抓取页面', listApi: '列出接口', inspectParams: '分析参数',
        listMessages: '列出邮件', readMessage: '读取邮件'
    };
    var CAP_PARAMS = {
        query: [{ k: 'sql', ph: 'SELECT * FROM table LIMIT 20', def: 'SELECT DATABASE() AS db, VERSION() AS version;' }],
        listTables: [],
        describe: [{ k: 'table', ph: '表名', def: '' }],
        exec: [{ k: 'command', ph: 'pwd', def: 'pwd' }],
        download: [{ k: 'path', ph: '/etc/hosts', def: '/etc/hosts' }],
        fetchPage: [{ k: 'url', ph: 'https://example.com', def: '' }],
        listApi: [],
        inspectParams: [],
        listMessages: [{ k: 'folder', ph: 'INBOX', def: 'INBOX' }, { k: 'limit', ph: '5', def: '5' }],
        readMessage: [{ k: 'id', ph: '邮件 ID', def: '1' }]
    };
    var TYPE_CAPS = {
        WEB: ['fetchPage', 'listApi', 'inspectParams'],
        DATABASE: ['query', 'listTables', 'describe'],
        SSH: ['exec', 'download'],
        MAIL: ['listMessages', 'readMessage']
    };

    // 右侧命令参考（与 OmniCode 工作台一致）
    var DB_COMMANDS = [
        { label: '查询版本', cmd: 'SELECT DATABASE() AS db, VERSION() AS version;' },
        { label: '显示所有表', cmd: 'SHOW TABLES;' },
        { label: '查看表结构', cmd: 'DESC your_table;' },
        { label: '统计行数', cmd: 'SELECT COUNT(*) FROM your_table;' },
        { label: '查询前 20 条', cmd: 'SELECT * FROM your_table LIMIT 20;' },
        { label: '列出数据库', cmd: 'SHOW DATABASES;' }
    ];
    var SSH_COMMANDS = [
        { label: '当前路径', cmd: 'pwd' },
        { label: '列出文件', cmd: 'ls -lah' },
        { label: '磁盘占用', cmd: 'df -h' },
        { label: '内存使用', cmd: 'free -m' },
        { label: '系统负载', cmd: 'top -bn1 | head -20' },
        { label: '监听端口', cmd: 'ss -tlnp || netstat -tlnp' }
    ];

    function $(id) { return root.querySelector("#" + id) || document.getElementById(id); }
    function esc(v) {
        if (v === null || v === undefined) return '';
        return String(v).replace(/[&<>"']/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m];
        });
    }
    function catDef(cat) {
        for (var i = 0; i < CATALOG.length; i++) if (CATALOG[i].cat === cat) return CATALOG[i];
        return CATALOG[0];
    }
    function systemForItem(cat, item) {
        var def = catDef(cat);
        var want = '';
        if (item && item.system) want = String(item.system);
        if (!want && cat === 'DATABASE' && item.dbType) want = String(item.dbType).toLowerCase();
        if (!want && cat === 'WEB' && /github/i.test(item.homeUrl || item.ip || '')) want = 'github';
        // 精确匹配目录型号（内置 / 自定义均可回显）
        if (want) {
            for (var si = 0; si < def.scenes.length; si++) {
                for (var yi = 0; yi < def.scenes[si].systems.length; yi++) {
                    var s = def.scenes[si].systems[yi];
                    if (s.key === want) return { scene: def.scenes[si], system: s };
                }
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
                    '<div class="cn-saved-main">' +
                    '<div class="cn-saved-title">' + esc(c.name) +
                    '<span class="cn-chip">' + esc(c.type) + '</span></div>' +
                    '<div class="cn-saved-target">' + esc(meta) + '</div></div>' +
                    '<button class="cn-saved-edit" data-edit="' + idx + '" title="弹窗查看并修改详细信息">修改</button>' +
                    '</div>';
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
                selectConnector(savedAll[parseInt(node.getAttribute('data-load'), 10)]);
            });
        });
        Array.prototype.forEach.call($('cnGroupList').querySelectorAll('[data-edit]'), function (btn) {
            btn.addEventListener('click', function (ev) {
                ev.stopPropagation();
                openEditModal(savedAll[parseInt(btn.getAttribute('data-edit'), 10)]);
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

    // ============ 中：选中连接器 → 命令执行区 ============
    function selectConnector(item) {
        if (!item) return;
        selectedId = item.id || '';
        currentItem = item;
        $('execPlaceholder').hidden = true;
        $('execWrap').hidden = false;
        $('execName').textContent = item.name || '连接';
        $('execType').textContent = item.type || 'WEB';
        $('execMeta').textContent = [item.host || item.ip || '-', item.port ? ':' + item.port : ''].join('');
        $('execResult').hidden = true;
        renderSavedGroups();

        // 选中即自动建立会话；已连且归属同一连接器则复用，切换连接器则重建
        if (sessionId && sessionOwnerKey === itemKey(item)) {
            setStatus('会话已建立 · ' + (sessionId || ''), true);
            $('execCloseBtn').hidden = false;
        } else {
            setStatus('正在自动建立会话连接…', false);
            renderCapOptions(TYPE_CAPS[item.type] || [], null);
            ensureSession(false);
        }
    }

    function itemKey(item) {
        if (!item) return '';
        return item.id || (item.type + ':' + (item.name || '') + ':' + (item.host || item.ip || ''));
    }

    function setStatus(text, connected) {
        var el = $('execStatus');
        el.textContent = text;
        el.className = 'cn-exec-status' + (connected ? ' connected' : '');
    }

    // 用已保存记录构造连接目标；密码不回显，匿名/引用型可直接连，其余引导到弹窗补凭证
    function itemTarget(item) {
        var common = { id: item.id || '', name: item.name || '', system: item.system || '' };
        if (item.type === 'WEB') {
            return Object.assign(common, { ip: item.ip || item.host, port: item.port,
                homeUrl: item.homeUrl, loginUrl: item.loginUrl, username: item.username });
        }
        if (item.type === 'DATABASE') {
            return Object.assign(common, { host: item.host, port: item.port, dbType: item.dbType,
                database: item.database, username: item.username, version: item.version });
        }
        if (item.type === 'SSH') {
            return Object.assign(common, { host: item.host, port: item.port, username: item.username });
        }
        return Object.assign(common, { host: item.host, port: item.port, username: item.username, id: item.id });
    }

    // 自动建立会话：选中连接器 / 点击执行时调用；force=true 表示手动重连
    async function ensureSession(force) {
        if (!currentItem) {
            setStatus('未选中连接器 · 无法建立会话', false);
            return false;
        }
        var key = itemKey(currentItem);
        if (!force && sessionId && sessionOwnerKey === key) return true;

        $('execConnectBtn').disabled = true;
        setStatus('正在自动建立会话连接…', false);
        try {
            await closeSession(true);
            var data = await request('/connect', { type: currentItem.type, target: itemTarget(currentItem) });
            renderSession(data, key);
            return true;
        } catch (e) {
            sessionId = null;
            sessionOwnerKey = '';
            $('execCloseBtn').hidden = true;
            var msg = errorText(e);
            setStatus('连接失败：' + msg, false);
            showExecResult('无法建立会话连接：' + msg + failureHint(msg), false, '连接失败 · 未建立会话');
            return false;
        } finally { $('execConnectBtn').disabled = false; }
    }

    function errorText(e) {
        var m = (e && e.message) ? e.message : String(e || '未知错误');
        var code = (e && e.code) ? e.code : '';
        return code ? (code + ' · ' + m) : m;
    }

    // 根据后端错误给出对应修复建议
    function failureHint(msg) {
        var t = msg || '';
        if (/凭证|密码|password|auth|认证|token|key|登录|登录态/i.test(t)) {
            return '\n\n处理建议：\n1. 已保存连接器不回显密码 / Token，请在「修改」弹窗中重新填写并保存。\n' +
                '2. 确认用户名 / 密码 / Token 正确且未过期。\n3. 保存后点「执行」会自动重连，无需手动点连接。';
        }
        if (/不可达|超时|timeout|refused|主机|host|端口|port|网络|network|连接/i.test(t)) {
            return '\n\n处理建议：\n1. 目标主机 / 端口不可达或被防火墙拦截。\n' +
                '2. 在「修改」弹窗中核对主机与端口。\n3. 可先在 MUCP 端口探测中确认服务可达。';
        }
        return '\n\n处理建议：在「修改」弹窗中核对完整配置后点「执行」自动重连；也可先在 MUCP 端口探测中确认服务。';
    }

    async function connectCurrent() {
        await ensureSession(true);
    }

    function renderSession(view, ownerKey) {
        sessionId = view.sessionId || null;
        sessionOwnerKey = ownerKey || (currentItem ? itemKey(currentItem) : '');
        $('execCloseBtn').hidden = false;
        setStatus('会话已建立 · ' + (sessionId || '') + '　连接器：' + (view.connector || '') +
            '　端点：' + (view.endpoint || ''), true);
        var verified = view.verify && view.verify.capability;
        var caps = (view.capabilities && view.capabilities.length)
            ? view.capabilities.slice() : (TYPE_CAPS[currentItem ? currentItem.type : 'WEB'] || []);
        renderCapOptions(caps, verified);
    }

    function renderCapOptions(caps, verified) {
        var sel = $('execCap');
        var list = caps && caps.length ? caps : (TYPE_CAPS[currentItem ? currentItem.type : 'WEB'] || []);
        sel.innerHTML = list.map(function (cap) {
            return '<option value="' + esc(cap) + '">' + esc(CAP_LABELS[cap] || cap) +
                (cap === verified ? '（已验证）' : '') + '</option>';
        }).join('');
        onCapChange();
    }

    function onCapChange() {
        var cap = $('execCap').value;
        var params = CAP_PARAMS[cap] || [];
        var main = params.length ? params[0] : null;
        var editor = $('execEditor');
        editor.hidden = !main;
        if (main) {
            editor.placeholder = main.ph || '输入参数…';
            if (!editor.value || editor.dataset.cap !== cap) { editor.value = main.def || ''; editor.dataset.cap = cap; }
        }
        $('execParams').innerHTML = params.slice(1).map(function (p) {
            return '<input data-cap-param="' + esc(p.k) + '" value="' + esc(p.def) +
                '" placeholder="' + esc(p.ph || p.k) + '" title="' + esc(p.k) + '">';
        }).join('');
    }

    async function runCommand() {
        if (!currentItem) {
            showExecResult('请先在左侧选择一个连接器，再执行命令。', false, '执行失败');
            return;
        }
        // 无会话 / 会话归属已变 → 自动获取信息并建立连接，不再要求手动点「连接」
        if (!sessionId || sessionOwnerKey !== itemKey(currentItem)) {
            var ok = await ensureSession(false);
            if (!ok) return;   // 失败原因已在 ensureSession 显示，不空跑命令
        }
        var cap = $('execCap').value;
        var params = {};
        var defs = CAP_PARAMS[cap] || [];
        if (defs.length) params[defs[0].k] = $('execEditor').value.trim();
        Array.prototype.forEach.call($('execParams').querySelectorAll('[data-cap-param]'), function (input) {
            params[input.getAttribute('data-cap-param')] = input.value.trim();
        });
        $('execRunBtn').disabled = true;
        try {
            var data = await request('/invoke', { sessionId: sessionId, capability: cap, params: params });
            showExecResult(data, true, (CAP_LABELS[cap] || cap) + ' · 执行结果');
        } catch (e) { showExecResult(e.message, false, '执行失败'); }
        finally { $('execRunBtn').disabled = false; }
    }

    function showExecResult(data, ok, title) {
        $('execResult').hidden = false;
        $('execResultTitle').textContent = title || '结果';
        var body = $('execResultBody');
        var rows = null;
        if (data && typeof data === 'object') {
            rows = data.rows || (data.data && data.data.rows) || (data.result && data.result.rows) || null;
        }
        if (ok && Array.isArray(rows)) {
            var cols = rows.length ? Object.keys(rows[0]) : [];
            body.innerHTML = cols.length
                ? '<table class="cn-res-table"><thead><tr>' + cols.map(function (c) {
                    return '<th>' + esc(c) + '</th>';
                }).join('') + '</tr></thead><tbody>' + rows.map(function (r) {
                    return '<tr>' + cols.map(function (c) {
                        var v = r[c];
                        return '<td>' + esc(v && typeof v === 'object' ? JSON.stringify(v) : v) + '</td>';
                    }).join('') + '</tr>';
                }).join('') + '</tbody></table>'
                : '<pre>查询成功，返回 0 行</pre>';
        } else {
            body.innerHTML = '<pre' + (ok ? '' : ' class="err"') + '>' +
                esc(typeof data === 'string' ? data : JSON.stringify(data, null, 2)) + '</pre>';
        }
    }

    async function closeSession(silent) {
        var id = sessionId;
        sessionId = null;
        sessionOwnerKey = '';
        $('execCloseBtn').hidden = true;
        if (!id) return;
        try { await request('/close', { sessionId: id }); }
        catch (e) { if (!silent) showExecResult(e.message, false, '关闭会话失败'); }
    }

    // ============ 右：命令参考 ============
    function renderCommandRefs() {
        $('dbCmdList').innerHTML = DB_COMMANDS.map(function (c, i) {
            return '<button class="cn-ref-item" data-ref-kind="db" data-ref-i="' + i + '">' +
                '<b>' + esc(c.label) + '</b><code>' + esc(c.cmd) + '</code></button>';
        }).join('');
        $('sshCmdList').innerHTML = SSH_COMMANDS.map(function (c, i) {
            return '<button class="cn-ref-item" data-ref-kind="ssh" data-ref-i="' + i + '">' +
                '<b>' + esc(c.label) + '</b><code>' + esc(c.cmd) + '</code></button>';
        }).join('');
    }

    function useReference(kind, index) {
        var cmd = kind === 'db' ? DB_COMMANDS[index] : SSH_COMMANDS[index];
        if (!cmd) return;
        var cap = kind === 'db' ? 'query' : 'exec';
        var sel = $('execCap');
        // 若当前能力列表没有对应能力，补一个
        var found = false;
        Array.prototype.forEach.call(sel.options, function (o) { if (o.value === cap) found = true; });
        if (!found) {
            var opt = document.createElement('option');
            opt.value = cap; opt.textContent = CAP_LABELS[cap] || cap;
            sel.appendChild(opt);
        }
        sel.value = cap;
        onCapChange();
        var editor = $('execEditor');
        editor.hidden = false;
        editor.value = cmd.cmd;
        editor.dataset.cap = cap;
        editor.focus();
        if (!sessionId) setStatus('命令已填入 · 点「执行」将自动建立会话并运行', false);
    }

    // ============ 弹窗：新增/修改 → 目录树选类型 + 详细信息 ============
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

    function renderCrumb(ctx) {
        $('modalCrumb').innerHTML = [ctx.cat, ctx.scene.name, ctx.system.name].map(function (part, i) {
            return '<span class="cn-crumb-item' + (i === 2 ? ' current' : '') + '">' + esc(part) + '</span>';
        }).join('<span class="cn-crumb-sep">›</span>');
    }

    function defaults(cat, k) {
        if (k === 'port') {
            if (cat === 'WEB') return '80';
            if (cat === 'DATABASE') return '3306';
            if (cat === 'SSH') return '22';
            if (cat === 'MAIL') return '993';
        }
        if (k === 'authStrategy') return 'form-cookie';
        if (k === 'keyName' || k === 'headerName') return 'Authorization';
        if (k === 'keyPrefix') return 'Bearer ';
        if (k === 'tokenField') return 'token';
        if (k === 'usernameField') return 'username';
        if (k === 'passwordField') return 'password';
        if (k === 'authMode') return 'none';
        // CAS 策略默认：无验证码挑战、标准字段名
        if (k === 'captcha') return 'false';
        if (k === 'captchaField') return 'captcha';
        // 新增时不留空用户名：给一个常见的默认账号，用户可随手改
        if (k === 'username') return 'admin';
        return '';
    }

    // WEB 全部系统型号（内置 5 种 + 自定义），用于「授权策略」下拉切换
    function webSystems() {
        var c = catDef('WEB');
        var out = [];
        for (var i = 0; i < c.scenes.length; i++) {
            for (var j = 0; j < c.scenes[i].systems.length; j++) {
                out.push({ key: c.scenes[i].systems[j].key, name: c.scenes[i].systems[j].name,
                    scene: c.scenes[i], system: c.scenes[i].systems[j] });
            }
        }
        return out;
    }

    // 生成单个字段的 HTML（select / input 通用）
    function fieldHtml(f, v) {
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
    }

    // 8 种 MUCP 认证策略总览（7 内置 + CAS）：一次列全每种策略的凭证方案与配置项
    function strategyMatrixHtml() {
        var rows = AUTH_STRATEGIES.map(function (s) {
            var cfg = s.fields.length
                ? s.fields.map(function (f) { return f.label; }).join('、')
                : '无（匿名直连）';
            return '<tr>' +
                '<td class="cn-mx-id">' + esc(s.id) + '</td>' +
                '<td>' + esc(s.label) + '</td>' +
                '<td class="cn-mx-scheme">' + esc(s.scheme) + '</td>' +
                '<td>' + esc(cfg) + '</td></tr>';
        }).join('');
        return '<details class="cn-strategy-matrix" open>' +
            '<summary>MUCP 内置 7 种 + CAS 单点登录 · 共 8 种认证策略总览（点击折叠）</summary>' +
            '<table><thead><tr><th>策略 id</th><th>含义</th><th>凭证方案</th><th>需配置项</th></tr></thead>' +
            '<tbody>' + rows + '</tbody></table></details>';
    }

    // WEB 认证区：下拉 + 凭证指引 + 当前策略的配置项（切换策略时局部刷新此区）
    function renderWebAuth(strategyId, values) {
        var s = strategyById(strategyId);
        var box = $('cnWebAuthArea');
        if (!box) return;
        var picked = AUTH_STRATEGIES.map(function (x) {
            return '<option value="' + esc(x.id) + '"' + (x.id === s.id ? ' selected' : '') + '>' +
                esc(x.name) + ' · ' + esc(x.label) + '</option>';
        }).join('');
        var authFields = s.fields.map(function (f) {
            var v = values && values[f.k] !== undefined ? values[f.k] : defaults('WEB', f.k);
            // 用户名不留空：catalog 预置的空串也用默认值补上（密码/key 等敏感字段不做默认填充）
            if (f.k === 'username' && (v === undefined || v === '')) v = defaults('WEB', 'username');
            return fieldHtml(f, v);
        }).join('');
        box.innerHTML =
            '<div class="cn-field wide"><label>授权策略（MUCP 内置 7 种 + CAS · 可切换）</label>' +
                '<select data-field="authStrategy">' + picked + '</select></div>' +
            '<div class="cn-cred-guide">' +
                '<div class="cn-cred-title">凭证指引 · ' + esc(s.name) + '（' + esc(s.label) + '）</div>' +
                '<div class="cn-cred-desc">' + esc(s.desc) + '</div>' +
                '<div class="cn-cred-row"><span class="cn-cred-k">如何获取</span>' +
                    '<span class="cn-cred-v">' + esc(s.obtain) + '</span></div>' +
                '<div class="cn-cred-row"><span class="cn-cred-k">放到哪里</span>' +
                    '<span class="cn-cred-v">' + esc(s.place) + '</span></div>' +
            '</div>' +
            (s.fields.length
                ? '<div class="cn-strategy-fields"><div class="cn-sub-title">Current 策略配置项 · ' +
                    esc(s.name) + '</div>' + authFields + '</div>'
                : '<div class="cn-cred-none">该策略无需凭证与配置项，保持默认即可。</div>');

        var sel = box.querySelector('[data-field="authStrategy"]');
        if (sel) {
            sel.addEventListener('change', function () {
                // 收集当前所有字段值，切换策略时保留通用字段与已填凭证
                var cur = {};
                Array.prototype.forEach.call($('modalFormGrid').querySelectorAll('[data-field]'), function (el) {
                    cur[el.getAttribute('data-field')] = el.value;
                });
                renderWebAuth(this.value, cur);
            });
        }
    }

    function renderForm(ctx, values) {
        var fields = FIELDS[ctx.cat] || [];
        var sys = ctx.system || {};
        $('modalFormTitle').textContent = (values && values.name) ? values.name : (sys.name || '连接配置');
        $('modalSystemTag').textContent = 'system=' + (sys.key || '-');
        $('modalConnectorTag').textContent = catDef(ctx.cat).connector;
        if (ctx.cat === 'WEB') {
            $('modalFormDesc').textContent = '认证走 MUCP 内置 7 种策略或 CAS 单点登录；下方先列全各策略配置项，再选策略并填写对应字段。' +
                '主机/端口支持逗号多段与 1-60000 范围（多段仅只读探测展开，连接与保存取第一段）；明文凭证只在进程内使用。';
            $('modalFormDesc').className = 'cn-card-desc';
        } else if (sys.custom) {
            $('modalFormDesc').textContent = '自定义型号「' + sys.key +
                '」：可按实际环境修改全部参数；主机/端口支持逗号多段与 1-60000 范围（多段仅只读探测展开，连接与保存取第一段）。';
            $('modalFormDesc').className = 'cn-card-desc custom-hint';
        } else {
            $('modalFormDesc').textContent = '系统型号「' + sys.key +
                '」，探测与建连走 MUCP ' + catDef(ctx.cat).connector +
                '；主机/端口支持逗号多段与 1-60000 范围（仅只读探测展开，连接与保存取第一段）；明文凭证只在进程内使用。';
            $('modalFormDesc').className = 'cn-card-desc';
        }
        modalCtx.locked = false;

        var html = '';
        if (ctx.cat === 'WEB') {
            html += strategyMatrixHtml();
            html += fields.map(function (f) {
                var v = values && values[f.k] !== undefined ? values[f.k] : defaults(ctx.cat, f.k);
                return fieldHtml(f, v);
            }).join('');
            html += '<div id="cnWebAuthArea" class="cn-web-auth-area"></div>';
        } else {
            html = fields.map(function (f) {
                var v = values && values[f.k] !== undefined ? values[f.k] : defaults(ctx.cat, f.k);
                return fieldHtml(f, v);
            }).join('');
        }
        $('modalFormGrid').innerHTML = html;

        if (ctx.cat === 'WEB') {
            var sid = (values && values.authStrategy) || defaults('WEB', 'authStrategy');
            renderWebAuth(sid, values);
        }
        $('modalResult').hidden = true;
        if ($('modalDetectView')) $('modalDetectView').hidden = true;
    }

    function selectModalSystem(cat, scene, sys, values) {
        modalCtx.cat = cat;
        modalCtx.scene = scene;
        modalCtx.system = sys;
        modalCtx.savedId = '';
        modalCtx.sceneKey = cat + '.' + catDef(cat).scenes.indexOf(scene);
        openCats[cat] = true;
        openScenes[modalCtx.sceneKey] = true;
        renderModalTree();
        renderCrumb(modalCtx);
        renderForm(modalCtx, values || (sys.values || {}));
    }

    function openModal(cat, prefill, editId) {
        modalCtx.savedId = '';
        var c = catDef(cat || 'WEB');
        var scene = c.scenes[0], sys = scene.systems[0], values = sys.values;
        if (prefill) {
            var found = systemForItem(c.cat, prefill);
            scene = found.scene;
            sys = found.system;
            values = Object.assign({}, sys.values || {}, prefill);
            if (c.cat === 'DATABASE' && prefill.dbType) values.dbType = prefill.dbType;
        }
        selectModalSystem(c.cat, scene, sys, values);
        if (editId) modalCtx.savedId = editId;

        var editing = !!editId;
        $('modalHeadTitle').textContent = editing ? '修改连接器 · 详细信息' : '新增连接器 · 详细信息';
        $('modalNotice').hidden = !prefill;
        if (prefill && !editing) {
            $('modalNotice').textContent = 'MUCP 探测预填：' + (prefill.host || prefill.ip || '') + ':' +
                (prefill.port || '') + '（系统型号 ' + (prefill.system || '-') +
                '），已按目录选中对应配置，可修改后保存。';
        } else if (editing) {
            $('modalNotice').textContent = '修改模式：保存将覆盖原记录；密码留空表示不修改。';
        }
        $('cnAddModal').hidden = false;
    }

    function openEditModal(item) {
        if (!item) return;
        openModal(item.type || 'WEB', item, item.id || '');
    }

    function closeModal() { $('cnAddModal').hidden = true; }

    function val(k, ctx) {
        var el = $('modalFormGrid').querySelector('[data-field="' + k + '"]');
        return el ? el.value.trim() : '';
    }
    function num(k) {
        var raw = val(k, modalCtx);
        if (!raw) return 0;
        if (window.MucpRange) {
            try {
                var ps = window.MucpRange.ports(raw);
                if (ps.length) return ps[0];
            } catch (e) { /* 回退到首个数字 */ }
        }
        var n = parseInt(raw, 10);
        return isNaN(n) ? 0 : n;
    }

    function firstHost(raw) {
        var value = String(raw || '').trim();
        if (!value) return '';
        if (window.MucpRange) {
            try {
                var hs = window.MucpRange.hosts(value);
                if (hs.length) return hs[0];
            } catch (e) { /* 回退到首个分段 */ }
        }
        return value.split(/[\s,，;；]+/)[0];
    }

    function hostExpr(ctx) { return val('ip', ctx) || val('host', ctx); }
    function portExpr(ctx) { return val('port', ctx) || defaults(ctx.cat, 'port'); }

    // ============ 请求体 ============
    // 收集弹窗表单里当前实际存在的所有字段（含动态策略字段）
    function collectFields() {
        var out = {};
        Array.prototype.forEach.call($('modalFormGrid').querySelectorAll('[data-field]'), function (el) {
            out[el.getAttribute('data-field')] = el.value.trim();
        });
        return out;
    }

    function target(ctx) {
        var host = firstHost(hostExpr(ctx));
        var name = val('name', ctx) || (ctx.cat + '_' + (host || 'local'));
        var common = { name: name, id: ctx.savedId, system: ctx.system ? ctx.system.key : 'generic-http' };
        if (ctx.cat === 'WEB') {
            var f = collectFields();
            var t = Object.assign(common, {
                ip: host, port: num('port'), homeUrl: f.homeUrl || '',
                authStrategy: f.authStrategy || 'form-cookie'
            });
            // 把当前策略涉及的字段全部带到后端（后端按 authStrategy 决定使用哪些）
            ['loginUrl', 'username', 'password', 'key', 'keyName', 'keyPrefix',
                'tokenField', 'usernameField', 'passwordField', 'headerName',
                'casLoginUrl', 'casValidateUrl', 'serviceUrl', 'captchaField'].forEach(function (k) {
                if (f[k] !== undefined && f[k] !== '') t[k] = f[k];
            });
            // 后端 webEndpoint 兼容旧字段名：headerName 同时作为 keyName
            if (f.headerName) t.keyName = f.headerName;
            return t;
        }
        if (ctx.cat === 'DATABASE') {
            return Object.assign(common, { host: host, port: num('port'), dbType: val('dbType', ctx),
                database: val('database', ctx), username: val('username', ctx), password: val('password', ctx),
                version: val('version', ctx) });
        }
        if (ctx.cat === 'SSH') {
            return Object.assign(common, { host: host, port: num('port'),
                username: val('username', ctx), password: val('password', ctx) });
        }
        return Object.assign(common, { host: host, port: num('port'),
            username: val('username', ctx), password: val('password', ctx), note: val('note', ctx) });
    }

    function saveForm(ctx) {
        var t = target(ctx);
        var form = { type: ctx.cat, id: t.id || '', name: t.name,
            host: t.ip || t.host || '', port: t.port,
            username: t.username || '', password: t.password || '',
            system: t.system || '' };
        if (ctx.cat === 'WEB') {
            form.homeUrl = t.homeUrl; form.loginUrl = t.loginUrl;
            form.key = t.key; form.keyName = t.keyName; form.keyPrefix = t.keyPrefix;
            form.tokenField = t.tokenField; form.serviceName = 'HTTP';
            form.authStrategy = t.authStrategy;
            form.usernameField = t.usernameField; form.passwordField = t.passwordField;
            form.headerName = t.headerName;
        } else if (ctx.cat === 'DATABASE') {
            form.dbType = t.dbType; form.database = t.database; form.version = t.version;
        } else if (ctx.cat === 'SSH') {
            form.osType = 'auto';
        } else {
            form.serviceName = 'MAIL'; form.protocol = 'imaps'; form.note = t.note;
        }
        return form;
    }

    function busy(on) {
        ['modalDetectBtn', 'modalTestBtn', 'modalSaveBtn'].forEach(function (id) {
            var el = $(id);
            if (el) el.disabled = on;
        });
    }
    function scrollResultIntoView(box) {
        try { box.scrollIntoView({ behavior: 'smooth', block: 'nearest' }); }
        catch (e) { box.scrollIntoView(false); }
        // 兼容部分 WebView：直接把右栏滚到底
        var right = box.closest ? box.closest('.cn-modal-right') : null;
        if (right) right.scrollTop = right.scrollHeight;
    }
    function showModalResult(text, ok, title) {
        $('modalDetectView').hidden = true;
        var box = $('modalResult');
        box.hidden = false;
        box.className = 'cn-result ' + (ok ? 'ok' : 'err');
        $('modalResultTitle').textContent = title || '结果';
        $('modalResultText').textContent = typeof text === 'string' ? text : JSON.stringify(text, null, 2);
        scrollResultIntoView(box);
    }

    // 连接测试结果：优先结构化展示「真实登录 + 真实接口验证」，再附 MUCP 会话/能力验证。
    function showTestResult(data) {
        $('modalDetectView').hidden = true;
        var box = $('modalResult');
        box.hidden = false;
        var verified = data && data.verified === true;
        var av = data && data.authVerify;
        var lines = [];
        if (av) {
            var ok = av.result === 'success' && av.verifyPassed !== false;
            lines.push('【真实登录验证】' + (ok ? '通过' : '未通过'));
            lines.push('  登录接口：' + (av.loginUrl || '-') +
                (av.loginUrlSource ? '（' + av.loginUrlSource + '）' : ''));
            if (av.loginUrlNote) lines.push('  地址说明：' + av.loginUrlNote);
            lines.push('  授权方式：' + (av.authMode || '-'));
            lines.push('  登录结果：' + (av.result || '-') + (av.businessChecked ? '（已校验业务 success）' : ''));
            lines.push('  凭证：Cookie ' + (av.cookies == null ? '-' : av.cookies) + ' 个 / Token ' + (av.hasToken ? '有' : '无'));
            lines.push('  真实接口：' + (av.verifyUrl || '未执行') +
                (av.verifyStatus ? ' · HTTP ' + av.verifyStatus : ''));
            lines.push('  接口验证：' + (av.verifyDetail || (av.verifyAttempted ? '未通过' : '未执行')));
            if (av.detail) lines.push('  说明：' + av.detail);
            if (av.missing && av.missing.length) {
                lines.push('  待补充：');
                av.missing.forEach(function (m) { lines.push('    - ' + m); });
            }
            lines.push('');
        }
        if (data && data.error) lines.push('错误：' + data.error);
        if (data && data.verify) {
            lines.push('【MUCP 能力验证】' + (data.verify.success ? '成功' : '失败') +
                ' · ' + (data.verify.capability || '-'));
            if (data.verify.error) lines.push('  ' + data.verify.error);
        }
        if (data && data.sessionId) lines.push('会话：' + data.sessionId);
        if (data && data.endpoint) lines.push('端点：' + data.endpoint);
        var finalOk = verified || (av && av.result === 'success' && av.verifyPassed !== false);
        box.className = 'cn-result ' + (finalOk ? 'ok' : 'err');
        $('modalResultTitle').textContent = finalOk ? '连接测试 · 通过' : '连接测试 · 未通过';
        $('modalResultText').textContent = lines.length ? lines.join('\n') : JSON.stringify(data, null, 2);
        scrollResultIntoView(box);
    }

    // CAS 单点登录结果：六步状态机 trace + SecurityContext 摘要（v2 认证主架构）
    function showCasResult(d) {
        $('modalDetectView').hidden = true;
        var box = $('modalResult');
        box.hidden = false;
        var ok = d.success === true;
        var lines = [];
        lines.push('【CAS 单点登录 · v2 认证状态机】' + (ok ? '通过' : '未通过'));
        lines.push('  模式：' + (d.mode === 'demo' ? '演示（内置假 CAS）' : (d.mode || '-')) +
            ' · 流程 ' + (d.flowId || 'cas') + ' · ' + (d.version || 'v2.0.0'));
        if (ok) {
            lines.push('  登录用户：' + (d.username || (d.data && d.data.user) || '-'));
            lines.push('  受保护页面：' + ((d.data && d.data.page) || '-'));
            lines.push('  业务会话：' + ((d.data && d.data.cookie) || '-'));
            lines.push('  认证方案：' + (d.authScheme || '-') +
                ' · contextRef ' + (d.contextRef || '-'));
            lines.push('  Token 引用：' + (d.tokenRef || '-'));
        } else if (d.challenge) {
            lines.push('  验证码挑战：' + d.challenge + ' · attemptId ' + (d.attemptId || '-'));
            lines.push('  说明：' + (d.hint || '需补答验证码后 resume'));
        } else {
            lines.push('  失败原因：' + (d.error || '-'));
        }
        if (d.trace && d.trace.length) {
            lines.push('');
            lines.push('  六步握手过程：');
            d.trace.forEach(function (s, i) {
                lines.push('    ' + (i + 1) + '. [' + (s.phase || '-') + '] ' + (s.detail || ''));
            });
        }
        if (d.elapsedMs != null) lines.push('  耗时：' + d.elapsedMs + ' ms');
        box.className = 'cn-result ' + (ok ? 'ok' : 'err');
        $('modalResultTitle').textContent = 'CAS 单点登录 · ' + (ok ? '通过' : '未通过');
        $('modalResultText').textContent = lines.join('\n');
        scrollResultIntoView(box);
    }

    // 智能探测结果：与 MUCP 探测信息保持一致并完整展示
    // 大类 → 小类 → 系统 三层分类 + 协议/授权类型/登录接口/探测器/端口/字段来源
    function showDetectView(d, ok) {
        $('modalResult').hidden = true;
        var box = $('modalDetectView');
        box.hidden = false;
        if (!ok) {
            box.className = 'cn-detect-view err';
            box.innerHTML = '<div class="cn-detect-hint">智能探测失败：' + esc(d) + '</div>';
            scrollResultIntoView(box);
            return;
        }
        var cat = d.category || {};
        var sys = d.system || {};
        var type = cat.type || '';
        var builtin = !!d.isWebDefault;

        // 三层分类链路
        var chain = [
            { label: '大类', value: (cat.name || type || '未识别'), sub: type },
            { label: '小类', value: d.scene || '-' },
            { label: '系统类型', value: (sys.name || sys.key || '-'), sub: sys.key }
        ].map(function (c, i) {
            return '<div class="cn-detect-step' + (i ? ' with-arrow' : '') + '">' +
                '<span class="cn-detect-label">' + esc(c.label) + '</span>' +
                '<span class="cn-detect-value">' + esc(c.value) + '</span>' +
                (c.sub ? '<span class="cn-detect-sub">' + esc(c.sub) + '</span>' : '') + '</div>';
        }).join('');

        var tags = '<span class="cn-detect-badge ' + (d.recognized ? 'ok' : 'warn') + '">' +
            (d.recognized ? '已识别' : '未识别') + '</span>' +
            '<span class="cn-detect-badge">探测器 ' + esc(d.probeId || '-') + '</span>' +
            '<span class="cn-detect-badge">置信度 ' + esc(d.confidence == null ? '-' : d.confidence) + '</span>';
        if (type === 'WEB') {
            tags += '<span class="cn-detect-badge ' + (builtin ? 'ok' : 'warn') + '">' +
                (builtin ? '命中默认 5 种' : '非内置型号') + '</span>';
        }

        // MUCP 探测明细：登录接口 / 授权类型 / 协议 / 端口 等，全部来自后端探测结果
        function kv(k, v) {
            return '<div class="cn-detect-kv"><span class="cn-detect-k">' + esc(k) +
                '</span><span class="cn-detect-v">' + esc(v === undefined || v === null || v === '' ? '-' : v) + '</span></div>';
        }
        var details = '<div class="cn-detect-details">' +
            kv('端点', d.endpoint) +
            kv('系统类型', (sys.key || '-') + (sys.name && sys.name !== sys.key ? '（' + sys.name + '）' : '')) +
            kv('协议', d.protocol) +
            kv('授权类型', d.authType) +
            kv('登录接口', d.loginUrl) +
            kv('默认端口', d.ports) +
            kv('探测器', d.probeId) +
            kv('字段来源', sourcesText(d.sources)) +
            '</div>';

        var evidence = d.evidence ? '<div class="cn-detect-evidence"><b>探测依据</b><pre>' +
            esc(d.evidence) + '</pre></div>' : '';
        var interactiveHtml = interactiveView(d.interactive);
        var zprobeHtml = zprobeView(d.zprobe);
        // 智能诊断优先：把散乱的分类/证据/流程折叠，只先给「结论 + 下一步」
        var diag = d.interactive && d.interactive.diagnosis ? diagView(d.interactive.diagnosis) : '';
        var verbose = '<div class="cn-detect-chain">' + chain + '</div>' +
            '<div class="cn-detect-tags">' + tags + '</div>' + details +
            '<div class="cn-detect-hint">' + esc(d.hint || '') + '</div>' +
            evidence + zprobeHtml + interactiveHtml;
        var lv = d.interactive && d.interactive.diagnosis ? d.interactive.diagnosis.level : '';
        box.className = 'cn-detect-view ' + (lv === 'error' ? 'err' : (d.recognized ? 'ok' : 'warn'));
        box.innerHTML =
            '<div class="cn-detect-head"><span>智能探测结果 · MUCP</span><span class="cn-detect-endpoint">' +
                esc(d.endpoint || '') + '</span></div>' +
            diag +
            (diag ? '<details class="cn-detect-more"><summary>详细探测过程与证据（分类 / 字段来源 / zprobe / 交互步骤）</summary>' +
                verbose + '</details>'
                : verbose);
        scrollResultIntoView(box);
    }

    // 智能诊断卡：一句话现状 + 下一步操作 + 首页/登录接口两个关键事实
    function diagView(dg) {
        if (!dg) return '';
        var level = dg.level || 'warn';
        var names = { ok: '已就绪', warn: '需要补充配置', error: '无法连接' };
        var html = '<div class="cn-diag lv-' + esc(level) + '">';
        html += '<div class="cn-diag-status"><span class="cn-diag-dot"></span>' +
            esc(names[level] || level) + '</div>';
        html += '<div class="cn-diag-headline">' + esc(dg.headline || '') + '</div>';
        if (dg.action) html += '<div class="cn-diag-action">' + esc(dg.action) + '</div>';
        var home = dg.home || {}, login = dg.login || {};
        function fact(k, v, cls) {
            return '<div class="cn-diag-fact"><span class="cn-diag-fk">' + esc(k) + '</span>' +
                '<span class="cn-diag-fv ' + (cls || '') + '">' + esc(v || '-') + '</span></div>';
        }
        var homeVal = home.finalUrl && home.redirected ? (home.url + ' → ' + home.finalUrl) : home.url;
        var homeCls = home.status && home.status >= 400 ? 'bad' : (home.status >= 200 && home.status < 400 ? 'good' : '');
        var loginVal = login.url ? (login.url + (login.strategy ? '（' + login.strategy + '）' : '')) : '';
        var loginCls = login.result === 'success' ? 'good' : (login.result === 'fail' ? 'bad' : '');
        html += '<div class="cn-diag-facts">' +
            fact('首页' + (home.auto ? '（自动推导 ip:port）' : ''), homeVal, homeCls) +
            fact('登录认证服务' + (login.source ? '（' + login.source + '）' : ''), loginVal, loginCls) +
            '</div>';
        var chain = dg.redirectChain || [];
        if (chain.length) {
            html += '<div class="cn-diag-headline" style="padding-top:0;color:var(--ui-muted)">' +
                '重定向：' + esc(chain.join(' → ')) + '</div>';
        }
        html += '</div>';
        return html;
    }

    // 统一底层探测过程：zprobe 五层管线（照形→照形→补照→尽力照→归明）逐步证据链
    function zprobeView(z) {
        if (!z) return '';
        var ok = z.success === true;
        var layerName = { L0: '守卫', L1: '照形', L2: '照性', L3: '补照', L4: '尽力照', L5: '归明' };
        var stName = { ok: '命中', fail: '未命中', warn: '存疑', info: '步骤' };
        var html = '<div class="cn-zp">';
        html += '<div class="cn-zp-head"><b>统一底层探测 · zprobe 五层管线</b>' +
            '<span class="cn-zp-state ' + (ok ? 'ok' : 'err') + '">' + (ok ? '完成' : '失败') + '</span></div>';
        if (ok) {
            html += '<div class="cn-zp-sum">' +
                '<span>服务 <b>' + esc(z.serviceType || '-') + '</b></span>' +
                '<span>认证 <b>' + esc(z.authMode || '-') + '</b></span>' +
                (z.authMechanism ? '<span>机制 ' + esc(z.authMechanism) + '</span>' : '') +
                '<span>授权策略 <b>' + esc(z.authStrategy || '-') + '</b></span>' +
                '<span>置信度 ' + esc(z.overallConfidence == null ? '-' : Math.round(z.overallConfidence * 100) + '%') + '</span>' +
                (z.bestEffort ? '<span class="cn-zp-best">尽力探测</span>' : '') +
                '</div>';
        } else if (z.error) {
            html += '<div class="cn-zp-err">' + esc(z.error) + '</div>';
        }
        // 完整结论：一句话总结服务类型 + 认证 + 可信度 + 缺失
        if (z.conclusion) {
            html += '<div class="cn-zp-conclusion"><b>结论</b> ' + esc(z.conclusion) + '</div>';
        }
        var trace = z.trace || [];
        if (trace.length) {
            // 折叠纯「未命中」探针记录，聚焦关键步骤（命中/重定向/认证/失败）
            var misses = trace.filter(function (s) { return /^未命中/.test(s.summary || ''); });
            var keySteps = trace.filter(function (s) { return !/^未命中/.test(s.summary || ''); });
            html += '<div class="cn-zp-steps">';
            keySteps.forEach(function (s, i) {
                var layer = s.layer || 'L?';
                html += '<div class="cn-zp-step ' + esc(s.status || 'info') + '">' +
                    '<span class="cn-zp-idx">' + (i + 1) + '</span>' +
                    '<span class="cn-zp-layer">' + esc(layerName[layer] || layer) + '</span>' +
                    '<span class="cn-zp-src">' + esc(s.source || '') + '</span>' +
                    '<span class="cn-zp-summary">' + esc(s.summary || '') + '</span>' +
                    (s.raw ? '<span class="cn-zp-raw">' + esc(s.raw) + '</span>' : '') +
                    '</div>';
            });
            if (misses.length) {
                html += '<div class="cn-zp-miss">另探测 ' + misses.length +
                    ' 个协议探针未命中：' + esc(misses.map(function (s) {
                        return (s.source || '').replace(/^probe:/, '');
                    }).join('、')) + '</div>';
            }
            html += '</div>';
        }
        if (z.elapsedMs != null) html += '<div class="cn-zp-foot">耗时 ' + z.elapsedMs + ' ms</div>';
        html += '</div>';
        return html;
    }

    // 交互式探测：过程步骤 + 可信度 + 结果来源（配置/探测/目录）+ 失败缺项
    function interactiveView(it) {
        if (!it) return '';
        var srcName = { config: '配置/填写', probe: '探测', catalog: '目录默认', derived: '推断',
            cross: '填写×探测互证' };
        var stName = { ok: '成功', fail: '失败', skip: '跳过', warn: '存疑' };
        var html = '<div class="cn-iv">';
        html += '<div class="cn-iv-head"><b>交互式探测</b>' +
            (it.enabled
                ? '<span class="cn-iv-conf">综合可信度 ' + esc(it.confidence == null ? '-' : it.confidence) + '%</span>'
                : '<span class="cn-iv-off">未开启</span>') + '</div>';
        if (!it.enabled) {
            html += '<div class="cn-iv-sum">' + esc(it.summary || '') + '</div></div>';
            return html;
        }
        if (it.summary) html += '<div class="cn-iv-sum">' + esc(it.summary) + '</div>';

        // 关键发现：值 + 来源 + 单项可信度
        var findings = it.findings || {};
        var fKeys = Object.keys(findings);
        if (fKeys.length) {
            html += '<div class="cn-iv-sub">关键发现（来源 / 可信度）</div><div class="cn-iv-findings">';
            fKeys.forEach(function (k) {
                var f = findings[k] || {};
                var src = srcName[f.source] || f.source || '-';
                html += '<div class="cn-iv-finding"><span class="cn-iv-fk">' + esc(labelOf(k)) + '</span>' +
                    '<span class="cn-iv-fv">' + esc(f.value === undefined || f.value === null || f.value === '' ? '-' : f.value) + '</span>' +
                    '<span class="cn-iv-fsrc src-' + esc(f.source || '') + '">' + esc(src) + '</span>' +
                    '<span class="cn-iv-fconf">' + esc(f.confidence == null ? '-' : f.confidence) + '%</span>' +
                    (f.evidence ? '<span class="cn-iv-fe">' + esc(f.evidence) + '</span>' : '') + '</div>';
            });
            html += '</div>';
        }

        // 探测过程步骤
        var steps = it.steps || [];
        if (steps.length) {
            html += '<div class="cn-iv-sub">探测过程</div><div class="cn-iv-steps">';
            steps.forEach(function (s, i) {
                var st = stName[s.status] || s.status || '-';
                html += '<div class="cn-iv-step st-' + esc(s.status || '') + '">' +
                    '<span class="cn-iv-idx">' + (i + 1) + '</span>' +
                    '<span class="cn-iv-sname">' + esc(s.name) + '</span>' +
                    '<span class="cn-iv-sst">' + esc(st) + '</span>' +
                    '<span class="cn-iv-ssrc">' + esc(srcName[s.source] || s.source || '-') + '</span>' +
                    (s.confidence ? '<span class="cn-iv-sconf">' + esc(s.confidence) + '%</span>' : '') +
                    '<span class="cn-iv-sdetail">' + esc(s.detail || '') + '</span>' +
                    (s.value ? '<span class="cn-iv-svalue">' + esc(s.value) + '</span>' : '') + '</div>';
            });
            html += '</div>';
        }

        // 登录尝试 + 真实接口验证结果
        var la = it.loginAttempt || {};
        if (la.attempted) {
            var verifyOk = la.verifyPassed === true;
            var verifyTag = la.verifyAttempted
                ? '<span class="cn-iv-verify ' + (verifyOk ? 'ok' : 'err') + '">真实接口验证 ' +
                    (verifyOk ? '通过' : '未通过') + (la.verifyStatus ? ' · HTTP ' + esc(la.verifyStatus) : '') + '</span>'
                : '<span class="cn-iv-verify off">真实接口验证 未执行</span>';
            html += '<div class="cn-iv-sub">登录 + 真实接口验证</div>' +
                '<div class="cn-iv-login ' + (la.result === 'success' ? 'ok' : 'err') + '">' +
                '<b>' + (la.result === 'success' ? '登录成功' : '登录失败/不可信') + '</b>' +
                verifyTag +
                '<span>接口 ' + esc(la.url || '-') +
                    (la.urlSource ? '（' + esc(la.urlSource) + '）' : '') + '</span>' +
                (la.urlNote ? '<span class="cn-iv-ldetail">' + esc(la.urlNote) + '</span>' : '') +
                '<span>方式 ' + esc(la.authMode || '-') + '</span>' +
                '<span>Cookie ' + esc(la.cookies == null ? '-' : la.cookies) + ' 个</span>' +
                '<span>Token ' + (la.hasToken ? '有' : '无') + '</span>' +
                (la.verifyUrl ? '<span class="cn-iv-ldetail">验证接口 ' + esc(la.verifyUrl) + '</span>' : '') +
                (la.verifyDetail ? '<span class="cn-iv-ldetail">' + esc(la.verifyDetail) + '</span>' : '') +
                '<span class="cn-iv-ldetail">' + esc(la.detail || '') + '</span></div>';
        }

        // 失败/缺项说明
        var missing = it.missing || [];
        if (missing.length) {
            html += '<div class="cn-iv-sub">缺失 / 待补充（' + missing.length + '）</div><ul class="cn-iv-missing">';
            missing.forEach(function (m) { html += '<li>' + esc(m) + '</li>'; });
            html += '</ul>';
        }
        html += '</div>';
        return html;
    }

    function labelOf(k) {
        var map = {
            homeUrl: '首页地址', homeUrlFinal: '最终首页', loginUrl: '登录接口',
            loginUrlProbed: '登录接口(探测值)', loginUrlFilled: '登录接口(填写值·未采用)',
            authStrategy: '授权方式',
            usernameField: '用户名字段', passwordField: '密码字段'
        };
        return map[k] || k;
    }

    function sourcesText(sources) {
        if (!sources || typeof sources !== 'object') return '';
        var keys = Object.keys(sources);
        if (!keys.length) return '';
        return keys.map(function (k) { return k + '=' + sources[k]; }).join('; ');
    }

    // 智能探测：带上完整填写字段与「是否交互」，后端据此真实探测首页/登录接口并尝试登录
    async function detectModal() {
        busy(true);
        try {
            var interactiveEl = $('modalInteractive');
            var interactive = interactiveEl ? !!interactiveEl.checked : true;
            var t = target(modalCtx); // 含 homeUrl/loginUrl/username/password/authStrategy 等已填字段
            var d = await request('/detect', {
                type: modalCtx.cat,
                interactive: interactive,
                target: Object.assign({}, t, {
                    host: firstHost(hostExpr(modalCtx)) || t.ip || '127.0.0.1',
                    port: num('port') || defaults(modalCtx.cat, 'port')
                })
            });
            showDetectView(d, true);
            // 命中 WEB 默认 5 种时，左侧树自动定位到对应内置型号（仅定位，不清空用户已填字段）
            if (d && d.isWebDefault && d.suggestSystem) {
                var found = findSystemByKey('WEB', d.suggestSystem);
                if (found) {
                    // 关键：selectModalSystem 会用型号默认值重渲染表单，必须把用户已填的
                    // 主机/端口/账号/凭证/策略合并回去，否则探测一次就把 28080 重置成 8080。
                    var current = collectFields();
                    var merged = Object.assign({}, found.system.values || {}, current);
                    selectModalSystem(found.cat, found.scene, found.system, merged);
                    $('modalDetectView').hidden = false; // selectModalSystem 会渲染表单，重新显示结果
                }
            }
            showDetectView(d, true); // 先渲染结果区
            // 探测信息回填表单：探测/互证出的首页/登录接口/授权方式/字段名覆盖默认值，
            // 用户已填的用户名/密码等凭证保持不变，做到「一次到位」直接可连接/保存。
            var applied = applyDetectToForm(d);
            if (applied && applied.length && $('modalDetectView')) {
                var tip = document.createElement('div');
                tip.className = 'cn-iv-apply';
                tip.textContent = '✓ 已回填表单（' + applied.join('、') + '）：凭证保持你填写的值，可直接连接测试或保存新增。';
                $('modalDetectView').appendChild(tip);
            }
        } catch (e) { showDetectView(e.message, false); }
        finally { busy(false); }
    }

    function findSystemByKey(cat, key) {
        var def = catDef(cat);
        for (var si = 0; si < def.scenes.length; si++) {
            for (var yi = 0; yi < def.scenes[si].systems.length; yi++) {
                var s = def.scenes[si].systems[yi];
                if (s.key === key) return { cat: cat, scene: def.scenes[si], system: s };
            }
        }
        return null;
    }

    // 把探测结果回填到表单：探测/互证出的值覆盖默认，让用户「一次到位」直接可用。
    // 原则：只覆盖「来自探测/互证」的字段；用户已填的用户名/密码等凭证绝不覆盖；
    // 探测来源为「配置/填写」的字段本来就是用户填的，无需回写。
    function applyDetectToForm(d) {
        if (!d || modalCtx.cat !== 'WEB') return [];
        var it = d.interactive || {};
        var f = it.findings || {};
        var cur = collectFields();
        var applied = [];
        function preferred(node) {
            if (!node || node.value === undefined || node.value === null || node.value === '') return null;
            return node;
        }
        // 先把所有要回填的值算好，统一写入 cur，最后一次性渲染，避免「回填后被重渲染清空」。
        // 只覆盖「来自探测/互证」的字段；用户已填的用户名/密码等凭证绝不覆盖。
        function probeValue(key) {
            var n = preferred(f[key]);
            return (n && (n.source === 'probe' || n.source === 'cross' || n.source === 'derived')) ? n.value : null;
        }
        // 首页：优先最终地址（跟随重定向后），否则探测到的首页
        var home = probeValue('homeUrlFinal') || probeValue('homeUrl');
        if (home && home !== cur.homeUrl) { cur.homeUrl = home; applied.push('首页地址'); }
        // 登录接口：取探测/互证来源的值
        var login = probeValue('loginUrl');
        if (login && login !== cur.loginUrl) { cur.loginUrl = login; applied.push('登录接口'); }
        // 字段名：探测来源
        ['usernameField', 'passwordField'].forEach(function (k) {
            var v = preferred(f[k]);
            if (v && v.source === 'probe' && v.value && v.value !== cur[k]) {
                cur[k] = v.value;
                applied.push(k === 'usernameField' ? '用户名字段名' : '密码字段名');
            }
        });
        // 授权方式：真实登录验证过的才回填（probe/cross 来源）
        var authNode = preferred(f.authStrategy);
        var sid = authNode && (authNode.source === 'probe' || authNode.source === 'cross')
            ? strategyIdOf(authNode.value) : '';
        var strategyChanged = sid && sid !== cur.authStrategy;
        if (strategyChanged) { cur.authStrategy = sid; applied.push('授权策略'); }

        // 通用字段（首页在 modalFormGrid 顶层）
        function setTopField(k, v) {
            var el = $('modalFormGrid').querySelector('[data-field="' + k + '"]');
            if (el) el.value = v;
        }
        if (home) setTopField('homeUrl', home);
        // 策略区：若策略变化则重渲染（带上全部回填值与凭证），否则只更新策略区内的回填字段
        if (strategyChanged) {
            renderWebAuth(sid, cur);
        } else {
            function setAuthField(k, v) {
                var el = $('cnWebAuthArea') && $('cnWebAuthArea').querySelector('[data-field="' + k + '"]');
                if (el) el.value = v;
            }
            if (login) setAuthField('loginUrl', login);
            ['usernameField', 'passwordField'].forEach(function (k) {
                if (cur[k]) setAuthField(k, cur[k]);
            });
        }
        modalCtx.detected = { findings: f, loginAttempt: it.loginAttempt || {}, applied: applied };
        return applied;
    }

    // 把探测出的授权方式值（如 form-cookie / token-header / basic）归一到策略 id
    function strategyIdOf(v) {
        if (!v) return '';
        var s = String(v).toLowerCase().replace(/[\s_]/g, '-');
        var map = {
            'form-cookie': 'form-cookie', 'cookie': 'form-cookie', 'form': 'form-cookie',
            'token-header': 'token-header', 'token': 'token-header', 'bearer': 'token-header',
            'basic': 'basic', 'api-key': 'api-key', 'apikey': 'api-key',
            'password': 'form-cookie', 'imap-password': 'form-cookie', 'none': 'none'
        };
        return map[s] || (strategyById(s) ? s : '');
    }

    // CAS 演示模式判定：登录地址填 demo，或三项 CAS 地址任一缺失 → 走内置假 CAS。
    function casIsDemo(f) {
        if (!f.casLoginUrl || f.casLoginUrl === 'demo') return true;
        if (!f.casValidateUrl || !f.serviceUrl) return true;
        return false;
    }

    // 连接测试凭证前置判断：需要凭证却没填时不发请求（避免接口报错），只友好提示"未使用凭证"。
    // 返回 null 表示凭证可用；返回对象说明缺什么。
    function missingCredentialForTest() {
        var cat = modalCtx.cat;
        if (cat === 'WEB') {
            var f = collectFields();
            var sid = f.authStrategy || defaults('WEB', 'authStrategy');
            var s = strategyById(sid);
            if (s.id === 'none') return null; // 匿名策略无需凭证，允许直接测试
            if (s.id === 'cas') {
                // 演示模式（casLoginUrl=demo 或地址不全）无需凭证即可走六步状态机
                if (casIsDemo(f)) return null;
                var missCas = [];
                if (!f.username) missCas.push('CAS 用户名');
                if (!f.password) missCas.push('CAS 密码');
                return missCas.length ? { strategy: s.name + '（真实模式）', missing: missCas } : null;
            }
            var miss = [];
            if (s.id === 'api-key') {
                if (!f.key) miss.push('API Key');
            } else if (!f.password) {
                miss.push('密码');
            }
            return miss.length ? { strategy: s.name, missing: miss } : null;
        }
        var miss2 = [];
        if (!val('username', modalCtx)) miss2.push('用户名');
        if (!val('password', modalCtx)) miss2.push('密码');
        return miss2.length ? { strategy: catDef(cat).label, missing: miss2 } : null;
    }

    async function testModal() {
        busy(true);
        try {
            var gate = missingCredentialForTest();
            if (gate) {
                showModalResult(
                    '本次连接测试未使用凭证：当前策略 ' + gate.strategy + ' 需要「' +
                    gate.missing.join('、') + '」但未填写，因此未发起连接。' +
                    (modalCtx.cat === 'WEB' ? '若目标站点无需登录，请将授权策略切换为 NONE（无认证）后重试。' : ''),
                    true, '未使用凭证');
                return;
            }
            await closeSession(true);
            var body = { type: modalCtx.cat, target: target(modalCtx), interactive: true };
            // CAS 策略：把演示模式与验证码开关提到请求顶层（后端据此分流 demo / 真实六步握手）
            if (modalCtx.cat === 'WEB') {
                var cf = collectFields();
                if (cf.authStrategy === 'cas') {
                    body.demoMode = casIsDemo(cf);
                    body.captcha = cf.captcha === 'true';
                }
            }
            var data = await request('/test', body);
            if (data && data.flowId === 'cas') { showCasResult(data); return; }
            showTestResult(data);
            if (data && data.verified !== false && data.sessionId) {
                renderSession(data, 'modal:' + modalCtx.cat + ':' + (target(modalCtx).name || ''));
            }
        } catch (e) { showModalResult(e.message, false, '连接测试失败'); }
        finally { busy(false); }
    }

    async function saveModal() {
        busy(true);
        try {
            var data = await request('/save', saveForm(modalCtx));
            var updated = modalCtx.savedId;
            modalCtx.savedId = '';
            showModalResult(data, true, updated ? '已更新本地连接器' : '已保存到本地连接器');
            await loadSavedAll();
            var name = saveForm(modalCtx).name;
            for (var i = 0; i < savedAll.length; i++) {
                if (savedAll[i].name === name) { selectConnector(savedAll[i]); break; }
            }
            closeModal();
        } catch (e) { showModalResult(e.message, false, '保存失败'); }
        finally { busy(false); }
    }

    async function loadCatalog() {
        try {
            var data = await request('/types');
            var types = (data && data.types) || [];
            $('mucpStatus').textContent = 'MUCP ' + types.length + ' 类连接器就绪';
            $('mucpStatus').className = 'cn-badge ok';
        } catch (e) {
            $('mucpStatus').textContent = 'MUCP 目录不可用：' + e.message;
            $('mucpStatus').className = 'cn-badge err';
        }
    }

    // ============ 绑定 ============
    $('cnAddBtn').addEventListener('click', function () { openModal(currentItem ? currentItem.type : 'WEB'); });
    $('refreshBtn').addEventListener('click', function () { loadCatalog(); loadSavedAll(); });
    $('cnListSearch').addEventListener('input', function () { listFilter = this.value || ''; renderSavedGroups(); });
    $('editBtn').addEventListener('click', function () { openEditModal(currentItem); });
    $('execConnectBtn').addEventListener('click', connectCurrent);
    $('execCloseBtn').addEventListener('click', async function () {
        await closeSession(false);
        setStatus('会话已关闭 · 点「执行」将自动重新连接', false);
        renderCapOptions(TYPE_CAPS[currentItem ? currentItem.type : 'WEB'] || [], null);
    });
    $('execCap').addEventListener('change', onCapChange);
    $('execRunBtn').addEventListener('click', runCommand);
    $('execEditor').addEventListener('keydown', function (e) {
        if ((e.ctrlKey || e.metaKey) && e.key === 'Enter') { e.preventDefault(); runCommand(); }
    });
    $('execResultClose').addEventListener('click', function () { $('execResult').hidden = true; });

    $('dbCmdList').addEventListener('click', function (e) {
        var item = e.target.closest('[data-ref-i]');
        if (item) useReference('db', parseInt(item.getAttribute('data-ref-i'), 10));
    });
    $('sshCmdList').addEventListener('click', function (e) {
        var item = e.target.closest('[data-ref-i]');
        if (item) useReference('ssh', parseInt(item.getAttribute('data-ref-i'), 10));
    });

    $('modalClose').addEventListener('click', closeModal);
    $('modalCancelBtn').addEventListener('click', closeModal);
    $('modalDetectBtn').addEventListener('click', detectModal);
    $('modalTestBtn').addEventListener('click', testModal);
    $('modalSaveBtn').addEventListener('click', saveModal);

    // MUCP 端口探测 → 打开新增弹窗并预填
    window.addEventListener('message', function (ev) {
        var d = ev.data;
        if (!d || d.source !== 'mucp' || d.action !== 'add-connector' || !d.payload) return;
        try { openModal(d.payload.type, d.payload); }
        catch (e) { setStatus('预填连接器失败：' + e.message, false); }
    });

    // ============ 初始化 ============
    renderCommandRefs();
    renderCapOptions(TYPE_CAPS.WEB, null);
    loadCatalog();
    loadSavedAll();
    return { destroy: destroy };
}
