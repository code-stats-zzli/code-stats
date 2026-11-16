import { ideApi } from './ide/ide-api.js';
import { IdeSidebar } from './ide/IdeSidebar.js';
import { IdeLifecycle } from './ide/IdeLifecycle.js';
import { IdeEditor } from './ide/IdeEditor.js';
import { IdeConsole } from './ide/IdeConsole.js';
import { IdeConfigDialog } from './ide/IdeConfigDialog.js';

export const LocalIdePanel = {
    name: 'local-ide-panel',
    components: {
        'ide-sidebar':   IdeSidebar,
        'ide-lifecycle': IdeLifecycle,
        'ide-editor':    IdeEditor,
        'ide-console':   IdeConsole,
        'ide-config-dialog': IdeConfigDialog
    },
    data() {
        return {
            projects: [],
            currentProject: '',
            currentFile: null,
            consoleVisible: false,
            consoleLines: [],
            runSessionId: null,
            consolePollTimer: null,
            showConfigDialog: false
        };
    },
    async mounted() {
        await this.loadProjects();
    },
    beforeUnmount() {
        this.stopConsolePoll();
    },
    methods: {
        async loadProjects() {
            try {
                const list = await ideApi.listProjects();
                this.projects = Array.isArray(list) ? list : [];
                if (!this.currentProject && this.projects.length > 0) {
                    this.currentProject = this.projects[0].path;
                }
            } catch (e) {
                this.appendConsole('error', '加载项目失败: ' + e.message);
            }
        },
        changeProject(path) {
            this.currentProject = path;
            this.currentFile = null;
        },
        async openFile(node) {
            if (!node || node.directory) return;
            try {
                const fileData = await ideApi.readFile(node.path);
                if (typeof fileData === 'string') {
                    this.currentFile = { path: node.path, content: fileData };
                } else {
                    this.currentFile = fileData;
                }
            } catch (e) {
                this.appendConsole('error', '打开文件失败: ' + e.message);
                this.consoleVisible = true;
            }
        },
        async saveFile(payload) {
            try {
                await ideApi.saveFile(payload);
                this.appendConsole('ok', '文件已保存: ' + payload.path);
            } catch (e) {
                this.appendConsole('error', '保存失败: ' + e.message);
                this.consoleVisible = true;
            }
        },
        onEditorSave(payload) { this.saveFile(payload); },
        toggleConsole() { this.consoleVisible = !this.consoleVisible; },
        clearConsole() { this.consoleLines = []; },
        appendConsole(level, text) {
            this.consoleLines.push({ level, text, ts: Date.now() });
            if (this.consoleLines.length > 2000) {
                this.consoleLines = this.consoleLines.slice(-1500);
            }
        },

        // 顶层一键运行
        async runQuick() {
            if (!this.currentProject) {
                this.appendConsole('error', '未选择项目');
                this.consoleVisible = true;
                return;
            }
            try {
                const cfg = await ideApi.getRunConfig();
                if (cfg && cfg.mainClass) {
                    this.runMain(cfg);
                } else {
                    this.appendConsole('error', '未配置主类，请先在 ⚙️ 配置中设置');
                    this.consoleVisible = true;
                    this.showConfigDialog = true;
                }
            } catch (e) {
                this.appendConsole('error', '获取运行配置失败: ' + e.message);
            }
        },

        async runLifecycle(phase) {
            if (!this.currentProject) {
                this.appendConsole('error', '未选择项目');
                this.consoleVisible = true;
                return;
            }
            this.consoleVisible = true;
            this.appendConsole('info', '▶ mvn ' + phase + ' @ ' + this.currentProject);
            try {
                const res = await ideApi.runLifecycle({
                    project: this.currentProject,
                    phase: phase
                });
                this.runSessionId = res.sessionId || null;
                if (res.output) this.appendConsole('info', res.output);
                if (this.runSessionId) this.startConsolePoll();
            } catch (e) {
                this.appendConsole('error', '执行失败: ' + e.message);
            }
        },

        async runMain(cfg) {
            if (!this.currentProject) {
                this.appendConsole('error', '未选择项目');
                this.consoleVisible = true;
                return;
            }
            if (!cfg || !cfg.mainClass) {
                this.appendConsole('error', '未填写主类');
                this.consoleVisible = true;
                return;
            }
            this.showConfigDialog = false;
            this.consoleVisible = true;
            this.appendConsole('info', '▶ 运行 ' + cfg.mainClass);
            try {
                const res = await ideApi.runMain({
                    project: this.currentProject,
                    mainClass: cfg.mainClass,
                    vmArgs: cfg.vmArgs,
                    programArgs: cfg.programArgs,
                    workDir: cfg.workDir
                });
                this.runSessionId = res.sessionId || null;
                if (this.runSessionId) this.startConsolePoll();
            } catch (e) {
                this.appendConsole('error', '启动失败: ' + e.message);
            }
        },

        startConsolePoll() {
            this.stopConsolePoll();
            if (!this.runSessionId) return;
            this.consolePollTimer = setInterval(async () => {
                try {
                    const res = await ideApi.getConsole(this.runSessionId);
                    if (res.lines && res.lines.length) {
                        res.lines.forEach(l => this.appendConsole(l.level || 'info', l.text));
                    }
                    if (res.done) {
                        this.stopConsolePoll();
                    }
                } catch (e) {
                    this.stopConsolePoll();
                }
            }, 800);
        },
        stopConsolePoll() {
            if (this.consolePollTimer) {
                clearInterval(this.consolePollTimer);
                this.consolePollTimer = null;
            }
        }
    },
    template: `
        <section class="ide-root">
            <div class="ide-topbar">
                <span class="ide-brand">🔷 WEB-IDE</span>
                <span class="ide-project-tag" v-if="currentProject">📦 {{ currentProject }}</span>
                <span class="ide-spacer"></span>
                <!-- 新增：顶层运行按钮 -->
                <button class="ide-btn primary" @click="runQuick">▶️ 运行</button>
                <!-- 优化：配置按钮改图标 -->
                <button class="ide-icon-btn" @click="showConfigDialog = true" title="构建与运行配置">⚙️</button>
                <button class="ide-btn" @click="toggleConsole">
                    {{ consoleVisible ? '▼ 隐藏控制台' : '▲ 显示控制台' }}
                </button>
            </div>
            <div class="ide-body">
                <ide-sidebar :project="currentProject"
                             :projects="projects"
                             @project-change="changeProject"
                             @file-select="openFile"
                             @refresh-projects="loadProjects"></ide-sidebar>
                <div class="ide-center">
                    <ide-editor :file="currentFile" @save="onEditorSave"></ide-editor>
                </div>
                <ide-lifecycle @run="runLifecycle"></ide-lifecycle>
            </div>
            <ide-console :visible="consoleVisible"
                         :lines="consoleLines"
                         @toggle="toggleConsole"
                         @clear="clearConsole"></ide-console>

            <ide-config-dialog v-if="showConfigDialog"
                               @close="showConfigDialog = false"
                               @run="runMain"></ide-config-dialog>
        </section>
    `,
    style: `
        .ide-root{display:flex;flex-direction:column;height:100%;min-height:0;
            gap:10px;padding:12px 0;background:transparent}
        .ide-topbar{display:flex;align-items:center;gap:10px;
            padding:0 14px;height:40px;flex-shrink:0;
            background:rgba(255,255,255,.86);
            border:1px solid rgba(0,102,255,.18);
            border-radius:12px;backdrop-filter:blur(16px)}
        .ide-brand{font-size:14px;font-weight:700;color:#0066ff}
        .ide-project-tag{font-size:12px;color:#475569;
            font-family:'JetBrains Mono',monospace;
            padding:2px 10px;border-radius:12px;
            background:rgba(0,102,255,.08);border:1px solid rgba(0,102,255,.15)}
        .ide-spacer{flex:1}
        .ide-body{flex:1;min-height:0;display:flex;gap:10px}
        .ide-center{flex:1;min-width:0;min-height:0;display:flex;flex-direction:column}
        .ide-btn{padding:6px 14px;border:1px solid rgba(0,102,255,.3);
            border-radius:8px;background:rgba(0,102,255,.08);color:#0066ff;
            cursor:pointer;font-size:12.5px;font-family:inherit;transition:.15s}
        .ide-btn:hover{background:rgba(0,102,255,.16)}
        .ide-btn.primary{background:#0066ff;color:#fff;border-color:#0066ff}
        .ide-btn.primary:hover{background:#0050cc}
        .ide-btn.small{padding:4px 10px;font-size:11.5px}
        .ide-btn:disabled{opacity:.55;cursor:not-allowed}
        .ide-icon-btn {
            background: rgba(0,102,255,.06);
            border: 1px solid rgba(0,102,255,.2);
            border-radius: 8px;
            cursor: pointer;
            font-size: 14px;
            padding: 6px 10px;
            color: #0066ff;
            display: flex;
            align-items: center;
            justify-content: center;
            transition: .15s;
            font-family: inherit;
        }
        .ide-icon-btn:hover { background: rgba(0,102,255,.14); }
    `
};


