import { Dep, pushTarget, popTarget } from './Dep.js';
import { queueWatcher } from './Scheduler.js';
import { isObject, remove } from './utils.js';

// ★ 判断是否为纯属性路径（tabs / activeTab / a.b.c）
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
        // ★ computed 依赖传播：computed watcher 通过这个 dep 通知依赖它的渲染 watcher
        this.dep = new Dep();

        if (typeof expOrFn === 'function') {
            this.getter = expOrFn;
        } else if (typeof expOrFn === 'string') {
            const expr = expOrFn.trim();

            if (SIMPLE_PATH_RE.test(expr)) {
                // —— 纯属性路径：走原逻辑 ——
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
        if (this.lazy) {
            // ★ 关键修复：computed 依赖变化时，除了标记 dirty，
            //   还必须通知订阅了本 computed 的 watcher（渲染 watcher）重新求值。
            //   原实现只设 dirty=true，导致 v-for/v-text 里引用 computed 的
            //   异步数据加载后 DOM 不更新（根因）。
            this.dirty = true;
            this.dep.notify();
        }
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

    depend() {
        // ★ 让当前正在求值的 watcher 订阅本 computed watcher 的 dep，
        //   这样 computed 变化时能通过 dep.notify() 传播过去。
        if (Dep.target) this.dep.depend();
        let i = this.deps.length; while (i--) this.deps[i].depend();
    }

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