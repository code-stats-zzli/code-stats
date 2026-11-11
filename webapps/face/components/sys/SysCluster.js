import { get, post } from '../../utils/http.js';

export const SysCluster = {
    template: `
    <div class="sys-cluster-wrap" style="flex:1;overflow-y:auto">
        <div style="margin-bottom:24px">
            <h3 style="margin:0 0 12px;font-size:15px;color:#0066ff">🏛️ 主节点信息</h3>
            <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:10px">
                <div style="background:#f8fafc;padding:10px 12px;border-radius:8px;border-left:3px solid #0066ff">
                    <div style="font-size:11px;color:#94a3b8">节点ID</div>
                    <div style="font-size:13px;font-weight:600;font-family:monospace">{{master.nodeId || '-'}}</div>
                </div>
                <div style="background:#f8fafc;padding:10px 12px;border-radius:8px;border-left:3px solid #0066ff">
                    <div style="font-size:11px;color:#94a3b8">IP:Port</div>
                    <div style="font-size:13px;font-weight:600;font-family:monospace">{{master.host || '-'}}:{{master.port || '-'}}</div>
                </div>
                <div style="background:#f8fafc;padding:10px 12px;border-radius:8px;border-left:3px solid #0066ff">
                    <div style="font-size:11px;color:#94a3b8">操作系统</div>
                    <div style="font-size:13px;font-weight:600;font-family:monospace">{{master.osName || '-'}} / {{master.osArch || '-'}}</div>
                </div>
                <div style="background:#f8fafc;padding:10px 12px;border-radius:8px;border-left:3px solid #0066ff">
                    <div style="font-size:11px;color:#94a3b8">JDK 版本</div>
                    <div style="font-size:13px;font-weight:600;font-family:monospace">{{master.jdkVersion || '-'}}</div>
                </div>
            </div>
        </div>
        <div>
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:12px">
                <h3 style="margin:0;font-size:15px;color:#0066ff">🔗 节点列表</h3>
                <button class="cs-btn" @click="loadNodes">🔄 刷新</button>
            </div>
            <table style="width:100%;border-collapse:collapse;font-size:13px">
                <thead>
                    <tr>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">角色</th>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">状态</th>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">Host:Port</th>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">通道</th>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">PID</th>
                        <th style="background:#f8fafc;padding:8px 12px;text-align:left;color:#0066ff">操作</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="n in nodes" :key="n.nodeId">
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9">{{n.role === 'MASTER' ? '🏛️ MASTER' : '🧩 WORKER'}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9"><span style="padding:2px 8px;border-radius:10px;font-size:11px;font-weight:600;color:#fff" :style="{background: getStatusColor(n.state)}">{{n.state}}</span></td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9;font-family:monospace">{{n.host}}:{{n.port}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9">{{n.channel || '-'}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9;font-family:monospace">{{n.pid || '-'}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9">
                            <button v-if="n.role === 'WORKER'" class="cs-btn" style="padding:2px 8px;font-size:12px" @click="stopNode(n.nodeId)">停止</button>
                        </td>
                    </tr>
                </tbody>
            </table>
        </div>
    </div>`,
    data() { return { master: {}, nodes: [] }; },
    methods: {
        async loadMaster() {
            try { const d = await get('/cluster/api/master'); if (d.success) this.master = d.data || {}; } catch (e) {}
        },
        async loadNodes() {
            try { const d = await get('/cluster/api/nodes'); if (d.success) this.nodes = d.nodes || []; } catch (e) {}
        },
        async stopNode(id) {
            if (!confirm('确定停止该节点吗？')) return;
            try {
                const d = await post('/cluster/api/stop', { nodeId: id });
                if (!d.success) alert('停止失败: ' + (d.error || '未知'));
                this.loadNodes();
            } catch (e) { alert(e.message); }
        },
        getStatusColor(state) {
            return { MASTER: '#0066ff', RUNNING: '#22c55e', STARTING: '#f59e0b', PENDING: '#94a3b8', OFFLINE: '#64748b', ERROR: '#ef4444' }[state] || '#94a3b8';
        }
    },
    mounted() { this.loadMaster(); this.loadNodes(); }
};