/* HTTP 与通用工具 */
(function (global) {
    'use strict';
    var WP = global.WP;
    var API = window.apiUrl('/webpreview/api');

    WP.http = {
        api: API,
        getJson: function (path) { return fetch(API + path, { cache: 'no-store' }).then(function (r) { return r.json(); }); },
        postJson: function (path, body) {
            return fetch(API + path, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify(body || {})
            }).then(function (r) { return r.json(); });
        },
        gwUrl: function (target, profileId) {
            var u = btoa(unescape(encodeURIComponent(target))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
            return window.apiUrl('/webpreview/api/gw') + '?u=' + encodeURIComponent(u) + '&p=' + encodeURIComponent(profileId || '');
        }
    };

    WP.util = {
        $: function (id) { return document.getElementById(id); },
        qsa: function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); },
        val: function (id) { var el = WP.util.$(id); return el ? el.value.trim() : ''; },
        checked: function (id) { var el = WP.util.$(id); return !!(el && el.checked); },
        esc: function (s) {
            if (s === null || s === undefined) return '';
            return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
        },
        toast: function (msg) { WP.bus.emit(WP.Events.TOAST, msg); }
    };
})(window);
