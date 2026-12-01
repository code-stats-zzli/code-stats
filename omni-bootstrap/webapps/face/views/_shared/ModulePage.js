/**
 * ModulePage —— 业务模块统一外壳组件
 *
 * 所有 face/views/<模块>/Index.js 都用这个外壳包起来，
 * 统一提供：标题、副标题、操作按钮（actions prop）、加载态、错误态、内容区。
 *
 * ★ 注意：SimpleVue 编译器对具名 slot（<template #xxx>）支持有缺陷，
 *   因此操作区不用 slot，改用 actions 数组 prop + onAction 事件回调。
 *
 * actions 格式：[{ key, label, icon, primary, disabled }]
 *   点击按钮时 emit('action', key)，父组件用 @action="onAction" 接收。
 *
 * 用法：
 *   <module-page title="数据库" sub="数据源 / 表"
 *                :actions="[{key:'refresh',icon:'🔄',label:'刷新'}]"
 *                :loading="loading" :error="error" @action="onAction">
 *       <!-- 默认 slot：模块内容 -->
 *   </module-page>
 */
export const ModulePage = {
    name: 'module-page',
    props: {
        title: { type: String, default: '' },
        sub: { type: String, default: '' },
        icon: { type: String, default: '' },
        loading: { type: Boolean, default: false },
        error: { type: String, default: '' },
        loadingText: { type: String, default: '加载中...' },
        actions: { type: Array, default: () => [] }
    },
    methods: {
        fire(key) { if (key) this.$emit('action', key); },
        retry() { this.$emit('retry'); }
    },
    template: `
        <section class="mp-page">
            <header class="mp-head">
                <div class="mp-head-info">
                    <h2 class="mp-title"><span v-if="icon" class="mp-icon">{{ icon }}</span>{{ title }}</h2>
                    <div class="mp-sub" v-if="sub">{{ sub }}</div>
                </div>
                <div class="mp-actions">
                    <button v-for="a in actions" :key="a.key"
                            class="face-btn" :class="{ primary: !!a.primary }"
                            :disabled="!!a.disabled" @click="fire(a.key)">
                        {{ a.icon }} {{ a.label }}
                    </button>
                </div>
            </header>
            <div class="mp-body">
                <div class="mp-error" v-if="error">
                    <span class="mp-error-icon">!</span>
                    <span>{{ error }}</span>
                    <button class="face-btn" @click="retry">重试</button>
                </div>
                <div class="mp-loading" v-else-if="loading">
                    <span class="mp-spinner"></span>
                    <span>{{ loadingText }}</span>
                </div>
                <slot v-else></slot>
            </div>
        </section>
    `,
    style: `
        .mp-page{display:flex;flex-direction:column;height:100%;min-height:0}
        .mp-head{display:flex;align-items:flex-start;justify-content:space-between;gap:16px;
            flex-wrap:wrap;padding:14px 18px;background:rgba(255,255,255,.7);
            border:1px solid rgba(0,102,255,.18);border-radius:16px;margin-bottom:12px;flex-shrink:0}
        .mp-head-info{min-width:0}
        .mp-title{margin:0;font-size:18px;font-weight:600;color:var(--accent-primary,#0066ff);
            display:flex;align-items:center;gap:8px}
        .mp-icon{font-size:20px}
        .mp-sub{margin-top:4px;font-size:12px;color:var(--text-muted,#64748b)}
        .mp-actions{display:flex;gap:8px;flex-wrap:wrap;align-items:center}
        .mp-body{flex:1;min-height:0;display:flex;flex-direction:column;overflow:auto;
            background:rgba(255,255,255,.55);border:1px solid rgba(0,102,255,.14);
            border-radius:16px;padding:14px 18px}
        .mp-error,.mp-loading{display:flex;align-items:center;justify-content:center;gap:12px;
            height:100%;min-height:180px;font-size:14px;color:var(--text-muted,#64748b)}
        .mp-error{color:#b42318}
        .mp-error-icon{display:inline-flex;align-items:center;justify-content:center;
            width:22px;height:22px;border-radius:50%;background:#fee4e2;color:#b42318;font-weight:600}
        .mp-spinner{width:20px;height:20px;border:2px solid rgba(0,102,255,.2);
            border-top-color:var(--accent-primary,#0066ff);border-radius:50%;
            animation:mp-spin .8s linear infinite}
        @keyframes mp-spin{to{transform:rotate(360deg)}}
    `
};
