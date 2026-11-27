/* ============================================================
 * OmniCode · services/agent-service.js
 * Agent 领域：把对话需求交给后端编排（plan），再把计划流式执行（stream）。
 * 复用项目已有的命令执行 / SSH / 数据源 / Maven 能力，不重复实现底层。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store;

    OC.services.agent = {
        /** 生成执行计划（不执行） */
        plan: function (question, context) {
            return http.post('/workbench/api/agent/plan', {
                question: question || '',
                context: context || OC.services.agent.buildContext()
            });
        },

        /** 服务端真实能力上下文（项目 / SSH / 数据库 / JDK / Maven） */
        context: function () {
            return http.post('/workbench/api/agent/context', {});
        },

        /** 统一工具清单（与 system prompt 同源），成功则刷新本地常量 */
        tools: function () {
            var self = this;
            return http.post('/workbench/api/agent/tools', {}).then(function (res) {
                var list = res && res.data ? res.data.tools : (res && res.tools ? res.tools : null);
                if (list && list.length && OC.Const) {
                    OC.Const.AGENT_TOOLS = list.map(function (t) {
                        return { key: t.type, label: t.label, desc: t.desc, group: t.group, fields: t.fields };
                    });
                    if (OC.controllers.agent && OC.controllers.agent.renderToolList) {
                        OC.controllers.agent.renderToolList();
                    }
                }
                return res;
            });
        },

        /**
         * 多轮 Agent 循环（Function-Calling）：调用后端 FunctionCallAgentService，事件
         * status/thinking/tool_call/tool_result/round/answer_delta/done/error。
         */
        loop: function (question, handlers) {
            var ctx = OC.services.agent.buildContext();
            var opt = {
                question: question || '',
                sessionId: store.get('currentSession') ? store.get('currentSession').id : '',
                workspace: ctx.root || '',
                allowWrite: !!ctx.allowWrite
            };
            var sel = OC.util.$('ocModelSelect');
            var chosen = sel && sel.options[sel.selectedIndex];
            if (chosen) {
                opt.backend = chosen.dataset.backend || store.get('backend') || 'ollama';
                opt.model = chosen.value;
            }
            opt.messages = (store.get('messages') || []).slice(-30).map(function (m) {
                // 回传 user 提问 + assistant 结论（含 agent 最终答案），供后端压缩成"历史任务摘要"
                if (m && m.role === 'user' && m.content && String(m.content).trim()) {
                    return { role: 'user', content: String(m.content).substring(0, 1200) };
                }
                if (m && m.role === 'assistant' && m.content && String(m.content).trim()) {
                    // 取最终结论文本（agent 消息 content 已是 evt.text 最终答案），截断限制
                    return { role: 'assistant', content: String(m.content).substring(0, 2000) };
                }
                return null;
            }).filter(Boolean).slice(-12);
            return http.postStream('/workbench/api/agent/loop', opt, handlers || {});
        },

        /** 分层路由结构：顶层类别 / chat 子类 / 模块家族（内置能力 + swag 真实模块）/ 每跳 JSON 契约 */
        routeSchema: function () {
            return http.post('/workbench/api/agent/route/schema', {});
        },

        /** 只做路由决策、不执行工具：用于确认"这个问题会被分到哪个类别/模块" */
        routeDecide: function (question) {
            var opt = { question: question || '' };
            var sel = OC.util.$('ocModelSelect');
            var chosen = sel && sel.options[sel.selectedIndex];
            if (chosen) {
                opt.backend = chosen.dataset.backend || store.get('backend') || 'ollama';
                opt.model = chosen.value;
            }
            return http.post('/workbench/api/agent/route/decide', opt);
        },

        /** 流式执行计划：handlers.onEvent(evt) 处理 plan/step/step_delta/done */
        run: function (steps, handlers) {
            return http.postStream('/workbench/api/agent/stream', {
                steps: steps || [],
                context: OC.services.agent.buildContext()
            }, handlers || {});
        },

        /**
         * 组装执行上下文：
         *  - execTarget：local / ssh:id
         *  - dsId / db：数据库执行目标
         *  - root / mavenDir / javaHome：构建环境
         *  - allowWrite：权限为 auto 时允许落盘代码
         */
        buildContext: function () {
            var ws = OC.services.workspace.current();
            var ide = store.get('ide') || {};
            var proj = store.get('currentProject');
            var target = store.get('agentTarget') || 'auto';
            var ctx = {
                execTarget: 'local',
                dsId: '',
                db: '',
                // 工作目录：当前选中项目优先 → 工作区 → ide 兜底
                root: (proj && proj.path) || ws.path || ide.rootDir || '',
                mavenDir: ide.mavenDir || '',
                javaHome: ide.jdkDir || '',
                allowWrite: store.get('permission') === 'auto'
            };
            if (target.indexOf('ssh:') === 0) {
                ctx.execTarget = target;
            } else if (target.indexOf('db:') === 0) {
                var id = target.substring(3);
                var list = (store.get('connectors') || {}).database || [];
                var conn = list.filter(function (c) { return String(c.id) === String(id); })[0];
                ctx.dsId = id;
                ctx.db = conn ? (conn.databaseName || '') : '';
            }
            return ctx;
        },

        /** 把一条命令包装成显式步骤（代码块「运行」按钮使用） */
        buildCommandSteps: function (cmd, lang) {
            var ctx = this.buildContext();
            var type = 'exec';
            if (/^(sql|mysql|postgresql|pgsql|sqlite|oracle)$/.test(lang)) {
                type = 'sql';
            } else if (ctx.execTarget.indexOf('ssh:') === 0) {
                type = 'ssh';
            }
            if (type === 'exec' && ctx.execTarget.indexOf('db:') === 0) {
                ctx.execTarget = 'local';
            }
            var step = {
                id: 's1',
                type: type,
                title: type === 'ssh' ? 'SSH 命令' : (type === 'sql' ? 'SQL 查询' : '服务器命令'),
                detail: String(cmd).split('\n')[0],
                status: 'pending'
            };
            if (type === 'sql') {
                step.sql = cmd;
                step.dsId = ctx.dsId;
                step.db = ctx.db;
            } else {
                step.cmd = cmd;
                step.cwd = ctx.root;
                step.target = ctx.execTarget;
                step.server = ctx.execTarget.indexOf('ssh:') === 0 ? ctx.execTarget.substring(4) : '';
            }
            return [step];
        }
    };
})(window.OC);
