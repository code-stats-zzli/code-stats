/**
 * 系统日志查看器
 * 功能：文件切换 / 行数选择 / 增量轮询 / 暂停 / 清屏 / 跳底部
 */
import { get } from '../../utils/http.js';
import { PageShell } from '../common/PageShell.js';
import { Message } from '../../../vue/ui/feedback.js';

export const SysLog = {
    components: { PageShell },
    template: `
        <page-shell title="📋 系统日志" sub="实时查看服务端日志文件内容（自动滚动，可暂停）">
            <template #actions>
                <select class="cs-input" style="width:160px;" v-model="currentFile" @change="onFileChange">
                    <option v-for="f in files" :key="f.name" :value="f.name">
                        {{f.name}} ({{formatSize(f.size)}})
                    </option>
                    <option v-if="!files.length" value="">（目录下无日志文件）</option>
                </select>
                <select class="cs-input" style="width:90px;" v-model="linesCount" @change="reloadTail">
                    <option value="200">200 行</option>
                    <option value="500">500 行</option>
                    <option value="1000">1000 行</option>
                    <option value="2000">2000 行</option>
                </select>
                <select class="cs-input" style="width:100px;" v-model="intervalMs" @change="onIntervalChange">
                    <option value="1000">1 秒</option>
                    <option value="2000">2 秒</option>
                    <option value="5000">5 秒</option>
                    <option value="0">手动</option>
                </select>
                <button class="cs-btn" @click="toggleAuto">
                    {{running ? '⏸ 暂停' : '▶ 继续'}}
                </button>
                <button class="cs-btn" @click="clearLog">🗑 清屏</button>
                <button class="cs-btn" @click="scrollBottom">⬇ 底部</button>
                <button class="cs-btn" @click="reloadTail">🔄 刷新</button>
            </template>

            <div style="flex:1;display:flex;flex-direction:column;min-height:0;padding:12px 16px;">
                <div class="sys-log-meta">
                    <span>📄 {{currentFile || '未选择'}}</span>
                    <span>偏移: {{offset}}</span>
                    <span>{{running ? '🟢 实时' : '⏸ 暂停'}}</span>
                    <span>更新: {{updateTime || '--'}}</span>
                </div>
                <div class="sys-log-viewer" ref="viewer">
                    <pre class="sys-log-pre">{{logText || '（等待加载...）'}}</pre>
                </div>
            </div>
        </page-shell>
    `,
    data() {
        return {
            files: [],
            currentFile: '',
            linesCount: '500',
            intervalMs: 2000,
            running: true,
            autoScroll: true,
            logText: '',
            offset: 0,
            updateTime: '',
            _timer: null,
            _loading: false
        };
    },
    methods: {
        formatSize(b) {
            if (b == null) return '-';
            if (b < 1024) return b + ' B';
            if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
            return (b / 1048576).toFixed(2) + ' MB';
        },
        async loadFiles() {
            try {
                const d = await get('/sys/api/log/files');
                if (d && d.success) {
                    this.files = d.files || [];
                    if (!this.currentFile && this.files.length > 0) {
                        this.currentFile = this.files[0].name;
                        await this.reloadTail();
                    }
                } else {
                    this.files = [];
                    this.logText = '📭 未找到日志文件\n\n' + (d && d.dir ? '日志目录: ' + d.dir : '');
                }
            } catch (e) {
                this.logText = '❌ 加载文件列表失败：' + e.message;
            }
        },
        async reloadTail() {
            if (!this.currentFile) return;
            try {
                const d = await get('/sys/api/log/tail', {
                    file: this.currentFile, lines: this.linesCount
                });
                if (d && d.success) {
                    this.logText = (d.lines || []).join('\n');
                    if (!this.logText) this.logText = '（文件为空）';
                    this.offset = d.offset || 0;
                    this.updateTime = new Date().toLocaleTimeString();
                    this.$nextTick(() => { if (this.autoScroll) this.scrollBottom(); });
                }
            } catch (e) {
                this.logText = '❌ 加载日志失败：' + e.message;
            }
        },
        async readIncrement() {
            if (!this.currentFile || !this.running || this._loading || this.intervalMs <= 0) return;
            this._loading = true;
            try {
                const d = await get('/sys/api/log/read', {
                    file: this.currentFile, offset: this.offset
                });
                if (d && d.success) {
                    if (d.truncated) {
                        await this.reloadTail();
                    } else if (d.content) {
                        this.logText += d.content;
                        this.offset = d.offset || this.offset;
                        this.updateTime = new Date().toLocaleTimeString();
                        this.$nextTick(() => { if (this.autoScroll) this.scrollBottom(); });
                    }
                }
            } catch (e) {
                console.warn('[SysLog] 增量读取失败', e);
            } finally {
                this._loading = false;
            }
        },
        onFileChange() { this.offset = 0; this.reloadTail(); },
        onIntervalChange() {
            this.intervalMs = parseInt(this.intervalMs, 10) || 0;
            this.restartTimer();
        },
        toggleAuto() {
            this.running = !this.running;
            this.restartTimer();
        },
        restartTimer() {
            this.stopTimer();
            if (this.running && this.intervalMs > 0) {
                this._timer = setInterval(() => this.readIncrement(), this.intervalMs);
            }
        },
        stopTimer() {
            if (this._timer) { clearInterval(this._timer); this._timer = null; }
        },
        clearLog() { this.logText = ''; },
        scrollBottom() {
            const v = this.$el.querySelector('.sys-log-viewer');
            if (v) v.scrollTop = v.scrollHeight;
            this.autoScroll = true;
        },
        onScroll() {
            const v = this.$el.querySelector('.sys-log-viewer');
            if (!v) return;
            this.autoScroll = (v.scrollHeight - v.scrollTop - v.clientHeight) < 50;
        }
    },
    mounted() {
        this.loadFiles().then(() => this.restartTimer());
    },
    beforeDestroy() {
        this.stopTimer();
    },
    style: `
        .sys-log-meta {
            display: flex; gap: 16px; flex-wrap: wrap;
            font-size: 12px; color: var(--cs-text-muted, #64748b);
            font-family: monospace; padding-bottom: 8px;
        }
        .sys-log-viewer {
            flex: 1; min-height: 0; overflow-y: auto;
            background: #0a0f1a; color: #e2e8f0;
            border-radius: 12px; border: 1px solid rgba(0,102,255,0.2);
        }
        .sys-log-pre {
            margin: 0; padding: 12px 16px;
            font-family: 'JetBrains Mono', 'Consolas', monospace;
            font-size: 12.5px; line-height: 1.55;
            white-space: pre-wrap; word-break: break-all;
        }
    `
};