/**
 * 题库管理（SimpleVue 标准组件版）
 * 按 demo/questionbank 真实功能：合并配置 / 执行进度 / 结果 / 数据预览 / 导出。
 */
import { questionApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

export const QuestionBankModule = {
    name: 'questionbank-module',
    data() {
        return {
            tab: 'result',
            rootDir: '', keyword: '', namePrefixes: '', outputFile: '',
            busy: false, progress: 0, progressText: '',
            result: null, fileList: [], previewRows: [], previewKeyword: '',
            error: ''
        };
    },
    computed: {
        filteredPreview() {
            if (!this.previewKeyword) return this.previewRows;
            const k = this.previewKeyword.toLowerCase();
            return this.previewRows.filter(r => Object.values(r || {}).some(v => String(v).toLowerCase().indexOf(k) >= 0));
        }
    },
    methods: {
        reset() {
            this.rootDir = ''; this.keyword = ''; this.namePrefixes = ''; this.outputFile = '';
            this.result = null; this.fileList = []; this.previewRows = []; this.error = '';
        },
        async merge() {
            if (!this.rootDir.trim()) { this.error = '请填写根目录'; return; }
            this.busy = true; this.error = ''; this.progress = 10; this.progressText = '扫描文件…';
            try {
                const d = await unwrap(questionApi.merge({
                    rootDir: this.rootDir, keyword: this.keyword,
                    namePrefixes: this.namePrefixes, outputFile: this.outputFile
                }));
                this.progress = 100; this.progressText = '完成';
                this.result = d;
                this.fileList = (d && (d.files || d.matchedFiles)) || [];
                await this.loadPreview();
            } catch (e) { this.error = '合并失败：' + e.message; this.progressText = '失败'; }
            finally { this.busy = false; }
        },
        async loadPreview() {
            try {
                const d = await unwrap(questionApi.preview({ rootDir: this.rootDir, keyword: this.keyword }));
                this.previewRows = Array.isArray(d) ? d : (d && (d.rows || d.items)) || [];
            } catch (e) { /* 预览可选 */ }
        },
        downloadUrl() { return questionApi.exportUrl ? questionApi.exportUrl({ outputFile: this.outputFile }) : '#'; }
    },
    template: `
        <div class="qb-container">
            <div class="qb-config card">
                <h2>📚 题库分析配置</h2>
                <div class="qb-row"><label>根目录：</label>
                    <input type="text" v-model="rootDir" placeholder="例如: D:/题库"></div>
                <div class="qb-row"><label>文件名模糊匹配：</label>
                    <input type="text" v-model="keyword" placeholder="例如: 真题"></div>
                <div class="qb-row"><label>文件名前缀匹配：</label>
                    <input type="text" v-model="namePrefixes" placeholder="例如: 真题,模拟卷,测试">
                    <span class="qb-hint">多个前缀以英文逗号分隔</span></div>
                <div class="qb-row"><label>合并输出文件：</label>
                    <input type="text" v-model="outputFile" placeholder="例如: D:/merged/题库合并.txt"></div>
                <div class="qb-actions">
                    <button class="btn-primary" :disabled="busy" @click="merge">🚀 开始合并</button>
                    <button class="btn-secondary" @click="reset">重置</button>
                </div>
                <div class="qb-progress" v-if="busy || progress===100">
                    <div class="qb-bar"><div class="qb-fill" :style="{ width: progress + '%' }"></div></div>
                    <div class="qb-progress-text">{{ progressText }} · {{ progress }}%</div>
                </div>
                <div class="qb-error" v-if="error">{{ error }}</div>
            </div>

            <div class="qb-tabs">
                <button class="qb-tab" :class="{ active: tab==='result' }" @click="tab='result'">合并结果</button>
                <button class="qb-tab" :class="{ active: tab==='preview' }" @click="tab='preview'">数据预览</button>
            </div>

            <div class="qb-card card" v-show="tab==='result'">
                <h3>合并结果 <a v-if="result" :href="downloadUrl()" class="qb-dl">⬇ 下载合并文件</a></h3>
                <pre v-if="result">{{ result }}</pre>
                <div class="qb-empty" v-else>请先执行合并操作</div>
                <h4>匹配的文件列表</h4>
                <ul class="qb-file-list">
                    <li v-for="(f,i) in fileList" :key="i">{{ typeof f === 'string' ? f : (f.name || f.path) }}</li>
                    <li class="qb-empty" v-if="!fileList.length">暂无</li>
                </ul>
            </div>

            <div class="qb-card card" v-show="tab==='preview'">
                <h3>数据预览（支持模糊搜索）</h3>
                <input type="text" v-model="previewKeyword" placeholder="搜索...">
                <table class="qb-table">
                    <thead><tr><th v-for="(v,k) in (filteredPreview[0]||{})" :key="k">{{ k }}</th></tr></thead>
                    <tbody><tr v-for="(r,i) in filteredPreview" :key="i">
                        <td v-for="(v,k) in r" :key="k">{{ v }}</td></tr></tbody>
                </table>
                <div class="qb-empty" v-if="!filteredPreview.length">暂无预览数据</div>
            </div>
        </div>
    `,
    style: demoCss + `
        .qb-container { padding:16px; } .qb-card, .qb-config { padding:16px; margin-bottom:12px; }
        .qb-row { display:flex; gap:10px; align-items:center; margin-bottom:10px; }
        .qb-row label { width:180px; text-align:right; font-size:13px; }
        .qb-row input { flex:1; padding:7px 10px; border:1px solid var(--ui-border,#444); border-radius:5px;
            background:var(--ui-surface-2,#222); color:var(--ui-ink,#ddd); }
        .qb-hint { font-size:11px; opacity:.6; }
        .qb-actions { display:flex; gap:8px; justify-content:flex-end; margin-top:12px; }
        .qb-progress { margin-top:12px; } .qb-bar { height:8px; background:var(--ui-surface-2,#333); border-radius:4px; overflow:hidden; }
        .qb-fill { height:100%; background:var(--ui-brand,#3b6fd4); transition:width .3s; }
        .qb-progress-text { font-size:12px; opacity:.7; margin-top:4px; }
        .qb-error { color:#d94848; font-size:12px; margin-top:8px; }
        .qb-tabs { display:flex; gap:6px; margin-bottom:10px; }
        .qb-tab { padding:8px 16px; border:1px solid var(--ui-border,#444); background:transparent; color:var(--ui-ink,#ddd);
            border-radius:6px; cursor:pointer; } .qb-tab.active { background:var(--ui-brand,#3b6fd4); color:#fff; }
        .qb-card h3 { margin:0 0 10px; } .qb-card h4 { margin:16px 0 8px; }
        .qb-dl { float:right; font-size:12px; }
        .qb-file-list { list-style:none; padding:0; } .qb-file-list li { padding:4px 8px; border-bottom:1px solid var(--ui-border,#333); font-size:12px; }
        .qb-table { width:100%; border-collapse:collapse; font-size:12px; margin-top:10px; }
        .qb-table th, .qb-table td { padding:5px 8px; border:1px solid var(--ui-border,#333); text-align:left; }
        .qb-empty { padding:20px; opacity:.6; text-align:center; }
        .btn-primary, .btn-secondary { padding:7px 16px; border-radius:5px; cursor:pointer; border:1px solid var(--ui-border,#444); }
        .btn-primary { background:var(--ui-brand,#3b6fd4); color:#fff; } .btn-secondary { background:transparent; color:var(--ui-ink,#ddd); }
    `
};
