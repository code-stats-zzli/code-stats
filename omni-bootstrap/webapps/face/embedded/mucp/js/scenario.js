/* 场景测试：WEB / DATABASE / SSH / MAIL 四类连接配置 → 探测 → 建连 → 能力调用 */
(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };

    var FORMS = {
        WEB: {
            title: 'WEB 连接配置',
            fields: [
                ['system', '系统型号', 'text', 'generic-http'],
                ['ip', '主机 / 域名', 'text', '127.0.0.1'],
                ['port', '端口', 'number', '8080'],
                ['homeUrl', '首页 URL', 'text', 'http://127.0.0.1:8080'],
                ['loginUrl', '登录地址', 'text', ''],
                ['username', '用户名', 'text', ''],
                ['password', '密码 / Token', 'password', ''],
                ['keyName', 'Token Header', 'text', 'Authorization'],
                ['keyPrefix', 'Token 前缀', 'text', 'Bearer ']
            ]
        },
        DATABASE: {
            title: 'DATABASE 连接配置',
            fields: [
                ['dbType', '数据库类型', 'text', 'mysql'],
                ['host', '主机', 'text', '127.0.0.1'],
                ['port', '端口', 'number', '3306'],
                ['database', '库名', 'text', 'test'],
                ['username', '用户名', 'text', 'root'],
                ['password', '密码', 'password', ''],
                ['version', '驱动版本', 'text', '']
            ]
        },
        SSH: {
            title: 'SSH 连接配置',
            fields: [
                ['system', '系统型号', 'text', 'linux'],
                ['host', '主机', 'text', '127.0.0.1'],
                ['port', '端口', 'number', '22'],
                ['username', '用户名', 'text', 'root'],
                ['password', '密码', 'password', '']
            ]
        },
        MAIL: {
            title: 'MAIL 连接配置',
            fields: [
                ['system', '系统型号', 'text', 'mail-163'],
                ['host', 'IMAP 主机', 'text', 'imap.163.com'],
                ['port', '端口', 'number', '993'],
                ['username', '邮箱账号', 'text', ''],
                ['password', '密码 / 授权码', 'password', '']
            ]
        }
    };

    var CAP_DEFAULT = {
        query: 'SELECT 1', exec: 'echo mucp-ok', fetchPage: 'https://github.com',
        listTables: '', describeTable: 'users', explain: 'SELECT 1', download: '/etc/hosts',
        listMessages: 'INBOX', readMessage: '1'
    };

    var currentType = 'WEB';
    var sessionId = null;

    function renderForm() {
        var cfg = FORMS[currentType];
        $('scenarioFormTitle').textContent = cfg.title;
        $('scenarioForm').innerHTML = cfg.fields.map(function (f) {
            return '<label><span>' + f[1] + '</span><input data-k="' + f[0] + '" type="' + f[2] +
                '" value="' + f[3].replace(/"/g, '&quot;') + '" spellcheck="false"></label>';
        }).join('');
    }

    function target() {
        var result = {};
        Array.prototype.forEach.call($('scenarioForm').querySelectorAll('input'), function (input) {
            var key = input.getAttribute('data-k');
            result[key] = key === 'port' ? Number(input.value || 0) : input.value;
        });
        return result;
    }

    function badge(text, kind) {
        return '<span class="mp-badge ' + (kind || '') + '">' + text + '</span>';
    }

    function resetSession() {
        sessionId = null;
        $('scSession').hidden = true;
        $('scSessionId').textContent = '';
        $('scCapList').innerHTML = '';
    }

    function closeSession(silent) {
        if (!sessionId) { resetSession(); return Promise.resolve(); }
        var id = sessionId;
        resetSession();
        return MucpApi.post('/mucp/connector/api/close', { sessionId: id }).then(function () {
            if (!silent) $('scSummary').innerHTML = badge('会话已关闭', 'ok');
        });
    }

    Array.prototype.forEach.call($('scenarioTabs').children, function (btn) {
        btn.addEventListener('click', function () {
            currentType = btn.getAttribute('data-type');
            Array.prototype.forEach.call($('scenarioTabs').children, function (b) {
                b.classList.toggle('active', b === btn);
            });
            closeSession(true);
            renderForm();
            $('scZprobe').innerHTML = '';
            $('scProbeResp').textContent = '点「只读探测」查看系统、认证与依据。';
            $('scTestResp').textContent = '点「连接测试」查看会话授权摘要与验证结果。';
            $('scSummary').innerHTML = '';
        });
    });

    $('scProbeBtn').addEventListener('click', function () {
        $('scSummary').innerHTML = badge('探测中…', 'warn');
        MucpApi.post('/mucp/connector/api/probe', { type: currentType, target: target() }).then(function (res) {
            if (!res.success) {
                $('scSummary').innerHTML = badge('探测失败', 'err');
                $('scProbeResp').textContent = JSON.stringify(res, null, 2);
                return;
            }
            var d = res.data || {};
            $('scSummary').innerHTML = badge('端点 ' + (d.endpoint || '-'), 'ok') +
                badge('系统 ' + (d.verdictSystem || d.system || '-')) +
                badge('置信度 ' + (d.confidence == null ? '-' : d.confidence)) +
                (d.conclusion ? badge('zprobe 结论 ' + Math.round((d.zprobe && d.zprobe.overallConfidence || 0) * 100) + '%', 'ok') : '');
            // 统一底层探测：完整流程 + 结论
            if (window.MucpZprobeView) {
                $('scZprobe').innerHTML = window.MucpZprobeView(d.zprobe || null);
            }
            $('scProbeResp').textContent = JSON.stringify(res, null, 2);
        });
    });

    $('scTestBtn').addEventListener('click', function () {
        $('scSummary').innerHTML = badge('建连中…', 'warn');
        closeSession(true);
        MucpApi.post('/mucp/connector/api/test', { type: currentType, target: target() }).then(function (res) {
            if (!res.success) {
                $('scSummary').innerHTML = badge('连接失败', 'err');
                $('scTestResp').textContent = JSON.stringify(res, null, 2);
                return;
            }
            var d = res.data || {};
            sessionId = d.sessionId || null;
            $('scSummary').innerHTML = badge('会话 ' + (d.state || 'ACTIVE'), 'ok') +
                badge('连接器 ' + (d.connector || '-')) +
                badge('已验证 ' + (d.verified ? '是' : '否'), d.verified ? 'ok' : 'warn');
            $('scTestResp').textContent = JSON.stringify(res, null, 2);
            if (sessionId) {
                $('scSession').hidden = false;
                $('scSessionId').textContent = sessionId;
                renderCapabilities(d.capabilities || []);
            }
        });
    });

    $('scCloseBtn').addEventListener('click', function () { closeSession(false); });

    function renderCapabilities(caps) {
        $('scCapList').innerHTML = caps.map(function (cap) {
            return '<div class="mp-cap"><b>' + cap + '</b><br>' +
                '<input type="text" data-cap-param="' + cap + '" value="' + (CAP_DEFAULT[cap] || '') +
                '" placeholder="参数（query 用 SQL，exec 用命令）" spellcheck="false">' +
                '<button type="button" class="mp-btn" data-cap-invoke="' + cap + '">调用</button></div>';
        }).join('');
    }

    $('scCapList').addEventListener('click', function (ev) {
        var btn = ev.target.closest ? ev.target.closest('button[data-cap-invoke]') : null;
        if (!btn || !sessionId) return;
        var cap = btn.getAttribute('data-cap-invoke');
        var input = $('scCapList').querySelector('input[data-cap-param="' + cap + '"]');
        var params = {};
        if (cap === 'query' || cap === 'explain') params.sql = input ? input.value : 'SELECT 1';
        else if (cap === 'exec') params.command = input ? input.value : 'echo mucp-ok';
        else if (cap === 'fetchPage') params.url = input ? input.value : 'https://github.com';
        else if (cap === 'listMessages' || cap === 'readMessage') params.folder = input ? input.value : 'INBOX';
        else if (cap === 'download') params.path = input ? input.value : '/etc/hosts';
        else if (input && input.value) params.value = input.value;

        btn.disabled = true;
        MucpApi.post('/mucp/connector/api/invoke', {
            sessionId: sessionId, capability: cap, params: params
        }).then(function (res) {
            $('scTestResp').textContent = JSON.stringify(res, null, 2);
            $('scSummary').innerHTML = badge('调用 ' + cap + (res.success ? ' 成功' : ' 失败'), res.success ? 'ok' : 'err');
        }).then(function () { btn.disabled = false; }, function () { btn.disabled = false; });
    });

    renderForm();
})();
