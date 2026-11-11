/**
 * 公共工具集：格式化 / DOM / 安全转义 / 防抖节流 / 复制 / 下载
 * 只包含纯函数，无业务逻辑
 */

/* ============ 1. 转义 & 安全 ============ */
export function escapeHtml(s) {
    if (s == null) return '';
    return String(s).replace(/[&<>"']/g, m => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    }[m]));
}

export function escapeAttr(s) { return escapeHtml(s); }

/* ============ 2. 格式化 ============ */
export function humanSize(bytes) {
    if (bytes == null || bytes < 0) return '-';
    if (bytes < 1024) return bytes + ' B';
    if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(1) + ' KB';
    if (bytes < 1024 * 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + ' MB';
    return (bytes / 1024 / 1024 / 1024).toFixed(2) + ' GB';
}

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

export function truncate(s, n = 60) {
    if (!s) return '';
    return s.length > n ? s.slice(0, n) + '…' : s;
}

export function truncatePath(p, n = 60) {
    if (!p) return '';
    return p.length > n ? '…' + p.slice(-(n - 3)) : p;
}

/* ============ 3. DOM 工具 ============ */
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

/* ============ 4. 流程控制 ============ */
export function debounce(fn, wait = 300) {
    let t = null;
    return function (...args) {
        clearTimeout(t);
        t = setTimeout(() => fn.apply(this, args), wait);
    };
}

export function throttle(fn, wait = 200) {
    let last = 0, timer = null;
    return function (...args) {
        const now = Date.now();
        const remain = wait - (now - last);
        if (remain <= 0) {
            if (timer) { clearTimeout(timer); timer = null; }
            last = now;
            fn.apply(this, args);
        } else if (!timer) {
            timer = setTimeout(() => {
                last = Date.now();
                timer = null;
                fn.apply(this, args);
            }, remain);
        }
    };
}

/* ============ 5. 剪贴板 ============ */
export async function copyText(text) {
    try {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            await navigator.clipboard.writeText(text);
            return true;
        }
    } catch (e) { /* fallback */ }
    try {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.style.cssText = 'position:fixed;left:-9999px;top:0;';
        document.body.appendChild(ta);
        ta.select();
        const ok = document.execCommand('copy');
        document.body.removeChild(ta);
        return ok;
    } catch (e) { return false; }
}

/* ============ 6. 下载 ============ */
export function download(content, filename, mime = 'text/plain;charset=utf-8') {
    const blob = content instanceof Blob ? content : new Blob([content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(() => URL.revokeObjectURL(url), 2000);
}

/* ============ 7. JSON ============ */
export function prettyJson(v) {
    try {
        if (typeof v === 'string') return JSON.stringify(JSON.parse(v), null, 2);
        return JSON.stringify(v, null, 2);
    } catch (e) { return String(v); }
}

export function safeJson(str, fallback = null) {
    try { return JSON.parse(str); } catch (e) { return fallback; }
}

/* ============ 8. 唯一 ID ============ */
let _uid = 0;
export function uid(prefix = 'id') {
    return prefix + '_' + Date.now().toString(36) + '_' + (++_uid);
}

/* ============ 9. 数组工具 ============ */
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

/* ============ 10. 消息（备用，UI 组件库 message 已覆盖） ============ */
export function toast(msg, type = 'info', duration = 2500) {
    const map = { info: '#0066ff', success: '#22c55e', warning: '#f59e0b', error: '#ef4444' };
    const t = document.createElement('div');
    t.style.cssText = `position:fixed;bottom:24px;left:50%;transform:translateX(-50%);
        padding:10px 20px;border-radius:40px;color:#fff;font-size:13px;
        background:${map[type] || map.info};z-index:99999;box-shadow:0 4px 16px rgba(0,0,0,0.2);`;
    t.textContent = msg;
    document.body.appendChild(t);
    setTimeout(() => t.remove(), duration);
}