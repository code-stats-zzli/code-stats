import { Dep, pushTarget, popTarget } from './Dep.js';
import { queueWatcher } from './Scheduler.js';
import { parsePath, isObject, remove } from './utils.js';
let _wid = 0;
export class Watcher {
    constructor(vm, expOrFn, cb, options = {}) {
        this.vm = vm;
        if (vm) { vm._watchers = vm._watchers || []; vm._watchers.push(this); }
        this.deep = !!options.deep;
        this.user = !!options.user;
        this.lazy = !!options.lazy;
        this.sync = !!options.sync;
        this.dirty = this.lazy;
        this.id = ++_wid;
        this.cb = cb;
        this.expression = typeof expOrFn === 'string' ? expOrFn : expOrFn.toString();
        this.deps = []; this.newDeps = [];
        this.depIds = new Set(); this.newDepIds = new Set();
        if (typeof expOrFn === 'string') this.getter = parsePath(expOrFn) || (() => undefined);
        else if (typeof expOrFn === 'function') this.getter = expOrFn;
        else this.getter = () => undefined;
        this.value = this.lazy ? undefined : this.get();
    }
    get() {
        pushTarget(this);
        let value;
        try { value = this.getter.call(this.vm, this.vm); }
        catch (e) { console.error('[SimpleVue] Watcher error:', this.expression, e); }
        finally { if (this.deep) traverse(value); popTarget(); this.cleanupDeps(); }
        return value;
    }
    addDep(dep) {
        const id = dep.id;
        if (!this.newDepIds.has(id)) {
            this.newDepIds.add(id);
            this.newDeps.push(dep);
            if (!this.depIds.has(id)) dep.addSub(this);
        }
    }
    cleanupDeps() {
        let i = this.deps.length;
        while (i--) { const d = this.deps[i]; if (!this.newDepIds.has(d.id)) d.removeSub(this); }
        let t = this.depIds; this.depIds = this.newDepIds; this.newDepIds = t; this.newDepIds.clear();
        t = this.deps; this.deps = this.newDeps; this.newDeps = t; this.newDeps.length = 0;
    }
    update() { if (this.lazy) this.dirty = true; else if (this.sync) this.run(); else queueWatcher(this); }
    run() {
        if (this.lazy) return;
        const v = this.get();
        if (v !== this.value || isObject(v) || this.deep) {
            const old = this.value;
            this.value = v;
            try { this.cb.call(this.vm, v, old); } catch (e) { console.error('[SimpleVue] watcher cb error:', e); }
        }
    }
    evaluate() { this.value = this.get(); this.dirty = false; }
    depend() { let i = this.deps.length; while (i--) this.deps[i].depend(); }
    teardown() {
        if (this.vm && this.vm._watchers) remove(this.vm._watchers, this);
        let i = this.deps.length;
        while (i--) this.deps[i].removeSub(this);
    }
}
function traverse(val) { _traverse(val, new Set()); }
function _traverse(val, seen) {
    if ((!Array.isArray(val) && !isObject(val)) || Object.isFrozen(val) || val instanceof Node) return;
    if (val.__ob__) { const id = val.__ob__.dep.id; if (seen.has(id)) return; seen.add(id); }
    if (Array.isArray(val)) val.forEach(v => _traverse(v, seen));
    else Object.keys(val).forEach(k => _traverse(val[k], seen));
}