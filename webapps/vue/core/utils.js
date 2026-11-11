const _toString = Object.prototype.toString;
export const isObject = o => o !== null && typeof o === 'object';
export const isPlainObject = o => _toString.call(o) === '[object Object]';
export const isFunction = f => typeof f === 'function';
export const isString = s => typeof s === 'string';
export const isElement = n => !!(n && n.nodeType === 1);
export const isReserved = s => { const c = (s + '').charCodeAt(0); return c === 0x24 || c === 0x5F; };
export const noop = () => {};
export const hasOwn = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
let _uid = 0;
export const nextUid = () => `v-${_uid++}`;
export const deepClone = o => { try { return JSON.parse(JSON.stringify(o)); } catch (e) { return o; } };
export const parseEventName = a => a.startsWith('@') ? a.slice(1) : null;
export const camelize = s => s.replace(/-(\w)/g, (_, c) => c ? c.toUpperCase() : '');
export const hyphenate = s => s.replace(/\B([A-Z])/g, '-$1').toLowerCase();
export const toArray = (l, s = 0) => Array.from(l).slice(s);
export const remove = (arr, item) => { if (arr && arr.length) { const i = arr.indexOf(item); if (i > -1) arr.splice(i, 1); } };
export const def = (o, k, v, e = false) => Object.defineProperty(o, k, { value: v, enumerable: e, writable: true, configurable: true });
const BAIL_RE = /[^\w.$]/;
export function parsePath(path) {
    if (BAIL_RE.test(path)) return null;
    const segs = path.split('.');
    return function (obj) {
        for (let i = 0; i < segs.length; i++) { if (!obj) return; obj = obj[segs[i]]; }
        return obj;
    };
}
export function makeMap(str) {
    const map = Object.create(null);
    (str || '').split(',').forEach(k => { map[k] = true; });
    return key => !!map[key];
}
export const escapeHtml = s => s == null ? '' : String(s).replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));
export function evalExpr(expr, vm) {
    try { return new Function('vm', `with(vm){return (${expr});}`).call(vm, vm); }
    catch (e) { console.warn('[SimpleVue] 表达式求值失败:', expr, e); return undefined; }
}