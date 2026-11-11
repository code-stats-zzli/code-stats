/**
 * 全局消息/通知（唯一实现）
 * Message / Notification 共用容器创建逻辑
 */
const MESSAGE_TYPES = {
    info: '#0066ff',
    success: '#22c55e',
    warning: '#f59e0b',
    error: '#ef4444'
};

function ensureContainer(id, cssText) {
    let c = document.getElementById(id);
    if (!c) {
        c = document.createElement('div');
        c.id = id;
        c.style.cssText = cssText;
        document.body.appendChild(c);
    }
    return c;
}

function autoRemove(el, duration) {
    setTimeout(() => {
        el.style.transition = 'opacity .3s';
        el.style.opacity = 0;
        setTimeout(() => el.remove(), 300);
    }, duration);
}

export const Message = {
    show(text, type = 'info', duration = 3000) {
        const c = ensureContainer('__sv_msg__',
            'position:fixed;top:20px;left:50%;transform:translateX(-50%);z-index:99999;' +
            'display:flex;flex-direction:column;gap:8px;align-items:center;pointer-events:none');
        const el = document.createElement('div');
        el.textContent = text;
        el.style.cssText =
            'padding:10px 18px;border-radius:8px;color:#fff;font-size:14px;' +
            'box-shadow:0 4px 16px rgba(0,0,0,.2);pointer-events:auto;' +
            'background:' + (MESSAGE_TYPES[type] || MESSAGE_TYPES.info) + ';';
        c.appendChild(el);
        autoRemove(el, duration);
    },
    info(t, d) { this.show(t, 'info', d); },
    success(t, d) { this.show(t, 'success', d); },
    warning(t, d) { this.show(t, 'warning', d); },
    error(t, d) { this.show(t, 'error', d); }
};

export const Notification = {
    show({ title, message, type = 'info', duration = 4000 } = {}) {
        const c = ensureContainer('__sv_notify__',
            'position:fixed;top:20px;right:20px;z-index:99999;display:flex;flex-direction:column;gap:8px');
        const el = document.createElement('div');
        el.innerHTML =
            '<div style="font-weight:600;margin-bottom:4px;">' + (title || '') + '</div>' +
            '<div style="font-size:13px;opacity:.9;">' + (message || '') + '</div>';
        el.style.cssText =
            'padding:12px 18px;border-radius:10px;color:#fff;min-width:260px;' +
            'box-shadow:0 8px 24px rgba(0,0,0,.2);' +
            'background:' + (MESSAGE_TYPES[type] || MESSAGE_TYPES.info) + ';';
        c.appendChild(el);
        autoRemove(el, duration);
    }
};

/** 兼容 utils/index.js#toast 的旧调用 */
export function toast(msg, type = 'info', duration = 2500) {
    Message.show(msg, type, duration);
}