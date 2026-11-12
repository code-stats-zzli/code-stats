import { Component } from '../../../vue/core/Component.js';
import { analysisApi } from './analysis-api.js';

/**
 * 递归目录节点。
 */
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
        // 根节点默认展开
        if (this.depth === 0) this.open = true;
    },
    methods: {
        isSelected() {
            return this.selected === this.node.path;
        },
        onToggle(e) {
            if (e && e.stopPropagation) e.stopPropagation();
            if (!this.node.directory || !this.node.hasChildren) return;
            if (this.open) {
                this.open = false;
                return;
            }
            if (!this.node.children || this.node.children.length === 0) {
                this.$emit('load', this.node);
            }
            this.open = true;
        },
        onClick() {
            this.$emit('select', this.node);
            // 点击文件夹名称时，自动展开
            if (this.node.directory && this.node.hasChildren && !this.open) {
                this.onToggle();
            }
        },
        // ★ 修复：因 SimpleVue 不支持模板内 $emit，改用内部方法透传
        onChildSelect(node) {
            this.$emit('select', node);
        },
        onChildLoad(node) {
            this.$emit('load', node);
        }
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
            loading: false,
            error: ''
        };
    },
    watch: {
        rootPath: { handler() { this.loadRoot(); }, immediate: true }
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
                    // 默认展开一层：如果根节点有子目录，自动加载它们的直接子节点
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
        refresh() {
            this.loadRoot();
        }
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
                <!-- ★ 修复：自研框架不支持 template 包裹组件，改为 div 渲染 -->
                <div v-else-if="root" class="dir-tree-content">
                    <dir-node :node="root" :selected="selected" :depth="0"
                              @select="onSelect" @load="loadChildren"></dir-node>
                </div>
                <div v-else class="dir-tree-loading">（空）</div>
            </div>
        </div>
    `,
    style: `
        .dir-tree-wrap{display:flex;flex-direction:column;height:100%;min-height:0}
        .dir-tree-header{display:flex;justify-content:space-between;align-items:center;
            padding:10px 14px;border-bottom:1px solid rgba(0,102,255,.12);
            font-size:12.5px;font-weight:600;color:#0066ff;flex-shrink:0}
        .dir-tree-refresh{background:transparent;border:none;color:#0066ff;
            cursor:pointer;font-size:14px;padding:2px 6px;border-radius:6px}
        .dir-tree-refresh:hover{background:rgba(0,102,255,.1)}
        .dir-tree-body{flex:1;overflow:auto;padding:6px 8px}
        .dir-tree-content{width:100%;height:100%}
        .dir-tree-loading,.dir-tree-error{padding:20px;text-align:center;
            font-size:12.5px;color:#94a3b8}
        .dir-tree-error{color:#ef4444}
        .dir-tree-node{user-select:none}
        .dir-tree-row{display:flex;align-items:center;gap:4px;padding:3px 6px;
            border-radius:6px;cursor:pointer;font-size:12.5px;
            color:#1e293b;white-space:nowrap;overflow:hidden}
        .dir-tree-row:hover{background:rgba(0,102,255,.08)}
        .dir-tree-row.is-selected{background:rgba(0,102,255,.18);color:#0066ff;font-weight:600}
        .dir-tree-row.is-dir{cursor:pointer}
        .dir-tree-arrow{width:14px;text-align:center;font-size:10px;color:#94a3b8;flex-shrink:0}
        .dir-tree-icon{width:18px;text-align:center;font-size:12px;flex-shrink:0}
        .dir-tree-name{flex:1;overflow:hidden;text-overflow:ellipsis}
        .dir-tree-children{padding-left:14px}
    `
};