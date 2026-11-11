/**
 * SSH 端口扫描 / 服务探测
 * 独立组件，父组件传入 connectionId 作为 prop
 */
import { get, post } from '../../utils/http.js';
import { Message } from '../../../vue/ui/feedback.js';

export const SysSSHPortScan = {
    props: { connectionId: { type: String, default: '' } },
    template: `
        <div class="ssh-scan">
            <div class="ssh-scan-toolbar">
                <button class="cs-btn primary" :disabled="scanning" @click="doScan">
                    {{scanning ? '⏳ 扫描中...' : '🔍 开始扫描'}}
                </button>
                <input class="cs-input" style="width:220px;" v-model="filterKw"
                       placeholder="按端口/服务过滤..." />
                <span class="ssh-scan-hint">{{hint}}</span>
            </div>

            <div v-if="summary" class="ssh-scan-summary">
                <span class="chip chip-primary">目标: {{summary.host || '-'}}</span>
                <span class="chip">共 {{summary.total || 0}} 个</span>
                <span class="chip">TCP {{summary.tcpCount || 0}}</span>
                <span class="chip">UDP {{summary.udpCount || 0}}</span>
                <span class="chip">耗时 {{summary.durationMs || 0}}ms</span>
            </div>

            <div class="ssh-scan-table-wrap">
                <table class="ssh-scan-table">
                    <thead>
                        <tr>
                            <th>端口</th><th>协议</th><th>状态</th>
                            <th>地址</th><th>进程</th><th>PID</th>
                            <th>服务</th><th>分类</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="(p, i) in filteredPorts" :key="i">
                            <td class="port-cell">{{p.port}}</td>
                            <td>{{p.protocol || ''}}</td>
                            <td>{{p.state || ''}}</td>
                            <td class="addr-cell">{{p.address || ''}}</td>
                            <td>{{p.processName || '-'}}</td>
                            <td>{{p.processPid || '-'}}</td>
                            <td>{{p.serviceName || '未知'}}</td>
                            <td><span class="chip">{{p.serviceCategory || '其他'}}</span></td>
                        </tr>
                        <tr v-if="!filteredPorts.length">
                            <td colspan="8" style="text-align:center;color:#94a3b8;padding:40px;">
                                {{scanned ? '未检测到监听端口' : '点击「开始扫描」探测远程端口'}}
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    `,
    data() {
        return {
            scanning: false,
            scanned: false,
            ports: [],
            summary: null,
            filterKw: '',
            hint: '通过 SSH 采集目标机监听端口'
        };
    },
    computed: {
        filteredPorts() {
            if (!this.filterKw.trim()) return this.ports;
            const kw = this.filterKw.trim().toLowerCase();
            return this.ports.filter(p => {
                return String(p.port || '').includes(kw)
                    || (p.serviceName || '').toLowerCase().includes(kw)
                    || (p.processName || '').toLowerCase().includes(kw);
            });
        }
    },
    watch: {
        connectionId() {
            this.ports = [];
            this.summary = null;
            this.scanned = false;
            this.hint = '切换了服务器，请重新扫描';
        }
    },
    methods: {
        async doScan() {
            if (!this.connectionId) {
                Message.warning('请先选择一台服务器');
                return;
            }
            this.scanning = true;
            this.ports = [];
            this.scanned = false;
            this.hint = '正在通过 SSH 采集端口...';
            try {
                const d = await post('/sys/api/ssh/port-scan', { connectionId: this.connectionId });
                if (d && d.success) {
                    const data = d.data || {};
                    this.ports = data.ports || [];
                    this.summary = {
                        host: data.host || '',
                        total: this.ports.length,
                        tcpCount: this.ports.filter(p => (p.protocol || '').toLowerCase() === 'tcp').length,
                        udpCount: this.ports.filter(p => (p.protocol || '').toLowerCase() === 'udp').length,
                        durationMs: data.durationMs || 0
                    };
                    this.scanned = true;
                    this.hint = '扫描完成: ' + this.ports.length + ' 个端口';
                } else {
                    Message.error('扫描失败：' + (d && d.error || '未知'));
                    this.hint = '扫描失败';
                }
            } catch (e) {
                Message.error('扫描异常：' + e.message);
                this.hint = '扫描失败';
            } finally {
                this.scanning = false;
            }
        }
    },
    style: `
        .ssh-scan { display: flex; flex-direction: column; height: 100%; gap: 10px; }
        .ssh-scan-toolbar { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; }
        .ssh-scan-hint { font-size: 12px; color: #94a3b8; }
        .ssh-scan-summary {
            display: flex; gap: 8px; flex-wrap: wrap;
            padding: 10px 12px;
            background: rgba(0,102,255,0.04);
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
        }
        .chip {
            display: inline-block; padding: 2px 10px;
            border-radius: 12px; font-size: 11.5px;
            background: rgba(0,102,255,0.1);
            color: #0066ff;
            border: 1px solid rgba(0,102,255,0.2);
            font-family: monospace;
        }
        .chip-primary { background: #0066ff; color: #fff; }
        .ssh-scan-table-wrap {
            flex: 1; min-height: 0; overflow: auto;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
        }
        .ssh-scan-table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
        .ssh-scan-table th {
            position: sticky; top: 0; z-index: 2;
            background: rgba(0,102,255,0.1); color: #0066ff;
            padding: 8px 12px; text-align: left; font-weight: 600;
            white-space: nowrap;
        }
        .ssh-scan-table td {
            padding: 6px 12px;
            border-bottom: 1px solid rgba(0,0,0,0.05);
            font-family: monospace; font-size: 12px;
        }
        .ssh-scan-table tr:hover td { background: rgba(0,102,255,0.04); }
        .port-cell { color: #0066ff; font-weight: 600; }
        .addr-cell { color: #64748b; }
    `
};