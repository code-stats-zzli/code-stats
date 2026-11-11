import { Watcher } from './Watcher.js';
import { evalExpr, splitArgs, toArray } from './utils.js';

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

    /**
     * 编译元素节点
     *
     * ⚠️ 指令优先级（严格按此顺序，顺序错误会导致渲染 bug）：
     *   1. <slot>                       —— 插槽标签
     *   2. v-for                        —— 结构指令，必须先于组件（需要 clone 后编译）
     *   3. v-if / v-else-if / v-else    —— 结构指令，必须先于组件（否则条件渲染失效）
     *   4. 自定义组件                    —— 通过 _resolveComponent 查找
     *   5. v-cloak / ref / v-html / v-text / v-show / v-once
     *   6. 普通属性（@ / : / v-model）
     *   7. 递归子节点
     */
    compileElement(node) {
        // ---- 1) <slot> 标签 ----
        if (node.tagName && node.tagName.toLowerCase() === 'slot') {
            this.renderSlot(node);
            return;
        }

        // ---- 2) v-for 优先（需要 clone 节点，组件 props/事件才能被正确编译） ----
        if (node.hasAttribute('v-for')) {
            this.bindFor(node);
            return;
        }

        // ---- 3) v-if / v-else-if / v-else（必须先于组件挂载，否则条件渲染失效） ----
        if (node.hasAttribute('v-if')) {
            this.bindIf(node);
            return;
        }
        if (node.hasAttribute('v-else-if') || node.hasAttribute('v-else')) {
            // 已被前面的 bindIf 收集为分支，这里直接跳过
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

        // ---- 5) 单指令处理 ----
        if (node.hasAttribute('v-cloak')) node.removeAttribute('v-cloak');

        // 静态 ref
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
     * 插槽渲染
     * ============================================================ */
    renderSlot(slotNode) {
        const name = slotNode.getAttribute('name') || 'default';
        const scopedSlots = this.vm.$scopedSlots || {};
        const plainSlots = this.vm.$slots || {};

        // 收集 slot 上的 props（用于作用域插槽）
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
        const nodes = grab();

        if (nodes && nodes.length > 0) {
            nodes.forEach(n => parent.insertBefore(n, slotNode));
            parent.removeChild(slotNode);
            return;
        }

        // fallback：slot 原生内容，回到当前作用域编译
        const frag = document.createDocumentFragment();
        toArray(slotNode.childNodes).forEach(c => frag.appendChild(c));
        parent.replaceChild(frag, slotNode);
        toArray(frag.childNodes).forEach(c => {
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

        const m = expr.match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
        if (!m) return;
        const methodName = m[1];
        const rawArgs = m[2] ? m[2].trim() : '';
        const argList = rawArgs ? splitArgs(rawArgs) : null;

        const listener = (e) => {
            if (mods.includes('stop')) e.stopPropagation();
            if (mods.includes('prevent')) e.preventDefault();
            if (mods.includes('self') && e.target !== node) return;

            // 向上查找真正的组件实例
            let ctx = this.vm;
            while (ctx && !ctx.$options) ctx = Object.getPrototypeOf(ctx);
            if (!ctx) ctx = this.vm;

            const fn = ctx[methodName] || (ctx.$methods && ctx.$methods[methodName]);
            if (typeof fn !== 'function') return;

            if (!argList) {
                fn.call(ctx, e);
                return;
            }
            const args = argList.map(a => {
                if (a === '$event') return e;
                if (/^['"].*['"]$/.test(a)) return a.slice(1, -1);
                if (/^-?\d+(\.\d+)?$/.test(a)) return Number(a);
                if (a === 'true') return true;
                if (a === 'false') return false;
                if (a === 'null') return null;
                return evalExpr(a, this.vm);
            });
            try {
                fn.apply(ctx, args);
            } catch (err) {
                console.error(err);
            }
        };
        node.addEventListener(evt, listener);
    }

    /* ============================================================
     * 属性绑定（:xxx / v-bind:xxx）
     * ============================================================ */
    bindProp(node, prop, expr) {
        // class 特殊处理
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

        // style 特殊处理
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

        // 动态 ref：同时写 $refs，供 ensureMounted 取容器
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

        // 普通属性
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
     * v-if / v-else-if / v-else
     * ============================================================ */
    bindIf(node) {
        const parent = node.parentNode;
        const ph = document.createComment('v-if');
        parent.insertBefore(ph, node);

        // 收集分支
        const branches = [];
        let cur = node;
        branches.push({ node: cur, cond: cur.getAttribute('v-if') });
        cur.removeAttribute('v-if');
        let sib = cur.nextElementSibling;
        while (sib) {
            if (sib.hasAttribute('v-else-if')) {
                branches.push({ node: sib, cond: sib.getAttribute('v-else-if') });
                sib.removeAttribute('v-else-if');
                sib = sib.nextElementSibling;
            } else if (sib.hasAttribute('v-else')) {
                branches.push({ node: sib, cond: null });
                sib.removeAttribute('v-else');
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
                    // 使用临时包裹节点防止组件替换后脱离 DOM
                    const tempWrap = document.createElement('div');
                    tempWrap.appendChild(nodeToInsert);
                    this.compile(nodeToInsert);
                    nodeToInsert = tempWrap.firstElementChild || nodeToInsert;
                    chosen.compiledNode = nodeToInsert;
                } else {
                    nodeToInsert = chosen.compiledNode || chosen.node;
                }

                nodeToInsert.__vif_source = chosen;
                parent.insertBefore(nodeToInsert, ph.nextSibling);
                activeNode = nodeToInsert;
            }
        };

        // 先把所有分支节点从 DOM 中摘出来（因为此时它们还是原始节点）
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
                    // 复用旧节点：更新作用域中的数据（让依赖的 watcher 通知刷新）
                    entry.scope[parsed.alias] = item;
                    if (parsed.index) entry.scope[parsed.index] = idx;
                    el = entry.el;
                } else {
                    el = template.cloneNode(true);
                    const scope = this.createScope(parsed, item, idx);

                    // 使用临时容器防组件替换脱离
                    const tempWrap = document.createElement('div');
                    tempWrap.appendChild(el);
                    this.compileWithScope(el, scope);
                    el = tempWrap.firstElementChild || el;

                    entry = { el, scope };
                    cache.set(key, entry);
                }
                newEls.push(el);
            });

            // 移除旧节点
            cache.forEach((entry, k) => {
                if (!newSet.has(k) && entry.el.parentNode) {
                    entry.el.parentNode.removeChild(entry.el);
                    cache.delete(k);
                }
            });

            // 插入新节点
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
     * 子组件挂载
     * ============================================================ */
    mountChildComponent(node, def) {
        const parentVm = this.vm;

        // ---- 1) 收集 slot ----
        const staticProps = {};
        const dynamicProps = [];
        const listeners = {};
        const scopedSlotsDefs = {};
        const plainSlotNodes = [];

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
                toArray(child.childNodes).forEach(c => plainSlotNodes.push(c));
            } else if (child.nodeType === 1) {
                plainSlotNodes.push(child);
            } else if (child.nodeType === 3 && child.textContent.trim()) {
                plainSlotNodes.push(child);
            }
        });

        // ---- 2) 解析属性 ----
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
            } else if (n.startsWith(':') || n.startsWith('v-bind:')) {
                const key = n.startsWith(':') ? n.slice(1) : n.slice(7);
                dynamicProps.push({ key, expr: v });
            } else if (!n.startsWith('v-') && !n.startsWith('data-') && !n.startsWith('aria-')
                && n !== 'key' && n !== 'slot' && n !== 'ref') {
                // 静态属性
                let val = v;
                if (v === '') val = true;
                else if (v === 'true') val = true;
                else if (v === 'false') val = false;
                staticProps[n] = val;
            }
        });

        // ---- 3) 生成 slot 渲染函数（父作用域） ----
        const buildSlotRenders = () => {
            const renders = {};

            // 默认插槽 / 具名插槽
            if (plainSlotNodes.length > 0) {
                renders.default = () => {
                    const frag = document.createDocumentFragment();
                    plainSlotNodes.forEach(n => {
                        const cloned = n.cloneNode(true);
                        frag.appendChild(cloned);
                        if (cloned.nodeType === 1) {
                            toArray(cloned.attributes).forEach(a => this.bindAttribute(cloned, a));
                            toArray(cloned.childNodes).forEach(c => this.compile(c));
                        } else if (cloned.nodeType === 3) {
                            this.compileText(cloned);
                        }
                    });
                    return frag;
                };
            }

            // 作用域插槽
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
                    toArray(tmpl.childNodes).forEach(c => {
                        const cloned = c.cloneNode(true);
                        frag.appendChild(cloned);
                        if (cloned.nodeType === 1) {
                            toArray(cloned.attributes).forEach(a => this.bindAttribute(cloned, a));
                            toArray(cloned.childNodes).forEach(c2 => this.compile(c2));
                        } else if (cloned.nodeType === 3) {
                            this.compileText(cloned);
                        }
                    });
                    return frag;
                };
            });
            return renders;
        };

        // ---- 4) 归一化构造函数（plain object → 工厂函数） ----
        let Ctor = def;
        if (typeof Ctor !== 'function') {
            const ComponentCtor = (parentVm && parentVm.constructor) || null;
            const obj = Ctor;
            Ctor = ComponentCtor
                ? function () { return new ComponentCtor(obj); }
                : function () { return obj; };
        }

        // ---- 5) 实例化 ----
        let instance;
        try {
            instance = new Ctor();
        } catch (e) {
            console.error('[Compiler] 子组件实例化失败:', e);
            return;
        }

        // 兜底：如果 Ctor 返回了 plain object（没有 $template），用 Component 包一层
        if (instance && typeof instance.$template === 'undefined') {
            const ComponentCtor = (parentVm && parentVm.constructor) || null;
            if (ComponentCtor && (instance.template || instance.data)) {
                try { instance = new ComponentCtor(instance); }
                catch (e) { return; }
            }
        }
        if (!instance || typeof instance.$template === 'undefined') return;

        // ---- 6) 建立父子关系 ----
        instance.$parent = parentVm;
        instance.$slots = instance.$slots || {};
        instance.$scopedSlots = instance.$scopedSlots || {};

        // ---- 7) 静态 props ----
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

        // ---- 8) 动态 props（含响应式） ----
        dynamicProps.forEach(({ key, expr }) => {
            const initVal = evalExpr(expr, parentVm);
            setProp(instance, key, initVal);
            new Watcher(parentVm, expr, (nv) => {
                setProp(instance, key, nv);
            });
        });

        // ---- 9) 事件转发 ----
        Object.keys(listeners).forEach(evt => {
            listeners[evt].forEach(spec => {
                const handler = (...args) => {
                    if (spec.type === 'model') {
                        this.setModel(spec.expr, args[0]);
                    } else {
                        const m = spec.expr.match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
                        if (!m) return;
                        const fnName = m[1];
                        const rawArgs = m[2] ? m[2].trim() : '';
                        const fn = parentVm[fnName] || (parentVm.$methods && parentVm.$methods[fnName]);
                        if (typeof fn !== 'function') return;
                        if (!rawArgs) {
                            fn.apply(parentVm, args);
                        } else {
                            const argList = splitArgs(rawArgs).map(a => {
                                if (a === '$event') return args[0];
                                if (/^['"].*['"]$/.test(a)) return a.slice(1, -1);
                                if (/^-?\d+(\.\d+)?$/.test(a)) return Number(a);
                                return evalExpr(a, parentVm);
                            });
                            fn.apply(parentVm, argList);
                        }
                    }
                };
                if (typeof instance.$on === 'function') instance.$on(evt, handler);
            });
        });

        // ---- 10) 插槽 ----
        const renders = buildSlotRenders();
        Object.keys(renders).forEach(name => {
            instance.$scopedSlots[name] = renders[name];
            instance.$slots[name] = () => renders[name]({});
        });

        // ---- 11) ref ----
        if (node.hasAttribute('ref')) {
            const refName = node.getAttribute('ref');
            if (refName) {
                if (!parentVm.$refs) parentVm.$refs = {};
                parentVm.$refs[refName] = instance;
            }
        }

        // ---- 12) 渲染并替换节点 ----
        const wrap = document.createElement('div');
        wrap.innerHTML = instance.$template.trim();
        const el = wrap.firstElementChild;
        if (!el) return;
        el.setAttribute('data-v', instance.$id);
        instance.$el = el;

        if (instance.$options.beforeMount) instance.$options.beforeMount.call(instance);
        new Compiler(instance, el);
        if (instance.$options.mounted) instance.$options.mounted.call(instance);

        node.parentNode.replaceChild(el, node);
    }
}