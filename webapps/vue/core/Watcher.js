import { pushTarget, popTarget } from './Dep.js';
import { queueWatcher } from './Scheduler.js';
import { isObject, remove } from './utils.js';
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
        if (typeof expOrFn === 'function') this.getter = expOrFn;
        else if (typeof expOrFn === 'string') {
            const segs = expOrFn.split('.');
            this.getter = function (obj) { let o = obj; for (let i = 0; i < segs.length; i++) { if (!o) return; o = o[segs[i]]; } return o; };
        } else this.getter = () => undefined;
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
    update() { if (this.lazy) this.dirty = true; else if (this.sync) this.run(); else queueWatcher(this); }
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
    teardown() { let i = this.deps.length; while (i--) this.deps[i].removeSub(this); if (this.vm._watchers) remove(this.vm._watchers, this); }
}
function traverse(val) { _t(val, new Set()); }
function _t(val, seen) {
    if (!isObject(val) || Object.isFrozen(val) || val instanceof Node) return;
    if (val.__ob__) { const id = val.__ob__.dep.id; if (seen.has(id)) return; seen.add(id); }
    if (Array.isArray(val)) val.forEach(v => _t(v, seen));
    else Object.keys(val).forEach(k => _t(val[k], seen));
}