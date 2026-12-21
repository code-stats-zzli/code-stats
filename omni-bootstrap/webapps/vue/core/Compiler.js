import { Watcher } from './Watcher.js';
import { evalExpr, splitArgs, toArray, createRootElement } from './utils.js';
import { parseMethodCall, resolveArgValues } from '../shared/compile.js';

const INTERP = /\{\{(.+?)\}\}/g;

/**
 * 取节点的内容子节点。
 * ★ 关键修复：HTML <template> 元素的子节点存放在 .content（DocumentFragment）中，
 *   而非 .childNodes。原实现统一读 childNodes，导致具名 slot（<template #xxx>）
 *   永远拿到空节点列表 → 具名 slot 不渲染。
 */
function contentChildren(node) {
    if (!node) return [];
    if (node.tagName && node.tagName.toLowerCase() === 'template' && node.content) {
        return Array.from(node.content.childNodes);
    }
    return Array.from(node.childNodes);
}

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
        // ★ 已被 bindIf 标记的分支节点（v-else-if / v-else），
        //   在父级 toArray(node.childNodes) 快照遍历时跳过，
        //   避免被当作普通组件重复编译（否则会打印 mountChildComponent: node has no parentNode）。
        if (node.__vif_handled) return;

        // ---- 1) <slot> ----
        if (node.tagName && node.tagName.toLowerCase() === 'slot') {
            this.renderSlot(node);
            return;
        }

        // ---- 2) v-for ----
        if (node.hasAttribute('v-for')) {
            this.bindFor(node);
            return;
        }

        // ---- 3) v-if / v-else-if / v-else ----
        if (node.hasAttribute('v-if')) {
            this.bindIf(node);
            return;
        }
        if (node.hasAttribute('v-else-if') || node.hasAttribute('v-else')) {
            return;
        }

        // ---- 4) 自定义组件 ----
        if (this.vm._resolveComponent) {
            const def = this.vm._resolveComponent(node.tagName.toLowerCase());
            if (def) {
                this.mountChildComponent(node, def);
                return;
            }
        }

        // ---- 5) 单指令 ----
        if (node.hasAttribute('v-cloak')) node.removeAttribute('v-cloak');

        const ref = node.getAttribute('ref');
        if (ref) {
            this.vm.$refs[ref] = node;
            node.removeAttribute('ref');
        }

        if (node.hasAttribute('v-html')) {
            const e = node.getAttribute('v-html');
            node.removeAttribute('v-html');
            const u = () => {
                const v = evalExpr(e, this.vm);
                if (v != null) node.innerHTML = v;
            };
            u();
            new Watcher(this.vm, e, u);
        }

        if (node.hasAttribute('v-text')) {
            const e = node.getAttribute('v-text');
            node.removeAttribute('v-text');
            const u = () => {
                node.textContent = evalExpr(e, this.vm) ?? '';
            };
            u();
            new Watcher(this.vm, e, u);
        }

        if (node.hasAttribute('v-show')) {
            const e = node.getAttribute('v-show');
            node.removeAttribute('v-show');
            const u = () => {
                node.style.display = evalExpr(e, this.vm) ? '' : 'none';
            };
            u();
            new Watcher(this.vm, e, u);
        }

        // ---- 6) 普通属性 ----
        const once = node.hasAttribute('v-once');
        if (once) node.removeAttribute('v-once');

        if (!once) toArray(node.attributes).forEach(a => this.bindAttribute(node, a));

        // ---- 7) 子节点 ----
        if (!once) toArray(node.childNodes).forEach(c => this.compile(c));
    }

    /* ============================================================
     * 脱离 DOM 编译（抽公共）
     * ============================================================ */

    /** 编译单个节点，返回编译后节点（可能被替换） */
    _compileDetached(node, scope) {
        // ★ 清除 bindIf 的跳过标记，允许切换到该分支时正常编译
        if (node && node.__vif_handled) {
            node.__vif_handled = false;
        }
        const wrap = document.createElement('div');
        wrap.appendChild(node);
        if (scope) new Compiler(scope, node);
        else this.compile(node);
        // ★ 优先使用 wrap.firstElementChild，其次使用暂存的 __compiledEl，最后兜底 node
        let result = wrap.firstElementChild || node.__compiledEl || node;
        // ★ 兜底：把 result 重新挂回临时 wrap，保证 parentNode 非 null
        if (result && !result.parentNode) {
            wrap.appendChild(result);
        }
        return result;
    }

    /** 编译单节点，返回其所有子节点（用于插槽 fragment） */
    _compileDetachedAll(node, scope) {
        const wrap = document.createElement('div');
        wrap.appendChild(node);
        if (scope) new Compiler(scope, wrap);
        else this.compile(node);
        return Array.from(wrap.childNodes);
    }

    /* ============================================================
     * 插槽渲染
     * ============================================================ */
    renderSlot(slotNode) {
        const name = slotNode.getAttribute('name') || 'default';
        const scopedSlots = this.vm.$scopedSlots || {};
        const plainSlots = this.vm.$slots || {};

        const slotProps = {};
        toArray(slotNode.attributes).forEach(attr => {
            const n = attr.name;
            if (n.startsWith(':') || n.startsWith('v-bind:')) {
                const key = n.startsWith(':') ? n.slice(1) : n.slice(7);
                slotProps[key] = evalExpr(attr.value, this.vm);
            } else if (!n.startsWith('v-') && n !== 'name') {
                slotProps[n] = attr.value === '' ? true : attr.value;
            }
        });

        const grab = () => {
            let r = null;
            if (typeof scopedSlots[name] === 'function') r = scopedSlots[name](slotProps);
            else if (typeof plainSlots[name] === 'function') r = plainSlots[name]();
            if (!r) return null;
            if (r instanceof DocumentFragment) return Array.from(r.childNodes);
            if (r instanceof Node) return [r];
            if (Array.isArray(r)) return r;
            return null;
        };

        const parent = slotNode.parentNode;
        if (!parent) {
            console.warn('[Compiler] renderSlot: slot has no parentNode, skip.');
            return;
        }
        const nodes = grab();

        if (nodes && nodes.length > 0) {
            nodes.forEach(n => parent.insertBefore(n, slotNode));
            parent.removeChild(slotNode);
            return;
        }

        // 默认内容（<slot> 的子节点）
        const frag = document.createDocumentFragment();
        const inserted = [];
        toArray(slotNode.childNodes).forEach(c => {
            inserted.push(c);
            frag.appendChild(c);
        });
        parent.replaceChild(frag, slotNode);
        inserted.forEach(c => {
            if (c.nodeType === 1) toArray(c.attributes).forEach(a => this.bindAttribute(c, a));
            this.compile(c);
        });
    }

    /* ============================================================
     * 属性分发
     * ============================================================ */
    bindAttribute(node, attr) {
        const n = attr.name, v = attr.value;

        if (n.startsWith('@') || n.startsWith('v-on:')) {
            const evt = n.startsWith('@') ? n.slice(1) : n.slice(5);
            this.bindEvent(node, evt, v);
            node.removeAttribute(n);
        } else if (n.startsWith(':') || n.startsWith('v-bind:')) {
            const prop = n.startsWith(':') ? n.slice(1) : n.slice(7);
            this.bindProp(node, prop, v);
            node.removeAttribute(n);
        } else if (n === 'v-model') {
            this.bindModel(node, v);
            node.removeAttribute(n);
        }
    }

    /* ============================================================
     * 文本插值
     * ============================================================ */
    compileText(node) {
        const t = node.textContent;
        if (!t || t.indexOf('{{') === -1) return;

        const parts = [];
        let last = 0, m;
        INTERP.lastIndex = 0;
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
                else {
                    const v = evalExpr(p.value, this.vm);
                    s += v == null ? '' : String(v);
                }
            });
            node.textContent = s;
        };
        upd();
        parts.forEach(p => {
            if (p.type === 'expr') new Watcher(this.vm, p.value, upd);
        });
    }

    /* ============================================================
     * 事件绑定
     * ============================================================ */
    bindEvent(node, evtFull, expr) {
        const mods = evtFull.split('.');
        const evt = mods.shift();

        const parsed = parseMethodCall(expr);
        if (!parsed) return;
        const { name: methodName, argList } = parsed;

        const listener = (e) => {
            if (mods.includes('stop')) e.stopPropagation();
            if (mods.includes('prevent')) e.preventDefault();
            if (mods.includes('self') && e.target !== node) return;

            let ctx = this.vm;
            while (ctx && !ctx.$options) ctx = Object.getPrototypeOf(ctx);
            if (!ctx) ctx = this.vm;

            const fn = ctx[methodName] || (ctx.$methods && ctx.$methods[methodName]);
            if (typeof fn !== 'function') return;

            if (!argList) {
                fn.call(ctx, e);
                return;
            }
            const args = resolveArgValues(argList, this.vm, e);
            try {
                fn.apply(ctx, args);
            } catch (err) {
                console.error(err);
            }
        };
        node.addEventListener(evt, listener);
    }

    /* ============================================================
     * 属性绑定
     * ============================================================ */
    bindProp(node, prop, expr) {
        if (prop === 'class' || prop === 'className') {
            const staticCls = node.getAttribute('class') || '';
            node.removeAttribute('class');
            const u = () => {
                const v = evalExpr(expr, this.vm);
                let dyn = '';
                if (typeof v === 'string') dyn = v;
                else if (v === true) dyn = 'active';
                else if (v && typeof v === 'object' && !Array.isArray(v)) {
                    dyn = Object.keys(v).filter(k => v[k]).join(' ');
                } else if (Array.isArray(v)) {
                    dyn = v.filter(Boolean).join(' ');
                }
                node.className = (staticCls + ' ' + dyn).trim();
            };
            u();
            new Watcher(this.vm, expr, u);
            return;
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
            u();
            new Watcher(this.vm, expr, u);
            return;
        }

        if (prop === 'ref') {
            const u = () => {
                const v = evalExpr(expr, this.vm);
                if (v != null && v !== '') {
                    this.vm.$refs[v] = node;
                    node.setAttribute('ref', v);
                }
            };
            u();
            return;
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
        u();
        new Watcher(this.vm, expr, u);
    }

    /* ============================================================
     * v-model
     * ============================================================ */
    bindModel(node, expr) {
        const update = () => {
            const v = evalExpr(expr, this.vm);
            if (node.type === 'checkbox') {
                if (Array.isArray(v)) node.checked = v.indexOf(node.value) > -1;
                else node.checked = !!v;
                return;
            }
            if (node.type === 'radio') {
                node.checked = String(v) === String(node.value);
                return;
            }
            if (node.value !== undefined) {
                const s = v == null ? '' : String(v);
                if (node.value !== s) node.value = s;
            }
        };
        update();
        new Watcher(this.vm, expr, update);

        const evt = node.tagName === 'SELECT'
            ? 'change'
            : (node.type === 'checkbox' || node.type === 'radio' ? 'change' : 'input');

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
        let target = this.vm;
        for (let i = 0; i < keys.length - 1; i++) {
            if (target[keys[i]] == null) target[keys[i]] = {};
            target = target[keys[i]];
        }
        if (target) target[keys[keys.length - 1]] = value;
    }

    /* ============================================================
     * v-if
     * ============================================================ */
    bindIf(node) {
        const parent = node.parentNode;
        if (!parent) {
            console.warn('[Compiler] v-if: node has no parentNode, skip.',
                node.nodeType === 1 ? node.outerHTML.substring(0, 200) : '');
            return;
        }
        const ph = document.createComment('v-if');
        parent.insertBefore(ph, node);

        const branches = [];
        let cur = node;
        branches.push({ node: cur, cond: cur.getAttribute('v-if') });
        cur.removeAttribute('v-if');
        let sib = cur.nextElementSibling;
        while (sib) {
            if (sib.hasAttribute('v-else-if')) {
                branches.push({ node: sib, cond: sib.getAttribute('v-else-if') });
                sib.removeAttribute('v-else-if');
                // ★ 打上"已被 bindIf 处理"的标记：
                //   1. 属性已经移除，后续快照遍历会把它当普通组件
                //   2. 打标记后 compileElement 会跳过，避免误调用 mountChildComponent
                sib.__vif_handled = true;
                sib = sib.nextElementSibling;
            } else if (sib.hasAttribute('v-else')) {
                branches.push({ node: sib, cond: null });
                sib.removeAttribute('v-else');
                sib.__vif_handled = true;   // ★ 同上
                break;
            } else {
                break;
            }
        }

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

            if (!activeNode || activeNode.__vif_source !== chosen) {
                if (activeNode && activeNode.parentNode) activeNode.parentNode.removeChild(activeNode);

                let nodeToInsert = chosen.node;
                if (!compiled.has(chosen)) {
                    compiled.add(chosen);
                    nodeToInsert = this._compileDetached(nodeToInsert);
                    chosen.compiledNode = nodeToInsert;
                } else {
                    nodeToInsert = chosen.compiledNode || chosen.node;
                }

                nodeToInsert.__vif_source = chosen;
                // ★ 关键修复：原代码 parent.isConnected !== false 检查有误。
                //   在 mountChildComponent / _compileDetached 阶段，整个 DOM 树
                //   挂在临时 wrap 里（脱离 document），isConnected 恒为 false，
                //   导致节点永远不被插入 → 界面空白。
                //   改为检查占位注释 ph 是否仍在 parent 中，语义等价且安全。
                if (ph.parentNode === parent) {
                    parent.insertBefore(nodeToInsert, ph.nextSibling);
                }
                activeNode = nodeToInsert;
            }
        };

        branches.forEach(b => {
            if (b.node.parentNode === parent) parent.removeChild(b.node);
        });

        update();
        branches.forEach(b => {
            if (b.cond) new Watcher(this.vm, b.cond, update);
        });
    }

    /* ============================================================
     * v-for
     * ============================================================ */
    bindFor(node) {
        const expr = node.getAttribute('v-for');
        node.removeAttribute('v-for');
        const parsed = this.parseFor(expr);
        if (!parsed) return;

        const parent = node.parentNode;
        if (!parent) {
            console.warn('[Compiler] v-for: node has no parentNode, skip.',
                node.nodeType === 1 ? node.outerHTML.substring(0, 200) : '');
            return;
        }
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
                const keyVal = item && item.id != null ? item.id : idx;
                const key = parsed.alias + '::' + idx + '::' + keyVal;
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
                    el = this._compileDetached(el, scope);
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
        const data = {};
        data[parsed.alias] = item;
        if (parsed.index) data[parsed.index] = idx;

        const scope = Object.create(this.vm);
        Object.defineProperty(scope, '$data', {
            value: data, writable: true, configurable: true
        });
        Object.keys(data).forEach(k => {
            Object.defineProperty(scope, k, {
                get: () => data[k],
                set: v => { data[k] = v; },
                enumerable: true, configurable: true
            });
        });
        return scope;
    }

    compileWithScope(el, scope) {
        new Compiler(scope, el);
    }

    /* ============================================================
     * 组件外壳指令：把写在组件标签上的 v-show / :style / :class
     * 应用到组件根 DOM 元素上（用父 vm 做响应式依赖）。
     * ============================================================ */
    applyShellDirectives(el, dirs, parentVm) {
        dirs.show.forEach(expr => {
            const u = () => { el.style.display = evalExpr(expr, parentVm) ? '' : 'none'; };
            u(); new Watcher(parentVm, expr, u);
        });
        dirs.style.forEach(expr => {
            const u = () => {
                const v = evalExpr(expr, parentVm);
                if (!v) { el.style.cssText = ''; return; }
                if (typeof v === 'string') { el.style.cssText = v; return; }
                Object.keys(v).forEach(k => {
                    const sk = k.replace(/-([a-z])/g, (_, c) => c.toUpperCase());
                    try { el.style[sk] = v[k] == null ? '' : v[k]; } catch (e) {}
                });
            };
            u(); new Watcher(parentVm, expr, u);
        });
        dirs.class.forEach(expr => {
            const staticCls = el.getAttribute('class') || '';
            const u = () => {
                const v = evalExpr(expr, parentVm);
                let dyn = '';
                if (typeof v === 'string') dyn = v;
                else if (v === true) dyn = 'active';
                else if (v && typeof v === 'object' && !Array.isArray(v)) dyn = Object.keys(v).filter(k => v[k]).join(' ');
                else if (Array.isArray(v)) dyn = v.filter(Boolean).join(' ');
                el.className = (staticCls + ' ' + dyn).trim();
            };
            u(); new Watcher(parentVm, expr, u);
        });
    }

    /* ============================================================
     * 子组件挂载
     * ============================================================ */
    mountChildComponent(node, def) {
        const parentVm = this.vm;

        const staticProps = {};
        const dynamicProps = [];
        const listeners = {};
        const scopedSlotsDefs = {};
        const plainSlotNodes = [];
        // ★ 组件标签上的"外壳指令"（v-show / :style / :class）：
        //   它们应作用于组件根 DOM 元素，而非作为 prop 传给子组件。
        const shellDirectives = { show: [], style: [], class: [] };

        toArray(node.childNodes).forEach(child => {
            if (child.nodeType === 1 && child.tagName && child.tagName.toLowerCase() === 'template') {
                let slotName = null;
                toArray(child.attributes).forEach(attr => {
                    const an = attr.name;
                    if (an === 'slot-scope') slotName = 'default';
                    else if (an.startsWith('#') && an.length > 1) slotName = an.slice(1);
                    else if (an.startsWith('v-slot')) {
                        const m = an.match(/^v-slot(?::(\w+))?$/);
                        slotName = (m && m[1]) || 'default';
                    }
                });
                if (slotName) { scopedSlotsDefs[slotName] = child; return; }
                contentChildren(child).forEach(c => plainSlotNodes.push(c));
            } else if (child.nodeType === 1) {
                plainSlotNodes.push(child);
            } else if (child.nodeType === 3 && child.textContent.trim()) {
                plainSlotNodes.push(child);
            }
        });

        toArray(node.attributes).forEach(attr => {
            const n = attr.name;
            const v = attr.value;

            if (n === 'v-model' || n.startsWith('v-model:')) {
                const modelKey = n === 'v-model' ? 'modelValue' : n.slice(8);
                dynamicProps.push({ key: modelKey, expr: v });
                const evt = 'update:' + modelKey;
                (listeners[evt] = listeners[evt] || []).push({ type: 'model', expr: v });
            } else if (n.startsWith('@') || n.startsWith('v-on:')) {
                const evt = n.startsWith('@') ? n.slice(1) : n.slice(5);
                (listeners[evt] = listeners[evt] || []).push({ type: 'method', expr: v });
            } else if (n === 'v-show') {
                shellDirectives.show.push(v);
            } else if (n.startsWith(':') || n.startsWith('v-bind:')) {
                const key = n.startsWith(':') ? n.slice(1) : n.slice(7);
                if (key === 'style') shellDirectives.style.push(v);
                else if (key === 'class') shellDirectives.class.push(v);
                else dynamicProps.push({ key, expr: v });
            } else if (!n.startsWith('v-') && !n.startsWith('data-') && !n.startsWith('aria-')
                && n !== 'key' && n !== 'slot' && n !== 'ref') {
                let val = v;
                if (v === '') val = true;
                else if (v === 'true') val = true;
                else if (v === 'false') val = false;
                staticProps[n] = val;
            }
        });

        const buildSlotRenders = () => {
            const renders = {};

            if (plainSlotNodes.length > 0) {
                renders.default = () => {
                    const frag = document.createDocumentFragment();
                    // ★ 关键修复：default slot 的多个顶层节点必须放在同一个临时容器里
                    //   整体编译，才能保持 v-if / v-else-if / v-else 的兄弟关系。
                    //   原实现逐个 clone 编译，导致 v-else-if / v-else 节点失去前置兄弟，
                    //   compileElement 遇到它们直接 return（第 57-59 行），分支永远不渲染，
                    //   且 {{ }} 插值原样输出。
                    const wrap = document.createElement('div');
                    plainSlotNodes.forEach(n => wrap.appendChild(n.cloneNode(true)));
                    this.compile(wrap);
                    while (wrap.firstChild) frag.appendChild(wrap.firstChild);
                    return frag;
                };
            }

            Object.keys(scopedSlotsDefs).forEach(name => {
                const tmpl = scopedSlotsDefs[name];
                renders[name] = (slotProps) => {
                    const scopedVm = Object.create(parentVm);
                    const scopeData = Object.assign({}, slotProps || {});
                    scopedVm.$data = scopeData;
                    scopedVm.$slotProps = slotProps || {};
                    Object.keys(scopeData).forEach(k => {
                        Object.defineProperty(scopedVm, k, {
                            get() { return scopedVm.$data[k]; },
                            set(v) { scopedVm.$data[k] = v; },
                            enumerable: true, configurable: true
                        });
                    });
                    const frag = document.createDocumentFragment();
                    contentChildren(tmpl).forEach(c => {
                        const cloned = c.cloneNode(true);
                        this._compileDetachedAll(cloned, scopedVm).forEach(x => frag.appendChild(x));
                    });
                    return frag;
                };
            });
            return renders;
        };

        let Ctor = def;
        if (typeof Ctor !== 'function') {
            const ComponentCtor = (parentVm && parentVm.constructor) || null;
            const obj = Ctor;
            Ctor = ComponentCtor
                ? function () { return new ComponentCtor(obj); }
                : function () { return obj; };
        }

        let instance;
        try {
            instance = new Ctor();
        } catch (e) {
            console.error('[Compiler] 子组件实例化失败:', e);
            return;
        }

        if (instance && typeof instance.$template === 'undefined') {
            const ComponentCtor = (parentVm && parentVm.constructor) || null;
            if (ComponentCtor && (instance.template || instance.data)) {
                try { instance = new ComponentCtor(instance); }
                catch (e) { return; }
            }
        }
        if (!instance || typeof instance.$template === 'undefined') return;

        instance.$parent = parentVm;
        instance.$slots = instance.$slots || {};
        instance.$scopedSlots = instance.$scopedSlots || {};

        const setProp = (inst, key, val) => {
            if (!(key in inst)) {
                Object.defineProperty(inst, key, {
                    get() { return this.$data[key]; },
                    set(v) { this.$data[key] = v; },
                    enumerable: true, configurable: true
                });
            }
            if (inst.$data && inst.$data.hasOwnProperty(key)) {
                inst[key] = val;
            } else {
                if (inst.$set) inst.$set(inst.$data, key, val);
                else inst.$data[key] = val;
            }
        };

        Object.keys(staticProps).forEach(k => setProp(instance, k, staticProps[k]));

        dynamicProps.forEach(({ key, expr }) => {
            const initVal = evalExpr(expr, parentVm);
            setProp(instance, key, initVal);
            new Watcher(parentVm, expr, (nv) => {
                setProp(instance, key, nv);
            });
        });

        Object.keys(listeners).forEach(evt => {
            listeners[evt].forEach(spec => {
                const handler = (...args) => {
                    if (spec.type === 'model') {
                        this.setModel(spec.expr, args[0]);
                    } else {
                        const parsed = parseMethodCall(spec.expr);
                        if (!parsed) return;
                        const { name: fnName, argList } = parsed;
                        const fn = parentVm[fnName] || (parentVm.$methods && parentVm.$methods[fnName]);
                        if (typeof fn !== 'function') return;
                        if (!argList) {
                            fn.apply(parentVm, args);
                        } else {
                            const argVals = resolveArgValues(argList, parentVm, args[0]);
                            fn.apply(parentVm, argVals);
                        }
                    }
                };
                if (typeof instance.$on === 'function') instance.$on(evt, handler);
            });
        });

        const renders = buildSlotRenders();
        Object.keys(renders).forEach(name => {
            instance.$scopedSlots[name] = renders[name];
            instance.$slots[name] = () => renders[name]({});
        });

        if (node.hasAttribute('ref')) {
            const refName = node.getAttribute('ref');
            if (refName) {
                if (!parentVm.$refs) parentVm.$refs = {};
                parentVm.$refs[refName] = instance;
            }
        }

        const el = createRootElement(instance.$template, instance.$id);
        if (!el) return;
        instance.$el = el;

        if (instance.$options.beforeMount) instance.$options.beforeMount.call(instance);
        new Compiler(instance, el);
        // ★ 应用组件标签上的外壳指令到组件根元素（v-show / :style / :class）
        this.applyShellDirectives(el, shellDirectives, parentVm);
        if (instance.$options.mounted) instance.$options.mounted.call(instance);

        if (node.parentNode) {
            node.parentNode.replaceChild(el, node);
        } else {
            // ★ 节点已被外层移除（如 v-if/v-for 切换），把编译后的 el 暂存，
            //   由外层 _compileDetached 提取。静默处理，不再刷警告。
            node.__compiledEl = el;
        }
    }
}