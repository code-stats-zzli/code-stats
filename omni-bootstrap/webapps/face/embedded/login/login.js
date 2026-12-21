(function () {
    'use strict';
    var $ = function (id) { return document.getElementById(id); };
    var form = $('loginForm');
    var msg = $('loginMessage');
    var submit = $('loginSubmit');
    var hint = $('loginModeHint');
    var passwordField = $('loginPasswordField');
    var passwordInput = $('loginPassword');
    var usernameInput = $('loginUsername');
    var devHint = $('loginDevHint');
    var state = { runtimeMode: 'dev' };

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

    function applyConfig(d) {
        if (!d) return;
        state.runtimeMode = d.runtimeMode === 'deploy' ? 'deploy' : 'dev';
        var isDev = state.runtimeMode === 'dev';
        var mode = d.mode === 'cookie' ? 'HttpOnly Cookie' : '请求头 Token';
        var name = d.tokenName || 'omniToken';
        hint.textContent = (d.enabled === false ? '认证已关闭 · ' : '')
            + (isDev ? '开发模式' : '部署模式') + ' · ' + mode + ' · ' + name;

        usernameInput.value = usernameInput.value || 'admin';
        usernameInput.readOnly = isDev;
        passwordField.style.display = isDev ? 'none' : '';
        passwordInput.required = !isDev;
        if (isDev) passwordInput.value = '';
        devHint.textContent = isDev
            ? '开发模式：admin 为开发者角色，无需密码即可登录。'
            : '部署模式：请使用管理员账号密码登录。';
    }

    // 公开接口：读取运行模式 / 凭证方式；已登录则直接回跳
    fetch(window.apiUrl('/auth/api/current'), { credentials: 'same-origin' })
        .then(function (r) { return r.json(); })
        .then(function (d) {
            applyConfig(d);
            if (d && d.authenticated) {
                window.location.href = safeRedirect(new URLSearchParams(location.search).get('redirect'));
            }
        })
        .catch(function () { applyConfig({ runtimeMode: 'dev', mode: 'token', tokenName: 'omniToken' }); });

    form.addEventListener('submit', function (e) {
        e.preventDefault();
        setMsg('');
        var username = usernameInput.value.trim() || 'admin';
        var password = passwordInput.value;
        submit.disabled = true;
        submit.querySelector('span').textContent = '登录中…';

        fetch(window.apiUrl('/auth/api/login'), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify({ username: username, password: password })
        })
            .then(function (r) {
                return r.json().catch(function () { return {}; }).then(function (d) {
                    return { status: r.status, data: d };
                });
            })
            .then(function (out) {
                if (!out.data || !out.data.success) {
                    setMsg((out.data && out.data.error) || ('登录失败（HTTP ' + out.status + '）'));
                    return;
                }
                applyConfig(out.data);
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

    usernameInput.focus();
})();
