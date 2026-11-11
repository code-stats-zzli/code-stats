/**
 * 极简事件总线
 * 用途：跨组件通信（例如 ProjectAssistant 通知 Intro 刷新、SysParams 通知 SysLog 重载等）
 *
 * 用法：
 *   import { bus } from '../utils/bus.js';
 *   const off = bus.on('event:name', handler);
 *   bus.emit('event:name', payload);
 *   off();
 */

class EventBus {
    constructor() {
        this._events = new Map();
    }

    on(name, fn) {
        if (typeof fn !== 'function') {
            console.warn('[bus] handler 必须是函数');
            return () => {};
        }
        if (!this._events.has(name)) {
            this._events.set(name, new Set());
        }
        this._events.get(name).add(fn);
        return () => this.off(name, fn);
    }

    once(name, fn) {
        const wrapper = (payload) => {
            this.off(name, wrapper);
            try {
                fn(payload);
            } catch (e) {
                console.error('[bus] once handler error:', e);
            }
        };
        return this.on(name, wrapper);
    }

    off(name, fn) {
        if (!this._events.has(name)) return;
        if (!fn) {
            this._events.delete(name);
            return;
        }
        this._events.get(name).delete(fn);
        if (this._events.get(name).size === 0) {
            this._events.delete(name);
        }
    }

    emit(name, payload) {
        if (!this._events.has(name)) return;
        const handlers = Array.from(this._events.get(name));
        handlers.forEach(fn => {
            try {
                fn(payload);
            } catch (e) {
                console.error('[bus] handler error:', e);
            }
        });
    }

    clear(name) {
        if (name) {
            this._events.delete(name);
        } else {
            this._events.clear();
        }
    }

    listeners(name) {
        return this._events.has(name) ? this._events.get(name).size : 0;
    }
}

export const bus = new EventBus();
export default bus;