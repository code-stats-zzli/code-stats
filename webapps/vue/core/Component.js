import { observe } from './Observer.js';
import { defineReactive } from './Observer.js';
import { Compiler } from './Compiler.js';
import { StyleManager } from './StyleManager.js';
import { Watcher } from './Watcher.js';
import { nextTick } from './Scheduler.js';
import { set, del } from './Observer.js';
import { nextUid, isFunction, isObject, noop, def } from './utils.js';

export class Component {
    constructor(options) {
        this.$options = options;
        this.$methods = options.methods || {};
        this.$template = options.template || '';
        this.$style = options.style;
        this.$id = nextUid();
        this.$props = options.props || {};
        this.$emit = this.$emit.bind(this);
        this.$nextTick = nextTick.bind(this);
        this.$set = set;
        this.$delete = del;
        this.$refs = {};
        this._events = {};
        this._isDestroyed = false;

        const rawData = options.data ? options.data.call(this) : {};
        this.$data = observe(rawData);
        this._proxyData();
        this._bindMethods();
        this._initComputed();
        this._initWatch();

        if (this.$style) StyleManager.inject(this.$id, this.$style);
        if (options.created) options.created.call(this);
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
        this._computedWatchers = {};
        Object.keys(computed).forEach(key => {
            const userDef = computed[key];
            const getter = isFunction(userDef) ? userDef : userDef.get;
            const setter = isFunction(userDef) ? noop : userDef.set;
            this._computedWatchers[key] = new Watcher(this, getter || noop, noop, { lazy: true });
            Object.defineProperty(this, key, {
                enumerable: true, configurable: true,
                get: () => {
                    const w = this._computedWatchers[key];
                    if (w.dirty) w.evaluate();
                    if (Watcher.target) w.depend();
                    return w.value;
                },
                set: setter ? v => setter.call(this, v) : noop
            });
        });
    }

    _initWatch() {
        const watch = this.$options.watch;
        if (!watch) return;
        Object.keys(watch).forEach(expOrFn => {
            let handler = watch[expOrFn];
            let opts = {};
            if (typeof handler === 'string') handler = this[handler];
            else if (isObject(handler)) { opts = handler; handler = handler.handler; if (typeof handler === 'string') handler = this[handler]; }
            const cb = handler.bind(this);
            if (opts.immediate) cb(this[expOrFn]);
            new Watcher(this, expOrFn, cb, { deep: !!opts.deep, user: true });
        });
    }

    mount(selector) {
        const container = typeof selector === 'string' ? document.querySelector(selector) : selector;
        if (!container) throw new Error('挂载容器不存在: ' + selector);
        this.$el = this._renderTemplate();
        container.appendChild(this.$el);
        if (this.$options.beforeMount) this.$options.beforeMount.call(this);
        new Compiler(this, this.$el);
        if (this.$options.mounted) this.$options.mounted.call(this);
        return this;
    }

    _renderTemplate() {
        const wrap = document.createElement('div');
        wrap.innerHTML = this.$template.trim();
        const el = wrap.firstElementChild;
        el.setAttribute('data-v', this.$id);
        return el;
    }

    $emit(event, ...args) {
        const handlers = this._events[event];
        if (handlers) handlers.forEach(h => { try { h.apply(this, args); } catch (e) { console.error(e); } });
        // 冒泡到父组件
        const parent = this.$parent;
        if (parent && parent.$emit) {
            const onName = 'on' + event.charAt(0).toUpperCase() + event.slice(1);
            if (parent[onName] || (parent.$methods && parent.$methods[onName])) {
                (parent[onName] || parent.$methods[onName]).apply(parent, args);
            }
            parent.$emit(event, ...args);
        }
    }

    $on(event, handler) {
        (this._events[event] = this._events[event] || []).push(handler);
    }

    $off(event, handler) {
        if (!handler) delete this._events[event];
        else { const i = (this._events[event] || []).indexOf(handler); if (i >= 0) this._events[event].splice(i, 1); }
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