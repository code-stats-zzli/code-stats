/**
 * 文件类：UiFileCard / UiFileGrid / UiDropZone / UiImage / UiImagePreview
 * 覆盖：files 资源卡片、converter 解压结果、questionbank 预览、driver 上传、params 导入
 */

export const UiFileCard = {
    name: 'ui-file-card',
    props: {
        name: { type: String, default: '' },
        isDir: { type: Boolean, default: false },
        size: { type: Number, default: 0 },
        modified: { type: String, default: '' },
        icon: { type: String, default: '' },
        thumb: { type: String, default: '' },
        meta: { type: String, default: '' },
        showDownload: { type: Boolean, default: true },
        showDelete: { type: Boolean, default: true }
    },
    computed: {
        displayIcon() {
            if (this.isDir) return '📁';
            if (this.icon) return this.icon;
            const n = String(this.name || '').toLowerCase();
            if (/\.(png|jpe?g|gif|svg|webp|bmp|ico)$/.test(n)) return '🖼️';
            if (/\.(pdf)$/.test(n)) return '📕';
            if (/\.(md|markdown)$/.test(n)) return '📝';
            if (/\.(sql)$/.test(n)) return '🗃️';
            if (/\.(jar)$/.test(n)) return '🔌';
            if (/\.(json)$/.test(n)) return '{}';
            if (/\.(html?|htm)$/.test(n)) return '📄';
            return '📎';
        },
        sizeText() {
            if (this.isDir) return '目录';
            if (!this.size) return '';
            if (this.size < 1024) return this.size + ' B';
            if (this.size < 1048576) return (this.size / 1024).toFixed(1) + ' KB';
            return (this.size / 1048576).toFixed(1) + ' MB';
        }
    },
    template: `
    <div class="sv-file-card" :class="{'is-dir': isDir}" @dblclick="$emit('open')">
        <div class="sv-file-thumb">
            <img v-if="thumb && !isDir" :src="thumb" class="sv-file-img" @error="thumbError" />
            <div v-else class="sv-file-icon">{{displayIcon}}</div>
        </div>
        <div class="sv-file-info">
            <div class="sv-file-name" :title="name">{{name}}</div>
            <div class="sv-file-meta">{{meta || (sizeText + (modified ? ' · ' + modified : ''))}}</div>
        </div>
        <div class="sv-file-actions">
            <button v-if="!isDir && showDownload" class="sv-file-act" title="下载" @click.stop="$emit('download')">⬇️</button>
            <button v-if="showDelete" class="sv-file-act sv-file-danger" title="删除" @click.stop="$emit('delete')">🗑️</button>
        </div>
    </div>`,
    methods: {
        thumbError(e) {
            e.target.style.display = 'none';
            const icon = document.createElement('div');
            icon.className = 'sv-file-icon';
            icon.textContent = this.displayIcon;
            e.target.parentNode.appendChild(icon);
        }
    },
    style: `
    .sv-file-card{background:#fff;border:1px solid rgba(0,102,255,.2);border-radius:14px;overflow:hidden;display:flex;flex-direction:column;transition:.15s;user-select:none;cursor:pointer}
    .sv-file-card:hover{transform:translateY(-2px);box-shadow:0 8px 20px rgba(0,102,255,.15);border-color:#0066ff}
    .sv-file-card.is-dir{border-style:dashed}
    .sv-file-thumb{width:100%;height:110px;display:flex;align-items:center;justify-content:center;background:#f8fafc;overflow:hidden}
    .sv-file-img{max-width:100%;max-height:100%;object-fit:cover}
    .sv-file-icon{font-size:42px;color:#0066ff}
    .sv-file-card.is-dir .sv-file-icon{color:#f59e0b}
    .sv-file-info{padding:10px 12px 4px}
    .sv-file-name{font-weight:600;font-size:13px;color:#1e293b;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
    .sv-file-meta{font-size:11px;color:#64748b;margin-top:4px;font-family:monospace}
    .sv-file-actions{display:flex;justify-content:flex-end;gap:6px;padding:6px 10px 10px}
    .sv-file-act{background:rgba(0,102,255,.08);border:1px solid rgba(0,102,255,.2);border-radius:8px;padding:3px 8px;cursor:pointer;font-size:12px;transition:.15s}
    .sv-file-act:hover{background:#0066ff;color:#fff;border-color:#0066ff}
    .sv-file-danger:hover{background:#ef4444;border-color:#ef4444}
    `
};

