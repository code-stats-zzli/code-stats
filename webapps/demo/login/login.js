(function () {
    'use strict';
    var $ = function (id) { return document.getElementById(id); };
    var form = $('loginForm');
    var msg = $('loginMessage');
    var submit = $('loginSubmit');
    var hint = $('loginModeHint');

    function setMsg(text, ok) {
        msg.textContent = text || '';
        msg.className = 'login-message' + (text ? ' show' : '') + (ok ? ' ok' : '');
    }

    function safeRedirect(raw) {
        if (!raw) return window.apiUrl('/demo/index.html');
        try {
            var u = new URL(raw, window.location.origin);
            if (u.origin !== window.location.origin) return window.apiUrl('/demo/index.html');
            var p = u.pathname + u.search + u.hash;
            if (p.indexOf('//') === 0) return window.apiUrl('/demo/index.html');
            return p;
        } catch (e) {
            return window.apiUrl('/demo/index.html');
        }
    }

    // 读取认证模式（公开接口，未登录可访问）
    fetch(window.apiUrl('/auth/api/current'), { credentials: 'same-origin' })
        .then(function (r) { return r.json(); })
        .then(function (d) {
            if (d && d.enabled === false) {
                hint.textContent = '认证已在配置中关闭';
            } else {
                var mode = (d && d.mode === 'cookie') ? 'HttpOnly Cookie' : '请求头 Token';
                var name = (d && d.tokenName) || 'omniToken';
                hint.textContent = '凭证方式：' + mode + ' · ' + name;
            }
        })
        .catch(function () { hint.textContent = '凭证方式：请求头 Token · omniToken'; });

    // 若已登录，直接回跳
    fetch(window.apiUrl('/auth/api/current'), { credentials: 'same-origin' })
        .then(function (r) { return r.json(); })
        .then(function (d) {
            if (d && d.authenticated) {
                window.location.href = safeRedirect(new URLSearchParams(location.search).get('redirect'));
            }
        })
        .catch(function () { });

    form.addEventListener('submit', function (e) {
        e.preventDefault();
        setMsg('');
        var username = $('loginUsername').value.trim();
        var password = $('loginPassword').value;
        if (!username) { setMsg('请输入用户名'); return; }
        submit.disabled = true;
        submit.querySelector('span').textContent = '登录中…';

        fetch(window.apiUrl('/auth/api/login'), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify({ username: username, password: password })
        })
            .then(function (r) { return r.json().catch(function () { return {}; }).then(function (d) {
                return { status: r.status, data: d };
            }); })
            .then(function (out) {
                if (!out.data || !out.data.success) {
                    setMsg((out.data && out.data.error) || ('登录失败（HTTP ' + out.status + '）'));
                    return;
                }
                window.Auth.setSession(out.data);
                setMsg('登录成功，正在进入工作台…', true);
                window.location.href = safeRedirect(new URLSearchParams(location.search).get('redirect'));
            })
            .catch(function (err) { setMsg('登录请求失败：' + err.message); })
            .finally(function () {
                submit.disabled = false;
                submit.querySelector('span').textContent = '登录工作台';
            });
    });

    $('loginUsername').focus();
})();
