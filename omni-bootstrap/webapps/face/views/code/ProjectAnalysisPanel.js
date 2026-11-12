import { analysisApi } from './analysis-api.js';
import { downloadCsv } from '../../../vue/shared/download.js';

export const ProjectAnalysisPanel = {
    name: 'face-project-analysis-panel',

    data() {
        return {
            config: {
                rootDir: '.',
                extensions: 'java',
                excludePaths: 'target,node_modules,.git',
                extraPaths: '',
                excludeComments: true,
                threadCount: 4,
                sortBy: 'lines',
                mergeEnabled: false,
                mergeOutputFile: '',
                useGitIgnore: false
            },
            loading: false,
            progress: 0,
            progressText: '',
            error: '',
            result: null,
            files: [],
            summary: null,
            languages: [],
            mergeOutput: null,
            mergeToken: null,
            mergeFileName: '',
            page: 1,
            pageSize: 20
        };
    },

    computed: {
        totalPages() {
            return Math.max(1, Math.ceil(this.files.length / this.pageSize));
        },
        pagedFiles() {
            const start = (this.page - 1) * this.pageSize;
            return this.files.slice(start, start + this.pageSize);
        },
        pageNumbers() {
            const total = this.totalPages;
            const cur = this.page;
            const start = Math.max(1, cur - 2);
            const end = Math.min(total, cur + 2);
            const arr = [];
            for (let i = start; i <= end; i++) arr.push(i);
            return arr;
        }
    },

    mounted() {
        this.loadDefaultConfig();
    },

    methods: {
        async loadDefaultConfig() {
            try {
                const cfg = await analysisApi.getCodeConfig();
                if (cfg && typeof cfg === 'object') {
                    Object.assign(this.config, cfg);
                }
            } catch (e) {
                console.warn('[FaceCode] 加载默认配置失败', e);
            }
        },

        async analyze() {
            if (this.loading) return;
            this.loading = true;
            this.error = '';
            this.result = null;
            this.files = [];
            this.summary = null;
            this.languages = [];
            this.mergeOutput = null;
            this.mergeToken = null;
            this.mergeFileName = '';
            this.page = 1;
            this.progress = 5;
            this.progressText = '正在启动分析...';

            try {
                const body = Object.assign({}, this.config);
                body.threadCount = parseInt(body.threadCount, 10) || 4;
                body.excludeComments = !!body.excludeComments;
                body.mergeEnabled = !!body.mergeEnabled;
                body.useGitIgnore = !!body.useGitIgnore;

                this.progress = 30;
                this.progressText = '正在扫描文件...';

                const data = await analysisApi.analyzeCode(body);

                this.result = data;
                this.files = Array.isArray(data.files) ? data.files : [];
                this.summary = data.summary || {};
                this.mergeOutput = data.mergeOutput || null;
                this.mergeToken = data.mergeToken || null;
                this.mergeFileName = data.mergeFileName || '';
                this.languages = Object.keys(data.languages || {}).map(name => {
                    const s = data.languages[name] || {};
                    return {
                        name: name,
                        files: s.files || 0,
                        lines: s.lines || 0,
                        code: s.code || 0,
                        comments: s.comments || 0,
                        blanks: s.blanks || 0
                    };
                });

                this.progress = 100;
                this.progressText = '分析完成';
            } catch (e) {
                this.error = e && e.message ? e.message : String(e);
                this.progress = 0;
                this.progressText = '分析失败';
            } finally {
                this.loading = false;
            }
        },

        clearConfig() {
            this.config = {
                rootDir: '.',
                extensions: 'java',
                excludePaths: 'target,node_modules,.git',
                extraPaths: '',
                excludeComments: true,
                threadCount: 4,
                sortBy: 'lines',
                mergeEnabled: false,
                mergeOutputFile: '',
                useGitIgnore: false
            };
            this.result = null;
            this.files = [];
            this.summary = null;
            this.languages = [];
            this.mergeOutput = null;
            this.mergeToken = null;
            this.mergeFileName = '';
            this.error = '';
            this.progress = 0;
            this.progressText = '';
            this.page = 1;
        },

        goPage(p) {
            if (p < 1 || p > this.totalPages || p === this.page) return;
            this.page = p;
        },

        downloadMerge() {
            if (!this.mergeToken) return;
            window.open(analysisApi.downloadMergeUrl(this.mergeToken), '_blank');
        },

        exportCsv() {
            if (!this.files.length) return;
            const headers = [
                { key: 'path', title: '文件路径' },
                { key: 'lines', title: '总行数' },
                { key: 'codeLines', title: '代码行' },
                { key: 'commentLines', title: '注释行' },
                { key: 'blankLines', title: '空行' },
                { key: 'language', title: '语言' },
                { key: 'complexity', title: '复杂度' }
            ];
            downloadCsv(this.files, 'face-code-stats.csv', headers);
        }
    },

    template: `
        <section class="face-code-view" style="display:flex;flex-direction:column;height:100%;min-height:0;">
            <div class="face-card">
                <div class="face-card-title">
                    ⚙️ 代码分析配置
                    <span style="font-size:11px;font-weight:400;color:#94a3b8;">
                        复用 omni-framework-extend codestats pipeline
                    </span>
                </div>
                <div class="face-form-grid">
                    <div class="face-form-row" style="grid-column:1/-1;">
                        <label>根目录</label>
                        <input type="text" v-model="config.rootDir" placeholder="如 . 或 D:/work/git/code-stats">
                    </div>
                    <div class="face-form-row">
                        <label>扩展名</label>
                        <input type="text" v-model="config.extensions" placeholder="java,xml,properties">
                    </div>
                    <div class="face-form-row">
                        <label>排除路径</label>
                        <input type="text" v-model="config.excludePaths" placeholder="target,node_modules,.git">
                    </div>
                    <div class="face-form-row">
                        <label>额外路径</label>
                        <input type="text" v-model="config.extraPaths" placeholder="追加目录，逗号分隔">
                    </div>
                    <div class="face-form-row">
                        <label>线程数</label>
                        <input type="number" v-model="config.threadCount" min="1" max="32">
                    </div>
                    <div class="face-form-row">
                        <label>排序</label>
                        <select v-model="config.sortBy">
                            <option value="lines">行数</option>
                            <option value="name">文件名</option>
                            <option value="language">语言</option>
                            <option value="complexity">复杂度</option>
                        </select>
                    </div>
                    <div class="face-form-row">
                        <label>排除注释</label>
                        <input type="checkbox" v-model="config.excludeComments">
                    </div>
                    <div class="face-form-row">
                        <label>.gitignore</label>
                        <input type="checkbox" v-model="config.useGitIgnore">
                    </div>
                    <div class="face-form-row">
                        <label>启用合并</label>
                        <input type="checkbox" v-model="config.mergeEnabled">
                    </div>
                    <div class="face-form-row" v-if="config.mergeEnabled" style="grid-column:1/-1;">
                        <label>合并输出</label>
                        <input type="text" v-model="config.mergeOutputFile" placeholder="如 D:/output/merged.txt">
                    </div>
                </div>
                <div class="face-actions">
                    <button class="face-btn primary" @click="analyze" :disabled="loading">
                        {{ loading ? '⏳ 分析中...' : '🚀 开始分析' }}
                    </button>
                    <button class="face-btn" @click="loadDefaultConfig" :disabled="loading">📋 默认配置</button>
                    <button class="face-btn" @click="clearConfig" :disabled="loading">🗑️ 清空</button>
                    <button class="face-btn" @click="exportCsv" :disabled="!files.length">📎 导出 CSV</button>
                    <button class="face-btn" v-if="mergeToken" @click="downloadMerge">
                        📥 下载可导入合并文件
                    </button>
                </div>
                <div v-if="mergeToken" class="merge-tip">
                    ✅ 已生成可导入合并文件：<b>{{ mergeFileName || 'merged.txt' }}</b>
                    <span>格式：<code>// ======== 相对路径 ========</code>，可被「代码导入」还原。</span>
                </div>
                <div class="face-progress" v-if="progress > 0">
                    <div class="face-progress-track">
                        <div class="face-progress-fill" :style="{ width: progress + '%' }"></div>
                    </div>
                    <div class="face-progress-text">{{ progressText }}</div>
                </div>
                <div class="face-error" v-if="error">❌ {{ error }}</div>
            </div>

            <div class="face-result">
                <div class="face-result-head">
                    <div class="face-summary" v-if="summary">
                        <div class="item">文件 <span class="num">{{ summary.totalFiles }}</span></div>
                        <div class="item">总行 <span class="num">{{ summary.totalLines }}</span></div>
                        <div class="item">代码 <span class="num">{{ summary.totalCodeLines }}</span></div>
                        <div class="item">注释 <span class="num">{{ summary.totalCommentLines }}</span></div>
                        <div class="item">空行 <span class="num">{{ summary.totalBlankLines }}</span></div>
                    </div>
                    <div class="face-summary" v-else>
                        <div class="item" style="color:#94a3b8;">尚未分析</div>
                    </div>
                </div>
                <div class="face-lang-list" v-if="languages.length">
                    <span class="face-lang-item" v-for="l in languages" :key="l.name">
                        <b>{{ l.name }}</b> · 文件 {{ l.files }} · 行 {{ l.lines }} · 代码 {{ l.code }}
                    </span>
                </div>
                <div class="face-table-wrap">
                    <table class="face-table" v-if="files.length">
                        <thead>
                        <tr>
                            <th>文件路径</th><th>总行数</th><th>代码行</th><th>注释行</th>
                            <th>空行</th><th>语言</th><th>复杂度</th>
                        </tr>
                        </thead>
                        <tbody>
                        <tr v-for="f in pagedFiles" :key="f.path">
                            <td :title="f.path">{{ f.path }}</td>
                            <td>{{ f.lines }}</td>
                            <td>{{ f.codeLines }}</td>
                            <td>{{ f.commentLines }}</td>
                            <td>{{ f.blankLines }}</td>
                            <td>{{ f.language }}</td>
                            <td>{{ f.complexity }}</td>
                        </tr>
                        </tbody>
                    </table>
                    <div class="face-empty" v-else>
                        <div style="font-size:40px;margin-bottom:12px;">📊</div>
                        <div>在顶部配置根目录后，点击「开始分析」</div>
                    </div>
                </div>
                <div class="face-pagination" v-if="files.length">
                    <button class="face-page-btn" @click="goPage(page - 1)" :disabled="page <= 1">上一页</button>
                    <button class="face-page-btn"
                            v-for="p in pageNumbers" :key="p"
                            :class="{ active: p === page }"
                            @click="goPage(p)">{{ p }}</button>
                    <button class="face-page-btn" @click="goPage(page + 1)" :disabled="page >= totalPages">下一页</button>
                    <span class="face-page-info">
                        第 {{ page }} / {{ totalPages }} 页 · 共 {{ files.length }} 个文件
                    </span>
                </div>
            </div>
        </section>
    `,
    style: `
        .merge-tip{margin-top:10px;padding:8px 12px;border-radius:10px;
            background:rgba(34,197,94,.08);border:1px solid rgba(34,197,94,.25);
            color:#166534;font-size:12.5px;line-height:1.6}
        .merge-tip code{background:rgba(0,102,255,.08);color:#0066ff;
            padding:1px 5px;border-radius:4px;font-family:'JetBrains Mono',monospace}
    `
};