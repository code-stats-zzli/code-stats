import { observe, defineReactive, set, del } from './Observer.js';
import { Compiler } from './Compiler.js';
import { StyleManager } from './StyleManager.js';
import { Dep } from './Dep.js';
import { Watcher } from './Watcher.js';
import { nextTick } from './Scheduler.js';
import { nextUid, isFunction, isObject, noop } from './utils.js';

export class Component {
    constructor(options) {
        this.$options = options || {};
        this.$methods = this.$options.methods || {};
        this.$template = this.$options.template || '<div></div>';
        this.$style = this.$options.style;
        this.$id = nextUid();
        this.$props = this.$options.props || {};
        this.$emit = this.$emit.bind(this);
        this.$nextTick = nextTick.bind(this);
        this.$set = set;
        this.$delete = del;
        this.$refs = {};
        this.$slots = {};             // 默认 / 具名插槽渲染函数
        this.$scopedSlots = {};       // 作用域插槽渲染函数
        this.$slotProps = {};         // 当前插槽收到的 props
        this._events = {};
        this._watchers = [];
        this._computedWatchers = {};
        this._isDestroyed = false;

        // ★ 局部组件归一化：Pascal / kebab / 全小写都能命中
        this._localComponents = {};
        const localComps = this.$options.components || {};
        Object.keys(localComps).forEach(k => {
            const def = localComps[k];
            this._localComponents[k.toLowerCase()] = def;
            const kebab = k.replace(/([A-Z])/g, c => '-' + c.toLowerCase()).toLowerCase();
            this._localComponents[kebab] = def;
        });

        // ★ resolver：plain object 一律包成工厂函数
        this._resolveComponent = (tag) => {
            const name = String(tag || '').toLowerCase();
            const def = this._localComponents[name] || Component.globalComponents[name];
            if (!def) return null;
            if (typeof def !== 'function') {
                return function () { return new Component(def); };
            }
            return def;
        };

        const rawData = this.$options.data ? this.$options.data.call(this) : {};
        // ★ 修复：仅触发响应式监听，$data 必须保留原对象引用，否则会导致属性无法正确代理
        observe(rawData);
        this.$data = rawData;

        this._proxyData();
        this._bindMethods();
        this._initComputed();
        this._initWatch();
        if (this.$style) StyleManager.inject(this.$id, this.$style);
        if (this.$options.created) this.$options.created.call(this);
    }

    _proxyData() {
        Object.keys(this.$data).forEach(key => {
            if (!(key in this)) {
                Object.defineProperty(this, key, {
                    enumerable: true, configurable: true,
                    get: () => this.$data[key],
                    set: v => { this.$data[key] = v; }
                });
            }
        });
    }

    _bindMethods() {
        Object.keys(this.$methods).forEach(k => { this[k] = this.$methods[k].bind(this); });
    }

    _initComputed() {
        const computed = this.$options.computed;
        if (!computed) return;
        Object.keys(computed).forEach(key => {
            const ud = computed[key];
            const getter = isFunction(ud) ? ud : ud.get;
            const setter = isFunction(ud) ? noop : ud.set;
            this._computedWatchers[key] = new Watcher(this, getter || noop, noop, { lazy: true });
            Object.defineProperty(this, key, {
                enumerable: true, configurable: true,
                get: () => {
                    const w = this._computedWatchers[key];
                    if (w.dirty) w.evaluate();
                    // ★ 关键修复：Dep.target 才是当前正在求值的 watcher，
                    //   原代码误用 Watcher.target（永远是 undefined），
                    //   导致 computed 从未被渲染 watcher 订阅，异步数据更新后视图不刷新。
                    if (Dep.target) w.depend();
                    return w.value;
                },
                set: setter ? v => setter.call(this, v) : noop
            });
        });
    }

    _initWatch() {
        const watch = this.$options.watch;
        if (!watch) return;
        Object.keys(watch).forEach(exp => {
            let h = watch[exp]; let opts = {};
            if (typeof h === 'string') h = this[h];
            else if (isObject(h)) { opts = h; h = h.handler; if (typeof h === 'string') h = this[h]; }
            if (typeof h !== 'function') return;
            const cb = h.bind(this);
            if (opts.immediate) cb(this[exp]);
            new Watcher(this, exp, cb, { deep: !!opts.deep, user: true });
        });
    }

    mount(selector) {
        const container = typeof selector === 'string' ? document.querySelector(selector) : selector;
        if (!container) throw new Error('Mount container not found: ' + selector);
        this.$el = this.render();
        container.appendChild(this.$el);
        if (this.$options.beforeMount) this.$options.beforeMount.call(this);
        new Compiler(this, this.$el);
        if (this.$options.mounted) this.$options.mounted.call(this);
        return this;
    }

    render() {
        const wrap = document.createElement('div');
        wrap.innerHTML = this.$template.trim();
        const el = wrap.firstElementChild;
        el.setAttribute('data-v', this.$id);
        return el;
    }

    $emit(event, ...args) {
        const handlers = this._events[event];
        if (handlers) handlers.forEach(h => {
            try { h.apply(this, args); } catch (e) { console.error(e); }
        });
        const parent = this.$parent;
        if (parent && parent.$emit) {
            const onName = 'on' + event.charAt(0).toUpperCase() + event.slice(1);
            const fn = parent[onName] || (parent.$methods && parent.$methods[onName]);
            if (typeof fn === 'function') fn.apply(parent, args);
            parent.$emit(event, ...args);
        }
    }

    $on(e, h) { (this._events[e] = this._events[e] || []).push(h); }

    $off(e, h) {
        if (!h) delete this._events[e];
        else {
            const i = (this._events[e] || []).indexOf(h);
            if (i >= 0) this._events[e].splice(i, 1);
        }
    }

    $forceUpdate() { (this._watchers || []).forEach(w => w.update()); }

    $destroy() {
        if (this._isDestroyed) return;
        if (this.$options.beforeDestroy) this.$options.beforeDestroy.call(this);
        (this._watchers || []).forEach(w => w.teardown());
        if (this.$el && this.$el.parentNode) this.$el.parentNode.removeChild(this.$el);
        this._isDestroyed = true;
        if (this.$options.destroyed) this.$options.destroyed.call(this);
    }
}

Component.globalComponents = {};

/**
 * 注册组件
 * ★ 修复：不再对函数 .name 赋值（严格模式 TypeError）
 * ★ plain object 统一包成工厂；函数（工厂）原样存储
 */
Component.register = function (name, def) {
    const factory = (typeof def === 'function')
        ? def
        : function () { return new Component(def); };
    Component.globalComponents[String(name).toLowerCase()] = factory;
    return factory;
};