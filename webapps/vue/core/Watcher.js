// vue/core/Watcher.js
import { pushTarget, popTarget } from './Dep.js';
import { queueWatcher } from './Scheduler.js';
import { isObject, remove } from './utils.js';

// ★ 新增：判断是否为纯属性路径（tabs / activeTab / a.b.c / a.b[0] 不放这里，含 [ 视为复杂）
//    - 匹配：tabs、activeTab、a.b.c、a.b.c.d
//    - 不匹配：'{ active: x === y }'、'a + b'、'list.filter(...)'、'item.name || "-"'
const SIMPLE_PATH_RE = /^[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*$/;

let _wid = 0;
export class Watcher {
    constructor(vm, expOrFn, cb, options = {}) {
        this.vm = vm;
        this.deep = !!options.deep;
        this.lazy = !!options.lazy;
        this.user = !!options.user;
        this.sync = !!options.sync;
        this.dirty = this.lazy;
        this.id = ++_wid;
        this.cb = cb;
        this.deps = []; this.newDeps = [];
        this.depIds = new Set(); this.newDepIds = new Set();

        if (typeof expOrFn === 'function') {
            this.getter = expOrFn;
        } else if (typeof expOrFn === 'string') {
            const expr = expOrFn.trim();

            if (SIMPLE_PATH_RE.test(expr)) {
                // —— 纯属性路径：走原逻辑（无 eval 开销）——
                const segs = expr.split('.');
                this.getter = function (obj) {
                    let o = obj;
                    for (let i = 0; i < segs.length; i++) {
                        if (!o) return;
                        o = o[segs[i]];
                    }
                    return o;
                };
            } else {
                // ★ 关键修复：复杂表达式（含 ===、+、||、filter 等）走编译后求值
                //   - new Function 不继承严格模式，with 可用
                //   - 编译只做一次，避免每次 get 都重新编译
                let compiled = null;
                try {
                    compiled = new Function('vm', 'with(vm){return (' + expr + ');}');
                } catch (e) {
                    console.warn('[Watcher] 表达式编译失败:', expr, e);
                }
                if (compiled) {
                    this.getter = function (obj) {
                        try { return compiled.call(obj, obj); }
                        catch (e) { return undefined; }
                    };
                } else {
                    // 编译失败兜底：返回 undefined，不抛，避免整个渲染挂掉
                    this.getter = function () { return undefined; };
                }
            }
        } else {
            this.getter = () => undefined;
        }

        this.value = this.lazy ? undefined : this.get();
    }

    get() {
        pushTarget(this);
        let v;
        try { v = this.getter.call(this.vm, this.vm); }
        catch (e) { console.warn('[Watcher] error:', e); }
        finally { if (this.deep) traverse(v); popTarget(); this.cleanupDeps(); }
        return v;
    }

    addDep(dep) {
        const id = dep.id;
        if (!this.newDepIds.has(id)) {
            this.newDepIds.add(id); this.newDeps.push(dep);
            if (!this.depIds.has(id)) dep.addSub(this);
        }
    }

    cleanupDeps() {
        let i = this.deps.length;
        while (i--) { const d = this.deps[i]; if (!this.newDepIds.has(d.id)) d.removeSub(this); }
        let t = this.depIds; this.depIds = this.newDepIds; this.newDepIds = t; this.newDepIds.clear();
        t = this.deps; this.deps = this.newDeps; this.newDeps = t; this.newDeps.length = 0;
    }

    update() {
        if (this.lazy) this.dirty = true;
        else if (this.sync) this.run();
        else queueWatcher(this);
    }

    run() {
        if (this.lazy) return;
        const v = this.get();
        if (v !== this.value || isObject(v) || this.deep) {
            const old = this.value; this.value = v;
            try { this.cb.call(this.vm, v, old); } catch (e) { console.error('[Watcher] cb', e); }
        }
    }

    evaluate() { this.value = this.get(); this.dirty = false; }

    depend() { let i = this.deps.length; while (i--) this.deps[i].depend(); }

    teardown() {
        let i = this.deps.length;
        while (i--) this.deps[i].removeSub(this);
        if (this.vm._watchers) remove(this.vm._watchers, this);
    }
}

function traverse(val) { _t(val, new Set()); }
function _t(val, seen) {
    if (!isObject(val) || Object.isFrozen(val) || val instanceof Node) return;
    if (val.__ob__) { const id = val.__ob__.dep.id; if (seen.has(id)) return; seen.add(id); }
    if (Array.isArray(val)) val.forEach(v => _t(v, seen));
    else Object.keys(val).forEach(k => _t(val[k], seen));
}