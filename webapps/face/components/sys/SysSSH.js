import { get, post } from '../../utils/http.js';

export const SysSSH = {
    template: `
    <div class="sys-ssh-wrap" style="display:flex;height:100%;border:1px solid #e2e8f0;border-radius:8px;overflow:hidden">
        <div class="sys-ssh-sidebar" style="width:220px;border-right:1px solid #e2e8f0;background:#f8fafc;overflow-y:auto;flex-shrink:0">
            <div style="padding:10px;font-weight:600;border-bottom:1px solid #e2e8f0;color:#0066ff">🖥️ 服务器列表</div>
            <div v-for="c in conns" :key="c.id" @click="selectConn(c)"
                 style="padding:10px 12px;border-bottom:1px solid #f1f5f9;cursor:pointer"
                 :style="currentId === c.id ? 'background:#fff;border-left:3px solid #0066ff' : ''">
                <div style="font-weight:600;font-size:13px">{{c.name || c.host}}</div>
                <div style="font-size:11px;color:#64748b;font-family:monospace;margin-top:4px">{{c.username}}@{{c.host}}</div>
            </div>
            <div v-if="!conns.length" style="padding:20px;text-align:center;color:#94a3b8">暂无连接</div>
        </div>
        <div class="sys-ssh-main" style="flex:1;padding:16px;display:flex;flex-direction:column;min-width:0">
            <div v-if="!currentId" style="margin:auto;color:#94a3b8">请从左侧选择一台服务器</div>
            <template v-else>
                <div style="margin-bottom:12px;font-weight:600;color:#0066ff">{{currentConn.name}}</div>
                <textarea class="cs-input" v-model="cmd" rows="3" placeholder="输入要执行的命令..." style="resize:vertical;margin-bottom:8px;font-family:monospace"></textarea>
                <div style="margin-bottom:8px"><button class="cs-btn primary" @click="runCmd" :disabled="running">▶ 执行</button></div>
                <pre style="flex:1;background:#0a0f1a;color:#22c55e;font-family:monospace;font-size:12.5px;padding:12px;border-radius:8px;overflow-y:auto;white-space:pre-wrap;margin:0">{{output}}</pre>
            </template>
        </div>
    </div>`,
    data() { return { conns: [], currentId: null, currentConn: {}, cmd: '', output: '', running: false }; },
    methods: {
        async loadConns() {
            try { const d = await get('/sys/api/ssh/connections'); if (d.success) this.conns = d.data || []; } catch (e) {}
        },
        selectConn(c) { this.currentId = c.id; this.currentConn = c; this.output = ''; },
        async runCmd() {
            if (!this.cmd.trim() || !this.currentId) return;
            this.running = true;
            this.output += '> ' + this.cmd + '\n';
            try {
                const d = await post('/sys/api/ssh/exec', { id: this.currentId, cmd: this.cmd });
                if (d.success) {
                    const r = d.data || {};
                    if (r.stdout) this.output += r.stdout;
                    if (r.stderr) this.output += '\n[stderr]\n' + r.stderr;
                    if (!r.stdout && !r.stderr) this.output += '(无输出)\n';
                } else this.output += '❌ 执行失败: ' + (d.error || '未知') + '\n';
            } catch (e) { this.output += '❌ 请求异常: ' + e.message + '\n'; }
            finally { this.running = false; this.cmd = ''; }
        }
    },
    mounted() { this.loadConns(); }
};