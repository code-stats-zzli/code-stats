/* HTTP 与工具封装 */
(function (global) {
    'use strict';
    var OS = global.OS;

    var API = window.apiUrl('/officesuite/api');

    OS.http = {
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
        upload: function (path, file, fields) {
            var fd = new FormData();
            fd.append('file', file);
            Object.keys(fields || {}).forEach(function (k) {
                if (fields[k] !== undefined && fields[k] !== null) fd.append(k, fields[k]);
            });
            return fetch(API + path, { method: 'POST', body: fd }).then(function (r) { return r.json(); });
        }
    };

    OS.util = {
        $: function (id) { return document.getElementById(id); },
        qsa: function (sel) { return Array.prototype.slice.call(document.querySelectorAll(sel)); },
        esc: function (s) {
            if (s === null || s === undefined) return '';
            return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
        },
        ext: function (name) {
            var i = (name || '').lastIndexOf('.');
            return i > 0 ? name.substring(i + 1).toLowerCase() : '';
        },
        baseName: function (name) {
            var i = (name || '').lastIndexOf('.');
            return i > 0 ? name.substring(0, i) : (name || 'document');
        }
    };
})(window);
