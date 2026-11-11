/**
 * 页面外壳：标题 / 副标题 / 面包屑 / 操作区 / body
 *
 * 用法：
 *   <page-shell title="数据库" sub="数据源 / 驱动 / 连接"
 *               :breadcrumbs="[{ label: '数据源' }, { label: 'user' }]">
 *       <template #actions>
 *           <button class="cs-btn primary">+ 新增</button>
 *       </template>
 *       <!-- 默认 slot：body -->
 *       <div>...</div>
 *   </page-shell>
 */
export const PageShell = {
    name: 'page-shell',
    props: {
        title: { type: String, default: '' },
        sub: { type: String, default: '' },
        breadcrumbs: { type: Array, default: () => [] },
        fixedHeader: { type: Boolean, default: true },
        padding: { type: String, default: '0' }
    },
    methods: {
        onBreadcrumbClick(item, idx) {
            if (item.disabled || idx === this.breadcrumbs.length - 1) return;
            this.$emit('breadcrumb-click', item, idx);
        }
    },
    template: `
        <div class="face-shell">
            <header class="face-shell-head" :class="{ fixed: fixedHeader }">
                <div class="face-shell-info">
                    <div class="face-shell-title">
                        <slot name="title">
                            <h2>{{ title }}</h2>
                        </slot>
                    </div>
                    <div class="face-shell-sub" v-if="sub">{{ sub }}</div>
                    <nav class="face-shell-crumbs" v-if="breadcrumbs && breadcrumbs.length">
                        <template v-for="(bc, i) in breadcrumbs" :key="i">
                            <span class="face-crumb-item"
                                  :class="{ active: i === breadcrumbs.length - 1, clickable: i < breadcrumbs.length - 1 }"
                                  @click="onBreadcrumbClick(bc, i)">
                                {{ bc.label || bc }}
                            </span>
                            <span class="face-crumb-sep" v-if="i < breadcrumbs.length - 1">/</span>
                        </template>
                    </nav>
                </div>
                <div class="face-shell-actions">
                    <slot name="actions"></slot>
                </div>
            </header>
            <div class="face-shell-body" :style="{ padding }">
                <slot></slot>
            </div>
        </div>
    `,
    style: `
        .face-shell {
            display: flex;
            flex-direction: column;
            height: 100%;
            min-height: 0;
        }
        .face-shell-head {
            display: flex;
            justify-content: space-between;
            align-items: flex-start;
            gap: 16px;
            flex-wrap: wrap;
            padding: 16px 20px;
            background: rgba(255, 255, 255, 0.6);
            border-bottom: 1px solid rgba(0, 102, 255, 0.15);
            border-radius: 16px 16px 0 0;
            flex-shrink: 0;
        }
        .face-shell-head.fixed {
            position: sticky;
            top: 0;
            z-index: 10;
        }
        .face-shell-info {
            flex: 1;
            min-width: 0;
        }
        .face-shell-title h2 {
            margin: 0;
            font-size: 20px;
            font-weight: 600;
            color: var(--cs-accent, #0066ff);
            line-height: 1.3;
        }
        .face-shell-sub {
            margin-top: 4px;
            font-size: 12.5px;
            color: var(--cs-text-muted, #64748b);
        }
        .face-shell-crumbs {
            display: flex;
            align-items: center;
            gap: 4px;
            flex-wrap: wrap;
            margin-top: 8px;
            font-size: 12px;
        }
        .face-crumb-item {
            color: var(--cs-text-muted, #64748b);
            font-family: monospace;
            padding: 2px 6px;
            border-radius: 6px;
            transition: 0.15s;
        }
        .face-crumb-item.clickable {
            cursor: pointer;
            color: var(--cs-accent, #0066ff);
        }
        .face-crumb-item.clickable:hover {
            background: rgba(0, 102, 255, 0.1);
        }
        .face-crumb-item.active {
            color: var(--cs-text-dark, #1e293b);
            font-weight: 600;
        }
        .face-crumb-sep {
            color: #cbd5e1;
        }
        .face-shell-actions {
            display: flex;
            gap: 8px;
            flex-wrap: wrap;
            align-items: center;
        }
        .face-shell-body {
            flex: 1;
            min-height: 0;
            display: flex;
            flex-direction: column;
            overflow: hidden;
        }
    `
};