/** 公共工具集：统一转发到 shared/*，旧 API 保持兼容 */
export {
    escapeHtml,
    escapeAttr,
    uid,
    debounce,
    throttle,
    copyText,
    humanSize,
    truncate
} from '../shared/misc.js';

export { toast, Message, Notification } from '../shared/message.js';
export { downloadBlob, downloadText, downloadJson, downloadCsv, downloadResponse } from '../shared/download.js';

/* ============ 以下保持原有纯函数实现 ============ */

export function humanDuration(ms) {
    if (ms == null) return '-';
    if (ms < 1000) return ms + ' ms';
    const s = Math.floor(ms / 1000);
    if (s < 60) return s + ' s';
    const m = Math.floor(s / 60);
    if (m < 60) return m + 'm ' + (s % 60) + 's';
    const h = Math.floor(m / 60);
    return h + 'h ' + (m % 60) + 'm';
}

export function fmtTime(t) {
    if (!t) return '-';
    try { return new Date(t).toLocaleString('zh-CN'); } catch (e) { return String(t); }
}

export function fmtTimeShort(t) {
    if (!t) return '-';
    try { return new Date(t).toLocaleTimeString('zh-CN'); } catch (e) { return String(t); }
}

export function truncatePath(p, n = 60) {
    if (!p) return '';
    return p.length > n ? '…' + p.slice(-(n - 3)) : p;
}

export function $ (sel, ctx = document) { return ctx.querySelector(sel); }
export function $$ (sel, ctx = document) { return Array.from(ctx.querySelectorAll(sel)); }

export function el(tag, attrs = {}, children = []) {
    const e = document.createElement(tag);
    Object.entries(attrs).forEach(([k, v]) => {
        if (k === 'class') e.className = v;
        else if (k === 'style' && typeof v === 'object') Object.assign(e.style, v);
        else if (k.startsWith('on') && typeof v === 'function') e.addEventListener(k.slice(2).toLowerCase(), v);
        else if (v != null) e.setAttribute(k, v);
    });
    children.forEach(c => {
        if (c == null) return;
        e.appendChild(typeof c === 'string' ? document.createTextNode(c) : c);
    });
    return e;
}

export function ready(fn) {
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', fn, { once: true });
    } else {
        fn();
    }
}

export function prettyJson(v) {
    try {
        if (typeof v === 'string') return JSON.stringify(JSON.parse(v), null, 2);
        return JSON.stringify(v, null, 2);
    } catch (e) { return String(v); }
}

export function safeJson(str, fallback = null) {
    try { return JSON.parse(str); } catch (e) { return fallback; }
}

export function groupBy(arr, keyFn) {
    const r = {};
    (arr || []).forEach(item => {
        const k = typeof keyFn === 'function' ? keyFn(item) : item[keyFn];
        (r[k] = r[k] || []).push(item);
    });
    return r;
}

export function sortBy(arr, keyFn, dir = 'asc') {
    return (arr || []).slice().sort((a, b) => {
        const va = typeof keyFn === 'function' ? keyFn(a) : a[keyFn];
        const vb = typeof keyFn === 'function' ? keyFn(b) : b[keyFn];
        if (va === vb) return 0;
        return (va > vb ? 1 : -1) * (dir === 'desc' ? -1 : 1);
    });
}

export function download(content, filename, mime = 'text/plain;charset=utf-8') {
    return downloadText(content, filename, mime);
}