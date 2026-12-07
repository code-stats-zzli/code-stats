/* 在线试跑：直接请求 /mucp/api/* ，支持一条完整链路 */
(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };
    var out = $('runResp');

    function show(title, data) {
        return '===== ' + title + ' =====\n' + JSON.stringify(data, null, 2) + '\n\n';
    }

    $('runBtn').addEventListener('click', function () {
        var path = $('runUrl').value.trim();
        if (!path) { out.textContent = '请填写请求地址。'; return; }
        if (!/^\//.test(path)) path = '/' + path;
        var raw = $('runBody').value.trim();
        var method = raw ? 'POST' : 'GET';
        var body = null;
        if (raw) {
            try { body = JSON.parse(raw); }
            catch (e) { out.textContent = 'JSON 解析失败：' + e.message; return; }
        }
        out.textContent = method + ' ' + path + ' 请求中…';
        var p = method === 'POST' ? MucpApi.post(path, body) : MucpApi.get(path);
        p.then(function (res) {
            out.textContent = show(method + ' ' + path, res);
        });
    });

    $('runChainBtn').addEventListener('click', function () {
        var lines = '';
        var url = 'github.com:443';
        function append(title, res) {
            lines += show(title, res);
            out.textContent = lines + '链路执行中…';
            return res;
        }
        out.textContent = '链路开始：probe → connect → invoke → close\n';
        MucpApi.post('/mucp/api/probe', { url: url, props: { system: 'github' } })
            .then(function (r) { return append('① probe', r); })
            .then(function () {
                return MucpApi.post('/mucp/api/connect', { url: url, props: { system: 'github' } })
                    .then(function (r) { return append('② connect', r); });
            })
            .then(function (conn) {
                var sid = conn && conn.data && conn.data.sessionId;
                if (!sid) { lines += '连接未返回 sessionId，跳过 invoke / close。\n'; out.textContent = lines; return null; }
                return MucpApi.post('/mucp/api/invoke', {
                    sessionId: sid, capability: 'fetchPage', params: { url: 'https://github.com' }
                }).then(function (r) { return append('③ invoke', r); })
                    .then(function (r) {
                        return MucpApi.post('/mucp/api/close', { sessionId: sid })
                            .then(function (c) { return append('④ close', c); });
                    });
            })
            .then(function () { out.textContent = lines + '链路结束。'; });
    });
})();
