import { Watcher } from './Watcher.js';
import { evalExpr, toArray, isElement } from './utils.js';

const EXPR_REG = /\{\{(.+?)\}\}/g;

export class Compiler {
    constructor(vm, el) {
        this.vm = vm;
        this.refs = vm.$refs = vm.$refs || {};
        this.compile(el);
    }

    compile(node) {
        if (node.nodeType === 1) this.compileElement(node);
        else if (node.nodeType === 3) this.compileText(node);
    }

    compileElement(node) {
        // 1. v-for 优先处理
        if (node.hasAttribute('v-for')) { this.bindFor(node); return; }

        // 2. v-if 链
        if (node.hasAttribute('v-if')) { this.bindIf(node); return; }
        if (node.hasAttribute('v-else-if') || node.hasAttribute('v-else')) return; // 由 v-if 统一处理

        // 3. v-cloak
        if (node.hasAttribute('v-cloak')) node.removeAttribute('v-cloak');

        // 4. ref
        const ref = node.getAttribute('ref');
        if (ref) { this.refs[ref] = node; node.removeAttribute('ref'); }

        // 5. v-html / v-text
        if (node.hasAttribute('v-html')) {
            const e = node.getAttribute('v-html'); node.removeAttribute('v-html');
            const u = () => { const v = evalExpr(e, this.vm); if (v != null) node.innerHTML = v; };
            u(); new Watcher(this.vm, e, u); return;
        }
        if (node.hasAttribute('v-text')) {
            const e = node.getAttribute('v-text'); node.removeAttribute('v-text');
            const u = () => { node.textContent = evalExpr(e, this.vm) ?? ''; };
            u(); new Watcher(this.vm, e, u); return;
        }

        // 6. v-show
        if (node.hasAttribute('v-show')) {
            const e = node.getAttribute('v-show'); node.removeAttribute('v-show');
            const u = () => { node.style.display = evalExpr(e, this.vm) ? '' : 'none'; };
            u(); new Watcher(this.vm, e, u);
        }

        // 7. v-once：编译后冻结
        const once = node.hasAttribute('v-once');
        if (once) node.removeAttribute('v-once');

        // 8. 属性/事件/v-model
        if (!once) toArray(node.attributes).forEach(a => this.bindAttribute(node, a));

        // 9. 递归子节点
        if (!once) toArray(node.childNodes).forEach(c => this.compile(c));
    }

    bindAttribute(node, attr) {
        const n = attr.name, v = attr.value;
        if (n.startsWith('@') || n.startsWith('v-on:')) {
            const evt = n.startsWith('@') ? n.slice(1) : n.slice(5);
            this.bindEvent(node, evt, v); node.removeAttribute(n);
        } else if (n.startsWith(':') || n.startsWith('v-bind:')) {
            const prop = n.startsWith(':') ? n.slice(1) : n.slice(7);
            this.bindProp(node, prop, v); node.removeAttribute(n);
        } else if (n === 'v-model') {
            this.bindModel(node, v); node.removeAttribute(n);
        }
    }

    compileText(node) {
        const t = node.textContent;
        if (!t || t.indexOf('{{') === -1) return;
        const parts = [];
        let last = 0, m;
        EXPR_REG.lastIndex = 0;
        while ((m = EXPR_REG.exec(t)) !== null) {
            if (m.index > last) parts.push({ type: 'text', value: t.slice(last, m.index) });
            parts.push({ type: 'expr', value: m[1].trim() });
            last = m.index + m[0].length;
        }
        if (last < t.length) parts.push({ type: 'text', value: t.slice(last) });
        const upd = () => {
            let s = '';
            parts.forEach(p => {
                if (p.type === 'text') s += p.value;
                else { const val = evalExpr(p.value, this.vm); s += val == null ? '' : String(val); }
            });
            node.textContent = s;
        };
        upd();
        parts.forEach(p => { if (p.type === 'expr') new Watcher(this.vm, p.value, upd); });
    }

