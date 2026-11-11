/**
 * 布局增强：UiToolbar / UiButtonGroup / initSplitter
 * UiSplitter 因 SimpleVue slot 只支持单 slot，改用 initSplitter(container) 工具函数 + CSS 类
 */

export const UiToolbar = {
    name: 'ui-toolbar',
    props: {
        title: { type: String, default: '' },
        icon: { type: String, default: '' },
        sticky: { type: Boolean, default: false }
    },
    template: `
    <div class="sv-toolbar" :class="{'sv-toolbar-sticky': sticky}">
        <div class="sv-toolbar-left" v-if="title || icon">
            <span v-if="icon" class="sv-toolbar-icon">{{icon}}</span>
            <span v-if="title" class="sv-toolbar-title">{{title}}</span>
        </div>
        <div class="sv-toolbar-right"><slot></slot></div>
    </div>`,
    style: `
    .sv-toolbar{display:flex;align-items:center;justify-content:space-between;gap:12px;padding:10px 16px;background:rgba(255,255,255,.7);backdrop-filter:blur(16px);border:1px solid rgba(0,102,255,.2);border-radius:16px;flex-wrap:wrap}
    .sv-toolbar-sticky{position:sticky;top:0;z-index:50}
    .sv-toolbar-left{display:flex;align-items:center;gap:8px;font-weight:600;color:#0066ff;font-size:15px}
    .sv-toolbar-icon{font-size:18px}
    .sv-toolbar-right{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-left:auto}
    `
};

export const UiButtonGroup = {
    name: 'ui-button-group',
    props: { size: { type: String, default: 'default' } },
    template: `<div class="sv-btn-group" :class="'sv-btn-group-' + size"><slot></slot></div>`,
    style: `
    .sv-btn-group{display:inline-flex;align-items:center;gap:6px;flex-wrap:wrap}
    .sv-btn-group-small .sv-btn{padding:3px 10px;font-size:12px}
    .sv-btn-group-large .sv-btn{padding:10px 24px;font-size:16px}
    `
};

/**
 * 初始化可拖动分割面板
 * @param {HTMLElement} container 容器（需含 2 个 .sv-splitter-pane 和 1 个 .sv-splitter-bar）
 * @param {Object} opts { direction: 'horizontal'|'vertical', minSize: 100, onResize(ratio) }
 * @returns {Function} 清理函数
 */
export function initSplitter(container, opts = {}) {
    if (!container || container.__svSplitterInited) return () => {};
    const dir = opts.direction || 'horizontal';
    const minSize = opts.minSize || 100;
    const panes = container.querySelectorAll(':scope > .sv-splitter-pane');
    const bar = container.querySelector(':scope > .sv-splitter-bar');
    if (panes.length !== 2 || !bar) {
        console.warn('[initSplitter] 需要 2 个 .sv-splitter-pane 子元素和 1 个 .sv-splitter-bar');
        return () => {};
    }
    const [a, b] = panes;
    container.classList.add('sv-splitter');
    if (dir === 'vertical') container.classList.add('sv-splitter-v');

    let startPos = 0, startA = 0, startB = 0, dragging = false;

    const onMove = (e) => {
        if (!dragging) return;
        const cur = dir === 'horizontal' ? e.clientX : e.clientY;
        const delta = cur - startPos;
        let newA = startA + delta;
        let newB = startB - delta;
        const total = startA + startB;
        if (newA < minSize) { newA = minSize; newB = total - minSize; }
        if (newB < minSize) { newB = minSize; newA = total - minSize; }
        const ratio = newA / total;
        a.style.flex = '0 0 ' + (ratio * 100) + '%';
        b.style.flex = '1 1 0';
        if (typeof opts.onResize === 'function') opts.onResize(ratio);
    };

    const onUp = () => {
        dragging = false;
        bar.classList.remove('sv-splitter-bar-drag');
        document.removeEventListener('mousemove', onMove);
        document.removeEventListener('mouseup', onUp);
    };

    const onDown = (e) => {
        if (e.button !== 0) return;
        e.preventDefault();
        dragging = true;
        startPos = dir === 'horizontal' ? e.clientX : e.clientY;
        startA = dir === 'horizontal' ? a.offsetWidth : a.offsetHeight;
        startB = dir === 'horizontal' ? b.offsetWidth : b.offsetHeight;
        bar.classList.add('sv-splitter-bar-drag');
        document.addEventListener('mousemove', onMove);
        document.addEventListener('mouseup', onUp);
    };

    bar.addEventListener('mousedown', onDown);
    container.__svSplitterInited = true;

    // 注入全局样式（一次）
    if (!document.getElementById('sv-splitter-style')) {
        const st = document.createElement('style');
        st.id = 'sv-splitter-style';
        st.textContent = `
        .sv-splitter{display:flex;width:100%;height:100%;overflow:hidden}
        .sv-splitter-v{flex-direction:column}
        .sv-splitter-pane{overflow:auto;min-width:0;min-height:0}
        .sv-splitter-bar{flex-shrink:0;width:6px;cursor:col-resize;background:rgba(0,102,255,.08);transition:background .15s;position:relative}
        .sv-splitter-v > .sv-splitter-bar{width:100%;height:6px;cursor:row-resize}
        .sv-splitter-bar:hover,.sv-splitter-bar-drag{background:rgba(0,102,255,.35)}
        .sv-splitter-bar::after{content:'';position:absolute;top:50%;left:50%;transform:translate(-50%,-50%);width:2px;height:20px;background:rgba(0,102,255,.3);border-radius:2px}
        .sv-splitter-v > .sv-splitter-bar::after{width:20px;height:2px}
        `;
        document.head.appendChild(st);
    }

    return () => {
        bar.removeEventListener('mousedown', onDown);
        container.__svSplitterInited = false;
    };
}