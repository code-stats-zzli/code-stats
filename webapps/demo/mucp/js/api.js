/* MUCP 功能页 · 统一请求封装：所有接口走当前应用 context path */
(function (window) {
    'use strict';

    function parse(resp) {
        return resp.text().then(function (text) {
            try {
                return JSON.parse(text);
            } catch (e) {
                return { success: false, error: { message: text || '服务端返回空响应' } };
            }
        });
    }

    function request(path, options) {
        var init = Object.assign({}, options || {});
        if (!init.headers) init.headers = {};
        if (init.body && typeof init.body !== 'string') {
            init.headers['Content-Type'] = 'application/json';
            init.body = JSON.stringify(init.body);
        }
        if (!init.method) init.method = 'GET';
        return window.Auth.apiFetch(path, init).then(parse).catch(function (e) {
            return { success: false, error: { message: e && e.message ? e.message : '网络请求失败' } };
        });
    }

    function errorText(err) {
        if (!err) return '未知错误';
        if (typeof err === 'string') return err;
        if (err.type || err.code) return (err.type || err.code) + ' · ' + (err.message || '');
        return err.message || JSON.stringify(err);
    }

    window.MucpApi = {
        get: function (path) { return request(path, { method: 'GET' }); },
        post: function (path, body, options) {
            return request(path, Object.assign({ method: 'POST', body: body || {} }, options || {}));
        },
        errorText: errorText
    };
})(window);
