/**
 * 通用页头组件（被多个页面复用）
 * props: title, sub, actions 插槽
 */
export const PageHeader = {
    props: {
        title: { type: String, default: '' },
        sub:   { type: String, default: '' }
    },
    template: `
        <div class="cs-page-header">
            <div>
                <div class="cs-page-title">{{title}}</div>
                <div class="cs-page-sub" v-if="sub">{{sub}}</div>
            </div>
            <div style="display:flex;gap:8px;flex-wrap:wrap"><slot></slot></div>
        </div>`,
    style: `.cs-page-header{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}
.cs-page-title{font-size:18px;font-weight:600;color:var(--cs-accent)}
.cs-page-sub{font-size:12px;color:var(--cs-text-muted);margin-top:2px}`
};