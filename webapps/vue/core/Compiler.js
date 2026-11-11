import { Watcher } from './Watcher.js';
import { evalExpr, splitArgs, toArray } from './utils.js';
import { Compiler as CompilerSelf } from './Compiler.js';

const INTERP = /\{\{(.+?)\}\}/g;

export class Compiler {
    constructor(vm, el, opts = {}) {
        this.vm = vm;
        this.skipSlot = opts.skipSlot;
        if (!vm.$refs) vm.$refs = {};
        this.compile(el);
    }

    compile(node) {
        if (node.nodeType === 1) this.compileElement(node);
        else if (node.nodeType === 3) this.compileText(node);
    }

    compileElement(node) {
        // 自定义组件
        if (this.vm._resolveComponent) {
            const def = this.vm._resolveComponent(node.tagName.toLowerCase());
            if (def) { this.mountChildComponent(node, def); return; }
        }
        if (node.hasAttribute('v-for')) { this.bindFor(node); return; }
        if (node.hasAttribute('v-if')) { this.bindIf(node); return; }
        if (node.hasAttribute('v-else-if') || node.hasAttribute('v-else')) return;

        if (node.hasAttribute('v-cloak')) node.removeAttribute('v-cloak');

        const ref = node.getAttribute('ref');
        if (ref) { this.vm.$refs[ref] = node; node.removeAttribute('ref'); }

        if (node.hasAttribute('v-html')) {
            const e = node.getAttribute('v-html'); node.removeAttribute('v-html');
            const u = () => { const v = evalExpr(e, this.vm); if (v != null) node.innerHTML = v; };
            u(); new Watcher(this.vm, e, u);
        }
        if (node.hasAttribute('v-text')) {
            const e = node.getAttribute('v-text'); node.removeAttribute('v-text');
            const u = () => { node.textContent = evalExpr(e, this.vm) ?? ''; };
            u(); new Watcher(this.vm, e, u);
        }
        if (node.hasAttribute('v-show')) {
            const e = node.getAttribute('v-show'); node.removeAttribute('v-show');
            const u = () => { node.style.display = evalExpr(e, this.vm) ? '' : 'none'; };
            u(); new Watcher(this.vm, e, u);
        }

        const once = node.hasAttribute('v-once');
        if (once) node.removeAttribute('v-once');

        if (!once) toArray(node.attributes).forEach(a => this.bindAttribute(node, a));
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
        const parts = []; let last = 0, m; INTERP.lastIndex = 0;
        while ((m = INTERP.exec(t)) !== null) {
            if (m.index > last) parts.push({ type: 'text', value: t.slice(last, m.index) });
            parts.push({ type: 'expr', value: m[1].trim() });
            last = m.index + m[0].length;
        }
        if (last < t.length) parts.push({ type: 'text', value: t.slice(last) });
        const upd = () => {
            let s = '';
            parts.forEach(p => {
                if (p.type === 'text') s += p.value;
                else { const v = evalExpr(p.value, this.vm); s += v == null ? '' : String(v); }
            });
            node.textContent = s;
        };
        upd();
        parts.forEach(p => { if (p.type === 'expr') new Watcher(this.vm, p.value, upd); });
    }

    bindEvent(node, evtFull, expr) {
        const mods = evtFull.split('.'); const evt = mods.shift();
        const m = expr.match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
        if (!m) return;
        const methodName = m[1];
        const rawArgs = m[2] ? m[2].trim() : '';
        const argList = rawArgs ? splitArgs(rawArgs) : null;
        const listener = (e) => {
            if (mods.includes('stop')) e.stopPropagation();
            if (mods.includes('prevent')) e.preventDefault();
            if (mods.includes('self') && e.target !== node) return;
            const fn = this.vm[methodName] || (this.vm.$methods && this.vm.$methods[methodName]);
            if (typeof fn !== 'function') return;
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
            try { fn.apply(this.vm, args); } catch (err) { console.error(err); }
        };
        node.addEventListener(evt, listener);
    }

