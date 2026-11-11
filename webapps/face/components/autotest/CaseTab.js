/**
 * 自动化测试 - 用例管理
 * 列表 + 新建/编辑弹窗 + 执行
 */
import { get, post } from '../../utils/http.js';
import { Message } from '../../../vue/ui/feedback.js';
import { ConfirmDialog } from '../common/ConfirmDialog.js';

export const CaseTab = {
    props: { currentProjectId: { type: String, default: null } },
    template: `
        <div class="at-tab-body">
            <div class="at-toolbar">
                <input class="cs-input" style="width:200px;" v-model="projectId"
                       placeholder="项目 ID（选填）" @keydown.enter="loadCases" />
                <button class="cs-btn" @click="loadCases">🔄 查询</button>
                <button class="cs-btn primary" @click="openForm(null)">＋ 新建用例</button>
            </div>
            <div class="at-table-wrap">
                <table class="at-table">
                    <thead>
                        <tr>
                            <th>用例名称</th>
                            <th>编号</th>
                            <th>模块</th>
                            <th>优先级</th>
                            <th>状态</th>
                            <th style="width:280px;">操作</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="(c, i) in cases" :key="c.id">
                            <td>{{c.caseName}}</td>
                            <td>{{c.caseCode || ''}}</td>
                            <td>{{c.modulePath || ''}}</td>
                            <td>{{priorityLabel(c.priority)}}</td>
                            <td>
                                <span :class="'at-status ' + (c.status === 1 ? 'on' : 'off')">
                                    {{c.status === 1 ? '启用' : '禁用'}}
                                </span>
                            </td>
                            <td>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;margin-right:4px;"
                                        @click="editCase(c.id)">编辑</button>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;margin-right:4px;color:#22c55e;"
                                        @click="executeCase(c.id)">执行</button>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;margin-right:4px;"
                                        @click="viewReports(c.id)">报告</button>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;color:#ef4444;"
                                        @click="deleteCase(c.id)">删除</button>
                            </td>
                        </tr>
                        <tr v-if="!cases.length">
                            <td colspan="6" style="text-align:center;color:#94a3b8;padding:40px;">
                                暂无用例
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>

            <div v-if="showForm" class="at-form-mask" @click.self="showForm=false">
                <div class="at-form" style="width:640px;">
                    <div class="at-form-head">
                        <span>{{form.id ? '编辑用例' : '新建用例'}}</span>
                        <span class="close-btn" @click="showForm=false">✖</span>
                    </div>
                    <div class="at-form-body">
                        <label>用例名称 *</label>
                        <input class="cs-input" v-model="form.caseName" />
                        <label>用例编号</label>
                        <input class="cs-input" v-model="form.caseCode" placeholder="可选，唯一" />
                        <label>模块路径</label>
                        <input class="cs-input" v-model="form.modulePath" placeholder="如：用户管理/登录" />
                        <div style="display:flex;gap:12px;">
                            <div style="flex:1;">
                                <label>优先级</label>
                                <select class="cs-input" v-model.number="form.priority">
                                    <option :value="1">高</option>
                                    <option :value="2">中</option>
                                    <option :value="3">低</option>
                                </select>
                            </div>
                            <div style="flex:1;">
                                <label>环境</label>
                                <select class="cs-input" v-model.number="form.envType">
                                    <option :value="1">测试</option>
                                    <option :value="2">预发</option>
                                    <option :value="3">生产</option>
                                </select>
                            </div>
                            <div style="flex:1;">
                                <label>浏览器</label>
                                <select class="cs-input" v-model="form.browserType">
                                    <option value="chrome">Chrome</option>
                                    <option value="firefox">Firefox</option>
                                    <option value="edge">Edge</option>
                                </select>
                            </div>
                        </div>
                        <label>基础 URL</label>
                        <input class="cs-input" v-model="form.baseUrl" placeholder="https://example.com" />
                        <div style="display:flex;gap:12px;">
                            <div style="flex:1;">
                                <label>超时（秒）</label>
                                <input class="cs-input" type="number" v-model.number="form.timeoutSec" />
                            </div>
                            <div style="flex:1;">
                                <label>重试次数</label>
                                <input class="cs-input" type="number" v-model.number="form.retryTimes" />
                            </div>
                            <div style="flex:1;">
                                <label>状态</label>
                                <select class="cs-input" v-model.number="form.status">
                                    <option :value="1">启用</option>
                                    <option :value="0">禁用</option>
                                </select>
                            </div>
                        </div>
                        <label>标签</label>
                        <input class="cs-input" v-model="form.tags" placeholder="smoke,regression" />
                    </div>
                    <div class="at-form-foot">
                        <button class="cs-btn" @click="showForm=false">取消</button>
                        <button class="cs-btn primary" @click="saveCase">保存</button>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            cases: [],
            projectId: this.currentProjectId || '',
            showForm: false,
            form: this._emptyForm()
        };
    },
    watch: {
        currentProjectId(v) {
            if (v) { this.projectId = v; this.loadCases(); }
        }
    },
    methods: {
        _emptyForm() {
            return {
                id: null, projectId: this.projectId, caseName: '',
                caseCode: '', modulePath: '', priority: 2, envType: 1,
                browserType: 'chrome', baseUrl: '', timeoutSec: 30,
                retryTimes: 0, status: 1, tags: ''
            };
        },
        priorityLabel(p) {
            return p === 1 ? '高' : p === 2 ? '中' : '低';
        },
        async loadCases() {
            try {
                const d = await get('/autotest/api/case/cases', { projectId: this.projectId || '' });
                this.cases = Array.isArray(d) ? d : [];
            } catch (e) {
                Message.error('加载用例失败：' + e.message);
            }
        },
        openForm(c) {
            this.form = c ? { ...c } : this._emptyForm();
            this.showForm = true;
        },
        async editCase(id) {
            try {
                const d = await get('/autotest/api/case/get', { id });
                if (d) this.openForm(d);
            } catch (e) {
                Message.error('获取用例失败：' + e.message);
            }
        },
        async saveCase() {
            if (!this.form.caseName) {
                Message.warning('请填写用例名称');
                return;
            }
            if (!this.form.projectId) {
                this.form.projectId = this.projectId;
            }
            try {
                await post('/autotest/api/case/save', this.form);
                Message.success('保存成功');
                this.showForm = false;
                await this.loadCases();
            } catch (e) {
                Message.error('保存失败：' + e.message);
            }
        },
        async deleteCase(id) {
            if (!await ConfirmDialog.danger({ title: '确定删除该用例吗？' })) return;
            try {
                await post('/autotest/api/case/delete?id=' + encodeURIComponent(id));
                Message.success('已删除');
                await this.loadCases();
            } catch (e) {
                Message.error('删除失败：' + e.message);
            }
        },
        async executeCase(id) {
            try {
                const d = await post('/autotest/api/execute/execute', {
                    caseId: id, triggerUser: 'admin'
                });
                if (d && (d.status === 1 || d.status === 2)) {
                    const ok = d.status === 1;
                    Message.success('执行完成：' + (ok ? '通过' : '失败') + '，通过率 ' + (d.passRate || 0) + '%');
                } else {
                    Message.success('执行完成');
                }
                await this.loadCases();
            } catch (e) {
                Message.error('执行失败：' + e.message);
            }
        },
        viewReports(id) {
            this.$emit('project-change', this.projectId);
            // 简单跳转：打开报告页面
            window.open(window.apiUrl('/demo/autotest/reports.html?caseId=' + encodeURIComponent(id)), '_blank');
        }
    },
    mounted() {
        if (this.projectId) this.loadCases();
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
        .at-status.off { background: #e2e8f0; color: #57606a; }

        .at-form-mask {
            position: fixed; inset: 0;
            background: rgba(0,0,0,0.5); backdrop-filter: blur(4px);
            z-index: 10004;
            display: flex; align-items: center; justify-content: center;
        }
        .at-form {
            background: #fff; border-radius: 16px;
            max-height: 88vh; overflow: hidden;
            display: flex; flex-direction: column;
            box-shadow: 0 20px 60px rgba(0,0,0,0.3);
            max-width: 94%;
        }
        .at-form-head {
            padding: 14px 20px; border-bottom: 1px solid #e2e8f0;
            display: flex; justify-content: space-between;
            font-weight: 600; color: #0066ff;
        }
        .at-form-head .close-btn { cursor: pointer; color: #94a3b8; }
        .at-form-body { padding: 14px 20px; overflow-y: auto; flex: 1; }
        .at-form-body label {
            display: block; margin: 10px 0 4px;
            font-size: 12.5px; font-weight: 600; color: #1e293b;
        }
        .at-form-body label:first-child { margin-top: 0; }
        .at-form-foot {
            padding: 12px 20px; border-top: 1px solid #e2e8f0;
            display: flex; justify-content: flex-end; gap: 10px;
        }
    `
};