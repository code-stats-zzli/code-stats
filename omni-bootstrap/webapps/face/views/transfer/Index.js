/**
 * 下载管理模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + ui-table 表格
 */
import { ModulePage } from '../_shared/index.js';
import { transferApi } from '../_api/index.js';

export const TransferModule = {
    name: 'face-transfer-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            activeTab: 'configs',
            configs: [],
            tasks: [],
            executions: [],
            connectors: [],
            selectedConnector: '',
            apiTree: [],
            detail: null
        };
    },
    computed: {
        configColumns() {
            return [
                { prop: 'name', title: '配置名称' },
                { prop: 'url', title: '请求地址' },
                { prop: 'method', title: '方法' }
            ];
        }
    },
    computed: {
        actions() {
            return [
                { key: 'configs', label: '配置', icon: '⚙️', primary: this.activeTab === 'configs' },
                { key: 'tasks', label: '任务', icon: '📋', primary: this.activeTab === 'tasks' },
                { key: 'executions', label: '记录', icon: '📜', primary: this.activeTab === 'executions' },
                { key: 'submit', label: '提交下载', icon: '▶', primary: true, disabled: !this.configs.length }
            ];
        }
    },
    mounted() { this.loadAll(); },
    methods: {
        onAction(key) {
            if (key === 'configs' || key === 'tasks' || key === 'executions') this.activeTab = key;
            else if (key === 'submit') this.submitTask();
        },
        async loadAll() {
            this.loading = true; this.error = '';
            try {
                const [configs, tasks, executions, connectors] = await Promise.all([
                    transferApi.configs(), transferApi.tasks(),
                    transferApi.executions(), transferApi.connectors()
                ]);
                this.configs = Array.isArray(configs) ? configs : (configs.configs || []);
                this.tasks = Array.isArray(tasks) ? tasks : (tasks.tasks || []);
                this.executions = Array.isArray(executions) ? executions : (executions.executions || []);
                this.connectors = Array.isArray(connectors) ? connectors : (connectors.connectors || []);
                if (this.connectors.length) this.selectedConnector = this.connectors[0].id || this.connectors[0].connectorId;
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        async submitTask() {
            if (!this.configs.length) return;
            this.loading = true; this.error = '';
            try {
                await transferApi.submitTask({ configIds: this.configs.map(c => c.id) });
                await this.loadAll();
                this.activeTab = 'tasks';
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        downloadFile(row) {
            window.open(transferApi.downloadUrl({ path: row.path || row.file || row.id }), '_blank');
        }
    },
    template: `
        <module-page title="下载管理" sub="下载配置 / 任务队列 / 执行记录 / 文件"
                     icon="📥" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="loadAll">

            <div v-if="activeTab === 'configs'">
                <table class="face-table" v-if="configs.length">
                    <thead><tr><th v-for="c in configColumns" :key="c.prop">{{ c.title }}</th></tr></thead>
                    <tbody>
                    <tr v-for="(cfg,i) in configs" :key="i">
                        <td>{{ cfg.name }}</td><td :title="cfg.url">{{ cfg.url }}</td><td>{{ cfg.method }}</td>
                    </tr>
                    </tbody>
                </table>
                <div class="face-empty" v-else>暂无下载配置</div>
            </div>

            <div v-else-if="activeTab === 'tasks'">
                <table class="face-table" v-if="tasks.length">
                    <thead><tr><th>任务 ID</th><th>地址</th><th>状态</th></tr></thead>
                    <tbody>
                    <tr v-for="(t,i) in tasks" :key="i">
                        <td>{{ t.id }}</td><td :title="t.url">{{ t.url }}</td><td>{{ t.status }}</td>
                    </tr>
                    </tbody>
                </table>
                <div class="face-empty" v-else>暂无下载任务</div>
            </div>

            <div v-else>
                <table class="face-table" v-if="executions.length">
                    <thead><tr><th>ID</th><th>状态</th><th>文件</th><th>操作</th></tr></thead>
                    <tbody>
                    <tr v-for="(e,i) in executions" :key="i">
                        <td>{{ e.id }}</td><td>{{ e.status }}</td><td>{{ e.fileName || e.file || '-' }}</td>
                        <td><button class="tr-op" @click="downloadFile(e)">📥 下载</button></td>
                    </tr>
                    </tbody>
                </table>
                <div class="face-empty" v-else>暂无执行记录</div>
            </div>
        </module-page>
    `,
    style: `
        .tr-op{border:0;background:transparent;color:#0066ff;cursor:pointer;font-size:12px}
    `
};
