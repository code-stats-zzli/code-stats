/**
 * 编译期专用工具（Compiler / Watcher / Observer 使用）
 * 业务侧通用工具请用 ../shared/misc.js
 */
const _toString = Object.prototype.toString;
export const isObject = o => o !== null && typeof o === 'object';
export const isPlainObject = o => _toString.call(o) === '[object Object]';
export const isFunction = f => typeof f === 'function';
export const hasOwn = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
export const noop = () => {};
let _uid = 0;
export const nextUid = () => `sv-${_uid++}`;
export const toArray = (l, s = 0) => Array.from(l).slice(s);
export const remove = (arr, i) => { const k = arr.indexOf(i); if (k > -1) arr.splice(k, 1); };
export const def = (o, k, v, e = false) => Object.defineProperty(o, k, { value: v, enumerable: e, writable: true, configurable: true });
export const camelize = s => s.replace(/-(\w)/g, (_, c) => c ? c.toUpperCase() : '');

/* 编译期保留的轻量转义（不引 shared，避免 core → shared 反向依赖） */
export const escapeHtml = s => s == null ? '' : String(s).replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));

export function evalExpr(expr, vm) {
    try { return new Function('vm', `with(vm){return (${expr});}`).call(vm, vm); }
    catch (e) { return undefined; }
}

export function splitArgs(str) {
    const args = []; let depth = 0, cur = '', inStr = false, ch = '';
    for (let i = 0; i < str.length; i++) {
        const c = str[i];
        if (inStr) { cur += c; if (c === ch && str[i - 1] !== '\\') inStr = false; continue; }
        if (c === '"' || c === "'") { inStr = true; ch = c; cur += c; continue; }
        if (c === '(' || c === '[' || c === '{') { depth++; cur += c; continue; }
        if (c === ')' || c === ']' || c === '}') { depth--; cur += c; continue; }
        if (c === ',' && depth === 0) { args.push(cur.trim()); cur = ''; continue; }
        cur += c;
    }
    if (cur.trim()) args.push(cur.trim());
    return args;
}
/**
 * 从模板字符串创建根元素。
 * ★ 关键修复：原实现只取 firstElementChild，导致多根节点模板的第二个及之后
 *   的节点（如弹窗、下拉层）被丢弃。改为：单根节点保持原样（兼容既有组件），
 *   多根节点用一个 wrapper 容器包裹，保证所有根节点都被渲染。
 * @param {string} template 模板 HTML
 * @param {string} dataV   data-v 标识
 * @returns {Element} 根元素
 */
export function createRootElement(template, dataV) {
    const wrap = document.createElement('div');
    wrap.innerHTML = String(template == null ? '' : template).trim();
    const children = Array.from(wrap.children);
    if (children.length === 1) {
        const el = children[0];
        if (dataV) el.setAttribute('data-v', dataV);
        return el;
    }
    if (children.length === 0) {
        const el = document.createElement('div');
        if (dataV) el.setAttribute('data-v', dataV);
        return el;
    }
    // 多根节点：用 wrapper 包裹全部根节点
    if (dataV) wrap.setAttribute('data-v', dataV);
    return wrap;
}