export const UiFileGrid = {
    name: 'ui-file-grid',
    props: {
        items: { type: Array, default: () => [] },
        emptyText: { type: String, default: '📭 此目录为空' },
        minWidth: { type: Number, default: 180 }
    },
    template: `
    <div class="sv-file-grid" :style="{gridTemplateColumns: 'repeat(auto-fill, minmax(' + minWidth + 'px, 1fr))'}">
        <ui-file-card v-for="(it, i) in items" :key="i"
            :name="it.name || it.displayName || ''"
            :is-dir="!!(it.isDirectory || it.isDir)"
            :size="it.size || 0"
            :modified="it.modified || ''"
            :icon="it.icon || ''"
            :thumb="it.thumb || it.previewUrl || ''"
            :meta="it.meta || ''"
            :show-download="it.showDownload !== false"
            :show-delete="it.showDelete !== false"
            @open="$emit('open', it)"
            @download="$emit('download', it)"
            @delete="$emit('delete', it)"></ui-file-card>
        <div v-if="!items.length" class="sv-file-empty">{{emptyText}}</div>
    </div>`,
    style: `
    .sv-file-grid{display:grid;gap:16px}
    .sv-file-empty{grid-column:1/-1;text-align:center;padding:40px 20px;color:#94a3b8;font-size:13px}
    `
};

export const UiDropZone = {
    name: 'ui-drop-zone',
    props: {
        accept: { type: String, default: '' },
        multiple: { type: Boolean, default: false },
        maxSize: { type: Number, default: 0 },
        hint: { type: String, default: '点击或拖拽文件到此处' }
    },
    data() { return { dragOver: false, files: [] }; },
    methods: {
        onClick() {
            const input = this.$el.querySelector('input[type="file"]');
            if (input) input.click();
        },
        onPick(e) {
            this._handleFiles(Array.from(e.target.files || []));
            e.target.value = '';
        },
        onDragOver(e) { e.preventDefault(); this.dragOver = true; },
        onDragLeave(e) { e.preventDefault(); this.dragOver = false; },
        onDrop(e) {
            e.preventDefault();
            this.dragOver = false;
            const files = Array.from(e.dataTransfer.files || []);
            this._handleFiles(files);
        },
        _handleFiles(files) {
            if (!this.multiple) files = files.slice(0, 1);
            const valid = [];
            files.forEach(f => {
                if (this.maxSize && f.size > this.maxSize) {
                    this.$emit('error', { file: f, message: '文件过大' });
                    return;
                }
                if (this.accept) {
                    const patterns = this.accept.split(',').map(s => s.trim()).filter(Boolean);
                    const match = patterns.some(p => {
                        if (p.startsWith('.')) return f.name.toLowerCase().endsWith(p.toLowerCase());
                        return f.type === p;
                    });
                    if (!match) {
                        this.$emit('error', { file: f, message: '文件类型不匹配' });
                        return;
                    }
                }
                valid.push(f);
            });
            if (valid.length) {
                this.files = valid;
                this.$emit('change', valid);
            }
        },
        remove(i) {
            this.files.splice(i, 1);
            this.$emit('change', this.files.slice());
        }
    },
    template: `
    <div class="sv-dropzone-wrap">
        <div class="sv-dropzone" :class="{'drag-over': dragOver}" @click="onClick" @dragover="onDragOver" @dragleave="onDragLeave" @drop="onDrop">
            <input type="file" style="display:none" :accept="accept" :multiple="multiple" @change="onPick" />
            <div class="sv-dropzone-icon">📤</div>
            <div class="sv-dropzone-hint">{{hint}}</div>
            <div class="sv-dropzone-sub" v-if="accept">支持格式：{{accept}}</div>
        </div>
        <ul v-if="files.length" class="sv-dropzone-list">
            <li v-for="(f, i) in files" :key="i">
                <span class="sv-dropzone-fname">{{f.name}}</span>
                <span class="sv-dropzone-fsize">{{(f.size/1024).toFixed(1)}} KB</span>
                <span class="sv-dropzone-x" @click.stop="remove(i)">✖</span>
            </li>
        </ul>
    </div>`,
    style: `
    .sv-dropzone-wrap{}
    .sv-dropzone{border:2px dashed rgba(0,102,255,.35);border-radius:14px;padding:28px 20px;text-align:center;cursor:pointer;transition:.15s;background:#f8fafc}
    .sv-dropzone:hover{border-color:#0066ff;background:#eef6ff}
    .sv-dropzone.drag-over{border-color:#0066ff;background:#e0efff;transform:scale(1.01)}
    .sv-dropzone-icon{font-size:36px;margin-bottom:8px}
    .sv-dropzone-hint{color:#1e293b;font-weight:600;font-size:13px}
    .sv-dropzone-sub{color:#94a3b8;font-size:11px;margin-top:4px}
    .sv-dropzone-list{list-style:none;padding:0;margin:10px 0 0;background:#f8fafc;border-radius:10px}
    .sv-dropzone-list li{display:flex;align-items:center;gap:10px;padding:6px 12px;border-bottom:1px solid #f1f5f9;font-size:12.5px}
    .sv-dropzone-list li:last-child{border-bottom:none}
    .sv-dropzone-fname{flex:1;color:#1e293b;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
    .sv-dropzone-fsize{color:#64748b;font-family:monospace;font-size:11px}
    .sv-dropzone-x{color:#ef4444;cursor:pointer}
    `
};

