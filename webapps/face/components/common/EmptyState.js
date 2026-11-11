/**
 * 统一空状态
 * 用法：
 *   <empty-state icon="📭" title="暂无数据" description="...">
 *       <button class="cs-btn">+ 新建</button>
 *   </empty-state>
 */
export const EmptyState = {
    name: 'empty-state',
    props: {
        icon: { type: String, default: '📭' },
        title: { type: String, default: '暂无数据' },
        description: { type: String, default: '' },
        size: { type: String, default: 'normal' }
    },
    template: `
        <div class="face-empty" :class="'face-empty-' + size">
            <div class="face-empty-icon">{{ icon }}</div>
            <div class="face-empty-title">{{ title }}</div>
            <div class="face-empty-desc" v-if="description">{{ description }}</div>
            <div class="face-empty-actions">
                <slot></slot>
            </div>
        </div>
    `,
    style: `
        .face-empty {
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 50px 20px;
            text-align: center;
            color: var(--cs-text-muted, #64748b);
        }
        .face-empty-small { padding: 20px 12px; }
        .face-empty-large { padding: 80px 24px; }
        .face-empty-icon {
            font-size: 48px;
            margin-bottom: 12px;
            opacity: 0.8;
        }
        .face-empty-small .face-empty-icon { font-size: 28px; margin-bottom: 6px; }
        .face-empty-large .face-empty-icon { font-size: 64px; margin-bottom: 16px; }
        .face-empty-title {
            font-size: 15px;
            font-weight: 500;
            color: var(--cs-text-dark, #1e293b);
            margin-bottom: 6px;
        }
        .face-empty-small .face-empty-title { font-size: 13px; }
        .face-empty-desc {
            font-size: 12.5px;
            color: var(--cs-text-muted, #64748b);
            line-height: 1.5;
            max-width: 420px;
            margin-bottom: 12px;
        }
        .face-empty-actions {
            margin-top: 4px;
            display: flex;
            gap: 8px;
            justify-content: center;
        }
    `
};