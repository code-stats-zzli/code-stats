/**
 * 自动化测试 - 执行中心
 * 选择用例 + 执行 + 实时日志
 */
import { get, post } from '../../utils/http.js';
import { Message } from '../../../vue/ui/feedback.js';

export const ExecuteTab = {
    template: `
        <div class="at-tab-body">
            <div class="at-toolbar">
                <select class="cs-input" style="flex:1;min-width:240px;" v-model="caseId">
                    <option value="">-- 选择用例 --</option>
                    <option v-for="c in cases" :key="c.id" :value="c.id">
                        {{c.caseName}}{{c.caseCode ? ' (' + c.caseCode + ')' : ''}}
                    </option>
                </select>
                <button class="cs-btn primary" :disabled="executing || !caseId" @click="execute">
                    {{executing ? '⏳ 执行中...' : '🚀 执行'}}
                </button>
                <button class="cs-btn" @click="loadCases">🔄 刷新用例</button>
                <div :class="'at-exec-badge ' + statusCls">{{statusText}}</div>
            </div>
            <div class="at-log-wrap">
                <pre class="at-log">{{log || '等待执行...'}}</pre>
            </div>
        </div>
    `,
    data() {
        return {
            cases: [],
            caseId: '',
            executing: false,
            status: 'ready',
            log: ''
        };
    },
    computed: {
        statusCls() {
            return { ready: 'idle', running: 'running', pass: 'pass', fail: 'fail' }[this.status] || 'idle';
        },
        statusText() {
            return { ready: '就绪', running: '执行中', pass: '通过', fail: '失败' }[this.status] || '就绪';
        }
    },
    methods: {
        async loadCases() {
            try {
                const d = await get('/autotest/api/case/cases', { projectId: '' });
                this.cases = Array.isArray(d) ? d : [];
            } catch (e) {
                Message.error('加载用例失败：' + e.message);
            }
        },
        async execute() {
            if (!this.caseId) return;
            this.executing = true;
            this.status = 'running';
            this.log = '⏳ 正在执行用例 ' + this.caseId + ' ...\n';
            try {
                const d = await post('/autotest/api/execute/execute', {
                    caseId: this.caseId, triggerUser: 'admin'
                });
                if (d && d.status === 1) {
                    this.status = 'pass';
                    this.log += '\n✅ 执行完成\n';
                } else if (d && d.status === 2) {
                    this.status = 'fail';
                    this.log += '\n❌ 执行失败\n';
                } else {
                    this.status = 'pass';
                    this.log += '\n✅ 执行完成\n';
                }
                this.log += '通过率: ' + (d && d.passRate || 0) + '%\n';
                if (d && d.executionId) this.log += '执行 ID: ' + d.executionId + '\n';
            } catch (e) {
                this.status = 'fail';
                this.log += '❌ 执行异常：' + e.message;
            } finally {
                this.executing = false;
            }
        }
    },
    mounted() { this.loadCases(); },
    style: `
        .at-tab-body {
            flex: 1; min-height: 0;
            padding: 12px 16px;
            display: flex; flex-direction: column;
            gap: 10px;
        }
        .at-toolbar {
            display: flex; gap: 8px; flex-wrap: wrap; align-items: center;
        }
        .at-exec-badge {
            padding: 4px 12px; border-radius: 12px;
            font-size: 12px; font-weight: 600;
        }
        .at-exec-badge.idle { background: #e2e8f0; color: #57606a; }
        .at-exec-badge.running { background: #fef3c7; color: #b45309; }
        .at-exec-badge.pass { background: #d4f4dd; color: #1a7f37; }
        .at-exec-badge.fail { background: #fee2e2; color: #c62828; }
        .at-log-wrap {
            flex: 1; min-height: 0;
            background: #0a0f1a;
            border-radius: 10px;
            border: 1px solid rgba(0,102,255,0.2);
            overflow: auto;
        }
        .at-log {
            margin: 0;
            padding: 14px 18px;
            color: #22c55e;
            font-family: 'JetBrains Mono', monospace;
            font-size: 12.5px;
            line-height: 1.6;
            white-space: pre-wrap; word-break: break-all;
        }
    `
};