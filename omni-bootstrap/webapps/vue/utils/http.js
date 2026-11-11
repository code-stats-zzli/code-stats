/**
 * HTTP 请求封装：自动附加 context path、错误处理、JSON 便捷方法
 */

export function getContextPath() {
    const parts = window.location.pathname.split('/');
    return (parts.length > 1 && parts[1]) ? '/' + parts[1] : '';
}
export const CONTEXT_PATH = getContextPath();

export function apiUrl(path) {
    return CONTEXT_PATH + (path.startsWith('/') ? path : '/' + path);
}

export class HttpError extends Error {
    constructor(message, status, body) {
        super(message);
        this.status = status;
        this.body = body;
    }
}

async function handle(resp) {
    const ct = resp.headers.get('content-type') || '';
    let data;
    if (ct.includes('application/json')) {
        data = await resp.json();
    } else {
        data = await resp.text();
    }
    if (!resp.ok) {
        const msg = (data && typeof data === 'object' && data.error)
            ? data.error : `HTTP ${resp.status} ${resp.statusText}`;
        throw new HttpError(msg, resp.status, data);
    }
    return data;
}

export async function get(path, params) {
    let url = apiUrl(path);
    if (params) {
        const qs = new URLSearchParams(params).toString();
        url += (url.includes('?') ? '&' : '?') + qs;
    }
    return handle(await fetch(url, { cache: 'no-store' }));
}

export async function post(path, body, opts = {}) {
    const headers = { 'Content-Type': 'application/json; charset=UTF-8', ...(opts.headers || {}) };
    return handle(await fetch(apiUrl(path), {
        method: 'POST',
        headers,
        body: body == null ? undefined : JSON.stringify(body)
    }));
}

export async function postForm(path, formData) {
    return handle(await fetch(apiUrl(path), { method: 'POST', body: formData }));
}

export async function downloadFile(path, filename) {
    const resp = await fetch(apiUrl(path));
    if (!resp.ok) throw new HttpError('下载失败', resp.status);
    const blob = await resp.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename || 'download';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(() => URL.revokeObjectURL(url), 2000);
}

/* ============ 轮询辅助 ============ */
export class Poller {
    constructor(fn, interval = 2000) {
        this.fn = fn;
        this.interval = interval;
        this.timer = null;
        this.running = false;
    }
    start() {
        if (this.running) return;
        this.running = true;
        const tick = async () => {
            if (!this.running) return;
            try { await this.fn(); }
            catch (e) { console.warn('[Poller] 轮询异常', e); }
            if (this.running) this.timer = setTimeout(tick, this.interval);
        };
        tick();
    }
    stop() {
        this.running = false;
        if (this.timer) { clearTimeout(this.timer); this.timer = null; }
    }
    setInterval(ms) { this.interval = ms; }
}