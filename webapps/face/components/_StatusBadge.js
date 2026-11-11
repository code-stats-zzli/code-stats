/**
 * 状态徽章（success/warning/error/info）
 */
export const StatusBadge = {
    props: {
        status: { type: String, default: 'info' },
        text:   { type: String, default: '' }
    },
    computed: {
        cls() { return 'sb-' + this.status; }
    },
    template: `<span class="status-badge" :class="cls">{{text || status}}</span>`,
    style: `.status-badge{display:inline-block;padding:2px 10px;border-radius:12px;font-size:11px;font-weight:600;white-space:nowrap}
.sb-success{background:#d4f4dd;color:#1a7f37}
.sb-warning{background:#fef3c7;color:#b45309}
.sb-error{background:#fee2e2;color:#c62828}
.sb-info{background:#e2e8f0;color:#57606a}
.sb-running{background:#e0f2fe;color:#075985}`
};