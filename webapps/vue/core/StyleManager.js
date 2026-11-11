export class StyleManager {
    static styleMap = new Map();
    static process(css, id) {
        if (!css) return '';
        return css.replace(/([^{]+)(\{[^}]*\})/g, (_, sels, rules) => {
            const ns = sels.split(',').map(s => {
                s = s.trim();
                if (s === ':host' || s === ':host-context') return `[data-v-${id}]`;
                return `${s}[data-v-${id}]`;
            }).join(', ');
            return `${ns} ${rules}`;
        });
    }
    static inject(id, css) {
        if (!css || this.styleMap.has(id)) return;
        const t = this.process(css, id);
        const el = document.createElement('style');
        el.setAttribute('data-v', id);
        el.textContent = t;
        document.head.appendChild(el);
        this.styleMap.set(id, el);
    }
}