    bindEvent(node, evtFull, expr) {
        const mods = evtFull.split('.');
        const evt = mods.shift();
        const callMatch = expr.match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
        if (!callMatch) { console.warn('[SimpleVue] 事件表达式无效:', expr); return; }
        const methodName = callMatch[1];
        const rawArgs = callMatch[2] ? callMatch[2].trim() : '';
        const argList = rawArgs ? splitArgs(rawArgs) : null;

        const getFn = () => this.vm[methodName] || (this.vm.$methods && this.vm.$methods[methodName]);

        const listener = (e) => {
            if (mods.includes('stop')) e.stopPropagation();
            if (mods.includes('prevent')) e.preventDefault();
            if (mods.includes('self') && e.target !== node) return;
            const fn = getFn();
            if (typeof fn !== 'function') { console.warn('[SimpleVue] 事件方法未定义:', methodName); return; }
            if (!argList) { fn.call(this.vm, e); return; }
            const args = argList.map(a => {
                if (a === '$event') return e;
                if (/^['"].*['"]$/.test(a)) return a.slice(1, -1);
                if (/^-?\d+(\.\d+)?$/.test(a)) return Number(a);
                if (a === 'true') return true;
                if (a === 'false') return false;
                if (a === 'null') return null;
                return evalExpr(a, this.vm);
            });
            try { fn.apply(this.vm, args); } catch (err) { console.error('[SimpleVue] 事件执行错误:', err); }
        };
        node.addEventListener(evt, listener);
    }

    bindProp(node, prop, expr) {
        if (prop === 'class' || prop === 'className') {
            const staticCls = node.getAttribute('class') || '';
            node.removeAttribute('class');
            const upd = () => {
                const v = evalExpr(expr, this.vm);
                let dyn = '';
                if (typeof v === 'string') dyn = v;
                else if (v === true) dyn = 'active';
                else if (v && typeof v === 'object' && !Array.isArray(v)) dyn = Object.keys(v).filter(k => v[k]).join(' ');
                else if (Array.isArray(v)) dyn = v.filter(Boolean).join(' ');
                node.className = (staticCls + ' ' + dyn).trim();
            };
            upd(); new Watcher(this.vm, expr, upd); return;
        }
        if (prop === 'style') {
            const upd = () => {
                const v = evalExpr(expr, this.vm);
                if (!v) { node.style.cssText = ''; return; }
                if (typeof v === 'string') { node.style.cssText = v; return; }
                if (typeof v === 'object') {
                    Object.keys(v).forEach(k => {
                        const sk = k.replace(/-([a-z])/g, (_, c) => c.toUpperCase());
                        try { node.style[sk] = v[k] == null ? '' : v[k]; } catch (e) {}
                    });
                }
            };
            upd(); new Watcher(this.vm, expr, upd); return;
        }
        const upd = () => {
            const v = evalExpr(expr, this.vm);
            if (prop === 'value' && /^(INPUT|TEXTAREA|SELECT)$/.test(node.tagName)) {
                const s = v == null ? '' : String(v);
                if (node.value !== s) node.value = s;
                return;
            }
            if (v === false || v == null) node.removeAttribute(prop);
            else if (v === true) node.setAttribute(prop, '');
            else node.setAttribute(prop, String(v));
        };
        upd(); new Watcher(this.vm, expr, upd);
    }

    bindModel(node, expr) {
        const update = () => {
            const v = evalExpr(expr, this.vm);
            if (node.type === 'checkbox') {
                if (Array.isArray(v)) node.checked = v.indexOf(node.value) > -1;
                else node.checked = !!v;
                return;
            }
            if (node.type === 'radio') { node.checked = String(v) === String(node.value); return; }
            if (node.value !== undefined) {
                const s = v == null ? '' : String(v);
                if (node.value !== s) node.value = s;
            }
        };
        update();
        new Watcher(this.vm, expr, update);
        const evt = node.tagName === 'SELECT' ? 'change' : (node.type === 'checkbox' || node.type === 'radio' ? 'change' : 'input');
        node.addEventListener(evt, e => {
            let v;
            if (node.type === 'checkbox') {
                const cur = evalExpr(expr, this.vm);
                if (Array.isArray(cur)) {
                    const arr = cur.slice();
                    if (e.target.checked) arr.push(node.value);
                    else { const i = arr.indexOf(node.value); if (i >= 0) arr.splice(i, 1); }
                    v = arr;
                } else v = e.target.checked;
            } else if (node.type === 'radio') {
                v = e.target.value;
            } else if (node.type === 'number') {
                v = e.target.value === '' ? null : Number(e.target.value);
            } else {
                v = e.target.value;
            }
            this.setModel(expr, v);
        });
    }

    setModel(expr, value) {
        const path = expr.trim().replace(/\[(\d+)\]/g, '.$1').replace(/^\./, '');
        const keys = path.split('.').filter(Boolean);
        let target = this.vm.$data;
        for (let i = 0; i < keys.length - 1; i++) {
            if (target[keys[i]] == null) target[keys[i]] = {};
            target = target[keys[i]];
        }
        if (target) target[keys[keys.length - 1]] = value;
    }

    bindIf(node) {
        const parent = node.parentNode;
        const branches = [];
        let cur = node;
        branches.push({ node: cur, cond: cur.getAttribute('v-if') });
        cur.removeAttribute('v-if');
        let sib = cur.nextElementSibling;
        while (sib) {
            if (sib.hasAttribute('v-else-if')) {
                branches.push({ node: sib, cond: sib.getAttribute('v-else-if') });
                sib.removeAttribute('v-else-if'); sib = sib.nextElementSibling;
            } else if (sib.hasAttribute('v-else')) {
                branches.push({ node: sib, cond: null });
                sib.removeAttribute('v-else'); break;
            } else break;
        }
        const placeholder = document.createComment('v-if');
        branches.forEach(b => { if (b.node.parentNode === parent) parent.removeChild(b.node); });
        parent.insertBefore(placeholder, null);
        const compiled = new Set();
        let activeNode = null;
        const update = () => {
            let chosen = null;
            for (const b of branches) {
                if (b.cond === null) { chosen = b; break; }
                if (evalExpr(b.cond, this.vm)) { chosen = b; break; }
            }
            if (!chosen) {
                if (activeNode && activeNode.parentNode) activeNode.parentNode.removeChild(activeNode);
                activeNode = null;
                return;
            }
            if (activeNode !== chosen.node) {
                if (activeNode && activeNode.parentNode) activeNode.parentNode.removeChild(activeNode);
                parent.insertBefore(chosen.node, placeholder.nextSibling);
                activeNode = chosen.node;
                if (!compiled.has(chosen)) {
                    compiled.add(chosen);
                    toArray(chosen.node.attributes).forEach(a => this.bindAttribute(chosen.node, a));
                    toArray(chosen.node.childNodes).forEach(c => this.compile(c));
                }
            }
        };
        update();
        branches.forEach(b => { if (b.cond) new Watcher(this.vm, b.cond, update); });
    }

    bindFor(node) {
        const expr = node.getAttribute('v-for');
        node.removeAttribute('v-for');
        const parsed = parseForExpr(expr);
        if (!parsed) { console.warn('[SimpleVue] v-for 表达式无效:', expr); return; }
        const parent = node.parentNode;
        const template = node.cloneNode(true);
        parent.removeChild(node);
        const placeholder = document.createComment('v-for');
        parent.appendChild(placeholder);

        const entries = new Map(); // key -> { elm, scopeVM, watchers }

        const render = () => {
            const list = evalExpr(parsed.source, this.vm) || [];
            const items = toArray(list);
            const newKeys = new Set();
            const newElms = [];

            items.forEach((item, index) => {
                const scopeVM = this.createScopeVM(parsed, item, index);
                const key = parsed.alias + '::' + index;
                newKeys.add(key);
                let entry = entries.get(key);
                let elm;
                if (entry && entry.elm) {
                    entry.scopeVM[parsed.alias] = item;
                    if (parsed.index) entry.scopeVM[parsed.index] = index;
                    elm = entry.elm;
                } else {
                    elm = template.cloneNode(true);
                    this.compileWithScope(elm, scopeVM);
                }
                newElms.push(elm);
                entries.set(key, { elm, scopeVM });
            });

            entries.forEach((entry, k) => {
                if (!newKeys.has(k) && entry.elm.parentNode) {
                    entry.elm.parentNode.removeChild(entry.elm);
                    entries.delete(k);
                }
            });

            newElms.forEach(elm => parent.insertBefore(elm, placeholder));
        };
        render();
        new Watcher(this.vm, parsed.source, render);
    }

    createScopeVM(parsed, item, index) {
        const scopeData = {};
        scopeData[parsed.alias] = item;
        if (parsed.index) scopeData[parsed.index] = index;
        const scopeVM = Object.create(this.vm);
        Object.defineProperty(scopeVM, '$data', { value: scopeData, writable: true, configurable: true });
        Object.keys(scopeData).forEach(k => {
            Object.defineProperty(scopeVM, k, {
                get: () => scopeData[k],
                set: v => { scopeData[k] = v; },
                enumerable: true, configurable: true
            });
        });
        return scopeVM;
    }

    compileWithScope(elm, scopeVM) {
        new Compiler(scopeVM, elm);
    }
}

function parseForExpr(exp) {
    const m = exp.match(/^\s*(\(([^)]+)\)|[^\s]+)\s+(?:in|of)\s+(.+?)\s*$/);
    if (!m) return null;
    const vars = m[2] ? m[2].split(',').map(s => s.trim()).filter(Boolean) : [m[1].trim()];
    return { alias: vars[0], index: vars[1], source: m[3].trim() };
}

function splitArgs(str) {
    const args = [];
    let depth = 0, cur = '', inStr = false, ch = '';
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