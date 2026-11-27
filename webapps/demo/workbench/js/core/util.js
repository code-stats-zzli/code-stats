/* ============================================================
 * OmniCode · core/util.js
 * 纯工具函数：DOM 选择、转义、时间、ID、Toast、Markdown 渲染。
 * ============================================================ */
(function (OC) {
    'use strict';

    var U = {};

    U.$ = function (id) { return document.getElementById(id); };
    U.qs = function (sel, root) { return (root || document).querySelector(sel); };
    U.qsa = function (sel, root) { return Array.prototype.slice.call((root || document).querySelectorAll(sel)); };

    U.escapeHtml = function (s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    };

    U.uid = function (prefix) {
        return (prefix || 's') + '-' + Date.now() + '-' + Math.floor(Math.random() * 900 + 100);
    };

    U.fmtTime = function (ts) {
        if (!ts) return '';
        var d = new Date(ts), now = new Date();
        var hm = ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
        if (d.toDateString() === now.toDateString()) return '今天 ' + hm;
        return (d.getMonth() + 1) + '/' + d.getDate() + ' ' + hm;
    };

    U.toast = function (msg) { OC.bus.emit(OC.Events.TOAST, { msg: msg }); };

    U.setStatus = function (text, ok) { OC.bus.emit(OC.Events.STATUS, { text: text, ok: ok }); };

    /** 轻量 Markdown：代码块 / 行内代码 / 粗体（先转义再替换，防注入）
     *  代码块保留语言标记 data-lang，供「运行」按钮识别 bash / sql 等。 */
    U.renderMarkdown = function (text) {
        var html = U.escapeHtml(text);
        html = html.replace(/```([A-Za-z0-9_+\-#]*)[ \t]*\r?\n?([\s\S]*?)```/g, function (m, lang, code) {
            var l = (lang || '').toLowerCase();
            return '<pre data-lang="' + l + '"><code>' + code.replace(/^\n/, '') + '</code></pre>';
        });
        html = html.replace(/`([^`\n]+)`/g, '<code>$1</code>');
        html = html.replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>');
        html = html.replace(/\n/g, '<br>');
        return html;
    };

    /** 从表单读取为对象 */
    U.formData = function (form) {
        var obj = {};
        U.qsa('input,select,textarea', form).forEach(function (el) {
            if (el.name) obj[el.name] = el.value;
        });
        return obj;
    };

    /** 将对象填入表单 */
    U.fillForm = function (form, obj) {
        U.qsa('input,select,textarea', form).forEach(function (el) {
            if (el.name && obj && obj[el.name] !== undefined && obj[el.name] !== null) {
                el.value = obj[el.name];
            }
        });
    };

    /* ==================== 下载链接识别与渲染 ==================== */

    /** 复制文本到剪贴板（clipboard API + 兜底） */
    U.copyText = function (text, toast) {
        var value = String(text == null ? '' : text);
        if (!value) return;
        function done() { if (toast !== false) U.toast('已复制到剪贴板'); }
        function fallback() {
            try {
                var ta = document.createElement('textarea');
                ta.value = value;
                ta.style.position = 'fixed';
                ta.style.opacity = '0';
                document.body.appendChild(ta);
                ta.select();
                document.execCommand('copy');
                document.body.removeChild(ta);
                done();
            } catch (e) { if (toast !== false) U.toast('复制失败，请手动选择'); }
        }
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(value).then(done).catch(fallback);
        } else {
            fallback();
        }
    };

    /** 拼接完整绝对下载 URL：location.origin + context path + 相对路径 */
    U.absoluteUrl = function (path) {
        if (!path) return '';
        if (/^https?:\/\//i.test(path)) return path;
        var rel = window.apiUrl ? window.apiUrl(path) : path;
        return window.location.origin + (rel.charAt(0) === '/' ? rel : '/' + rel);
    };

    /**
     * 从工具输出里提取下载信息。
     * 支持：tool_result 的 output 本身是 JSON 字符串（doc_export / doc_convert / download 等返回的
     * {downloadUrl, fileName, size, storedName, filePath, ...}），或嵌套在 output 里的 URL。
     * @param output 工具输出文本
     * @returns {null | {url, name, size, raw}}
     */
    U.extractDownload = function (output) {
        if (!output) return null;
        var s = String(output);
        var first = s.indexOf('{');
        var obj = null;
        if (first >= 0) {
            var jsonStr = s.substring(first);
            // 去掉可能的前缀噪声（如 "文档导出成功："），尝试解析最外层 JSON
            try {
                var m = jsonStr.match(/\{[\s\S]*\}/);
                if (m) obj = JSON.parse(m[0]);
            } catch (e) { obj = null; }
        }
        if (!obj || typeof obj !== 'object') return null;
        var url = obj.downloadUrl || obj.url || obj.filePath || obj.download_url || null;
        if (!url) return null;
        var base = (obj.fileName || obj.filename || obj.storedName || '').replace(/^["']|["']$/g, '');
        var size = obj.size;
        return { url: url, name: base, size: size, raw: obj };
    };

    /** 渲染「下载卡片」HTML：全路径 + 复制链接 + 内置下载按钮（不跳出对话） */
    U.buildDownloadCard = function (d) {
        var abs = U.absoluteUrl(d.url);
        var name = d.name || decodeURIComponent(String(d.url).split('name=').pop() || '') || '下载文件';
        var sizeTxt = '';
        if (d.size != null && d.size !== '') {
            var n = Number(d.size);
            sizeTxt = n ? ' · ' + (n >= 1048576 ? (n / 1048576).toFixed(2) + ' MB' : n >= 1024 ? (n / 1024).toFixed(1) + ' KB' : n + ' B') : '';
        }
        var uidCard = 'dl-' + Date.now() + '-' + Math.floor(Math.random() * 900 + 100);
        return '<div class="oc-download-card oc-dl-' + uidCard + '">' +
            '<div class="oc-dl-head">📥 <span class="oc-dl-name">' + U.escapeHtml(name) + '</span>' +
            '<span class="oc-dl-size">' + sizeTxt + '</span>' +
            '<button class="oc-dl-copy" type="button">📋 复制链接</button>' +
            '<button class="oc-dl-go" type="button">⬇ 下载</button></div>' +
            '<div class="oc-dl-url">' + U.escapeHtml(abs) + '</div>' +
            '</div>';
    };

    /** 给容器绑定下载卡片事件（复制链接 / 内置下载）。入口：卡片挂到 DOM 后调用 */
    U.bindDownloadCard = function (container) {
        U.qsa('.oc-download-card', container).forEach(function (card) {
            var urlEl = card.querySelector('.oc-dl-url');
            var abs = urlEl ? urlEl.textContent : '';
            card.querySelector('.oc-dl-copy').addEventListener('click', function () {
                U.copyText(abs);
            });
            card.querySelector('.oc-dl-go').addEventListener('click', function () {
                if (!abs) return;
                // 内置下载：用隐藏 iframe / 临时 a 元素触发，不跳出对话界面
                if (location.hostname && location.hostname !== 'localhost' && location.hostname !== '127.0.0.1') {
                    var iframe = document.createElement('iframe');
                    iframe.style.display = 'none';
                    iframe.src = abs;
                    document.body.appendChild(iframe);
                    setTimeout(function () { document.body.removeChild(iframe); }, 30000);
                } else {
                    var a = document.createElement('a');
                    a.href = abs;
                    a.download = '';
                    a.style.display = 'none';
                    document.body.appendChild(a);
                    a.click();
                    document.body.removeChild(a);
                }
                U.toast('开始下载');
            });
        });
    };

    /** 完整工具：解析输出 → 若含下载链接返回 <div> 片段，否则返回 null */
    U.downloadCardFromOutput = function (output) {
        var d = U.extractDownload(output);
        if (!d) return null;
        return U.buildDownloadCard(d);
    };

    OC.util = U;
})(window.OC);
