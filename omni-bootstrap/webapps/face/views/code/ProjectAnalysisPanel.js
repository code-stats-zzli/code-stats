import { DirectoryTree } from './DirectoryTree.js';
import { FileSelectDialog } from './FileSelectDialog.js';
import { analysisApi } from './analysis-api.js';
import { downloadCsv } from '../../../vue/shared/download.js';

export const ProjectAnalysisPanel = {
    name: 'face-project-analysis-panel',
    components: {
        'directory-tree': DirectoryTree,
        'file-select-dialog': FileSelectDialog
    },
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
                mergeEnabled: true,
                mergeOutputFile: '',
                useGitIgnore: false,
                granularity: 'method',
                extraFullCodePaths: []
            },
            showFileSelectDialog: false,
            modules: [],
            selectedModules: [],
            modulesLoading: false,
            loading: false,
            progress: 0,
            progressText: '',
            error: '',
            files: [],
            summary: null,
            languages: [],
            mergeToken: null,
            mergeFileName: '',
            mergeGranularity: '',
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
        },
        overview() {
            if (this.summary && this.summary.totalFiles > 0) {
                return {
                    files: this.summary.totalFiles || 0,
                    lines: this.summary.totalLines || 0,
                    code: this.summary.totalCodeLines || 0,
                    comments: this.summary.totalCommentLines || 0,
                    blanks: this.summary.totalBlankLines || 0
                };
            }
            if (this.languages && this.languages.length > 0) {
                let tFiles = 0, tLines = 0, tCode = 0, tComments = 0, tBlanks = 0;
                this.languages.forEach(l => {
                    tFiles += l.files || 0;
                    tLines += l.lines || 0;
                    tCode += l.code || 0;
                    tComments += l.comments || 0;
                    tBlanks += l.blanks || 0;
                });
                return { files: tFiles, lines: tLines, code: tCode, comments: tComments, blanks: tBlanks };
            }
            return { files: 0, lines: 0, code: 0, comments: 0, blanks: 0 };
        },
        granularityLabel() {
            const g = this.mergeGranularity || this.config.granularity;
            const map = { line: '行级（完整代码）', method: '方法级', class: '类级（仅类名）' };
            return map[g] || g || '-';
        }
    },
    mounted() {
        // 原生onclick兜底，挂载组件实例到根DOM
        if(this.$el){
            this.$el.__panelComp = this;
        }
        this.loadDefaultConfig().then(() => this.loadModules());
    },
    methods: {
        openFileSelectDialog(){
            this.showFileSelectDialog = true;
            setTimeout(()=>{
                // 兜底：如果undefined/null，强制赋值 '.'
                let root = this.config.rootDir;
                if(root === undefined || root === null || root.trim() === ''){
                    root = '.';
                }
                console.log("[父] openFileSelectDialog 准备调用子组件 triggerLoadTree，root=", root);
                if(this.$refs.fileSelectComp){
                    this.$refs.fileSelectComp.triggerLoadTree(root);
                }else{
                    console.warn("[父] $refs.fileSelectComp 获取不到子组件实例！");
                }
            },0);
        },
        handleSelectDialogClose(){
            this.showFileSelectDialog = false;
        },
        handleSelectConfirm(val){
            this.config.extraFullCodePaths = val;
            this.showFileSelectDialog = false;
        },
        async loadDefaultConfig() {
            try {
                const cfg = await analysisApi.getCodeConfig();
                if (cfg && typeof cfg === 'object') {
                    // 只复制cfg中不为undefined的字段，不覆盖本地默认值
                    if(cfg.rootDir !== undefined) this.config.rootDir = cfg.rootDir;
                    if(cfg.extensions !== undefined) this.config.extensions = cfg.extensions;
                    if(cfg.excludePaths !== undefined) this.config.excludePaths = cfg.excludePaths;
                    if(cfg.extraPaths !== undefined) this.config.extraPaths = cfg.extraPaths;
                    if(cfg.excludeComments !== undefined) this.config.excludeComments = cfg.excludeComments;
                    if(cfg.threadCount !== undefined) this.config.threadCount = cfg.threadCount;
                    if(cfg.sortBy !== undefined) this.config.sortBy = cfg.sortBy;
                    if(cfg.mergeEnabled !== undefined) this.config.mergeEnabled = cfg.mergeEnabled;
                    if(cfg.mergeOutputFile !== undefined) this.config.mergeOutputFile = cfg.mergeOutputFile;
                    if(cfg.useGitIgnore !== undefined) this.config.useGitIgnore = cfg.useGitIgnore;
                    if(cfg.granularity !== undefined) this.config.granularity = cfg.granularity;
                }
                if (!this.config.threadCount || this.config.threadCount <= 0) {
                    this.config.threadCount = 4;
                }
                if (!this.config.granularity) {
                    this.config.granularity = 'method';
                }
                // 兜底：保证rootDir永远不为空
                if(this.config.rootDir === undefined || this.config.rootDir === null || this.config.rootDir.trim() === ''){
                    this.config.rootDir = '.';
                }
            } catch (e) {
                console.warn('[FaceCode] 加载默认配置失败', e);
                // 异常也要兜底rootDir
                if(this.config.rootDir === undefined || this.config.rootDir === null || this.config.rootDir.trim() === ''){
                    this.config.rootDir = '.';
                }
            }
        },
        async loadModules() {
            this.modulesLoading = true;
            try {
                const list = await analysisApi.getModules(this.config.rootDir || '.');
                this.modules = Array.isArray(list) ? list : [];
                this.selectedModules = this.modules.filter(m => m.selected).map(m => m.path);
            } catch (e) {
                console.warn('[FaceCode] 扫描模块失败', e);
                this.modules = [];
                this.selectedModules = [];
            } finally {
                this.modulesLoading = false;
            }
        },
        selectAllModules() {
            this.selectedModules = this.modules.map(m => m.path);
        },
        clearAllModules() {
            this.selectedModules = [];
        },
        onDirSelect(node) {
            if (!node || !node.directory) return;
            this.config.rootDir = node.path;
            this.loadModules();
        },
        async analyze() {
            if (this.loading) return;
            this.loading = true;
            this.error = '';
            this.files = [];
            this.summary = null;
            this.languages = [];
            this.mergeToken = null;
            this.mergeFileName = '';
            this.mergeGranularity = '';
            this.page = 1;
            this.progress = 5;
            this.progressText = '正在启动分析...';
            try {
                const body = Object.assign({}, this.config);
                body.threadCount = parseInt(body.threadCount, 10) || 4;
                body.excludeComments = !!body.excludeComments;
                body.mergeEnabled = !!body.mergeEnabled;
                body.useGitIgnore = !!body.useGitIgnore;
                body.granularity = this.config.granularity || 'method';
                body.extraFullCodePaths = this.config.extraFullCodePaths;
                if (this.selectedModules && this.selectedModules.length > 0) {
                    body.modules = this.selectedModules.join(',');
                }
                this.progress = 30;
                this.progressText = '正在扫描文件...';
                const data = await analysisApi.analyzeCode(body);
                this.files = Array.isArray(data.files) ? data.files : [];
                this.summary = data.summary || {};
                this.mergeToken = data.mergeToken || null;
                this.mergeFileName = data.mergeFileName || '';
                this.mergeGranularity = data.mergeGranularity || '';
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
                if ((!this.summary || !this.summary.totalFiles) && this.files.length > 0) {
                    let tLines = 0, tCode = 0, tComments = 0, tBlanks = 0;
                    this.files.forEach(f => {
                        tLines += f.lines || 0;
                        tCode += f.codeLines || 0;
                        tComments += f.commentLines || 0;
                        tBlanks += f.blankLines || 0;
                    });
                    this.summary = {
                        totalFiles: this.files.length,
                        totalLines: tLines,
                        totalCodeLines: tCode,
                        totalCommentLines: tComments,
                        totalBlankLines: tBlanks
                    };
                }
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
                mergeEnabled: true,
                mergeOutputFile: '',
                useGitIgnore: false,
                granularity: 'class',
                extraFullCodePaths: []
            };
            this.files = [];
            this.summary = null;
            this.languages = [];
            this.mergeToken = null;
            this.mergeFileName = '';
            this.mergeGranularity = '';
            this.error = '';
            this.progress = 0;
            this.progressText = '';
            this.page = 1;
            this.modules = [];
            this.selectedModules = [];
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
    <section class="project-panel">
        <aside class="project-tree">
            <directory-tree :root-path="config.rootDir" @select="onDirSelect"></directory-tree>
        </aside>
        <div class="project-right">
            <div class="face-card">
                <div class="face-card-title">
                    ⚙️ 代码分析配置
                    <span style="font-size:11px;font-weight:400;color:#94a3b8;">
                        来自 config.yaml
                    </span>
                </div>
                <div class="face-form-grid">
                    <div class="face-form-row" style="grid-column:1/-1;">
                        <label>根目录</label>
                        <input type="text" v-model="config.rootDir"
                               placeholder="在左侧目录树点击选择，或手动输入">
                        <button class="face-btn" @click="loadModules" :disabled="modulesLoading"
                                style="margin-left:8px;white-space:nowrap;">
                            {{ modulesLoading ? '⏳' : '📦 扫描模块' }}
                        </button>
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
                        <label>分析粒度</label>
                        <select v-model="config.granularity" title="控制合并文件（可导入）的输出粒度">
                            <option value="line">行级（完整代码）</option>
                            <option value="method">方法级（默认）</option>
                            <option value="class">类级（仅类名）</option>
                        </select>
                    </div>
                    <div class="face-form-row">
                        <label>追加完整行级文件</label>
                        <button class="face-btn" onclick="this.closest('.project-panel').__panelComp.openFileSelectDialog()">
                            📂 选择({{config.extraFullCodePaths.length}}项)
                        </button>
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
                        <input type="text" v-model="config.mergeOutputFile"
                               placeholder="如 D:/output/merged.txt">
                    </div>
                </div>
                <div class="face-actions">
                    <button class="face-btn primary" @click="analyze" :disabled="loading">
                        {{ loading ? '⏳ 分析中...' : '🚀 开始分析' }}
                    </button>
                    <button class="face-btn" @click="loadDefaultConfig" :disabled="loading">📋 默认配置</button>
                    <button class="face-btn" @click="clearConfig" :disabled="loading">🗑️ 清空</button>
                </div>
                <div class="face-progress" v-if="progress > 0">
                    <div class="face-progress-track">
                        <div class="face-progress-fill" :style="{ width: progress + '%' }"></div>
                    </div>
                    <div class="face-progress-text">{{ progressText }}</div>
                </div>
                <div class="face-error" v-if="error">❌ {{ error }}</div>
            </div>
            <div class="face-card" v-if="modules.length > 0">
                <div class="face-card-title">
                    📦 项目模块
                    <span style="font-size:11px;font-weight:400;color:#94a3b8;">
                        共 {{ modules.length }} 个，已选 {{ selectedModules.length }}
                    </span>
                    <span style="margin-left:auto;display:flex;gap:6px;">
                        <button class="face-btn" @click="selectAllModules" :disabled="loading">全选</button>
                        <button class="face-btn" @click="clearAllModules" :disabled="loading">清空</button>
                    </span>
                </div>
                <div class="module-grid">
                    <label v-for="m in modules" :key="m.path" class="module-item">
                        <input type="checkbox" :value="m.path" v-model="selectedModules" />
                        <span class="module-name">{{ m.name }}</span>
                    </label>
                </div>
                <div class="module-tip">
                    💡 未选中任何模块 = 扫描根目录全部文件；勾选后 = 仅分析/合并选中模块。
                </div>
            </div>
            <div class="face-card">
                <div class="face-card-title">📈 统计总览</div>
                <div class="stat-overview">
                    <div class="stat-box">
                        <div class="stat-num">{{ overview.files }}</div>
                        <div class="stat-label">文件数</div>
                    </div>
                    <div class="stat-box">
                        <div class="stat-num">{{ overview.code }}</div>
                        <div class="stat-label">代码行</div>
                    </div>
                    <div class="stat-box">
                        <div class="stat-num">{{ overview.comments }}</div>
                        <div class="stat-label">注释行</div>
                    </div>
                    <div class="stat-box">
                        <div class="stat-num">{{ overview.blanks }}</div>
                        <div class="stat-label">空行</div>
                    </div>
                    <div class="stat-box">
                        <div class="stat-num">{{ overview.lines }}</div>
                        <div class="stat-label">代码总行数</div>
                    </div>
                </div>
                <div class="stat-lang-block" v-if="languages.length">
                    <div class="stat-lang-title">🌐 语言类型</div>
                    <div class="face-lang-list">
                        <span class="face-lang-item" v-for="l in languages" :key="l.name">
                            <b>{{ l.name }}</b> · {{ l.files }} 文件 · {{ l.code }} 代码行
                        </span>
                    </div>
                </div>
                <div class="face-actions" style="margin-top:12px">
                    <button class="face-btn primary" v-if="mergeToken" @click="downloadMerge">
                        📥 下载合并文件（可导入）
                    </button>
                    <button class="face-btn" @click="exportCsv" :disabled="!files.length">
                        📎 导出 CSV
                    </button>
                </div>
                <div v-if="mergeToken" class="merge-tip">
                    ✅ 已生成可导入合并文件：<b>{{ mergeFileName || 'merged.txt' }}</b>
                    <span style="margin-left:8px;color:#0369a1;">
                        （输出粒度：{{ granularityLabel }}）
                    </span>
                </div>
            </div>
            <div class="face-result">
                <div class="face-result-head">
                    <div class="face-card-title" style="margin-bottom:0">📄 合并文件列表</div>
                    <div class="face-summary" v-if="files.length">
                        <div class="item">共 <span class="num">{{ files.length }}</span> 个文件</div>
                    </div>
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
                        <div>在左侧目录树选择根目录，然后点击「开始分析」</div>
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
                        第 {{ page }} / {{ totalPages }} 页
                    </span>
                </div>
            </div>
        </div>
        <!-- 弹窗遮罩+内容：全部父组件控制v‑if，销毁整个组件实例 -->
        <div v-if="showFileSelectDialog" class="file-select-mask" @click.self="handleSelectDialogClose">
          <file-select-dialog
              ref="fileSelectComp"
              @close="handleSelectDialogClose"
              :value="config.extraFullCodePaths"
              @confirm="handleSelectConfirm"
          ></file-select-dialog>
        </div>

    </section>
    `,
    style: `
    .project-panel{display:flex;gap:14px;height:100%;min-height:0;padding:12px 0}
    .project-tree{width:280px;flex-shrink:0;min-height:550px;
        background:rgba(255,255,255,.85);border:1px solid rgba(0,102,255,.18);
        border-radius:18px;backdrop-filter:blur(16px);overflow:hidden;
        display:flex;flex-direction:column}
    .project-right{flex:1;min-width:0;min-height:0;
        display:flex;flex-direction:column;gap:12px;overflow-y:auto;padding-right:4px}
    .stat-overview{display:grid;grid-template-columns:repeat(5,1fr);gap:10px;margin-bottom:12px}
    .stat-box{background:rgba(0,102,255,.06);border:1px solid rgba(0,102,255,.15);
        border-radius:12px;padding:12px 8px;text-align:center}
    .stat-num{font-size:22px;font-weight:700;color:#0066ff;
        font-family:'JetBrains Mono',monospace;line-height:1.2}
    .stat-label{font-size:12px;color:#64748b;margin-top:4px}
    .stat-lang-block{margin-top:6px}
    .stat-lang-title{font-size:13px;color:#475569;font-weight:600;margin-bottom:8px}
    .merge-tip{margin-top:10px;padding:10px 14px;border-radius:10px;
        background:rgba(34,197,94,.08);border:1px solid rgba(34,197,94,.25);
        color:#166534;font-size:12.5px;line-height:1.6}
    .module-grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));
        gap:8px 12px;margin:6px 0}
    .module-item{display:flex;align-items:center;gap:6px;padding:6px 10px;
        border:1px solid rgba(0,102,255,.15);border-radius:10px;background:#fff;
        font-size:12.5px;cursor:pointer;transition:.15s;font-family:'JetBrains Mono',monospace}
    .module-item:hover{border-color:rgba(0,102,255,.45);background:rgba(0,102,255,.04)}
    .module-item input[type="checkbox"]{width:15px;height:15px;accent-color:#0066ff;cursor:pointer}
    .module-name{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
    .module-tip{margin-top:10px;padding:8px 12px;border-radius:8px;
        background:rgba(0,102,255,.06);color:#64748b;font-size:12px;line-height:1.5}
    .face-result{display:flex;flex-direction:column;min-height:400px;
        background:rgba(255,255,255,.85);border:1px solid rgba(0,102,255,.18);
        border-radius:18px;overflow:hidden}
    .face-table-wrap{flex:1;overflow:auto}
    .face-table th{position:sticky;top:0;z-index:2;background:#f8fafc}
    .file-select-mask{
        position:fixed;inset:0;background:rgba(0,0,0,0.45);z-index:9999;
        display:flex;align-items:center;justify-content:center;backdrop-filter:blur(2px)
    }
    `
};