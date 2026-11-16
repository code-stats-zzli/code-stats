import { Component } from '../../../../vue/core/Component.js';
import { ideApi } from './ide-api.js';

const IdeDirNode = {
    name: 'ide-dir-node',
    props: {
        node:     { type: Object,  required: true },
        selected: { type: String,  default: '' },
        depth:    { type: Number,  default: 0 }
    },
    data() { return { open: false }; },
    mounted() {
        if (this.depth === 0) this.open = true;
    },
    methods: {
        isSelected() { return this.selected === this.node.path; },
        onToggle(e) {
            if (e && e.stopPropagation) e.stopPropagation();
            if (!this.node.directory || !this.node.hasChildren) return;
            if (this.open) { this.open = false; return; }
            if (!this.node.children || this.node.children.length === 0) {
                this.$emit('load', this.node);
            }
            this.open = true;
        },
        onClick() {
            this.$emit('select', this.node);
            if (this.node.directory && this.node.hasChildren && !this.open) {
                this.onToggle();
            }
        },
        onChildSelect(node) { this.$emit('select', node); },
        onChildLoad(node) { this.$emit('load', node); }
    },
    template: `
        <div class="ide-tree-node">
            <div class="ide-tree-row"
                 :class="{ 'is-selected': isSelected(), 'is-dir': node.directory }"
                 @click="onClick">
                <span class="ide-tree-arrow"
                      v-if="node.directory && node.hasChildren"
                      @click="onToggle">{{ open ? '▼' : '▶' }}</span>
                <span class="ide-tree-arrow" v-else></span>
                <span class="ide-tree-icon">{{ node.directory ? (open ? '📂' : '📁') : '📄' }}</span>
                <span class="ide-tree-name" :title="node.name">{{ node.name }}</span>
            </div>
            <div class="ide-tree-children" v-if="node.directory && open">
                <ide-dir-node v-for="c in (node.children || [])" :key="c.path"
                              :node="c" :selected="selected" :depth="depth + 1"
                              @select="onChildSelect"
                              @load="onChildLoad"></ide-dir-node>
            </div>
        </div>
    `
};
Component.register('ide-dir-node', IdeDirNode);

export const IdeProjectTree = {
    name: 'ide-project-tree',
    props: { rootPath: { type: String, default: '' } },
    data() {
        return { root: null, selected: '', loading: true, error: '' };
    },
    watch: { rootPath() { this.loadRoot(); } },
    mounted() { this.loadRoot(); },
    methods: {
        async loadRoot() {
            this.loading = true;
            this.error = '';
            try {
                const data = await ideApi.browse(this.rootPath || '');
                this.root = data || null;
                if (data && data.path) {
                    this.selected = data.path;
                    (data.children || []).forEach(c => {
                        if (c.directory && c.hasChildren) this.loadChildren(c);
                    });
                }
            } catch (e) {
                this.error = e && e.message ? e.message : String(e);
            } finally {
                this.loading = false;
            }
        },
        async loadChildren(node) {
            if (!node || !node.directory || !node.hasChildren) return;
            if (node.children && node.children.length) return;
            try {
                const data = await ideApi.browse(node.path);
                if (data && data.children) node.children = data.children;
            } catch (e) {
                console.warn('[ide-tree] 子目录加载失败', e);
            }
        },
        onSelect(node) {
            if (node && node.directory) this.selected = node.path;
            this.$emit('select', node);
        },
        refresh() { this.loadRoot(); }
    },
    template: `
        <div class="ide-tree-wrap">
            <div class="ide-tree-header">
                <span>📁 项目结构</span>
                <button class="ide-tree-refresh" @click="refresh" title="刷新">⟳</button>
            </div>
            <div class="ide-tree-body">
                <div v-if="loading" class="ide-tree-loading">⏳ 加载中...</div>
                <div v-else-if="error" class="ide-tree-error">❌ {{error}}</div>
                <div v-else-if="root" class="ide-tree-content">
                    <ide-dir-node :node="root" :selected="selected" :depth="0"
                                  @select="onSelect" @load="loadChildren"></ide-dir-node>
                </div>
                <div v-else class="ide-tree-loading">（空）</div>
            </div>
        </div>
    `,
    style: `
        .ide-tree-wrap{display:flex;flex-direction:column;height:100%;min-height:0}
        .ide-tree-header{display:flex;justify-content:space-between;align-items:center;
            padding:10px 14px;border-bottom:1px solid rgba(0,102,255,.12);
            font-size:12.5px;font-weight:600;color:#0066ff;flex-shrink:0}
        .ide-tree-refresh{background:transparent;border:none;color:#0066ff;
            cursor:pointer;font-size:14px;padding:2px 6px;border-radius:6px}
        .ide-tree-refresh:hover{background:rgba(0,102,255,.1)}
        .ide-tree-body{flex:1;overflow:auto;padding:6px 8px}
        .ide-tree-content{width:100%;height:100%}
        .ide-tree-loading,.ide-tree-error{padding:20px;text-align:center;
            font-size:12.5px;color:#94a3b8}
        .ide-tree-error{color:#ef4444}
        .ide-tree-node{user-select:none}
        .ide-tree-row{display:flex;align-items:center;gap:4px;padding:3px 6px;
            border-radius:6px;cursor:pointer;font-size:12.5px;
            color:#1e293b;white-space:nowrap;overflow:hidden}
        .ide-tree-row:hover{background:rgba(0,102,255,.08)}
        .ide-tree-row.is-selected{background:rgba(0,102,255,.18);color:#0066ff;font-weight:600}
        .ide-tree-row.is-dir{cursor:pointer}
        .ide-tree-arrow{width:14px;text-align:center;font-size:10px;color:#94a3b8;flex-shrink:0}
        .ide-tree-icon{width:18px;text-align:center;font-size:12px;flex-shrink:0}
        .ide-tree-name{flex:1;overflow:hidden;text-overflow:ellipsis}
        .ide-tree-children{padding-left:14px}
    `
};

