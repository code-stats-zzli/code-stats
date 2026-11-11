import { apiUrl } from '../api.js';

export const CodeStats = {
    template: `
        <div class="card">
            <h2 style="margin-bottom:16px; color:#0066ff;">📊 代码分析</h2>
            <div class="grid-2">
                <div class="form-row"><label>根目录</label><ui-input v-model="rootDir" class="field" placeholder="D:/work/space/CodeStats"/></div>
                <div class="form-row"><label>扩展名</label><ui-input v-model="extensions" class="field"/></div>
                <div class="form-row"><label>排除路径</label><ui-input v-model="excludePaths" class="field"/></div>
                <div class="form-row"><label>线程数</label><ui-input-number v-model="threadCount" :min="1" :max="16"/></div>
            </div>
            <div style="display:flex; gap:8px; margin:16px 0;">
                <ui-button type="primary" @click="analyze">🚀 开始分析</ui-button>
                <ui-button @click="reset">重置</ui-button>
            </div>
            <ui-progress v-if="analyzing" :percentage="progress" :show-text="true"/>
            <div v-if="result">
                <div style="display:flex; gap:8px; margin:16px 0;">
                    <ui-button size="small" :type="showFiles?'primary':'default'" @click="showFiles=true">文件列表</ui-button>
                    <ui-button size="small" :type="!showFiles?'primary':'default'" @click="showFiles=false">摘要统计</ui-button>
                </div>
                <div v-if="showFiles">
                    <ui-table :columns="fileCols" :data="result.files || []"/>
                </div>
                <div v-else>
                    <ui-descriptions :items="summaryItems" :column="2" border/>
                    <div style="margin-top:16px;">
                        <h4 style="margin-bottom:8px;">语言分布</h4>
                        <ui-table :columns="langCols" :data="langRows"/>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            rootDir: '', extensions: 'java', excludePaths: '', threadCount: 4,
            analyzing: false, progress: 0, result: null, showFiles: true,
            fileCols: [
                { title: '文件路径', prop: 'path' },
                { title: '总行数', prop: 'lines' },
                { title: '代码行', prop: 'codeLines' },
                { title: '注释', prop: 'commentLines' },
                { title: '语言', prop: 'language' }
            ],
            langCols: [
                { title: '语言', prop: 'lang' },
                { title: '文件数', prop: 'files' },
                { title: '总行数', prop: 'lines' }
            ]
        };
    },
    computed: {
        summaryItems() {
            if (!this.result) return [];
            const s = this.result.summary || {};
            return [
                { label: '总文件数', value: s.totalFiles || 0 },
                { label: '总行数', value: s.totalLines || 0 },
                { label: '代码行', value: s.totalCodeLines || 0 },
                { label: '注释行', value: s.totalCommentLines || 0 },
                { label: '空行', value: s.totalBlankLines || 0 },
                { label: '耗时(ms)', value: s.durationMs || 0 }
            ];
        },
        langRows() {
            if (!this.result) return [];
            return Object.entries(this.result.languages || {}).map(([lang, s]) => ({
                lang, files: s.files, lines: s.lines
            }));
        }
    },
    methods: {
        async loadConfig() {
            try {
                const r = await fetch(apiUrl('/code/api/config'));
                if (r.ok) {
                    const c = await r.json();
                    Object.assign(this.$data, {
                        rootDir: c.rootDir || '', extensions: c.extensions || 'java',
                        excludePaths: c.excludePaths || '', threadCount: c.threadCount || 4
                    });
                }
            } catch (e) { /* ignore */ }
        },
        async analyze() {
            this.analyzing = true; this.progress = 10;
            try {
                const params = new URLSearchParams({ rootDir: this.rootDir, extensions: this.extensions, excludePaths: this.excludePaths, threadCount: this.threadCount });
                const r = await fetch(apiUrl('/code/api/analyze?' + params));
                this.progress = 80;
                const d = await r.json();
                if (d.error) throw new Error(d.error);
                this.result = d; this.progress = 100;
                setTimeout(() => this.analyzing = false, 800);
                Message.success('分析完成');
            } catch (e) {
                Message.error('分析失败: ' + e.message);
                this.analyzing = false;
            }
        },
        reset() { this.loadConfig(); }
    },
    mounted() { this.loadConfig(); }
};