export const UiImage = {
    name: 'ui-image',
    props: {
        src: { type: String, default: '' },
        alt: { type: String, default: '' },
        width: { type: String, default: '100%' },
        height: { type: String, default: 'auto' },
        preview: { type: Boolean, default: true },
        borderRadius: { type: String, default: '8px' }
    },
    methods: {
        onClick() {
            if (this.preview && this.src) this.$emit('preview', this.src);
        }
    },
    template: `
    <img :src="src" :alt="alt"
         :style="{width, height, borderRadius, cursor: preview ? 'zoom-in' : 'default', objectFit: 'cover'}"
         @click="onClick" @error="$emit('error', $event)" />`
};

export const UiImagePreview = {
    name: 'ui-image-preview',
    props: {
        src: { type: String, default: '' },
        visible: { type: Boolean, default: false }
    },
    methods: {
        close() { this.$emit('close'); }
    },
    template: `
    <div v-if="visible" class="sv-imgprev-mask" @click.self="close">
        <div class="sv-imgprev-inner">
            <img :src="src" class="sv-imgprev-img" />
            <button class="sv-imgprev-close" @click="close">✖</button>
        </div>
    </div>`,
    style: `
    .sv-imgprev-mask{position:fixed;inset:0;background:rgba(0,0,0,.85);z-index:100002;display:flex;align-items:center;justify-content:center;padding:40px}
    .sv-imgprev-inner{position:relative;max-width:100%;max-height:100%}
    .sv-imgprev-img{max-width:100%;max-height:85vh;object-fit:contain;border-radius:8px}
    .sv-imgprev-close{position:absolute;top:-40px;right:0;width:32px;height:32px;background:rgba(255,255,255,.2);border:none;color:#fff;border-radius:50%;cursor:pointer;font-size:14px}
    .sv-imgprev-close:hover{background:#ef4444}
    `
};