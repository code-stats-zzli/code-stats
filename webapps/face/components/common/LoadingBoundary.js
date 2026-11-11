/**
 * 加载/错误边界展示组件
 * 用于页面内 Sub Tab 或子模块的加载失败展示
 * （Tab 级的错误边界在 main.js 的 ensureMounted 中实现）
 *
 * 用法：
 *   <loading-boundary state="error" message="模块加载失败" :detail="err.stack" @retry="retry">
 *       <!-- 内容 slot，仅 state=ok 时渲染 -->
 *   </loading-boundary>
 */
export const LoadingBoundary = {
    name: 'loading-boundary',
    props: {
        state: { type: String, default: 'loading' },
        message: { type: String, default: '' },
        detail: { type: String, default: '' },
        retryText: { type: String, default: '🔄 重试' }
    },
    methods: {
        onRetry() {
            this.$emit('retry');
        },
        onReload() {
            window.location.reload();
        }
    },
    template: `
        <div class="face-boundary">
            <div v-if="state === 'loading'" class="face-boundary-loading">
                <div class="face-boundary-spinner"></div>
                <div class="face-boundary-text">{{ message || '加载中...' }}</div>
            </div>
            <div v-else-if="state === 'error'" class="face-boundary-error">
                <div class="face-boundary-icon">❌</div>
                <div class="face-boundary-title">{{ message || '模块加载失败' }}</div>
                <div class="face-boundary-detail" v-if="detail">{{ detail }}</div>
                <div class="face-boundary-actions">
                    <button class="cs-btn primary" @click="onRetry">{{ retryText }}</button>
                    <button class="cs-btn" @click="onReload">🔄 刷新页面</button>
                </div>
            </div>
            <div v-else class="face-boundary-ok">
                <slot></slot>
            </div>
        </div>
    `,
    style: `
        .face-boundary {
            width: 100%;
            height: 100%;
            display: flex;
            align-items: center;
            justify-content: center;
        }
        .face-boundary-ok {
            width: 100%;
            height: 100%;
        }
        .face-boundary-loading,
        .face-boundary-error {
            display: flex;
            flex-direction: column;
            align-items: center;
            justify-content: center;
            padding: 40px 20px;
            text-align: center;
            gap: 12px;
            max-width: 520px;
        }
        .face-boundary-spinner {
            width: 40px; height: 40px;
            border: 3px solid rgba(0, 102, 255, 0.2);
            border-top-color: #0066ff;
            border-radius: 50%;
            animation: face-bd-spin 1s linear infinite;
        }
        @keyframes face-bd-spin { to { transform: rotate(360deg); } }
        .face-boundary-text {
            font-size: 14px;
            color: #64748b;
        }
        .face-boundary-icon {
            font-size: 56px;
        }
        .face-boundary-title {
            font-size: 17px;
            font-weight: 600;
            color: #1e293b;
        }
        .face-boundary-detail {
            font-family: 'JetBrains Mono', 'Consolas', monospace;
            font-size: 12px;
            color: #ef4444;
            background: #fef2f2;
            padding: 10px 14px;
            border-radius: 8px;
            max-width: 100%;
            word-break: break-all;
            text-align: left;
            white-space: pre-wrap;
            max-height: 200px;
            overflow-y: auto;
        }
        .face-boundary-actions {
            display: flex;
            gap: 10px;
            margin-top: 6px;
            flex-wrap: wrap;
            justify-content: center;
        }
    `
};