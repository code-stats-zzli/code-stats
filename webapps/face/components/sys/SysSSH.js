/**
 * 远程 SSH 管理
 * 左侧连接列表 + 右侧 4 个 Tab：目录 / 命令 / 编辑 / 端口扫描 / 命令文档
 */
import { get, post } from '../../utils/http.js';
import { PageShell } from '../common/PageShell.js';
import { Message } from '../../../vue/ui/feedback.js';
import { ConfirmDialog } from '../common/ConfirmDialog.js';
import { SysSSHCommands } from './SysSSHCommands.js';
import { SysSSHPortScan } from './SysSSHPortScan.js';

export const SysSSH = {
    components: { PageShell, SysSSHCommands, SysSSHPortScan },
    template: `
        <page-shell title="🔐 远程 SSH" sub="连接 / 目录浏览 / 命令执行 / 文件编辑 / 端口扫描">
            <template #actions>
                <button class="cs-btn primary" @click="openConnModal(null)">＋ 新增连接</button>
                <button class="cs-btn" @click="loadConnections">🔄 刷新</button>
            </template>

            <div style="flex:1;display:flex;min-height:0;overflow:hidden;">
                <!-- 左侧连接列表 -->
                <aside class="ssh-side">
                    <div class="ssh-side-title">服务器</div>
                    <div class="ssh-conn-list">
                        <div v-for="c in connections" :key="c.id"
                             class="ssh-conn-item"
                             :class="{active: currentId === c.id}"
                             @click="selectConn(c.id)">
                            <div class="ssh-conn-head">
                                <span :class="'ssh-conn-status ' + (c.lastTestOk ? 'ok' : 'unk')">●</span>
                                <span class="ssh-conn-name">{{c.name || c.host}}</span>
                            </div>
                            <div class="ssh-conn-meta">{{c.username}}@{{c.host}}:{{c.port}}</div>
                            <div class="ssh-conn-actions">
                                <button class="ssh-mini-btn" @click.stop="testConn(c.id)">测试</button>
                                <button class="ssh-mini-btn" @click.stop="openConnModal(c)">编辑</button>
                                <button class="ssh-mini-btn danger" @click.stop="deleteConn(c.id)">删除</button>
                            </div>
                        </div>
                        <div v-if="!connections.length" class="ssh-empty">暂无连接</div>
                    </div>
                </aside>

                <!-- 右侧内容 -->
                <div class="ssh-main">
                    <div v-if="!currentId" class="ssh-empty-main">👈 请选择左侧服务器</div>
                    <template v-else>
                        <div class="ssh-tabs">
                            <button class="ssh-tab" :class="{active: tab==='files'}" @click="tab='files'">📁 目录浏览</button>
                            <button class="ssh-tab" :class="{active: tab==='cmd'}" @click="tab='cmd'">⌨️ 命令执行</button>
                            <button class="ssh-tab" :class="{active: tab==='edit'}" @click="tab='edit'">📝 文件编辑</button>
                            <button class="ssh-tab" :class="{active: tab==='scan'}" @click="tab='scan'">🔍 端口扫描</button>
                            <button class="ssh-tab" :class="{active: tab==='cmds'}" @click="tab='cmds'">📖 命令文档</button>
                        </div>

                        <!-- 目录浏览 -->
                        <div v-if="tab==='files'" class="ssh-pane">
                            <div class="ssh-path-bar">
                                <input class="cs-input" v-model="currentPath" @keydown.enter="refreshFiles" />
                                <button class="cs-btn" @click="refreshFiles">前往</button>
                                <button class="cs-btn" @click="goUp">↑ 上级</button>
                                <button class="cs-btn" @click="newDir">＋ 新建目录</button>
                                <button class="cs-btn" @click="pickUpload">⬆ 上传</button>
                                <input type="file" style="display:none;" ref="uploadInput" @change="onUpload" />
                            </div>
                            <div class="ssh-file-list">
                                <div v-for="(f, i) in files" :key="i"
                                     class="ssh-file-row"
                                     :class="{'is-dir': f.directory}"
                                     @dblclick="onFileDblClick(f)">
                                    <span class="ssh-file-icon">{{f.directory ? '📁' : '📄'}}</span>
                                    <span class="ssh-file-name">{{f.name}}</span>
                                    <span class="ssh-file-size">{{f.directory ? '' : formatSize(f.size)}}</span>
                                    <span class="ssh-file-time">{{f.modified || ''}}</span>
                                    <span class="ssh-file-actions">
                                        <button v-if="!f.directory" class="ssh-mini-btn" @click.stop="openInEditor(f.path)">编辑</button>
                                        <button v-if="!f.directory" class="ssh-mini-btn" @click.stop="downloadFile(f.path)">下载</button>
                                        <button class="ssh-mini-btn" @click.stop="renameFile(f)">重命名</button>
                                        <button class="ssh-mini-btn danger" @click.stop="deleteFile(f)">删除</button>
                                    </span>
                                </div>
                                <div v-if="!files.length" class="ssh-empty">目录为空</div>
                            </div>
                        </div>

                        <!-- 命令执行 -->
                        <div v-if="tab==='cmd'" class="ssh-pane">
                            <textarea class="cs-input ssh-cmd-input" v-model="cmdText"
                                      placeholder="输入远程命令，Ctrl+Enter 执行" rows="3"
                                      @keydown="onCmdKeydown"></textarea>
                            <div class="ssh-cmd-actions">
                                <button class="cs-btn primary" @click="runCmd" :disabled="running">
                                    {{running ? '执行中...' : '▶ 执行'}}
                                </button>
                                <button class="cs-btn" @click="cmdText=''; cmdOutput=''">🗑 清空</button>
                                <span class="ssh-cmd-meta">{{cmdMeta}}</span>
                            </div>
                            <pre class="ssh-terminal">{{cmdOutput}}</pre>
                        </div>

                        <!-- 文件编辑 -->
                        <div v-if="tab==='edit'" class="ssh-pane">
                            <div class="ssh-edit-bar">
                                <input class="cs-input" v-model="editPath" readonly
                                       placeholder="从目录浏览中双击文件打开" />
                                <button class="cs-btn primary" @click="saveEditor" :disabled="!editPath">💾 保存</button>
                            </div>
                            <textarea class="cs-input ssh-edit-content"
                                      v-model="editContent"
                                      placeholder="双击左侧目录中的文件以加载内容"
                                      spellcheck="false"></textarea>
                        </div>

                        <!-- 端口扫描 -->
                        <div v-if="tab==='scan'" class="ssh-pane">
                            <sys-s-s-h-port-scan v-if="currentId" :connection-id="currentId"></sys-s-s-h-port-scan>
                        </div>

                        <!-- 命令文档 -->
                        <div v-if="tab==='cmds'" class="ssh-pane">
                            <sys-s-s-h-commands></sys-s-s-h-commands>
                        </div>
                    </template>
                </div>

                <!-- 连接弹窗 -->
                <div v-if="showConnModal" class="ssh-modal-mask" @click.self="showConnModal=false">
                    <div class="ssh-modal">
                        <div class="ssh-modal-head">
                            <span>{{editingConn.id ? '编辑' : '新增'}}服务器</span>
                            <span class="close-btn" @click="showConnModal=false">✖</span>
                        </div>
                        <div class="ssh-modal-body">
                            <label>名称</label>
                            <input class="cs-input" v-model="editingConn.name" />
                            <div style="display:flex;gap:10px;">
                                <div style="flex:1;">
                                    <label>Host</label>
                                    <input class="cs-input" v-model="editingConn.host" />
                                </div>
                                <div style="width:120px;">
                                    <label>Port</label>
                                    <input class="cs-input" type="number" v-model.number="editingConn.port" />
                                </div>
                            </div>
                            <label>用户名</label>
                            <input class="cs-input" v-model="editingConn.username" />
                            <label>私钥路径（可选）</label>
                            <input class="cs-input" v-model="editingConn.keyPath"
                                   placeholder="留空则使用默认私钥 ~/.ssh/id_rsa" />
                            <label>密码（可选，不写盘，仅内存持有）</label>
                            <input class="cs-input" type="password" v-model="editingConn.password"
                                   :placeholder="editingConn.id ? '留空表示不修改' : '与私钥二选一'" />
                            <label>备注</label>
                            <input class="cs-input" v-model="editingConn.remark" />
                        </div>
                        <div class="ssh-modal-foot">
                            <button class="cs-btn" @click="showConnModal=false">取消</button>
                            <button class="cs-btn primary" @click="saveConn">保存</button>
                        </div>
                    </div>
                </div>
            </div>
        </page-shell>
    `,
    data() {
        return {
            tab: 'files',
            connections: [],
            currentId: null,
            currentOs: 'linux',
            currentPath: '/',
            files: [],
            // 命令
            cmdText: '',
            cmdOutput: '',
            cmdMeta: '',
            running: false,
            // 编辑
            editPath: '',
            editContent: '',
            // 弹窗
            showConnModal: false,
            editingConn: this._emptyConn()
        };
    },
    methods: {
        _emptyConn() {
            return {
                id: null, name: '', host: '', port: 22, username: '',
                keyPath: '', password: '', remark: ''
            };
        },
        formatSize(b) {
            if (b == null) return '-';
            if (b < 1024) return b + ' B';
            if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
            return (b / 1048576).toFixed(2) + ' MB';
        },
        async loadConnections() {
            try {
                const d = await get('/sys/api/ssh/connections');
                if (d && d.success) {
                    this.connections = d.data || [];
                }
            } catch (e) {
                Message.error('加载连接失败：' + e.message);
            }
        },
        async selectConn(id) {
            const c = this.connections.find(x => x.id === id);
            if (!c) return;
            this.currentId = id;
            this.currentOs = c.osType === 'windows' ? 'windows' : 'linux';
            this.currentPath = this.currentOs === 'windows' ? 'C:\\' : '/';
            this.files = [];
            this.cmdOutput = '';
            this.cmdMeta = '';
            this.editPath = '';
            this.editContent = '';
            this.tab = 'files';
            await this.refreshFiles();
        },
        async refreshFiles() {
            if (!this.currentId) return;
            try {
                const d = await post('/sys/api/ssh/list', { id: this.currentId, path: this.currentPath });
                if (d && d.success) {
                    this.files = d.data || [];
                } else {
                    this.files = [];
                    Message.error('加载目录失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                this.files = [];
                Message.error('加载目录失败：' + e.message);
            }
        },
        goUp() {
            if (!this.currentPath) return;
            const sep = this.currentOs === 'windows' ? '\\' : '/';
            let p = this.currentPath.replace(/[\\/]+$/, '');
            const idx = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'));
            if (idx > 0) {
                p = p.substring(0, idx);
                if (this.currentOs === 'windows' && /^[A-Za-z]:$/.test(p)) p += '\\';
            } else {
                p = this.currentOs === 'windows' ? 'C:\\' : '/';
            }
            this.currentPath = p;
            this.refreshFiles();
        },
        onFileDblClick(f) {
            if (f.directory) {
                this.currentPath = f.path;
                this.refreshFiles();
            } else {
                this.openInEditor(f.path);
            }
        },
        async openInEditor(path) {
            try {
                const d = await post('/sys/api/ssh/read', { id: this.currentId, path });
                if (d && d.success) {
                    this.editPath = path;
                    this.editContent = (d.data && d.data.content) || '';
                    this.tab = 'edit';
                } else {
                    Message.error('读取失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('读取失败：' + e.message);
            }
        },
        async saveEditor() {
            if (!this.editPath) return;
            try {
                const b64 = btoa(unescape(encodeURIComponent(this.editContent)));
                const d = await post('/sys/api/ssh/write', {
                    id: this.currentId, path: this.editPath, content: b64
                });
                if (d && d.success) Message.success('已保存');
                else Message.error('保存失败：' + (d && d.error || '未知'));
            } catch (e) {
                Message.error('保存失败：' + e.message);
            }
        },
        async runCmd() {
            if (!this.cmdText.trim()) return;
            this.running = true;
            this.cmdOutput = '⏳ 执行中...\n';
            try {
                const d = await post('/sys/api/ssh/exec', { id: this.currentId, cmd: this.cmdText });
                if (d && d.success) {
                    const r = d.data || {};
                    let out = '';
                    if (r.stdout) out += r.stdout;
                    if (r.stderr) out += (out ? '\n' : '') + '[stderr]\n' + r.stderr;
                    if (!out) out = '(无输出)';
                    this.cmdOutput = out;
                    this.cmdMeta = 'exit=' + r.exitCode + ' · ' + r.durationMs + 'ms';
                } else {
                    this.cmdOutput = '❌ ' + (d && d.error || '执行失败');
                    this.cmdMeta = '';
                }
            } catch (e) {
                this.cmdOutput = '❌ ' + e.message;
            } finally {
                this.running = false;
            }
        },
        onCmdKeydown(e) {
            if (e.ctrlKey && e.key === 'Enter') {
                e.preventDefault();
                this.runCmd();
            }
        },
        async newDir() {
            const name = await ConfirmDialog.prompt({ title: '新目录名', defaultValue: '' });
            if (!name) return;
            try {
                const d = await post('/sys/api/ssh/mkdir', {
                    id: this.currentId, parent: this.currentPath, name
                });
                if (d && d.success) {
                    Message.success('创建成功');
                    this.refreshFiles();
                } else {
                    Message.error('创建失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('创建失败：' + e.message);
            }
        },
        async renameFile(f) {
            const sep = this.currentOs === 'windows' ? '\\' : '/';
            const idx = Math.max(f.path.lastIndexOf('/'), f.path.lastIndexOf('\\'));
            const parent = idx > 0 ? f.path.substring(0, idx) : '';
            const newName = await ConfirmDialog.prompt({ title: '新名称', defaultValue: f.name });
            if (!newName || newName === f.name) return;
            const to = parent ? (parent + sep + newName) : newName;
            try {
                const d = await post('/sys/api/ssh/rename', { id: this.currentId, from: f.path, to });
                if (d && d.success) {
                    Message.success('已重命名');
                    this.refreshFiles();
                } else {
                    Message.error('重命名失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('重命名失败：' + e.message);
            }
        },
        async deleteFile(f) {
            if (!await ConfirmDialog.confirm({ title: '确定删除 ' + f.path + ' ？', type: 'warning', danger: true })) return;
            try {
                const d = await post('/sys/api/ssh/delete', { id: this.currentId, path: f.path });
                if (d && d.success) {
                    Message.success('已删除');
                    this.refreshFiles();
                } else {
                    Message.error('删除失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('删除失败：' + e.message);
            }
        },
        downloadFile(path) {
            const url = window.apiUrl('/sys/api/ssh/download?id=' + encodeURIComponent(this.currentId) + '&path=' + encodeURIComponent(path));
            window.open(url, '_blank');
        },
        pickUpload() {
            const inp = this.$el.querySelector('input[type="file"]');
            if (inp) inp.click();
        },
        async onUpload(e) {
            const f = e.target.files && e.target.files[0];
            if (!f) return;
            const fd = new FormData();
            fd.append('file', f);
            fd.append('id', this.currentId);
            fd.append('path', this.currentPath);
            try {
                const resp = await fetch(window.apiUrl('/sys/api/ssh/upload'), { method: 'POST', body: fd });
                const d = await resp.json();
                if (d && d.success) {
                    Message.success('上传成功');
                    this.refreshFiles();
                } else {
                    Message.error('上传失败：' + (d && d.error || '未知'));
                }
            } catch (err) {
                Message.error('上传失败：' + err.message);
            } finally {
                e.target.value = '';
            }
        },
        openConnModal(c) {
            this.editingConn = c ? { ...c, password: '' } : this._emptyConn();
            this.showConnModal = true;
        },
        async saveConn() {
            const c = this.editingConn;
            if (!c.name || !c.host || !c.username) {
                Message.warning('请填写名称 / Host / 用户名');
                return;
            }
            if (!c.id && !c.keyPath && !c.password) {
                Message.warning('请填写「密码」或「私钥路径」其中一项');
                return;
            }
            try {
                const d = await post('/sys/api/ssh/connection/save', c);
                if (d && d.success) {
                    Message.success('保存成功');
                    this.showConnModal = false;
                    await this.loadConnections();
                    if (d.data && d.data.id) this.selectConn(d.data.id);
                } else {
                    Message.error('保存失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('保存失败：' + e.message);
            }
        },
        async testConn(id) {
            try {
                const d = await post('/sys/api/ssh/connection/test', { id });
                if (d && d.success) {
                    if (d.data && d.data.success) Message.success('连接成功');
                    else Message.error('连接失败：' + (d.data && d.data.error || '未知'));
                    this.loadConnections();
                } else {
                    Message.error('测试失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('测试失败：' + e.message);
            }
        },
        async deleteConn(id) {
            if (!await ConfirmDialog.danger({ title: '确定删除该连接？' })) return;
            try {
                const d = await post('/sys/api/ssh/connection/delete', { id });
                if (d && d.success) {
                    Message.success('已删除');
                    if (this.currentId === id) this.currentId = null;
                    this.loadConnections();
                } else {
                    Message.error('删除失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('删除失败：' + e.message);
            }
        }
    },
    mounted() { this.loadConnections(); },
    style: `
        .ssh-side {
            width: 240px; flex-shrink: 0;
            border-right: 1px solid rgba(0,102,255,0.15);
            display: flex; flex-direction: column;
            background: rgba(255,255,255,0.4);
        }
        .ssh-side-title {
            padding: 10px 14px; font-weight: 600;
            color: #0066ff; font-size: 13px;
            border-bottom: 1px solid rgba(0,102,255,0.15);
        }
        .ssh-conn-list { flex: 1; overflow-y: auto; padding: 8px; }
        .ssh-conn-item {
            padding: 8px 10px; border-radius: 10px;
            background: #fff; border: 1px solid rgba(0,102,255,0.15);
            margin-bottom: 6px; cursor: pointer;
            transition: 0.15s;
        }
        .ssh-conn-item:hover { border-color: #0066ff; }
        .ssh-conn-item.active {
            background: rgba(0,102,255,0.08);
            border-color: #0066ff;
            border-left: 3px solid #0066ff;
        }
        .ssh-conn-head { display: flex; gap: 6px; align-items: center; margin-bottom: 3px; }
        .ssh-conn-status { font-size: 12px; }
        .ssh-conn-status.ok { color: #22c55e; }
        .ssh-conn-status.unk { color: #94a3b8; }
        .ssh-conn-name {
            font-weight: 600; font-size: 13px;
            overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
        }
        .ssh-conn-meta {
            font-size: 11px; color: #64748b;
            font-family: monospace; margin-bottom: 6px;
        }
        .ssh-conn-actions { display: flex; gap: 4px; flex-wrap: wrap; }
        .ssh-mini-btn {
            background: rgba(0,102,255,0.08); border: 1px solid rgba(0,102,255,0.2);
            color: #0066ff; padding: 1px 8px; border-radius: 10px;
            cursor: pointer; font-size: 11px; font-family: inherit;
        }
        .ssh-mini-btn:hover { background: #0066ff; color: #fff; }
        .ssh-mini-btn.danger:hover { background: #ef4444; border-color: #ef4444; }
        .ssh-empty { text-align: center; color: #94a3b8; padding: 20px 10px; font-size: 12px; }

        .ssh-main {
            flex: 1; min-width: 0;
            display: flex; flex-direction: column;
        }
        .ssh-empty-main {
            flex: 1; display: flex; align-items: center; justify-content: center;
            color: #94a3b8; font-size: 14px;
        }
        .ssh-tabs {
            display: flex; gap: 4px;
            padding: 8px 12px 0;
            border-bottom: 1px solid rgba(0,102,255,0.15);
            flex-shrink: 0;
        }
        .ssh-tab {
            padding: 6px 14px; border: none; background: transparent;
            border-bottom: 2px solid transparent;
            color: #64748b; font-size: 12.5px; cursor: pointer;
            font-family: inherit; border-radius: 8px 8px 0 0;
        }
        .ssh-tab:hover { background: rgba(0,102,255,0.06); color: #0066ff; }
        .ssh-tab.active {
            color: #0066ff; border-bottom-color: #0066ff;
            background: rgba(0,102,255,0.08); font-weight: 600;
        }
        .ssh-pane {
            flex: 1; min-height: 0;
            padding: 10px 14px;
            display: flex; flex-direction: column;
            overflow: hidden;
        }
        .ssh-path-bar {
            display: flex; gap: 6px; margin-bottom: 8px;
            flex-wrap: wrap;
        }
        .ssh-path-bar .cs-input { flex: 1; min-width: 200px; }
        .ssh-file-list {
            flex: 1; min-height: 0; overflow: auto;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 8px; background: rgba(255,255,255,0.5);
        }
        .ssh-file-row {
            display: grid;
            grid-template-columns: 24px 1fr 90px 140px 240px;
            align-items: center; gap: 8px;
            padding: 6px 12px;
            border-bottom: 1px solid rgba(0,0,0,0.04);
            font-size: 12.5px; cursor: pointer;
        }
        .ssh-file-row:hover { background: rgba(0,102,255,0.05); }
        .ssh-file-row.is-dir .ssh-file-name { color: #0066ff; font-weight: 500; }
        .ssh-file-name {
            font-family: monospace;
            overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
        }
        .ssh-file-size, .ssh-file-time {
            font-size: 11px; color: #64748b; font-family: monospace;
        }
        .ssh-file-actions { display: flex; gap: 3px; justify-content: flex-end; }
        .ssh-cmd-input {
            font-family: 'JetBrains Mono', monospace;
            min-height: 70px;
        }
        .ssh-cmd-actions {
            display: flex; gap: 8px; align-items: center;
            margin: 8px 0; flex-shrink: 0;
        }
        .ssh-cmd-meta {
            margin-left: auto; font-size: 11.5px; color: #94a3b8;
            font-family: monospace;
        }
        .ssh-terminal {
            flex: 1; min-height: 0;
            margin: 0; padding: 12px 14px;
            background: #0a0f1a; color: #22c55e;
            font-family: 'JetBrains Mono', monospace;
            font-size: 12.5px; line-height: 1.5;
            border-radius: 8px;
            overflow: auto;
            white-space: pre-wrap; word-break: break-all;
        }
        .ssh-edit-bar {
            display: flex; gap: 8px; margin-bottom: 8px;
        }
        .ssh-edit-bar .cs-input { flex: 1; }
        .ssh-edit-content {
            flex: 1; min-height: 0;
            font-family: 'JetBrains Mono', monospace;
            font-size: 12.5px; line-height: 1.5;
            resize: none;
        }

        /* 弹窗 */
        .ssh-modal-mask {
            position: fixed; inset: 0;
            background: rgba(0,0,0,0.5); backdrop-filter: blur(4px);
            z-index: 10003;
            display: flex; align-items: center; justify-content: center;
        }
        .ssh-modal {
            background: #fff; border-radius: 16px;
            width: 520px; max-width: 94%;
            max-height: 88vh; overflow: hidden;
            display: flex; flex-direction: column;
            box-shadow: 0 20px 60px rgba(0,0,0,0.3);
        }
        .ssh-modal-head {
            padding: 14px 20px; border-bottom: 1px solid #e2e8f0;
            display: flex; justify-content: space-between;
            font-weight: 600; color: #0066ff;
        }
        .ssh-modal-head .close-btn { cursor: pointer; color: #94a3b8; }
        .ssh-modal-head .close-btn:hover { color: #ef4444; }
        .ssh-modal-body {
            padding: 14px 20px; overflow-y: auto; flex: 1;
        }
        .ssh-modal-body label {
            display: block; margin: 10px 0 4px;
            font-size: 12.5px; font-weight: 600; color: #1e293b;
        }
        .ssh-modal-body label:first-child { margin-top: 0; }
        .ssh-modal-foot {
            padding: 12px 20px; border-top: 1px solid #e2e8f0;
            display: flex; justify-content: flex-end; gap: 10px;
        }
    `
};