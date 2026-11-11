import { isObject, isPlainObject, hasOwn, def } from './utils.js';
import { Dep } from './Dep.js';

const arrayProto = Array.prototype;
export const arrayMethods = Object.create(arrayProto);
['push', 'pop', 'shift', 'unshift', 'splice', 'sort', 'reverse'].forEach(m => {
    const orig = arrayProto[m];
    def(arrayMethods, m, function (...args) {
        const result = orig.apply(this, args);
        const ob = this.__ob__;
        let inserted;
        if (m === 'push' || m === 'unshift') inserted = args;
        else if (m === 'splice') inserted = args.slice(2);
        if (inserted) ob.observeArray(inserted);
        ob.dep.notify();
        return result;
    });
});

export class Observer {
    constructor(value) {
        this.value = value;
        this.dep = new Dep();
        def(value, '__ob__', this);
        if (Array.isArray(value)) { Object.setPrototypeOf(value, arrayMethods); this.observeArray(value); }
        else this.walk(value);
    }
    walk(obj) { Object.keys(obj).forEach(k => defineReactive(obj, k)); }
    observeArray(items) { items.forEach(i => observe(i)); }
}
export function observe(v) {
    if (!isObject(v)) return;
    if (hasOwn(v, '__ob__') && v.__ob__ instanceof Observer) return v.__ob__;
    if ((Array.isArray(v) || isPlainObject(v)) && Object.isExtensible(v)) return new Observer(v);
}
export function defineReactive(obj, key, val, shallow) {
    const dep = new Dep();
    const desc = Object.getOwnPropertyDescriptor(obj, key);
    if (desc && desc.configurable === false) return;
    const getter = desc && desc.get, setter = desc && desc.set;
    if ((!getter || setter) && arguments.length === 2) val = obj[key];
    let childOb = !shallow && observe(val);
    Object.defineProperty(obj, key, {
        enumerable: true, configurable: true,
        get() {
            const v = getter ? getter.call(obj) : val;
            if (Dep.target) {
                dep.depend();
                if (childOb) { childOb.dep.depend(); if (Array.isArray(v)) v.forEach(e => e && e.__ob__ && e.__ob__.dep.depend()); }
            }
            return v;
        },
        set(nv) {
            const v = getter ? getter.call(obj) : val;
            if (nv === v || (nv !== nv && v !== v)) return;
            if (getter && !setter) return;
            if (setter) setter.call(obj, nv); else val = nv;
            childOb = !shallow && observe(nv);
            dep.notify();
        }
    });
}
export function set(target, key, val) {
    if (Array.isArray(target) && !isNaN(parseInt(key))) { target.length = Math.max(target.length, key); target.splice(key, 1, val); return val; }
    if (key in target && !(key in Object.prototype)) { target[key] = val; return val; }
    const ob = target.__ob__;
    if (!ob) { target[key] = val; return val; }
    defineReactive(ob.value, key, val); ob.dep.notify(); return val;
}
export function del(target, key) {
    if (Array.isArray(target)) { target.splice(key, 1); return; }
    const ob = target.__ob__;
    if (!hasOwn(target, key)) return;
    delete target[key]; if (ob) ob.dep.notify();
}