/**
 * Face 应用路由（hash 模式）
 * 支持两级： #tab  或  #tab/sub
 *
 * 用法：
 *   import { Router } from './router.js';
 *   Router.onChange(({ tab, sub }) => { ... });
 *   Router.start();
 *   Router.push('database', 'dbclient');
 */

export const Router = {
    _listeners: [],
    _current: { tab: 'intro', sub: null },
    _started: false,

    parse() {
        const raw = window.location.hash.replace(/^#\/?/, '');
        if (!raw) return { tab: 'intro', sub: null };
        const parts = raw.split('/').filter(Boolean);
        return {
            tab: parts[0] || 'intro',
            sub: parts[1] || null
        };
    },

    push(tab, sub) {
        const target = sub ? `#${tab}/${sub}` : `#${tab}`;
        if (window.location.hash === target) {
            this._notify(this.parse());
            return;
        }
        window.location.hash = target;
    },

    replace(tab, sub) {
        const target = sub ? `#${tab}/${sub}` : `#${tab}`;
        const url = window.location.pathname + window.location.search + target;
        try {
            history.replaceState(null, '', url);
            this._notify(this.parse());
        } catch (e) {
            window.location.hash = target;
        }
    },

    onChange(fn) {
        if (typeof fn !== 'function') return () => {};
        this._listeners.push(fn);
        return () => {
            const idx = this._listeners.indexOf(fn);
            if (idx >= 0) this._listeners.splice(idx, 1);
        };
    },

    _notify(state) {
        this._current = state;
        this._listeners.forEach(fn => {
            try {
                fn(state);
            } catch (e) {
                console.error('[Router] listener error:', e);
            }
        });
    },

    start() {
        if (this._started) return;
        this._started = true;
        window.addEventListener('hashchange', () => this._notify(this.parse()));
        this._notify(this.parse());
    },

    stop() {
        this._started = false;
    },

    get current() {
        return this._current;
    }
};

export default Router;