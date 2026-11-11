/**
 * 代码分析：配置 + 分析 + 结果 + 代码导入
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const CodeStats = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="📈 代码分析" sub="行数统计 / 依赖分析 / 代码导入">
                <button class="cs-btn" :class="{active: mode==='analyze'}" @click="mode='analyze'">📊 分析</button>
                <button class="cs-btn" :class="{active: mode==='import'}"  @click="mode='import'">📥 导入</button>
            </page-header>

            <div class="cs-page-body">
                <!-- 分析 Tab -->
                <div v-if="mode==='analyze'" class="cs-scroll" style="display:flex;flex-direction:column;gap:16px;flex:1">
                    <div class="cs-panel">
                        <div class="cs-grid cs-grid-2">
                            <ui-form-item label="根目录">
                                <ui-input v-model="cfg.rootDir" placeholder="D:/work/space/CodeStats"></ui-input>
                            </ui-form-item>
                            <ui-form-item label="扩展名">
                                <ui-input v-model="cfg.extensions" placeholder="java,xml"></ui-input>
                            </ui-form-item>
                            <ui-form-item label="排除路径">
                                <ui-input v-model="cfg.excludePaths" placeholder="test,target"></ui-input>
                            </ui-form-item>
                            <ui-form-item label="线程数">
                                <ui-input-number v-model="cfg.threadCount" :min="1" :max="32"></ui-input-number>
                            </ui-form-item>
                        </div>
                        
                        <div style="display:flex;gap:8px;margin-top:16px">
                            <button class="cs-btn primary" @click="analyze" :disabled="analyzing">🚀 开始分析</button>
                            <button class="cs-btn" @click="resetConfig">重置</button>
                        </div>
                        <ui-progress v-if="analyzing" :percentage="progress" show-text style="margin-top:16px"></ui-progress>
                    </div>

                    <div v-if="result" class="cs-panel">
                        <div style="display:flex;gap:8px;margin-bottom:12px">
                            <button class="cs-btn" :class="{active: showFiles}" @click="showFiles=true">文件列表</button>
                            <button class="cs-btn" :class="{active: !showFiles}" @click="showFiles=false">摘要统计</button>
                        </div>
                        
                        <div v-if="showFiles" class="cs-scroll" style="max-height:400px; overflow-y:auto;">
                            <ui-table :columns="fileCols" :data="result.files || []"></ui-table>
                        </div>
                        
                        <div v-else>
                            <ui-descriptions :items="summaryItems" :column="2" border></ui-descriptions>
                            <h4 style="margin:16px 0 12px;color:var(--cs-accent);font-size:14px;">语言分布</h4>
                            <ui-table :columns="langCols" :data="langRows"></ui-table>
                        </div>
                    </div>
                </div>

                <!-- 导入 Tab -->
                <div v-if="mode==='import'" class="cs-page-body" style="flex:1">
                    <div class="cs-panel">
                        <div style="display:flex;gap:8px;margin-bottom:12px;flex-wrap:wrap;align-items:center">
                            <button class="cs-btn" @click="loadSample">🎬 示例</button>
                            <button class="cs-btn" @click="parseContent" :disabled="parsing">🔍 解析</button>
                            <ui-input v-model="targetRoot" placeholder="目标根目录绝对路径" style="flex:1;min-width:200px;max-width:400px;"></ui-input>
                            <button class="cs-btn primary" @click="doImport" :disabled="!parsedFiles.length">🚀 导入</button>
                        </div>
                        
                        <ui-code-editor v-model="mdInput" language="markdown" height="220px"
                                        placeholder="粘贴 AI 输出的 Markdown 或合并文件内容..."></ui-code-editor>
                        <div v-if="parseMsg" class="cs-muted" style="margin-top:8px;font-size:13px;">{{parseMsg}}</div>
                    </div>

                    <div v-if="parsedFiles.length" class="cs-panel" style="flex:1;min-height:0;display:flex;flex-direction:column;margin-top:16px">
                        <h4 style="margin:0 0 12px;color:var(--cs-accent);font-size:14px;">
                            📂 解析结果：{{parsedFiles.length}} 个文件
                        </h4>
                        <div class="cs-scroll" style="max-height:300px;overflow-y:auto;flex:1">
                            <ui-list :data="parsedFiles" :bordered="true">
                                <template #default="{item}">
                                    <div style="display:flex;justify-content:space-between;font-size:12.5px;font-family:var(--cs-font-mono)">
                                        <span>📄 {{item.path}}</span>
                                        <span class="cs-muted">{{item.size}} B</span>
                                    </div>
                                </template>
                            </ui-list>
                        </div>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            mode: 'analyze',
            cfg: { rootDir: '', extensions: 'java', excludePaths: '', threadCount: 4 },
            analyzing: false,
            progress: 0,
            result: null,
            showFiles: true,
            fileCols: [
                { title: '文件路径', prop: 'path' },
                { title: '总行数', prop: 'lines' },
                { title: '代码', prop: 'codeLines' },
                { title: '注释', prop: 'commentLines' },
                { title: '语言', prop: 'language' }
            ],
            langCols: [
                { title: '语言', prop: 'lang' },
                { title: '文件', prop: 'files' },
                { title: '行数', prop: 'lines' }
            ],
            // 导入
            mdInput: '',
            targetRoot: '',
            parsedFiles: [],
            parsing: false,
            parseMsg: ''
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
                const c = await get('/code/api/config');
                Object.assign(this.cfg, {
                    rootDir: c.rootDir || '',
                    extensions: c.extensions || 'java',
                    excludePaths: c.excludePaths || '',
                    threadCount: c.threadCount || 4
                });
            } catch (e) { /* ignore */ }
        },
        async analyze() {
            if (!this.cfg.rootDir) {
                alert('请输入根目录');
                return;
            }
            this.analyzing = true;
            this.progress = 10;
            try {
                const params = new URLSearchParams(this.cfg);
                const data = await get('/code/api/analyze?' + params.toString());
                if (data.error) throw new Error(data.error);
                this.result = data;
                this.progress = 100;
            } catch (e) {
                alert('分析失败：' + e.message);
            } finally {
                setTimeout(() => { this.analyzing = false; }, 500);
            }
        },
        resetConfig() {
            this.loadConfig();
            this.result = null;
        },
        loadSample() {
            this.mdInput = [
                '// ======== Hello.java ========',
                'public class Hello {',
                '    public static void main(String[] args) {',
                '        System.out.println("Hello, CodeStats!");',
                '    }',
                '}',
                '',
                '// ======== README.md ========',
                '# 简单示例项目',
                '',
                '这是示例代码。'
            ].join('\n');
        },
        async parseContent() {
            if (!this.mdInput.trim()) { this.parseMsg = '内容为空'; return; }
            this.parsing = true;
            this.parseMsg = '⏳ 解析中...';
            try {
                const d = await post('/import/api/parse', {
                    content: this.mdInput, format: 'auto'
                });
                if (!d.success) throw new Error(d.error || '解析失败');
                this.parsedFiles = (d.files || []).filter(f => !f.error);
                this.parseMsg = `✅ 解析成功：${this.parsedFiles.length} 个文件 / 共 ${d.total} 项`;
            } catch (e) {
                this.parsedFiles = [];
                this.parseMsg = '❌ ' + e.message;
            } finally {
                this.parsing = false;
            }
        },
        async doImport() {
            if (!this.targetRoot) { alert('请填写目标根目录'); return; }
            if (!confirm(`将 ${this.parsedFiles.length} 个文件导入到\n${this.targetRoot} ？`)) return;
            try {
                const d = await post('/import/api/import', {
                    content: this.mdInput,
                    format: 'auto',
                    targetRoot: this.targetRoot,
                    conflict: 'OVERWRITE',
                    selectedPaths: this.parsedFiles.map(f => f.path)
                });
                if (d.success) alert('✅ 导入完成：成功 ' + (d.result.success || 0));
                else alert('❌ ' + (d.error || '失败'));
            } catch (e) {
                alert('❌ ' + e.message);
            }
        }
    },
    mounted() {
        this.loadConfig();
    }
};