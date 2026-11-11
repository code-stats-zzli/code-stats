/**
 * 极简路由（可选，用于单页应用改造）
 * 支持 hash / history 两种模式；支持通配符 *；支持 beforeEach 守卫
 */

export class Router {
    constructor(opts = {}) {
        this.mode = opts.mode || 'hash';
        this.routes = opts.routes || [];
        this.beforeEach = opts.beforeEach || null;
        this.current = { path: '/', query: {}, route: null };
        this._handlers = [];
        this._started = false;
        this._onPopState = () => this._resolve();
        this._onHashChange = () => this._resolve();
    }

    addRoutes(routes) {
        this.routes.push(...routes);
        return this;
    }

    onChange(handler) {
        this._handlers.push(handler);
        return () => {
            const i = this._handlers.indexOf(handler);
            if (i >= 0) this._handlers.splice(i, 1);
        };
    }

    push(path) {
        if (this.mode === 'hash') {
            window.location.hash = '#' + path;
        } else {
            try { history.pushState(null, '', path); } catch (e) { window.location.hash = '#' + path; }
            this._resolve();
        }
    }

    replace(path) {
        if (this.mode === 'hash') {
            const url = window.location.href.split('#')[0] + '#' + path;
            window.location.replace(url);
        } else {
            try { history.replaceState(null, '', path); } catch (e) {}
            this._resolve();
        }
    }

    back() { window.history.back(); }

    start() {
        if (this._started) return;
        this._started = true;
        if (this.mode === 'hash') {
            window.addEventListener('hashchange', this._onHashChange);
        } else {
            window.addEventListener('popstate', this._onPopState);
        }
        this._resolve();
    }

    stop() {
        window.removeEventListener('hashchange', this._onHashChange);
        window.removeEventListener('popstate', this._onPopState);
        this._started = false;
    }

    _parseUrl() {
        let full;
        if (this.mode === 'hash') {
            full = window.location.hash.slice(1) || '/';
        } else {
            full = window.location.pathname + window.location.search;
        }
        const [path, qs] = full.split('?');
        const query = {};
        if (qs) {
            qs.split('&').forEach(p => {
                if (!p) return;
                const [k, v] = p.split('=');
                query[decodeURIComponent(k)] = decodeURIComponent(v || '');
            });
        }
        return { path: path || '/', query };
    }

    _match(path) {
        return this.routes.find(r => r.path === path)
            || this.routes.find(r => r.path === '*')
            || null;
    }

    _resolve() {
        const { path, query } = this._parseUrl();
        const route = this._match(path);
        const to = { path, query, route, params: {} };
        const proceed = () => {
            this.current = to;
            this._handlers.forEach(h => { try { h(to); } catch (e) { console.error(e); } });
        };
        if (this.beforeEach) {
            try {
                const r = this.beforeEach(to, this.current, proceed);
                // 支持异步守卫
                if (r && typeof r.then === 'function') r.then(() => {}).catch(() => {});
            } catch (e) {
                console.error('[Router] beforeEach 异常', e);
                proceed();
            }
        } else {
            proceed();
        }
    }
}

export function createRouter(opts) { return new Router(opts); }