// ==================== 全局 Context Path 工具 ====================
(function() {
    // 获取当前应用的 Context Path，例如 /codestats 或空字符串
    function getContextPath() {
        var path = window.location.pathname;
        var parts = path.split('/');
        if (parts.length > 1 && parts[1]) {
            return '/' + parts[1];
        }
        return '';
    }
    window.CONTEXT_PATH = getContextPath();

    // 便捷方法：拼接 API 路径
    window.apiUrl = function(path) {
        if (path.startsWith('/')) {
            return window.CONTEXT_PATH + path;
        }
        return window.CONTEXT_PATH + '/' + path;
    };

    // ==================== 认证会话（token / cookie） ====================
    var K = {
        token: 'omni.auth.token',
        user: 'omni.auth.user',
        mode: 'omni.auth.mode',
        tokenName: 'omni.auth.tokenName'
    };
    function ls(key, value) {
        if (value === undefined) {
            try { return localStorage.getItem(key); } catch (e) { return null; }
        }
        try { localStorage.setItem(key, value); } catch (e) { /* 隐私模式忽略 */ }
    }
    window.Auth = {
        tokenName: function() { return ls(K.tokenName) || 'omniToken'; },
        token: function() { return ls(K.token) || ''; },
        user: function() {
            try { return JSON.parse(ls(K.user) || 'null'); } catch (e) { return null; }
        },
        mode: function() { return ls(K.mode) || 'token'; },
        setSession: function(ticket) {
            if (!ticket) return;
            if (ticket.token) ls(K.token, ticket.token);
            if (ticket.tokenName) ls(K.tokenName, ticket.tokenName);
            if (ticket.mode) ls(K.mode, ticket.mode);
            if (ticket.user) ls(K.user, JSON.stringify(ticket.user));
        },
        clear: function() {
            [K.token, K.user, K.mode, K.tokenName].forEach(function(k) {
                try { localStorage.removeItem(k); } catch (e) { /* ignore */ }
            });
        },
        /** 带 token 的 API 请求：未登录时由调用方处理 401 */
        apiFetch: function(path, options) {
            options = options || {};
            var headers = {};
            var src = options.headers || {};
            Object.keys(src).forEach(function(k) { headers[k] = src[k]; });
            var token = window.Auth.token();
            var name = window.Auth.tokenName();
            if (token && !headers[name] && !headers['Authorization']) {
                if (window.Auth.mode() === 'cookie') headers[name] = token;
                else headers[name] = token;
            }
            var init = {};
            Object.keys(options).forEach(function(k) { if (k !== 'headers') init[k] = options[k]; });
            init.headers = headers;
            if (!init.credentials) init.credentials = 'same-origin';
            return fetch(window.apiUrl(path), init);
        },
        /** 探测当前登录态；未登录跳转登录页（用于需要强保护的页面） */
        require: function(redirectBack) {
            return window.Auth.apiFetch('/auth/api/current').then(function(r) { return r.json(); })
                .then(function(d) {
                    if (!d || !d.authenticated) {
                        var back = redirectBack || window.location.pathname + window.location.search;
                        window.location.href = window.apiUrl('/login/index.html') + '?redirect='
                            + encodeURIComponent(back);
                        return null;
                    }
                    if (d.user) ls(K.user, JSON.stringify(d.user));
                    return d;
                });
        }
    };

    console.log('Global JS loaded, CONTEXT_PATH =', window.CONTEXT_PATH);
})();
