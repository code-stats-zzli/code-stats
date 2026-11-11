export class StyleManager {
    static map = new Map();
    static inject(id, css) {
        if (!css || this.map.has(id)) return;
        const t = css.replace(/([^{]+)(\{[^}]*\})/g, (_, sels, rules) => {
            const ns = sels.split(',').map(s => {
                s = s.trim();
                if (s === ':host' || s === ':host-context') return `[data-v-${id}]`;
                return `${s}[data-v-${id}]`;
            }).join(', ');
            return `${ns} ${rules}`;
        });
        const el = document.createElement('style');
        el.setAttribute('data-v', id);
        el.textContent = t;
        document.head.appendChild(el);
        this.map.set(id, el);
    }
}