/**
 * ZLang 自研语言引擎（SimpleVue 组件版）
 *
 * 提供：会话、源码运行、SQL 数据面板、示例、运行态/关系图。
 * 复用统一 _api 层（/zlang/api/*）；API 路径对齐后端 Controller。
 */
import { zlangApi } from '../_api/index.js';

const SAMPLE_SOURCE =
    'class Hello {\n' +
    '    public static void main() {\n' +
    '        print("Hello from ZLang!");\n' +
    '    }\n' +
    '}';

const SAMPLE_SQL = 'SHOW TABLES;';

export const ZlangModule = {
    name: 'zlang-module',
    data() {
        return {
            sessionId: '',
            health: '',
            source: SAMPLE_SOURCE,
            sql: SAMPLE_SQL,
            result: '',
            error: '',
            busy: false,
            activePanel: 'source',
            directories: []
        };
    },
    computed: {
        panels() {
            return [
                { key: 'source', label: '源码运行' },
                { key: 'sql', label: 'SQL 面板' },
                { key: 'examples', label: '示例' },
                { key: 'status', label: '运行态' }
            ];
        }
    },
    async mounted() {
        try {
            const h = await zlangApi.health();
            this.health = (h && (h.ok || h.healthy)) ? '引擎正常' : '引擎状态未知';
        } catch (e) { this.health = '引擎不可用：' + (e.message || e); }
        try {
            const s = await zlangApi.session();
            this.sessionId = (s && (s.sessionId || s.id)) || '';
            const d = await zlangApi.directories();
            this.directories = this.asArray(d);
        } catch (e) { /* 会话可选 */ }
    },
    methods: {
        asArray(data) {
            if (Array.isArray(data)) return data;
            if (!data || typeof data !== 'object') return [];
            for (const k of ['data', 'items', 'directories', 'list']) {
                if (Array.isArray(data[k])) return data[k];
            }
            return [];
        },
        setPanel(key) { this.activePanel = key; this.result = ''; this.error = ''; },
        async runSource() {
            this.busy = true; this.error = ''; this.result = '';
            try {
                const res = await zlangApi.sourceRun({ source: this.source, sessionId: this.sessionId });
                this.result = JSON.stringify(res, null, 2);
            } catch (e) { this.error = '运行失败：' + (e.message || e); }
            finally { this.busy = false; }
        },
        async runSql() {
            this.busy = true; this.error = ''; this.result = '';
            try {
                const res = await zlangApi.sql({ sql: this.sql, sessionId: this.sessionId });
                this.result = JSON.stringify(res, null, 2);
            } catch (e) { this.error = 'SQL 执行失败：' + (e.message || e); }
            finally { this.busy = false; }
        },
        async runDemo() {
            this.busy = true; this.error = ''; this.result = '';
            try {
                const res = await zlangApi.demo({ sessionId: this.sessionId });
                this.result = JSON.stringify(res, null, 2);
            } catch (e) { this.error = '示例执行失败：' + (e.message || e); }
            finally { this.busy = false; }
        },
        async loadStatus() {
            this.busy = true; this.error = '';
            try {
                const res = await zlangApi.status();
                this.result = JSON.stringify(res, null, 2);
            } catch (e) { this.error = '加载运行态失败：' + (e.message || e); }
            finally { this.busy = false; }
        },
        pickDirectory(name) {
            this.activePanel = 'source';
            this.source = '// 示例目录：' + name + '\n' + this.source;
        }
    },
    template: `
        <section class="mp-page">
            <header class="mp-head">
                <div class="mp-head-info">
                    <h2 class="mp-title">🧬 ZLang 语言引擎</h2>
                    <div class="mp-sub">源码运行 / SQL 数据面板 / 示例 / 运行态 · {{ health }}</div>
                </div>
                <div class="mp-actions">
                    <button class="face-btn primary" @click="runSource" :disabled="busy">{{ busy ? '执行中...' : '▶ 运行源码' }}</button>
                </div>
            </header>
            <div class="mp-body">
                <div class="mp-error" v-if="error">{{ error }}</div>
                <div class="zlang-tabs">
                    <button v-for="p in panels" :key="p.key" class="face-btn"
                            :class="{ primary: activePanel === p.key }" @click="setPanel(p.key)">{{ p.label }}</button>
                </div>

                <div v-if="activePanel === 'source'">
                    <div class="zlang-label">Z 源码</div>
                    <textarea class="zlang-editor" v-model="source" rows="12"></textarea>
                    <div style="margin-top:8px">
                        <button class="face-btn primary" @click="runSource" :disabled="busy">▶ 运行</button>
                    </div>
                </div>

                <div v-else-if="activePanel === 'sql'">
                    <div class="zlang-label">SQL 语句</div>
                    <textarea class="zlang-editor" v-model="sql" rows="4"></textarea>
                    <div style="margin-top:8px">
                        <button class="face-btn primary" @click="runSql" :disabled="busy">执行 SQL</button>
                    </div>
                </div>

                <div v-else-if="activePanel === 'examples'">
                    <div v-if="directories.length">
                        <button v-for="(d,i) in directories" :key="i" class="face-btn" style="margin:0 6px 6px 0"
                                @click="pickDirectory(d.name || d)">{{ d.name || d }}</button>
                    </div>
                    <div style="margin-top:8px">
                        <button class="face-btn primary" @click="runDemo" :disabled="busy">🚀 一键示例</button>
                    </div>
                </div>

                <div v-else-if="activePanel === 'status'">
                    <button class="face-btn primary" @click="loadStatus" :disabled="busy">🔄 刷新运行态</button>
                </div>

                <pre class="zlang-result" v-if="result">{{ result }}</pre>
            </div>
        </section>
    `,
    style: `
        .zlang-tabs { display:flex; gap:8px; margin-bottom:12px; flex-wrap:wrap; }
        .zlang-label { font-size:12px; opacity:.7; margin-bottom:4px; }
        .zlang-editor { width:100%; box-sizing:border-box; font-family:monospace; font-size:13px;
            padding:10px; border:1px solid var(--ui-border, #444); border-radius:6px;
            background:var(--ui-bg-2, #1e1e1e); color:var(--ui-text, #ddd); }
        .zlang-result { margin-top:12px; padding:12px; font-size:12px; white-space:pre-wrap; word-break:break-all;
            background:var(--ui-bg-2, #1e1e1e); border-radius:6px; max-height:360px; overflow:auto; }
    `
};
