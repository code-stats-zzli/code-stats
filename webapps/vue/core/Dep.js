import { remove } from './utils.js';
let _depId = 0;
export class Dep {
    constructor() { this.id = _depId++; this.subs = []; }
    addSub(s) { this.subs.push(s); }
    removeSub(s) { remove(this.subs, s); }
    depend() { if (Dep.target) Dep.target.addDep(this); }
    notify() { const subs = this.subs.slice(); for (let i = 0; i < subs.length; i++) subs[i].update(); }
}
Dep.target = null;
const _stack = [];
export function pushTarget(w) { _stack.push(w); Dep.target = w; }
export function popTarget() { _stack.pop(); Dep.target = _stack[_stack.length - 1]; }