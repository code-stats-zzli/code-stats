import { get } from '../../utils/http.js';

export const SysLog = {
    template: `
    <div class="sys-log-wrap" style="display:flex;flex-direction:column;height:100%">
        <div class="sys-toolbar" style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;flex-wrap:wrap;gap:10px">
            <div style="display:flex;gap:8px;align-items:center">
                <label>文件</label>
                <select class="cs-input" v-model="currentFile" @change="loadTail" style="width:180px">
                    <option v-for="f in files" :key="f.name" :value="f.name">{{f.name}} ({{(f.size/1024).toFixed(1)}} KB)</option>
                </select>
                <button class="cs-btn" @click="loadFiles">🔄 刷新</button>
            </div>
            <div style="display:flex;gap:8px;align-items:center">
                <label>行数</label>
                <select class="cs-input" v-model="linesCount" @change="loadTail" style="width:80px">
                    <option value="200">200</option>
                    <option value="500">500</option>
                    <option value="1000">1000</option>
                </select>
                <button class="cs-btn" :class="{active: autoRefresh}" @click="toggleAuto">{{autoRefresh ? '⏸ 暂停' : '▶ 继续'}}</button>
                <button class="cs-btn" @click="logText = ''">🗑 清屏</button>
                <button class="cs-btn" @click="scrollToBottom">⬇ 底部</button>
            </div>
        </div>
        <div class="sys-log-meta" style="display:flex;gap:16px;font-size:12px;color:#64748b;padding:4px 0 8px;border-bottom:1px solid #e2e8f0;margin-bottom:8px">
            <span>偏移: {{offset}}</span>
            <span>状态: {{autoRefresh ? '🟢 实时' : '⏸ 暂停'}}</span>
            <span>更新: {{updateTime}}</span>
        </div>
        <div class="sys-log-body" ref="logBody" style="flex:1;background:#0a0f1a;color:#e2e8f0;border-radius:8px;overflow-y:auto;padding:12px;font-family:monospace;font-size:12.5px;white-space:pre-wrap;border:1px solid rgba(0,102,255,0.2)">
            <pre style="margin:0">{{logText}}</pre>
        </div>
    </div>`,
    data() {
        return { files: [], currentFile: '', linesCount: '500', logText: '', offset: 0, autoRefresh: true, updateTime: '', timer: null };
    },
    methods: {
        async loadFiles() {
            try {
                const d = await get('/sys/api/log/files');
                if (d.success && d.files) {
                    this.files = d.files;
                    if (!this.currentFile && this.files.length) {
                        this.currentFile = this.files[0].name;
                        await this.loadTail();
                    }
                }
            } catch (e) { console.warn(e); }
        },
        async loadTail() {
            if (!this.currentFile) return;
            try {
                const d = await get('/sys/api/log/tail', { file: this.currentFile, lines: this.linesCount });
                if (d.success) {
                    this.logText = (d.lines || []).join('\n') + '\n';
                    this.offset = d.offset || 0;
                    this.updateTime = new Date().toLocaleTimeString();
                    this.$nextTick(this.scrollToBottom);
                }
            } catch (e) { console.warn(e); }
        },
        async readIncrement() {
            if (!this.autoRefresh || !this.currentFile) return;
            try {
                const d = await get('/sys/api/log/read', { file: this.currentFile, offset: this.offset });
                if (d.success) {
                    if (d.truncated) await this.loadTail();
                    else if (d.content) {
                        this.logText += d.content;
                        this.offset = d.offset;
                        this.updateTime = new Date().toLocaleTimeString();
                        this.$nextTick(this.scrollToBottom);
                    }
                }
            } catch (e) {}
        },
        scrollToBottom() { if (this.$refs.logBody) this.$refs.logBody.scrollTop = this.$refs.logBody.scrollHeight; },
        toggleAuto() { this.autoRefresh = !this.autoRefresh; if (this.autoRefresh) this.startTimer(); },
        startTimer() { if (this.timer) clearInterval(this.timer); this.timer = setInterval(this.readIncrement, 2000); }
    },
    mounted() { this.loadFiles(); this.startTimer(); },
    beforeDestroy() { if (this.timer) clearInterval(this.timer); }
};