import { Component } from '../../../vue/core/Component.js';
import { analysisApi } from './analysis-api.js';

const DirNode = {
    name: 'dir-node',
    props: {
        node: { type: Object, required: true },
        selected: { type: String, default: '' },
        depth: { type: Number, default: 0 }
    },
    data() {
        return { open: false };
    },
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
        <div class="dir-tree-node">
            <div class="dir-tree-row"
                 :class="{ 'is-selected': isSelected(), 'is-dir': node.directory }"
                 @click="onClick">
                <span class="dir-tree-arrow"
                      v-if="node.directory && node.hasChildren"
                      @click="onToggle">{{ open ? '▼' : '▶' }}</span>
                <span class="dir-tree-arrow" v-else></span>
                <span class="dir-tree-icon">{{ node.directory ? (open ? '📂' : '📁') : '📄' }}</span>
                <span class="dir-tree-name" :title="node.name">{{ node.name }}</span>
            </div>
            <div class="dir-tree-children" v-if="node.directory && open">
                <dir-node v-for="c in (node.children || [])" :key="c.path"
                          :node="c" :selected="selected" :depth="depth + 1"
                          @select="onChildSelect"
                          @load="onChildLoad"></dir-node>
            </div>
        </div>
    `
};
Component.register('dir-node', DirNode);

export const DirectoryTree = {
    name: 'directory-tree',
    props: {
        rootPath: { type: String, default: '' }
    },
    data() {
        return {
            root: null,
            selected: '',
            loading: true,
            error: ''
        };
    },
    watch: {
        rootPath() { this.loadRoot(); }
    },
    mounted() {
        this.loadRoot();
    },
    methods: {
        async loadRoot() {
            this.loading = true;
            this.error = '';
            try {
                const data = await analysisApi.browse(this.rootPath || '');
                this.root = data || null;
                if (data && data.path) {
                    this.selected = data.path;
                    if (data.children && data.children.length > 0) {
                        for (let child of data.children) {
                            if (child.directory && child.hasChildren) {
                                this.loadChildren(child);
                            }
                        }
                    }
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
                const data = await analysisApi.browse(node.path);
                if (data && data.children) node.children = data.children;
            } catch (e) {
                console.warn('[dir-tree] 子目录加载失败', e);
            }
        },
        onSelect(node) {
            if (!node || !node.directory) return;
            this.selected = node.path;
            this.$emit('select', node);
        },
        refresh() { this.loadRoot(); }
    },
    template: `
        <div class="dir-tree-wrap">
            <div class="dir-tree-header">
                <span>📁 根目录结构</span>
                <button class="dir-tree-refresh" @click="refresh" title="刷新">⟳</button>
            </div>
            <div class="dir-tree-body">
                <div v-if="loading" class="dir-tree-loading">⏳ 加载中...</div>
                <div v-else-if="error" class="dir-tree-error">❌ {{error}}</div>
                <div v-else-if="root" class="dir-tree-content">
                    <dir-node :node="root" :selected="selected" :depth="0"
                              @select="onSelect" @load="loadChildren"></dir-node>
                </div>
                <div v-else class="dir-tree-loading">（空）</div>
            </div>
        </div>
    `,
    style: ''
};