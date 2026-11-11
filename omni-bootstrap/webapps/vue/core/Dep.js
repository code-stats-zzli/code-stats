let _depId = 0;
export class Dep {
    constructor() { this.id = _depId++; this.subs = []; }
    addSub(s) { this.subs.push(s); }
    removeSub(s) { const i = this.subs.indexOf(s); if (i > -1) this.subs.splice(i, 1); }
    depend() { if (Dep.target) Dep.target.addDep(this); }
    notify() { const subs = this.subs.slice(); subs.forEach(s => s.update()); }
}
Dep.target = null;
const _stack = [];
export function pushTarget(w) { _stack.push(w); Dep.target = w; }
export function popTarget() { _stack.pop(); Dep.target = _stack[_stack.length - 1]; }