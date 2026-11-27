/* HTTP 与通用工具 */
(function (global) {
    'use strict';
    var CY = global.CY;
    var API = window.apiUrl('/crypto/api');

    CY.http = {
        api: API,
        getJson: function (path) {
            return fetch(API + path, { cache: 'no-store' }).then(function (r) { return r.json(); });
        },
        postJson: function (path, body) {
            return fetch(API + path, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify(body || {})
            }).then(function (r) { return r.json(); });
        }
    };

    CY.util = {
        $: function (id) { return document.getElementById(id); },
        qsa: function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); },
        val: function (id) { var el = CY.util.$(id); return el ? el.value.trim() : ''; },
        raw: function (id) { var el = CY.util.$(id); return el ? el.value : ''; },
        set: function (id, text) { var el = CY.util.$(id); if (el) el.textContent = text == null ? '' : String(text); },
        esc: function (s) {
            if (s === null || s === undefined) return '';
            return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
        },
        toast: function (msg) { CY.bus.emit(CY.Events.TOAST, msg); },
        status: function (msg) { CY.bus.emit(CY.Events.STATUS, msg); },
        setStatus: function (msg) { CY.util.set('cyStatus', msg || '就绪'); },
        copy: function (text) {
            if (navigator.clipboard && navigator.clipboard.writeText) {
                navigator.clipboard.writeText(text || '').then(function () {
                    CY.util.toast('已复制');
                }).catch(function () { CY.util.fallbackCopy(text); });
            } else {
                CY.util.fallbackCopy(text);
            }
        },
        fallbackCopy: function (text) {
            var ta = document.createElement('textarea');
            ta.value = text || '';
            ta.style.position = 'fixed';
            ta.style.opacity = '0';
            document.body.appendChild(ta);
            ta.select();
            try { document.execCommand('copy'); CY.util.toast('已复制'); }
            catch (e) { CY.util.toast('复制失败，请手动选择'); }
            document.body.removeChild(ta);
        }
    };
})(window);
