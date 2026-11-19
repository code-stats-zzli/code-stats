/* ============================================================
 * omniCode · core/http.js
 * 统一 HTTP 封装：解析 apiUrl 前缀，GET/POST JSON，统一错误。
 * ============================================================ */
(function (OC) {
    'use strict';

    function apiUrl(path) {
        return typeof window.apiUrl === 'function' ? window.apiUrl(path) : path;
    }

    function parse(r) {
        return r.json().catch(function () { return { success: false, error: '响应不是合法 JSON' }; });
    }

    var Http = {
        get: function (path) {
            return fetch(apiUrl(path)).then(parse).catch(function (e) {
                return { success: false, error: e.message || '网络错误' };
            });
        },
        post: function (path, body) {
            return fetch(apiUrl(path), {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(body || {})
            }).then(parse).catch(function (e) {
                return { success: false, error: e.message || '网络错误' };
            });
        },
        full: apiUrl
    };

    OC.http = Http;
})(window.OC);
