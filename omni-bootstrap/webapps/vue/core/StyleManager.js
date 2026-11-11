export class StyleManager {
    static map = new Map();
    static inject(id, css) {
        if (!css || this.map.has(id)) return;
        // ★ 关键修复：去除 [data-v] 后缀，直接注入全局。
        // 因为 SimpleVue 的 Compiler 并未给子节点增加 data-v 属性，
        // 加上后缀会导致组件内部的所有 class 无法命中。
        const el = document.createElement('style');
        el.setAttribute('data-v', id);
        el.textContent = css;
        document.head.appendChild(el);
        this.map.set(id, el);
    }
}