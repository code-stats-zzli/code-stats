/* HTTP 与通用工具 */
(function (global) {
    'use strict';
    var TR = global.TR;
    var API = window.apiUrl('/transfer/api');

    TR.http = {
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

    TR.util = {
        $: function (id) { return document.getElementById(id); },
        qsa: function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); },
        val: function (id) { var el = TR.util.$(id); return el ? el.value.trim() : ''; },
        raw: function (id) { var el = TR.util.$(id); return el ? el.value : ''; },
        num: function (id, def) {
            var v = parseInt(TR.util.val(id), 10);
            return isNaN(v) ? (def || 0) : v;
        },
        checked: function (id) { var el = TR.util.$(id); return !!(el && el.checked); },
        esc: function (s) {
            if (s === null || s === undefined) return '';
            return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
        },
        size: function (bytes) {
            var b = Number(bytes) || 0;
            if (b < 1024) return b + ' B';
            if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
            if (b < 1073741824) return (b / 1048576).toFixed(1) + ' MB';
            return (b / 1073741824).toFixed(2) + ' GB';
        },
        time: function (ms) {
            if (!ms) return '-';
            var d = new Date(Number(ms));
            if (isNaN(d.getTime())) return '-';
            function p(n) { return n < 10 ? '0' + n : '' + n; }
            return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate())
                + ' ' + p(d.getHours()) + ':' + p(d.getMinutes()) + ':' + p(d.getSeconds());
        },
        toast: function (msg) { TR.bus.emit(TR.Events.TOAST, msg); }
    };
})(window);
