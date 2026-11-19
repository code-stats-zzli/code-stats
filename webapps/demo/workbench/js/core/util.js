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

    OC.util = U;
})(window.OC);
