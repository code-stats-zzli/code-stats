/**
 * 自动化测试 - 报告中心
 * 输入用例 ID 查询执行记录
 */
import { get } from '../../utils/http.js';
import { Message } from '../../../vue/ui/feedback.js';

export const ReportTab = {
    props: { currentProjectId: { type: String, default: null } },
    template: `
        <div class="at-tab-body">
            <div class="at-toolbar">
                <input class="cs-input" style="width:220px;" v-model="caseId"
                       placeholder="用例 ID（必填）" @keydown.enter="loadReports" />
                <button class="cs-btn" @click="loadReports">🔄 查询</button>
            </div>
            <div class="at-table-wrap">
                <table class="at-table">
                    <thead>
                        <tr>
                            <th>执行编号</th>
                            <th>开始时间</th>
                            <th>总步骤</th>
                            <th>通过</th>
                            <th>失败</th>
                            <th>通过率</th>
                            <th>状态</th>
                            <th>耗时</th>
                            <th>报告</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="(e, i) in execs" :key="i">
                            <td style="font-family:monospace;">{{e.executionCode}}</td>
                            <td>{{formatTime(e.startTime)}}</td>
                            <td>{{e.totalSteps || 0}}</td>
                            <td style="color:#22c55e;">{{e.passCount || 0}}</td>
                            <td style="color:#ef4444;">{{e.failCount || 0}}</td>
                            <td>{{e.passRate || 0}}%</td>
                            <td>
                                <span :class="'at-status ' + (e.status === 1 ? 'on' : (e.status === 2 ? 'off' : ''))">
                                    {{e.status === 1 ? '通过' : (e.status === 2 ? '失败' : '执行中')}}
                                </span>
                            </td>
                            <td>{{e.totalTimeMs || 0}}ms</td>
                            <td>
                                <a v-if="e.reportUrl" :href="e.reportUrl" target="_blank"
                                   style="color:#0066ff;">查看</a>
                                <span v-else style="color:#94a3b8;">-</span>
                            </td>
                        </tr>
                        <tr v-if="!execs.length">
                            <td colspan="9" style="text-align:center;color:#94a3b8;padding:40px;">
                                {{caseId ? '暂无执行记录' : '请输入用例 ID 查询'}}
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    `,
    data() {
        return {
            caseId: '',
            execs: []
        };
    },
    methods: {
        formatTime(t) {
            if (!t) return '-';
            try { return new Date(t).toLocaleString('zh-CN'); } catch (e) { return String(t); }
        },
        async loadReports() {
            if (!this.caseId.trim()) {
                Message.warning('请输入用例 ID');
                return;
            }
            try {
                const d = await get('/autotest/api/execute/executions', { caseId: this.caseId });
                this.execs = Array.isArray(d) ? d : [];
            } catch (e) {
                this.execs = [];
                Message.error('加载报告失败：' + e.message);
            }
        }
    },
    style: `
        .at-tab-body {
            flex: 1; min-height: 0;
            padding: 12px 16px;
            display: flex; flex-direction: column;
        }
        .at-toolbar { display: flex; gap: 8px; margin-bottom: 10px; flex-wrap: wrap; }
        .at-table-wrap {
            flex: 1; min-height: 0; overflow: auto;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
            background: rgba(255,255,255,0.5);
        }
        .at-table { width: 100%; border-collapse: collapse; font-size: 13px; }
        .at-table th {
            background: rgba(0,102,255,0.1);
            color: #0066ff; padding: 10px 12px;
            text-align: left; font-weight: 600;
            position: sticky; top: 0; z-index: 2;
        }
        .at-table td { padding: 8px 12px; border-bottom: 1px solid #f1f5f9; }
        .at-table tr:hover td { background: rgba(0,102,255,0.03); }
        .at-status {
            display: inline-block; padding: 1px 8px;
            border-radius: 10px; font-size: 11px; font-weight: 600;
        }
        .at-status.on { background: #d4f4dd; color: #1a7f37; }
        .at-status.off { background: #fee2e2; color: #c62828; }
    `
};