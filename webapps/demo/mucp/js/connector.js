/* 端口探测 · 连接器配置：四类（WEB / DATABASE / SSH / MAIL）完整配置表单，
 * 支持从探测结果新增、对已保存连接器修改、测试连接与保存。 */
(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var API = '/mucp/connector/api';

    var TYPES = [
        { type: 'WEB', name: 'WEB', desc: '网页 / 接口', connector: 'web-connector' },
        { type: 'DATABASE', name: 'DATABASE', desc: '数据库', connector: 'database-connector' },
        { type: 'SSH', name: 'SSH', desc: '远程终端', connector: 'ssh-connector' },
        { type: 'MAIL', name: 'MAIL', desc: '邮箱', connector: 'mail-connector' }
    ];

    // 四类完整字段：连接器类型之外，名称 / 主机 / 端口 / 用户名 / 密码及类型特有字段
    var FIELDS = {
        WEB: [
            { k: 'name', label: '连接器名称', ph: '留空自动生成' },
            { k: 'ip', label: '主机 / 域名', ph: '127.0.0.1' },
            { k: 'port', label: '端口', ph: '80 / 443 / 8080', type: 'number' },
            { k: 'homeUrl', label: '首页 URL', ph: 'http://127.0.0.1:8080', wide: true },
            { k: 'loginUrl', label: '登录地址', ph: '/login（可留空）' },
            { k: 'username', label: '用户名', ph: '' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' },
            { k: 'authMode', label: '认证方式', type: 'select',
                options: [['none', '匿名'], ['form', '表单登录'], ['token', 'Token / API Key']] },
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
            { k: 'username', label: '用户名', ph: 'root' },
            { k: 'password', label: '密码', ph: '留空表示不修改', type: 'password' },
            { k: 'version', label: '驱动版本', ph: '8.x（可留空）' }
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

    var DB_TYPES = {
        mysql: 3306, mariadb: 3306, postgresql: 5432, oracle: 1521,
        sqlserver: 1433, mongodb: 27017
    };

    var saved = [];
    var currentType = 'WEB';
    var editingId = '';

    function esc(value) {
        return String(value == null ? '' : value).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    function typeLabel(type) {
        for (var i = 0; i < TYPES.length; i++) if (TYPES[i].type === type) return TYPES[i].name;
        return type || 'CUSTOM';
    }

    // 由 MUCP 探测的系统型号推断连接器类型（mysql → DATABASE，而不是一律 web）
    function guessType(system, port, protocol) {
        var s = String(system || '').toLowerCase();
        var p = Number(port) || 0;
        if (/mysql|mariadb|tidb|postgres|oracle|sqlserver|mongo|redis|database/.test(s)) return 'DATABASE';
        if (/ssh|linux|unix|shell/.test(s)) return 'SSH';
        if (/mail|imap|smtp|pop3|163|qq.*mail/.test(s)) return 'MAIL';
        if (/http|web|nginx|apache|tomcat/.test(s) || /^https?$/.test(String(protocol || '').toLowerCase())) return 'WEB';
        if (p === 3306 || p === 5432 || p === 1521 || p === 1433 || p === 27017 || p === 6379) return 'DATABASE';
        if (p === 22 || p === 2222) return 'SSH';
        if (p === 25 || p === 110 || p === 143 || p === 465 || p === 587 || p === 993 || p === 995) return 'MAIL';
        return 'WEB';
    }

    function guessDbType(system, port) {
        var s = String(system || '').toLowerCase();
        if (/mariadb/.test(s)) return 'mariadb';
        if (/postgres/.test(s)) return 'postgresql';
        if (/oracle/.test(s)) return 'oracle';
        if (/sqlserver/.test(s)) return 'sqlserver';
        if (/mongo/.test(s)) return 'mongodb';
        var p = Number(port) || 0;
        if (p === 5432) return 'postgresql';
        if (p === 1521) return 'oracle';
        if (p === 1433) return 'sqlserver';
        if (p === 27017) return 'mongodb';
        return 'mysql';
    }

    /* ==================== 表单渲染 ==================== */

    function renderForm(values) {
        values = values || {};
        var html = '<label class="dv-field"><span>连接器类型</span><select data-field="type" id="psConnType">' +
            TYPES.map(function (t) {
                return '<option value="' + t.type + '"' + (t.type === currentType ? ' selected' : '') + '>' +
                    t.name + ' · ' + t.desc + '（' + t.connector + '）</option>';
            }).join('') + '</select></label>';

        FIELDS[currentType].forEach(function (f) {
            var v = values[f.k] == null ? '' : values[f.k];
            if (f.type === 'select') {
                html += '<label class="dv-field"><span>' + f.label + '</span><select data-field="' + f.k + '">' +
                    f.options.map(function (o) {
                        return '<option value="' + esc(o[0]) + '"' + (o[0] === v ? ' selected' : '') + '>' + esc(o[1]) + '</option>';
                    }).join('') + '</select></label>';
            } else {
                html += '<label class="dv-field"><span>' + f.label + '</span><input data-field="' + f.k +
                    '" type="' + (f.type || 'text') + '" value="' + esc(v) + '" placeholder="' + esc(f.ph || '') + '"></label>';
            }
        });
        html += '<div class="dv-hint">密码只用于本次连接，接口不回显明文；修改时留空表示保持原密码。</div>';
        $('psConnModalBody').innerHTML = html;
        var typeSel = $('psConnModalBody').querySelector('[data-field="type"]');
        if (typeSel) typeSel.addEventListener('change', function () {
            var keep = formValues();
            currentType = this.value;
            renderForm(keep);
        });
    }

    function formValues() {
        var out = {};
        Array.prototype.forEach.call($('psConnModalBody').querySelectorAll('[data-field]'), function (el) {
            out[el.getAttribute('data-field')] = el.value;
        });
        return out;
    }

    function openModal(title, type, values, id) {
        currentType = type || 'WEB';
        editingId = id || '';
        $('psConnModalTitle').textContent = title;
        renderForm(values);
        $('psConnModal').hidden = false;
    }

    function closeModal() { $('psConnModal').hidden = true; }

    /* ==================== 从探测结果 / 已保存项构造默认值 ==================== */

    function fromProbe(item) {
        var type = guessType(item.system, item.port, item.protocol);
        var values = { name: (item.system || 'service') + ' ' + item.host + ':' + item.port };
        if (type === 'WEB') {
            values.ip = item.host;
            values.port = item.port;
            values.homeUrl = 'http://' + item.host + ':' + item.port;
        } else {
            values.host = item.host;
            values.port = item.port;
        }
        if (type === 'DATABASE') values.dbType = guessDbType(item.system, item.port);
        return values;
    }

    function fromSaved(row) {
        var values = {
            name: row.name, host: row.host, ip: row.host, port: row.port,
            username: row.username, homeUrl: row.homeUrl || '', loginUrl: row.loginUrl || '',
            dbType: row.dbType || '', database: row.database || ''
        };
        return values;
    }

    /* ==================== 请求 ==================== */

    function post(path, body) {
        return MucpApi.post(API + path, body);
    }

    function buildBody() {
        var v = formValues();
        var type = v.type || currentType;
        var body = {
            type: type,
            id: editingId,
            name: v.name || (type + '_' + (v.host || v.ip || 'local')),
            host: v.host || v.ip || '',
            ip: v.ip || v.host || '',
            port: Number(v.port) || 0,
            username: v.username || '',
            password: v.password || ''
        };
        if (type === 'WEB') {
            body.homeUrl = v.homeUrl || '';
            body.loginUrl = v.loginUrl || '';
            body.key = v.key || '';
            body.keyName = v.keyName || '';
            body.keyPrefix = v.keyPrefix || '';
            body.tokenField = v.tokenField || '';
            body.serviceName = 'HTTP';
        } else if (type === 'DATABASE') {
            body.dbType = v.dbType || 'mysql';
            body.database = v.database || '';
            body.version = v.version || '';
        } else if (type === 'SSH') {
            body.osType = 'auto';
        } else {
            body.note = v.note || '';
            body.serviceName = 'MAIL';
            body.protocol = 'imaps';
        }
        return body;
    }

    function save() {
        var body = buildBody();
        $('psConnSave').disabled = true;
        post('/save', body).then(function (r) {
            $('psConnSave').disabled = false;
            if (!r || !r.success) {
                alert('保存失败：' + (r && r.error ? MucpApi.errorText(r.error) : '未知错误'));
                return;
            }
            closeModal();
            loadSaved();
        }).catch(function (e) {
            $('psConnSave').disabled = false;
            alert('保存失败：' + e.message);
        });
    }

    function test() {
        var body = buildBody();
        $('psConnTest').disabled = true;
        post('/test', { type: body.type, target: {
            id: body.id, host: body.host, ip: body.ip, port: body.port, name: body.name,
            homeUrl: body.homeUrl, loginUrl: body.loginUrl, username: body.username,
            password: body.password, dbType: body.dbType, database: body.database,
            version: body.version, osType: body.osType,
            key: body.key, keyName: body.keyName, keyPrefix: body.keyPrefix, tokenField: body.tokenField
        } }).then(function (r) {
            $('psConnTest').disabled = false;
            if (!r || !r.success) {
                alert('测试失败：' + (r && r.error ? MucpApi.errorText(r.error) : '未知错误'));
                return;
            }
            var d = r.data || {};
            alert((d.success === false ? '测试失败：' : '测试成功：') + (d.message || d.error || '连接可用'));
        }).catch(function (e) {
            $('psConnTest').disabled = false;
            alert('测试请求失败：' + e.message);
        });
    }

    /* ==================== 已保存列表 ==================== */

    function loadSaved() {
        $('psSavedBody').innerHTML = '<tr><td colspan="7" class="dv-muted">加载中…</td></tr>';
        MucpApi.get(API + '/saved').then(function (r) {
            if (!r || !r.success) throw new Error((r && r.error && r.error.message) || '加载失败');
            saved = r.data || [];
            renderSaved();
        }).catch(function (e) {
            $('psSavedBody').innerHTML = '<tr><td colspan="7" class="dv-muted">加载失败：' + esc(e.message) + '</td></tr>';
        });
    }

    function renderSaved() {
        var kw = ($('psSavedFilter').value || '').trim().toLowerCase();
        var list = saved.filter(function (c) {
            if (!kw) return true;
            return [c.type, c.name, c.host, c.port, c.username, c.dbType, c.database]
                .join(' ').toLowerCase().indexOf(kw) >= 0;
        });
        $('psSavedCount').textContent = '显示 ' + list.length + ' / ' + saved.length + ' 个连接器';
        $('psSavedBody').innerHTML = list.length ? list.map(function (c, i) {
            var idx = saved.indexOf(c);
            return '<tr>' +
                '<td><span class="dv-tag">' + esc(typeLabel(c.type)) + '</span></td>' +
                '<td>' + esc(c.name) + '</td>' +
                '<td>' + esc(c.host) + '</td>' +
                '<td><b>' + esc(c.port) + '</b></td>' +
                '<td class="dv-muted">' + esc(c.username || '-') + '</td>' +
                '<td class="dv-muted">' + (c.hasPassword ? '已设置' : '未设置') + '</td>' +
                '<td><button type="button" class="dv-mini" data-edit="' + idx + '">修改</button>' +
                '<button type="button" class="dv-mini" data-test="' + idx + '">测试</button></td>' +
                '</tr>';
        }).join('') : '<tr><td colspan="7" class="dv-empty">还没有已保存的连接器</td></tr>';
    }

    /* ==================== 事件 ==================== */

    $('psSavedBody').addEventListener('click', function (ev) {
        var btn = ev.target.closest ? ev.target.closest('[data-edit],[data-test]') : null;
        if (!btn || !$('psSavedBody').contains(btn)) return;
        var idx = Number(btn.getAttribute('data-edit') != null ? btn.getAttribute('data-edit') : btn.getAttribute('data-test'));
        var row = saved[idx];
        if (!row) return;
        var type = typeLabel(row.type).toUpperCase();
        if (['WEB', 'DATABASE', 'SSH', 'MAIL'].indexOf(type) < 0) type = 'WEB';
        if (btn.hasAttribute('data-edit')) {
            openModal('修改连接器 · ' + row.name, type, fromSaved(row), row.id);
        } else {
            openModal('测试连接器 · ' + row.name, type, fromSaved(row), row.id);
        }
    });
    $('psSavedRefresh').addEventListener('click', loadSaved);
    $('psSavedFilter').addEventListener('input', renderSaved);
    $('psNewConnBtn').addEventListener('click', function () {
        openModal('新建连接器', 'WEB', {}, '');
    });
    $('psConnCancel').addEventListener('click', closeModal);
    $('psConnSave').addEventListener('click', save);
    $('psConnTest').addEventListener('click', test);

    window.MucpConnector = {
        guessType: guessType,
        fromProbe: fromProbe,
        openForProbe: function (item) {
            var type = guessType(item.system, item.port, item.protocol);
            openModal('新增连接器 · ' + item.host + ':' + item.port, type, fromProbe(item), '');
        },
        reload: loadSaved
    };

    loadSaved();
})();
