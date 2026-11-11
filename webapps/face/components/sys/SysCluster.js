/**
 * 集群管理
 * 主节点信息 / Worker 列表 / 3 通道部署（SSH / 本机 / 手动下载）
 */
import { get, post } from '../../utils/http.js';
import { PageShell } from '../common/PageShell.js';
import { Message } from '../../../vue/ui/feedback.js';
import { ConfirmDialog } from '../common/ConfirmDialog.js';

export const SysCluster = {
    components: { PageShell },
    template: `
        <page-shell title="🖧 集群管理" sub="主节点 / Worker 节点 / 部署">
            <template #actions>
                <button class="cs-btn" @click="refreshAll">🔄 刷新</button>
            </template>

            <div style="flex:1;display:flex;flex-direction:column;min-height:0;overflow-y:auto;padding:12px 16px;gap:14px;">
                <!-- 主节点信息 -->
                <div class="cluster-card">
                    <div class="cluster-title">🏛️ 主节点</div>
                    <div class="master-grid">
                        <div class="master-item"><div class="lbl">节点 ID</div><div class="val">{{master.nodeId || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">服务器 IP</div><div class="val">{{master.host || '-'}}:{{master.port || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">客户端 IP</div><div class="val">{{serverInfo.clientIp || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">JDK</div><div class="val">{{master.jdkVersion || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">操作系统</div><div class="val">{{master.osName || '-'}} / {{master.osArch || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">Context</div><div class="val">{{master.contextPath || '-'}}</div></div>
                        <div class="master-item"><div class="lbl">启动时间</div><div class="val">{{formatTime(master.startTime)}}</div></div>
                    </div>
                </div>

                <!-- 节点列表 -->
                <div class="cluster-card">
                    <div class="cluster-title">🔗 节点列表</div>
                    <table class="cluster-table">
                        <thead>
                            <tr>
                                <th>角色</th><th>状态</th><th>Host:Port</th>
                                <th>通道</th><th>部署包</th><th>PID</th>
                                <th>心跳</th><th>操作</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="(n,i) in nodes" :key="i">
                                <td>{{n.role === 'MASTER' ? '🏛️ MASTER' : '🧩 WORKER'}}</td>
                                <td><span :class="'cluster-badge cluster-state-' + (n.state || 'UNKNOWN')">{{n.state}}</span></td>
                                <td>{{n.host || '-'}}:{{n.port || '-'}}</td>
                                <td>{{n.channel || '-'}}</td>
                                <td>{{n.jarName || '-'}}</td>
                                <td>{{n.pid || '-'}}</td>
                                <td>{{heartbeatAgo(n.lastHeartbeat)}}</td>
                                <td>
                                    <button v-if="n.role === 'WORKER'"
                                            class="cs-btn"
                                            style="padding:3px 10px;font-size:11px;color:#ef4444;"
                                            @click="stopNode(n.nodeId)">停止</button>
                                </td>
                            </tr>
                            <tr v-if="!nodes.length">
                                <td colspan="8" style="text-align:center;color:#94a3b8;padding:30px;">
                                    暂无节点
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>

                <!-- 部署 -->
                <div class="cluster-card">
                    <div class="cluster-title">🚀 部署新 Worker</div>

                    <div class="channel-tabs">
                        <button class="cs-btn" :class="{active: channel==='ssh'}" @click="setChannel('ssh')">🔐 SSH 推送</button>
                        <button class="cs-btn" :class="{active: channel==='local'}" @click="setChannel('local')">💻 本机</button>
                        <button class="cs-btn" :class="{active: channel==='manual'}" @click="setChannel('manual')">📥 手动下载</button>
                    </div>

                    <div class="form-row">
                        <label>部署包</label>
                        <select class="cs-input" v-model="jarName" style="width:300px;">
                            <option value="">-- 选择部署包 --</option>
                            <option v-for="(p,i) in packages" :key="i" :value="p.jarName">
                                {{p.jarName}} ({{formatSize(p.size)}})
                            </option>
                        </select>
                    </div>

                    <div v-if="channel==='ssh'" class="form-row">
                        <label>目标机</label>
                        <input class="cs-input" v-model="sshHost" placeholder="192.168.1.10" style="width:160px;" />
                        <label>用户</label>
                        <input class="cs-input" v-model="sshUser" placeholder="root" style="width:120px;" />
                        <label>端口</label>
                        <input class="cs-input" v-model.number="sshPort" type="number" style="width:70px;" />
                        <button class="cs-btn" @click="checkJdk">🔍 检测 JDK</button>
                    </div>

                    <div v-if="channel==='local'" class="form-row">
                        <label>部署目录</label>
                        <input class="cs-input" v-model="localDeployDir" placeholder="留空使用 user.dir/cluster/workers" style="width:400px;" />
                        <button class="cs-btn" @click="checkJdk">🔍 检测 JDK</button>
                    </div>

                    <div v-if="jdkResult" class="jdk-list">
                        <div v-if="jdkResult.error" style="color:#ef4444;padding:6px 0;">❌ {{jdkResult.error}}</div>
                        <div v-for="(c,i) in jdkResult.candidates" :key="i" class="jdk-item">
                            <input type="radio" :name="'jdk_'+i" :value="c.path" v-model="selectedJavaPath" />
                            <span class="ver">JDK {{c.version}}</span>
                            <span class="path">{{c.path}}</span>
                        </div>
                    </div>

                    <div class="form-row">
                        <label>端口</label>
                        <input class="cs-input" v-model.number="port" type="number" placeholder="留空自动探测" style="width:130px;" />
                        <button class="cs-btn" @click="probePort">🔍 探测端口</button>
                        <span style="font-size:12px;color:#94a3b8;">{{probeHint}}</span>
                    </div>

                    <div style="margin-top:12px;display:flex;gap:8px;">
                        <button class="cs-btn primary" :disabled="!canDeploy" @click="doDeploy">🚀 部署</button>
                        <button class="cs-btn" @click="resetForm">🗑 重置</button>
                    </div>

                    <div v-if="deployResult" class="deploy-result" :class="deployResult.ok ? 'ok' : 'err'">
                        <div v-if="deployResult.ok">
                            ✅ 部署成功{{deployResult.nodeId ? '：nodeId=' + deployResult.nodeId : ''}}
                            <div v-if="deployResult.manualOnly" style="margin-top:10px;">
                                <div>下载地址：</div>
                                <pre class="manual-code">{{deployResult.downloadUrl}}</pre>
                                <div>启动命令：</div>
                                <pre class="manual-code">{{deployResult.startCommand}}</pre>
                            </div>
                        </div>
                        <div v-else>❌ {{deployResult.error}}</div>
                    </div>
                </div>
            </div>
        </page-shell>
    `,
    data() {
        return {
            master: {},
            serverInfo: {},
            nodes: [],
            packages: [],
            channel: 'ssh',
            jarName: '',
            sshHost: '',
            sshUser: '',
            sshPort: 22,
            sshKeyPath: '',
            localDeployDir: '',
            port: 0,
            probeHint: '',
            selectedJavaPath: '',
            jdkResult: null,
            deployResult: null,
            _poll: null
        };
    },
    computed: {
        canDeploy() {
            return this.jarName && this.port > 0 && (this.channel !== 'ssh' || (this.sshHost && this.sshUser));
        }
    },
    methods: {
        formatTime(t) {
            if (!t) return '-';
            try { return new Date(t).toLocaleString('zh-CN'); } catch (e) { return String(t); }
        },
        formatSize(b) {
            if (b == null) return '-';
            if (b < 1024) return b + ' B';
            if (b < 1048576) return (b / 1024).toFixed(1) + ' KB';
            return (b / 1048576).toFixed(2) + ' MB';
        },
        heartbeatAgo(t) {
            if (!t) return '-';
            const s = Math.floor((Date.now() - t) / 1000);
            return s + 's 前';
        },
        async loadMaster() {
            try {
                const d = await get('/cluster/api/master');
                if (d && d.success) this.master = d.data || {};
            } catch (e) { /* ignore */ }
        },
        async loadServerInfo() {
            try {
                const d = await get('/cluster/api/server-info');
                if (d && d.success) {
                    this.serverInfo = d.data || {};
                    if (!this.sshHost && this.serverInfo.clientIp && this.serverInfo.clientIp !== 'unknown') {
                        this.sshHost = this.serverInfo.clientIp;
                    }
                }
            } catch (e) { /* ignore */ }
        },
        async loadNodes() {
            try {
                const d = await get('/cluster/api/nodes');
                if (d && d.success) this.nodes = d.nodes || [];
            } catch (e) { /* ignore */ }
        },
        async loadPackages() {
            try {
                const d = await get('/cluster/api/packages');
                if (d && d.success) this.packages = d.packages || [];
            } catch (e) { /* ignore */ }
        },
        async refreshAll() {
            await Promise.all([this.loadMaster(), this.loadNodes(), this.loadPackages()]);
        },
        setChannel(c) {
            this.channel = c;
            this.jdkResult = null;
            this.selectedJavaPath = '';
        },
        async stopNode(nodeId) {
            if (!await ConfirmDialog.confirm({ title: '确定停止该节点吗？', type: 'warning' })) return;
            try {
                const d = await post('/cluster/api/stop', { nodeId });
                if (d && d.success) {
                    Message.success('已停止');
                    this.loadNodes();
                } else {
                    Message.error('停止失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('请求失败：' + e.message);
            }
        },
        async checkJdk() {
            this.jdkResult = null;
            const body = { channel: this.channel };
            if (this.channel === 'ssh') {
                body.host = this.sshHost.trim();
                body.sshUser = this.sshUser.trim();
                body.sshPort = parseInt(this.sshPort) || 22;
                if (!body.host || !body.sshUser) {
                    Message.warning('请填写目标机 Host 和用户');
                    return;
                }
            }
            try {
                const d = await post('/cluster/api/check-jdk', body);
                if (d && d.success) {
                    this.jdkResult = d.jdk || { candidates: [] };
                    const cands = this.jdkResult.candidates || [];
                    if (cands.length > 0) this.selectedJavaPath = cands[0].path;
                } else {
                    this.jdkResult = { error: d && d.error || '检测失败' };
                }
            } catch (e) {
                this.jdkResult = { error: e.message };
            }
        },
        async probePort() {
            this.probeHint = '探测中...';
            const body = { channel: this.channel, port: this.port };
            if (this.channel === 'ssh') {
                body.host = this.sshHost.trim();
                body.sshUser = this.sshUser.trim();
                body.sshPort = parseInt(this.sshPort) || 22;
            }
            try {
                const d = await post('/cluster/api/probe-port', body);
                if (d && d.success) {
                    this.port = d.port;
                    this.probeHint = '✅ ' + (d.message || '可用端口: ' + d.port);
                } else {
                    this.probeHint = '❌ ' + (d && d.message || '探测失败');
                }
            } catch (e) {
                this.probeHint = '❌ ' + e.message;
            }
        },
        async doDeploy() {
            const body = {
                channel: this.channel,
                jarName: this.jarName,
                port: this.port,
                javaPath: this.selectedJavaPath || ''
            };
            if (this.channel === 'ssh') {
                body.host = this.sshHost.trim();
                body.sshUser = this.sshUser.trim();
                body.sshPort = parseInt(this.sshPort) || 22;
                body.deployDir = '/opt/codestats-workers/' + Date.now();
            } else if (this.channel === 'local') {
                body.deployDir = this.localDeployDir.trim();
            }

            this.deployResult = null;
            try {
                const d = await post('/cluster/api/deploy', body);
                if (d && d.success) {
                    this.deployResult = { ok: true, ...d };
                    Message.success('部署成功');
                    this.loadNodes();
                } else {
                    this.deployResult = { ok: false, error: d && d.error || '未知错误' };
                }
            } catch (e) {
                this.deployResult = { ok: false, error: e.message };
            }
        },
        resetForm() {
            this.jarName = '';
            this.port = 0;
            this.probeHint = '';
            this.jdkResult = null;
            this.deployResult = null;
            this.selectedJavaPath = '';
        }
    },
    mounted() {
        this.loadMaster();
        this.loadServerInfo();
        this.loadNodes();
        this.loadPackages();
        this._poll = setInterval(() => this.loadNodes(), 5000);
    },
    beforeDestroy() {
        if (this._poll) clearInterval(this._poll);
    },
    style: `
        .cluster-card {
            background: rgba(255,255,255,0.6);
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 12px;
            padding: 14px 18px;
        }
        .cluster-title {
            font-size: 14px; font-weight: 600; color: #0066ff;
            margin-bottom: 12px;
        }
        .master-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(180px, 1fr));
            gap: 10px;
        }
        .master-item {
            background: rgba(0,102,255,0.05);
            border-radius: 8px; padding: 8px 12px;
            border-left: 3px solid #0066ff;
        }
        .master-item .lbl { font-size: 11px; color: #64748b; }
        .master-item .val {
            font-size: 13px; font-weight: 600;
            font-family: monospace; color: #1e293b;
            word-break: break-all;
        }
        .cluster-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
        .cluster-table th {
            background: rgba(0,102,255,0.08); color: #0066ff;
            padding: 8px 10px; text-align: left; font-weight: 600;
            white-space: nowrap;
        }
        .cluster-table td {
            padding: 6px 10px; border-bottom: 1px solid rgba(0,0,0,0.05);
            font-family: monospace; font-size: 12px;
        }
        .cluster-badge {
            display: inline-block; padding: 1px 8px; border-radius: 10px;
            font-size: 11px; font-weight: 600;
        }
        .cluster-state-MASTER { background: #0066ff; color: #fff; }
        .cluster-state-RUNNING { background: #22c55e; color: #fff; }
        .cluster-state-STARTING { background: #f59e0b; color: #fff; }
        .cluster-state-PENDING { background: #94a3b8; color: #fff; }
        .cluster-state-OFFLINE { background: #64748b; color: #fff; }
        .cluster-state-ERROR { background: #ef4444; color: #fff; }

        .channel-tabs { display: flex; gap: 6px; margin-bottom: 12px; }
        .form-row {
            display: flex; gap: 10px; flex-wrap: wrap;
            align-items: center; margin-bottom: 10px;
        }
        .form-row label {
            font-size: 12px; color: #64748b; min-width: 60px;
        }
        .jdk-list {
            font-size: 12px; font-family: monospace;
            background: rgba(0,102,255,0.05);
            border-radius: 8px; padding: 8px 12px;
            margin-top: 8px;
        }
        .jdk-item {
            padding: 3px 0; display: flex; gap: 8px;
            align-items: center;
        }
        .jdk-item .ver { color: #22c55e; font-weight: 600; min-width: 60px; }
        .jdk-item .path {
            color: #64748b; flex: 1;
            overflow: hidden; text-overflow: ellipsis;
            white-space: nowrap;
        }
        .deploy-result {
            margin-top: 12px; padding: 10px 14px;
            border-radius: 8px; font-size: 12.5px;
        }
        .deploy-result.ok { background: #d4f4dd; color: #1a7f37; }
        .deploy-result.err { background: #fee2e2; color: #c62828; }
        .manual-code {
            background: #0a0f1a; color: #a5d6ff;
            padding: 8px 12px; border-radius: 6px;
            font-family: monospace; font-size: 11.5px;
            margin: 4px 0 8px;
            word-break: break-all; white-space: pre-wrap;
        }
    `
};