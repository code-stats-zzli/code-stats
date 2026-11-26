/* HTTP 与工具封装 */
(function (global) {
    'use strict';
    var DM = global.DM;

    var API = window.apiUrl('/diskmanager/api');

    DM.http = {
        api: API,
        getJson: function (path) {
            return fetch(API + path, { cache: 'no-store' }).then(function (r) { return r.json(); });
        },
        postJson: function (path, body) {
            return fetch(API + path, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify(body)
            }).then(function (r) { return r.json(); });
        },
        /** 批量下载：POST JSON 拿 zip blob，触发浏览器下载 */
        postDownload: function (path, body, fileName) {
            return fetch(API + path, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify(body)
            }).then(function (r) {
                if (!r.ok) return r.text().then(function (t) { throw new Error(t || 'HTTP ' + r.status); });
                return r.blob();
            }).then(function (blob) {
                var url = URL.createObjectURL(blob);
                var a = document.createElement('a');
                a.href = url;
                a.download = fileName || 'download.zip';
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
                setTimeout(function () { URL.revokeObjectURL(url); }, 5000);
            });
        }
    };

    DM.util = {
        $: function (id) { return document.getElementById(id); },
        qsa: function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); },
        esc: function (s) {
            if (s === null || s === undefined) return '';
            return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
        },
        size: function (bytes) {
            var b = Number(bytes) || 0;
            if (b < 1024) return b + ' B';
            if (b < 1024 * 1024) return (b / 1024).toFixed(1) + ' KB';
            if (b < 1024 * 1024 * 1024) return (b / 1024 / 1024).toFixed(1) + ' MB';
            return (b / 1024 / 1024 / 1024).toFixed(2) + ' GB';
        },
        time: function (ms) {
            if (!ms) return '-';
            var d = new Date(Number(ms));
            if (isNaN(d.getTime())) return '-';
            function p(n) { return n < 10 ? '0' + n : '' + n; }
            return d.getFullYear() + '-' + p(d.getMonth() + 1) + '-' + p(d.getDate()) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes());
        },
        toast: function (msg) { DM.bus.emit(DM.Events.TOAST, msg); }
    };
})(window);