    bindProp(node, prop, expr) {
        if (prop === 'class' || prop === 'className') {
            const staticCls = node.getAttribute('class') || '';
            node.removeAttribute('class');
            const u = () => {
                const v = evalExpr(expr, this.vm);
                let dyn = '';
                if (typeof v === 'string') dyn = v;
                else if (v === true) dyn = 'active';
                else if (v && typeof v === 'object' && !Array.isArray(v)) dyn = Object.keys(v).filter(k => v[k]).join(' ');
                else if (Array.isArray(v)) dyn = v.filter(Boolean).join(' ');
                node.className = (staticCls + ' ' + dyn).trim();
            };
            u(); new Watcher(this.vm, expr, u); return;
        }
        if (prop === 'style') {
            const u = () => {
                const v = evalExpr(expr, this.vm);
                if (!v) { node.style.cssText = ''; return; }
                if (typeof v === 'string') { node.style.cssText = v; return; }
                Object.keys(v).forEach(k => {
                    const sk = k.replace(/-([a-z])/g, (_, c) => c.toUpperCase());
                    try { node.style[sk] = v[k] == null ? '' : v[k]; } catch (e) {}
                });
            };
            u(); new Watcher(this.vm, expr, u); return;
        }
        const u = () => {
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
        u(); new Watcher(this.vm, expr, u);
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
        update(); new Watcher(this.vm, expr, update);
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
            } else if (node.type === 'radio') v = e.target.value;
            else if (node.type === 'number') v = e.target.value === '' ? null : Number(e.target.value);
            else v = e.target.value;
            this.setModel(expr, v);
        });
    }

    setModel(expr, value) {
        const path = expr.trim().replace(/\[(\d+)\]/g, '.$1').replace(/^\./, '');
        const keys = path.split('.').filter(Boolean);
        let target = this.vm;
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
            if (sib.hasAttribute('v-else-if')) { branches.push({ node: sib, cond: sib.getAttribute('v-else-if') }); sib.removeAttribute('v-else-if'); sib = sib.nextElementSibling; }
            else if (sib.hasAttribute('v-else')) { branches.push({ node: sib, cond: null }); sib.removeAttribute('v-else'); break; }
            else break;
        }
        const ph = document.createComment('v-if');
        branches.forEach(b => { if (b.node.parentNode === parent) parent.removeChild(b.node); });
        parent.insertBefore(ph, null);
        const compiled = new Set();
        let activeNode = null;
        const update = () => {
            let chosen = null;
            for (const b of branches) {
                if (b.cond === null) { chosen = b; break; }
                if (evalExpr(b.cond, this.vm)) { chosen = b; break; }
            }
            if (!chosen) { if (activeNode && activeNode.parentNode) activeNode.parentNode.removeChild(activeNode); activeNode = null; return; }
            if (activeNode !== chosen.node) {
                if (activeNode && activeNode.parentNode) activeNode.parentNode.removeChild(activeNode);
                parent.insertBefore(chosen.node, ph.nextSibling);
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
        const expr = node.getAttribute('v-for'); node.removeAttribute('v-for');
        const parsed = this.parseFor(expr);
        if (!parsed) return;
        const parent = node.parentNode;
        const template = node.cloneNode(true);
        parent.removeChild(node);
        const ph = document.createComment('v-for');
        parent.appendChild(ph);
        const cache = new Map();
        const render = () => {
            const list = evalExpr(parsed.source, this.vm) || [];
            const items = toArray(list);
            const newSet = new Set();
            const newEls = [];
            items.forEach((item, idx) => {
                const key = parsed.alias + '::' + idx + '::' + (item && item.id != null ? item.id : idx);
                newSet.add(key);
                let entry = cache.get(key);
                let el;
                if (entry && entry.el) {
                    entry.scope[parsed.alias] = item;
                    if (parsed.index) entry.scope[parsed.index] = idx;
                    el = entry.el;
                } else {
                    el = template.cloneNode(true);
                    const scope = this.createScope(parsed, item, idx);
                    this.compileWithScope(el, scope);
                    entry = { el, scope };
                    cache.set(key, entry);
                }
                newEls.push(el);
            });
            cache.forEach((entry, k) => {
                if (!newSet.has(k) && entry.el.parentNode) {
                    entry.el.parentNode.removeChild(entry.el);
                    cache.delete(k);
                }
            });
            newEls.forEach(el => parent.insertBefore(el, ph));
        };
        render();
        new Watcher(this.vm, parsed.source, render);
    }

    parseFor(exp) {
        const m = exp.match(/^\s*(\(([^)]+)\)|[^\s]+)\s+(?:in|of)\s+(.+?)\s*$/);
        if (!m) return null;
        const vars = m[2] ? m[2].split(',').map(s => s.trim()).filter(Boolean) : [m[1].trim()];
        return { alias: vars[0], index: vars[1], source: m[3].trim() };
    }

    createScope(parsed, item, idx) {
        const data = {}; data[parsed.alias] = item;
        if (parsed.index) data[parsed.index] = idx;
        const scope = Object.create(this.vm);
        Object.defineProperty(scope, '$data', { value: data, writable: true, configurable: true });
        Object.keys(data).forEach(k => {
            Object.defineProperty(scope, k, {
                get: () => data[k], set: v => { data[k] = v; },
                enumerable: true, configurable: true
            });
        });
        return scope;
    }

    compileWithScope(el, scope) { new Compiler(scope, el); }

    mountChildComponent(node, def) {
        const props = {}; const listeners = {};
        toArray(node.attributes).forEach(attr => {
            const n = attr.name;
            if (n.startsWith(':') || n.startsWith('v-bind:')) {
                const key = n.startsWith(':') ? n.slice(1) : n.slice(7);
                props[key] = evalExpr(attr.value, this.vm);
            } else if (n.startsWith('@') || n.startsWith('v-on:')) {
                const evt = n.startsWith('@') ? n.slice(1) : n.slice(5);
                listeners[evt] = attr.value;
            } else if (!n.startsWith('v-') && !n.startsWith('data-') && !n.startsWith('aria-')) {
                const v = attr.value;
                props[n] = v === '' ? true : v === 'true' ? true : v === 'false' ? false : v;
            }
        });
        const slotNodes = toArray(node.childNodes);

        const build = () => {
            const Ctor = typeof def === 'function' ? def : function () { return def; };
            const instance = new Ctor();
            instance.$parent = this.vm;
            Object.keys(props).forEach(k => { instance.$data[k] = props[k]; });
            const wrap = document.createElement('div');
            wrap.innerHTML = instance.$template.trim();
            const el = wrap.firstElementChild;
            if (!el) return null;
            el.setAttribute('data-v', instance.$id);
            // slot 注入：父作用域内容
            const slots = el.querySelectorAll('slot');
            if (slots.length > 0) {
                slots.forEach((slot, i) => {
                    const frag = document.createDocumentFragment();
                    if (i === 0) {
                        slotNodes.forEach(n => frag.appendChild(n.cloneNode(true)));
                    }
                    slot.parentNode.replaceChild(frag, slot);
                });
            }
            instance.$el = el;
            if (instance.$options.beforeMount) instance.$options.beforeMount.call(instance);
            new Compiler(instance, el);
            Object.keys(listeners).forEach(evt => {
                const expr = listeners[evt];
                const m = expr.match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
                if (!m) return;
                const fnName = m[1];
                const rawArgs = m[2] ? m[2].trim() : '';
                el.addEventListener(evt, (e) => {
                    const fn = this.vm[fnName];
                    if (typeof fn !== 'function') return;
                    if (!rawArgs) { fn.call(this.vm, e); return; }
                    const args = splitArgs(rawArgs).map(a => {
                        if (a === '$event') return e;
                        if (/^['"].*['"]$/.test(a)) return a.slice(1, -1);
                        return evalExpr(a, this.vm);
                    });
                    fn.apply(this.vm, args);
                });
            });
            if (instance.$options.mounted) instance.$options.mounted.call(instance);
            instance._slotNodes = slotNodes;
            instance._parentProps = props;
            return el;
        };

        let currentEl = build();
        if (!currentEl) return;
        node.parentNode.replaceChild(currentEl, node);

        // props 变化 → 重渲染
        const propWatchers = [];
        toArray(node.attributes || []).forEach(attr => {
            const n = attr.name;
            if (n.startsWith(':') || n.startsWith('v-bind:')) {
                const expr = attr.value;
                const key = n.startsWith(':') ? n.slice(1) : n.slice(7);
                new Watcher(this.vm, expr, (nv) => {
                    const newEl = build();
                    if (newEl && currentEl.parentNode) currentEl.parentNode.replaceChild(newEl, currentEl);
                    currentEl = newEl;
                });
            }
        });
    }
}