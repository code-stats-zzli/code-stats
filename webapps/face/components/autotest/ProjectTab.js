/**
 * 自动化测试 - 项目管理
 * 列表 + 新建/编辑弹窗 + 删除
 */
import { get, post } from '../../utils/http.js';
import { Message } from '../../../vue/ui/feedback.js';
import { ConfirmDialog } from '../common/ConfirmDialog.js';

export const ProjectTab = {
    props: { currentProjectId: { type: String, default: null } },
    template: `
        <div class="at-tab-body">
            <div class="at-toolbar">
                <button class="cs-btn primary" @click="openForm(null)">＋ 新建项目</button>
                <button class="cs-btn" @click="loadProjects">🔄 刷新</button>
            </div>
            <div class="at-table-wrap">
                <table class="at-table">
                    <thead>
                        <tr>
                            <th>项目名称</th>
                            <th>编码</th>
                            <th>描述</th>
                            <th>状态</th>
                            <th style="width:260px;">操作</th>
                        </tr>
                    </thead>
                    <tbody>
                        <tr v-for="(p, i) in projects" :key="p.id"
                            :class="{active: currentProjectId === p.id}">
                            <td>{{p.projectName}}</td>
                            <td>{{p.projectCode}}</td>
                            <td>{{p.description || ''}}</td>
                            <td>
                                <span :class="'at-status ' + (p.status === 1 ? 'on' : 'off')">
                                    {{p.status === 1 ? '启用' : '禁用'}}
                                </span>
                            </td>
                            <td>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;margin-right:4px;"
                                        @click="editProject(p.id)">编辑</button>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;margin-right:4px;"
                                        @click="selectProject(p)">查看用例</button>
                                <button class="cs-btn" style="padding:3px 10px;font-size:12px;color:#ef4444;"
                                        @click="deleteProject(p.id)">删除</button>
                            </td>
                        </tr>
                        <tr v-if="!projects.length">
                            <td colspan="5" style="text-align:center;color:#94a3b8;padding:40px;">
                                暂无项目，点击「＋ 新建项目」开始
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>

            <div v-if="showForm" class="at-form-mask" @click.self="showForm=false">
                <div class="at-form">
                    <div class="at-form-head">
                        <span>{{form.id ? '编辑项目' : '新建项目'}}</span>
                        <span class="close-btn" @click="showForm=false">✖</span>
                    </div>
                    <div class="at-form-body">
                        <label>项目名称 *</label>
                        <input class="cs-input" v-model="form.projectName" />
                        <label>项目编码 *</label>
                        <input class="cs-input" v-model="form.projectCode" />
                        <label>描述</label>
                        <textarea class="cs-input" rows="3" v-model="form.description"></textarea>
                        <label>状态</label>
                        <select class="cs-input" v-model.number="form.status">
                            <option :value="1">启用</option>
                            <option :value="0">禁用</option>
                        </select>
                    </div>
                    <div class="at-form-foot">
                        <button class="cs-btn" @click="showForm=false">取消</button>
                        <button class="cs-btn primary" @click="saveProject">保存</button>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            projects: [],
            showForm: false,
            form: this._emptyForm()
        };
    },
    methods: {
        _emptyForm() {
            return { id: null, projectName: '', projectCode: '', description: '', status: 1 };
        },
        async loadProjects() {
            try {
                const d = await get('/autotest/api/project/projects');
                this.projects = Array.isArray(d) ? d : [];
            } catch (e) {
                Message.error('加载项目失败：' + e.message);
            }
        },
        openForm(p) {
            this.form = p ? { ...p } : this._emptyForm();
            this.showForm = true;
        },
        async editProject(id) {
            try {
                const d = await get('/autotest/api/project/get', { id });
                if (d) this.openForm(d);
            } catch (e) {
                Message.error('获取项目失败：' + e.message);
            }
        },
        async saveProject() {
            if (!this.form.projectName) {
                Message.warning('请填写项目名称');
                return;
            }
            try {
                await post('/autotest/api/project/save', this.form);
                Message.success('保存成功');
                this.showForm = false;
                await this.loadProjects();
            } catch (e) {
                Message.error('保存失败：' + e.message);
            }
        },
        async deleteProject(id) {
            if (!await ConfirmDialog.danger({ title: '确定删除该项目吗？' })) return;
            try {
                await post('/autotest/api/project/delete?id=' + encodeURIComponent(id));
                Message.success('已删除');
                await this.loadProjects();
            } catch (e) {
                Message.error('删除失败：' + e.message);
            }
        },
        selectProject(p) {
            this.$emit('project-change', p.id);
        }
    },
    mounted() { this.loadProjects(); },
    style: `
        .at-tab-body {
            flex: 1; min-height: 0;
            padding: 12px 16px;
            display: flex; flex-direction: column;
        }
        .at-toolbar {
            display: flex; gap: 8px; margin-bottom: 10px;
        }
        .at-table-wrap {
            flex: 1; min-height: 0; overflow: auto;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 10px;
            background: rgba(255,255,255,0.5);
        }
        .at-table {
            width: 100%; border-collapse: collapse; font-size: 13px;
        }
        .at-table th {
            background: rgba(0,102,255,0.1);
            color: #0066ff;
            padding: 10px 12px;
            text-align: left;
            font-weight: 600;
            position: sticky; top: 0; z-index: 2;
        }
        .at-table td {
            padding: 8px 12px;
            border-bottom: 1px solid #f1f5f9;
        }
        .at-table tr.active { background: rgba(0,102,255,0.05); }
        .at-table tr:hover td { background: rgba(0,102,255,0.03); }
        .at-status {
            display: inline-block;
            padding: 1px 8px; border-radius: 10px;
            font-size: 11px; font-weight: 600;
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
            width: 520px; max-width: 94%;
            max-height: 88vh; overflow: hidden;
            display: flex; flex-direction: column;
            box-shadow: 0 20px 60px rgba(0,0,0,0.3);
        }
        .at-form-head {
            padding: 14px 20px; border-bottom: 1px solid #e2e8f0;
            display: flex; justify-content: space-between;
            font-weight: 600; color: #0066ff;
        }
        .at-form-head .close-btn { cursor: pointer; color: #94a3b8; }
        .at-form-head .close-btn:hover { color: #ef4444; }
        .at-form-body {
            padding: 14px 20px; overflow-y: auto; flex: 1;
        }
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