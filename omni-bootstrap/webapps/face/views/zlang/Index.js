/**
 * ZLang 自研语言引擎（SimpleVue 标准组件版）
 *
 * 按 omni-dev demo/zlang 真实功能重写 5 个板块：
 *   - 源码运行：示例选择 + 源码编辑 + 运行 + 输出
 *   - SQL 数据面板：SQL 命令 + 执行 + 表格结果
 *   - 一键示例：示例列表 + 详情 + 一键运行
 *   - 运行态：源码树 + 类(数据/字段/方法/引用) + SQL + 代码 + 关系图 + 日志
 *   - 关于 Z
 * 全部用 v-for/v-if/v-show + data/methods 标准组件实现。
 */
import { zlangApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

function fmt(data) { return typeof data === 'string' ? data : JSON.stringify(data, null, 2); }
function short(s, n) { s = String(s == null ? '' : s); n = n || 400; return s.length > n ? s.substring(0, n) + '…' : s; }

const SAMPLE_SOURCE =
    'class Hello {\n' +
    '    public static void main() {\n' +
    '        print("Hello from ZLang!");\n' +
    '    }\n' +
    '}';
const SOURCE_EXAMPLES = [
    { name: 'Hello 世界', code: SAMPLE_SOURCE },
    { name: '变量与类型', code: 'int a = 10;\nlong b = 20;\nstring s = "hello";\nprint(a + b + s);' },
    { name: '循环与函数', code: 'int sum = 0;\nfor (int i = 1; i <= 10; i = i + 1) { sum = sum + i; }\nprint(sum);' }
];
const SQL_EXAMPLES = [
    { name: '建表', sql: 'CREATE CLASS Person (id int, name string, age int);' },
    { name: '插入', sql: "INSERT INTO Person VALUES (1, '张三', 20);" },
    { name: '查询', sql: 'SELECT * FROM Person;' },
    { name: '建表清单', sql: 'SHOW TABLES;' }
];

export const ZlangModule = {
    name: 'zlang-module',
    data() {
        return {
            tab: 'source',
            sessionId: '',
            online: false,
            statusText: '连接中…',
            // 源码运行
            sourceExample: 0,
            sourceCode: SAMPLE_SOURCE,
            sourceOut: '// 运行结果显示在这里',
            // SQL
            sqlExample: 3,
            sqlCode: 'SHOW TABLES;',
            sqlOut: '// SQL 执行结果显示在这里',
            sqlTable: null,            // {columns:[], rows:[]}
            // 示例
            examples: [],
            demoTitle: '选择一个示例',
            demoContent: '从左侧选择一个完整示例，点击「一键运行」查看效果。',
            demoResult: '// 结果',
            // 运行态
            runtimeClock: '--:--:--',
            statusSummary: '循环未启动',
            runTargets: [],
            runTarget: '',
            loopRunning: false,
            workspaceTree: [],
            selectedFile: null,
            fileView: '// 从左侧「工作目录」树选择文件或目录',
            toptab: 'class',           // class|sql|code|graph|sqldoc
            subtab: 'data',            // data|fields|methods|refs
            classDetail: null,
            runtimeSql: 'SHOW TABLES;',
            graphData: null,
            graphZoom: 100,
            logs: [],
            busy: false
        };
    },
    computed: {
        tabs() {
            return [
                { key: 'source', label: '源码运行' },
                { key: 'sql', label: 'SQL 数据面板' },
                { key: 'examples', label: '一键示例' },
                { key: 'runtime', label: '运行态' },
                { key: 'about', label: '关于 Z' }
            ];
        },
        topTabs() {
            return [
                { key: 'class', label: '类' }, { key: 'sql', label: 'SQL' },
                { key: 'code', label: '代码' }, { key: 'graph', label: '关系图' },
                { key: 'sqldoc', label: 'SQL命令' }
            ];
        },
        subTabs() {
            return [
                { key: 'data', label: '数据' }, { key: 'fields', label: '字段' },
                { key: 'methods', label: '方法' }, { key: 'refs', label: '引用' }
            ];
        }
    },
    mounted() {
        this.initSession();
        this.loadExamples();
        this._clock = setInterval(() => { this.runtimeClock = new Date().toLocaleTimeString('zh-CN'); }, 1000);
    },
    beforeDestroy() { if (this._clock) clearInterval(this._clock); },
    methods: {
        fmt, short,
        setTab(t) { this.tab = t; if (t === 'runtime') this.loadRuntime(); },
        async initSession() {
            try {
                const s = await unwrap(zlangApi.session());
                this.sessionId = (s && (s.sessionId || s.id)) || '';
                const h = await unwrap(zlangApi.health());
                this.online = !!(h && (h.ok || h.healthy));
                this.statusText = this.online
                    ? '引擎已连接 · 会话 ' + this.sessionId
                    : ('连接失败' + (h && h.error ? ': ' + h.error : ''));
                if (this.online) this.loadRuntime();
            } catch (e) { this.statusText = '连接失败: ' + e.message; }
        },
        async newSession() {
            this.statusText = '新建会话中…';
            await this.initSession();
        },
        // ---- 源码运行 ----
        pickSourceExample(i) {
            this.sourceExample = i;
            this.sourceCode = SOURCE_EXAMPLES[i].code;
        },
        async runSource() {
            this.busy = true;
            this.sourceOut = '// 编译执行中…';
            try {
                const res = await unwrap(zlangApi.sourceRun({ source: this.sourceCode, sessionId: this.sessionId }));
                this.sourceOut = fmt(res);
                this.appendLog('源码运行', res);
            } catch (e) { this.sourceOut = '运行失败：' + e.message; }
            finally { this.busy = false; }
        },
        clearSourceOut() { this.sourceOut = '// 运行结果显示在这里'; },
        // ---- SQL ----
        pickSqlExample(i) { this.sqlExample = i; this.sqlCode = SQL_EXAMPLES[i].sql; },
        async runSql() {
            this.busy = true;
            this.sqlOut = '// 执行中…';
            this.sqlTable = null;
            try {
                const res = await unwrap(zlangApi.sql({ sql: this.sqlCode, sessionId: this.sessionId }));
                this.sqlOut = fmt(res);
                this.sqlTable = this.extractTable(res);
                this.appendLog('SQL 执行', res);
            } catch (e) { this.sqlOut = '执行失败：' + e.message; }
            finally { this.busy = false; }
        },
        extractTable(res) {
            if (!res) return null;
            const cand = res.table || res.resultTable || (res.results && res.results[0]);
            if (cand && cand.columns && cand.rows) return cand;
            if (Array.isArray(res.columns) && Array.isArray(res.rows)) return { columns: res.columns, rows: res.rows };
            return null;
        },
        clearSqlOut() { this.sqlOut = '// SQL 执行结果显示在这里'; this.sqlTable = null; },
        // ---- 示例 ----
        async loadExamples() {
            try {
                const res = await unwrap(zlangApi.examples({ sessionId: this.sessionId }));
                this.examples = Array.isArray(res) ? res : (res && (res.examples || res.items)) || [];
                if (this.examples.length) this.pickExample(0);
            } catch (e) { this.examples = SOURCE_EXAMPLES.map(x => ({ name: x.name, code: x.code })); }
        },
        pickExample(i) {
            const ex = this.examples[i];
            if (!ex) return;
            this.demoTitle = ex.name || ex.title || ('示例 ' + (i + 1));
            this.demoContent = ex.code || ex.source || ex.content || fmt(ex);
            this._currentExample = ex;
        },
        async runDemo() {
            if (!this._currentExample) { this.demoResult = '请先选择一个示例'; return; }
            this.busy = true;
            this.demoResult = '// 运行中…';
            try {
                const res = await unwrap(zlangApi.sourceRun({
                    source: this._currentExample.code || this._currentExample.source || '',
                    sessionId: this.sessionId
                }));
                this.demoResult = fmt(res);
            } catch (e) { this.demoResult = '运行失败：' + e.message; }
            finally { this.busy = false; }
        },
        // ---- 运行态 ----
        async loadRuntime() {
            await Promise.all([this.loadWorkspaceTree(), this.loadRunTargets(), this.loadGraph(), this.loadStatus()]);
        },
        async loadWorkspaceTree() {
            try {
                const res = await unwrap(zlangApi.workspaceTree({ sessionId: this.sessionId }));
                this.workspaceTree = Array.isArray(res) ? res : (res && (res.children || res.tree || res.files)) || [];
            } catch (e) { this.workspaceTree = []; }
        },
        async loadRunTargets() {
            try {
                const res = await unwrap(zlangApi.runTargets({ sessionId: this.sessionId }));
                this.runTargets = Array.isArray(res) ? res : (res && (res.targets || res.items)) || [];
                if (this.runTargets.length && !this.runTarget) {
                    this.runTarget = this.runTargets[0].value || this.runTargets[0].name || this.runTargets[0];
                }
            } catch (e) { this.runTargets = []; }
        },
        async loadGraph() {
            try {
                this.graphData = await unwrap(zlangApi.graph());
            } catch (e) { this.graphData = null; }
        },
        async loadStatus() {
            try {
                const res = await unwrap(zlangApi.status());
                this.statusSummary = res && (res.summary || res.status || res.state) || '运行态已加载';
            } catch (e) { /* ignore */ }
        },
        nodeLabel(n) { return typeof n === 'string' ? n : (n && (n.name || n.label || n.path)) || '未命名'; },
        selectFile(n) {
            this.selectedFile = n;
            const content = n && (n.content || n.source || n.code);
            this.fileView = content || ('// ' + this.nodeLabel(n) + '\n// 目录/文件节点：' + fmt(n));
        },
        setTopTab(k) { this.toptab = k; },
        setSubTab(k) { this.subtab = k; },
        async runOnce() {
            this.busy = true;
            this.statusSummary = '运行中…';
            try {
                const res = await unwrap(zlangApi.workspaceRun({
                    sessionId: this.sessionId, target: this.runTarget
                }));
                this.appendLog('单次运行', res);
                this.statusSummary = '单次运行完成';
                this.loadStatus();
            } catch (e) { this.statusSummary = '运行失败：' + e.message; }
            finally { this.busy = false; }
        },
        async toggleLoop() {
            if (this.loopRunning) {
                this.loopRunning = false;
                try { await unwrap(zlangApi.liveStop()); } catch (e) { /* ignore */ }
                this.statusSummary = '循环已停止';
            } else {
                try {
                    await unwrap(zlangApi.liveStart({ sessionId: this.sessionId, target: this.runTarget }));
                    this.loopRunning = true;
                    this.statusSummary = '循环运行中';
                } catch (e) { this.statusSummary = '启动失败：' + e.message; }
            }
        },
        async runRuntimeSql() {
            this.busy = true;
            try {
                const res = await unwrap(zlangApi.sql({ sql: this.runtimeSql, sessionId: this.sessionId }));
                this.appendLog('运行态 SQL', res);
                this.loadGraph();
            } catch (e) { this.appendLog('运行态 SQL 失败', { error: e.message }); }
            finally { this.busy = false; }
        },
        zoom(delta) {
            this.graphZoom = Math.max(30, Math.min(200, this.graphZoom + delta));
        },
        appendLog(title, data) {
            this.logs.unshift({ time: new Date().toLocaleTimeString('zh-CN'), title, text: fmt(data) });
            if (this.logs.length > 50) this.logs.pop();
        }
    },
    template: `
        <div class="zl-app">
            <nav class="tabs">
                <button class="tab" v-for="t in tabs" :key="t.key" :class="{ active: tab===t.key }" @click="setTab(t.key)">{{ t.label }}</button>
                <div class="tabs-actions">
                    <div class="session-box">
                        <span class="dot" :class="{ on: online }"></span>
                        <span>{{ statusText }}</span>
                        <button class="btn ghost" @click="newSession">新会话</button>
                    </div>
                </div>
            </nav>

            <!-- 源码运行 -->
            <section class="panel" :class="{ active: tab==='source' }">
                <div class="split">
                    <div class="editor-col">
                        <div class="col-head"><h2>Z 源码</h2>
                            <div>
                                <select class="sel" v-model="sourceExample" @change="pickSourceExample(sourceExample)">
                                    <option v-for="(e,i) in sourceExamplesLocal" :key="i" :value="i">{{ e.name }}</option>
                                </select>
                                <button class="btn primary" :disabled="busy" @click="runSource">▶ 运行</button>
                            </div>
                        </div>
                        <textarea v-model="sourceCode" spellcheck="false"></textarea>
                        <div class="hint">类 Java 语法、八种基本类型、函数、类、循环。点击运行后由后端真实编译执行。</div>
                    </div>
                    <div class="output-col">
                        <div class="col-head"><h2>输出</h2><button class="btn ghost" @click="clearSourceOut">清空</button></div>
                        <pre class="output">{{ sourceOut }}</pre>
                    </div>
                </div>
            </section>

            <!-- SQL 数据面板 -->
            <section class="panel" :class="{ active: tab==='sql' }">
                <div class="split">
                    <div class="editor-col">
                        <div class="col-head"><h2>SQL 命令</h2>
                            <div>
                                <select class="sel" v-model="sqlExample" @change="pickSqlExample(sqlExample)">
                                    <option v-for="(e,i) in sqlExamplesLocal" :key="i" :value="i">{{ e.name }}</option>
                                </select>
                                <button class="btn primary" :disabled="busy" @click="runSql">▶ 执行</button>
                            </div>
                        </div>
                        <textarea v-model="sqlCode" spellcheck="false"></textarea>
                        <div class="hint">CREATE CLASS / ALTER / INSERT / SELECT / CALL / RUN / 事务。</div>
                    </div>
                    <div class="output-col">
                        <div class="col-head"><h2>结果</h2><button class="btn ghost" @click="clearSqlOut">清空</button></div>
                        <pre class="output">{{ sqlOut }}</pre>
                        <div class="query-result" v-if="sqlTable">
                            <table><thead><tr><th v-for="(c,i) in sqlTable.columns" :key="i">{{ c }}</th></tr></thead>
                                <tbody><tr v-for="(r,ri) in sqlTable.rows" :key="ri">
                                    <td v-for="(c,ci) in r" :key="ci">{{ short(c) }}</td></tr></tbody></table>
                        </div>
                        <div class="query-result" v-else><div class="muted empty">查询类结果以表格显示</div></div>
                    </div>
                </div>
            </section>

            <!-- 一键示例 -->
            <section class="panel" :class="{ active: tab==='examples' }">
                <div class="example-layout">
                    <aside class="example-list">
                        <button class="example-item" v-for="(e,i) in examples" :key="i" @click="pickExample(i)">
                            {{ e.name || e.title || ('示例 ' + (i+1)) }}
                        </button>
                    </aside>
                    <div class="example-detail">
                        <div class="col-head"><h2>{{ demoTitle }}</h2><button class="btn primary" :disabled="busy" @click="runDemo">▶ 一键运行</button></div>
                        <pre class="output">{{ demoContent }}</pre>
                        <h3>运行结果</h3>
                        <pre class="output">{{ demoResult }}</pre>
                    </div>
                </div>
            </section>

            <!-- 运行态 -->
            <section class="panel" :class="{ active: tab==='runtime' }">
                <div class="runtime-head">
                    <div class="runtime-title"><h2>实时运行态</h2></div>
                    <div class="runtime-tools">
                        <span class="badge">{{ runtimeClock }}</span>
                        <span class="badge">{{ statusSummary }}</span>
                        <select class="sel run-target" v-model="runTarget">
                            <option v-for="(t,i) in runTargets" :key="i" :value="t.value || t.name || t">{{ nodeLabel(t) }}</option>
                        </select>
                        <button class="btn ghost mini" :disabled="busy" @click="runOnce">单次运行</button>
                        <button class="btn mini" :class="loopRunning ? 'ghost' : 'primary'" @click="toggleLoop">{{ loopRunning ? '■ 停止循环' : '▶ 循环运行' }}</button>
                        <button class="btn ghost" @click="loadRuntime">立即刷新</button>
                    </div>
                </div>
                <div class="runtime-shell">
                    <div class="runtime-main">
                        <aside class="runtime-left">
                            <div class="tree-card">
                                <div class="col-head"><h3>工作目录 · 源码</h3><span class="badge">.z 文件</span></div>
                                <div class="tree-view">
                                    <div class="tree-node" v-for="(n,i) in workspaceTree" :key="i" @click="selectFile(n)">{{ nodeLabel(n) }}</div>
                                    <div class="muted" v-if="!workspaceTree.length">无文件</div>
                                </div>
                            </div>
                        </aside>
                        <section class="runtime-center">
                            <div class="toplevel-tabs">
                                <button class="toplevel-tab" v-for="tt in topTabs" :key="tt.key"
                                        :class="{ active: toptab===tt.key }" @click="setTopTab(tt.key)">{{ tt.label }}</button>
                            </div>
                            <!-- 类 -->
                            <div class="toplevel-panel" v-show="toptab==='class'">
                                <div class="subtabs">
                                    <button class="subtab" v-for="st in subTabs" :key="st.key"
                                            :class="{ active: subtab===st.key }" @click="setSubTab(st.key)">{{ st.label }}</button>
                                </div>
                                <div class="detail-body" v-if="subtab==='data'">
                                    <pre>{{ classDetail ? fmt(classDetail) : '请从左侧「工作目录」选择文件并加载类。' }}</pre>
                                </div>
                                <div class="detail-body" v-else-if="subtab==='fields'">
                                    <div v-if="classDetail && classDetail.fields">
                                        <div class="field-row" v-for="(f,i) in classDetail.fields" :key="i">{{ fmt(f) }}</div>
                                    </div>
                                    <div class="muted empty" v-else>未选中类</div>
                                </div>
                                <div class="detail-body" v-else-if="subtab==='methods'">
                                    <div v-if="classDetail && classDetail.methods">
                                        <div class="field-row" v-for="(m,i) in classDetail.methods" :key="i">{{ fmt(m) }}</div>
                                    </div>
                                    <div class="muted empty" v-else>未选中类</div>
                                </div>
                                <div class="detail-body" v-else>
                                    <div v-if="classDetail && classDetail.references">
                                        <div class="field-row" v-for="(r,i) in classDetail.references" :key="i">{{ fmt(r) }}</div>
                                    </div>
                                    <div class="muted empty" v-else>未选中类</div>
                                </div>
                            </div>
                            <!-- SQL -->
                            <div class="toplevel-panel" v-show="toptab==='sql'">
                                <div class="col-head"><h2>SQL 命令（运行中可改类）</h2>
                                    <button class="btn primary mini" :disabled="busy" @click="runRuntimeSql">执行</button></div>
                                <textarea class="sql-textarea" v-model="runtimeSql"></textarea>
                            </div>
                            <!-- 代码 -->
                            <div class="toplevel-panel" v-show="toptab==='code'">
                                <div class="code-head"><span class="muted">从左侧「工作目录」选择文件查看内容</span></div>
                                <pre class="code-file-view">{{ fileView }}</pre>
                            </div>
                            <!-- 关系图 -->
                            <div class="toplevel-panel" v-show="toptab==='graph'">
                                <div class="graph-head">
                                    <span class="badge">{{ graphSummaryLocal }}</span>
                                    <button class="btn ghost mini" @click="zoom(-10)">−</button>
                                    <span class="badge">{{ graphZoom }}%</span>
                                    <button class="btn ghost mini" @click="zoom(10)">＋</button>
                                    <button class="btn ghost mini" @click="graphZoom=100">复位</button>
                                </div>
                                <div class="graph-canvas">
                                    <div class="graph-node" v-for="(n,i) in graphNodesLocal" :key="i"
                                         :style="{ transform: 'translate(' + (n.x||i*90%600) + 'px,' + (n.y||i*60%300) + 'px) scale(' + (graphZoom/100) + ')' }">
                                        {{ nodeLabel(n) }}
                                    </div>
                                    <div class="muted empty" v-if="!graphNodesLocal.length">暂无关系图数据</div>
                                </div>
                            </div>
                            <!-- SQL命令文档 -->
                            <div class="toplevel-panel" v-show="toptab==='sqldoc'">
                                <div class="detail-body">
                                    <h3>ZLang SQL 命令参考</h3>
                                    <pre class="output">{{ sqlDocLocal }}</pre>
                                </div>
                            </div>
                        </section>
                    </div>
                    <div class="runtime-dock">
                        <div class="dock-head"><h3>运行日志</h3></div>
                        <div class="dock-logs">
                            <div class="log-row" v-for="(l,i) in logs" :key="i">
                                <span class="log-time">{{ l.time }}</span>
                                <b>{{ l.title }}</b>
                                <pre>{{ short(l.text, 600) }}</pre>
                            </div>
                            <div class="muted empty" v-if="!logs.length">暂无日志。运行源码或 SQL 后显示。</div>
                        </div>
                    </div>
                </div>
            </section>

            <!-- 关于 -->
            <section class="panel" :class="{ active: tab==='about' }">
                <div class="about-box">
                    <h2>ZLang · 自研类 Java 语言引擎</h2>
                    <p>ZLang 是项目内置的脚本语言，支持八种基本类型、函数、类、循环与嵌入式 SQL（ZDB）。
                       本页通过后端真实编译执行，所有运行均指向本机 CodeStats 服务。</p>
                </div>
            </section>
        </div>
    `,
    style: demoCss + `
        .zl-app .panel { display:none; } .zl-app .panel.active { display:block; }
        .example-item { display:block; width:100%; text-align:left; padding:8px 10px; margin-bottom:4px; cursor:pointer;
            border:1px solid var(--ui-border,#444); border-radius:5px; background:var(--ui-surface-2,transparent); color:var(--ui-ink,#ddd); }
        .tree-node { padding:4px 8px; cursor:pointer; font-size:13px; }
        .tree-node:hover { background:var(--ui-surface-2,#2a2a2a); }
        .field-row { padding:5px 8px; border-bottom:1px solid var(--ui-border,#333); font-size:12px; font-family:monospace; }
        .log-row { padding:6px 8px; border-bottom:1px solid var(--ui-border,#333); font-size:12px; }
        .log-time { opacity:.6; margin-right:8px; }
        .log-row pre { margin:4px 0 0; white-space:pre-wrap; word-break:break-all; color:var(--ui-muted,#999); }
        .graph-canvas { position:relative; min-height:320px; border:1px solid var(--ui-border,#333); border-radius:6px;
            overflow:hidden; background:var(--ui-surface-2,#1e1e1e); }
        .graph-node { position:absolute; top:20px; left:20px; padding:8px 14px; background:var(--ui-brand,#3b6fd4);
            color:var(--ui-on-brand,#fff); border-radius:6px; font-size:12px; transform-origin:top left; }
        .graph-head { display:flex; gap:8px; align-items:center; padding:8px; }
        .query-result table { width:100%; border-collapse:collapse; font-size:12px; }
        .query-result th, .query-result td { padding:5px 8px; border:1px solid var(--ui-border,#333); text-align:left; }
    `
};

// 把静态示例注入到组件实例 data（通过原型上的常量属性供模板访问）
ZlangModule.data = (function (orig) {
    return function () {
        const d = orig.call(this);
        d.sourceExamplesLocal = SOURCE_EXAMPLES;
        d.sqlExamplesLocal = SQL_EXAMPLES;
        d.sqlDocLocal =
            'CREATE CLASS <name> (field type, ...);\n' +
            'ALTER CLASS <name> ADD <field> <type>;\n' +
            'INSERT INTO <name> VALUES (...);\n' +
            'SELECT * FROM <name> [WHERE ...];\n' +
            'UPDATE <name> SET ... WHERE ...;\n' +
            'DELETE FROM <name> WHERE ...;\n' +
            'CALL <method>(...);\n' +
            'RUN <class>;\n' +
            'BEGIN / COMMIT / ROLLBACK;';
        return d;
    };
})(ZlangModule.data);

// 派生：图摘要 / 图节点（用 computed 追加）
ZlangModule.computed = Object.assign({}, ZlangModule.computed, {
    graphSummaryLocal() {
        const g = this.graphData || {};
        return '类 ' + (g.classCount || (g.classes || []).length || 0) +
            ' · 对象 ' + (g.objectCount || (g.objects || []).length || 0) +
            ' · 边 ' + (g.edgeCount || (g.edges || []).length || 0);
    },
    graphNodesLocal() {
        const g = this.graphData || {};
        return g.nodes || g.classes || g.objects || [];
    }
});
