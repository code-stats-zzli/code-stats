/* ============================================================
 * RepoArch · js/core/http.js
 * 轻量 HTTP 封装：基于 fetch，自动拼 contextPath、解析 JSON、统一错误。
 * ============================================================ */
(function (RA) {
    'use strict';
    function url(path) {
        var ctx = window.CONTEXT_PATH || '';
        return ctx + (path.charAt(0) === '/' ? path : '/' + path);
    }

    async function request(path, options) {
        var res = await fetch(url(path), options);
        var text = await res.text();
        var data;
        try { data = JSON.parse(text); }
        catch (e) { throw new Error('响应不是合法 JSON：' + text.substring(0, 120)); }
        if (!res.ok) throw new Error((data && data.error) || ('HTTP ' + res.status));
        if (data && data.success === false) throw new Error(data.error || '请求失败');
        return data;
    }

    RA.http = {
        getJson: function (path) { return request(path, { method: 'GET' }); },
        postJson: function (path, obj) {
            return request(path, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=utf-8' },
                body: JSON.stringify(obj || {})
            });
        }
    };

    RA.util = {
        escapeHtml: function (s) {
            return String(s == null ? '' : s)
                .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
                .replace(/"/g, '&quot;').replace(/'/g, '&#39;');
        },
        toast: function (msg) {
            var el = document.getElementById('raToast');
            if (!el) return;
            el.textContent = msg;
            el.classList.add('is-show');
            clearTimeout(el._t);
            el._t = setTimeout(function () { el.classList.remove('is-show'); }, 2200);
        },
        setStatus: function (text, state) {
            var el = document.getElementById('raStatus');
            if (!el) return;
            el.className = 'ra-status' + (state ? ' is-' + state : '');
            el.querySelector('span').textContent = text;
        },
        download: function (filename, content, mime) {
            var blob = new Blob([content], { type: (mime || 'text/plain') + ';charset=utf-8' });
            var a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = filename;
            document.body.appendChild(a);
            a.click();
            document.body.removeChild(a);
            setTimeout(function () { URL.revokeObjectURL(a.href); }, 1000);
        }
    };
})(window.RA);
