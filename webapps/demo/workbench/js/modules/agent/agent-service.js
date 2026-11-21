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
         * 多轮 Agent 循环：分层路由（顶层 chat/system → 模块家族 → 工具+参数 → 校验 → 执行）。
         * handlers.onEvent 收到 status/intent/route/validate/escalate/guard/round/step/verify/
         * round_done/report/answer/done/error。
         */
        loop: function (question, handlers) {
            var mod = store.get('agentApiModule') || '';
            var opt = {
                question: question || '',
                sessionId: store.get('currentSession') ? store.get('currentSession').id : ''
            };
            if (mod) {
                opt.systemApiMode = true;
                opt.apiModule = mod;
            }
            var sel = OC.util.$('ocModelSelect');
            var chosen = sel && sel.options[sel.selectedIndex];
            if (chosen) {
                opt.backend = chosen.dataset.backend || store.get('backend') || 'ollama';
                opt.model = chosen.value;
            }
            opt.messages = (store.get('messages') || []).slice(-10).map(function (m) {
                return { role: m.role, content: String(m.content || '').substring(0, 2000) };
            });
            return http.postStream('/workbench/api/agent/loop', opt, handlers || {});
        },

        /** 真实函数调用清单（内置能力 + swag 真实模块，带 JSON Schema） */
        functions: function () {
            return http.post('/workbench/api/agent/functions', {});
        },

        /** 直接调用清单里的一个函数（不经过模型，用于验证） */
        invokeFunction: function (name, args) {
            return http.post('/workbench/api/agent/functions/invoke', {
                name: name || '', arguments: args || {}
            });
        },

        /** 显式走函数调用闭环（/agent/loop 在启用时会自动走它） */
        functionLoop: function (question, handlers) {
            var opt = {
                question: question || '',
                sessionId: store.get('currentSession') ? store.get('currentSession').id : ''
            };
            var sel = OC.util.$('ocModelSelect');
            var chosen = sel && sel.options[sel.selectedIndex];
            if (chosen) {
                opt.backend = chosen.dataset.backend || store.get('backend') || 'ollama';
                opt.model = chosen.value;
            }
            return http.postStream('/workbench/api/agent/function-loop', opt, handlers || {});
        },

        /** 能力方向列表：依 swag 真实 API 自动生成，按模块分组，每个函数带真实 method/path/参数 */
        catalog: function () {
            return http.post('/workbench/api/agent/catalog', {});
        },

        /** 系统 API 模式函数调用闭环：模型只从 swag 真实函数清单里选，调用回到系统自己的方法 */
        systemApiLoop: function (question, module, handlers) {
            var opt = {
                question: question || '',
                systemApiMode: true,
                apiModule: module || '',
                sessionId: store.get('currentSession') ? store.get('currentSession').id : ''
            };
            var sel = OC.util.$('ocModelSelect');
            var chosen = sel && sel.options[sel.selectedIndex];
            if (chosen) {
                opt.backend = chosen.dataset.backend || store.get('backend') || 'ollama';
                opt.model = chosen.value;
            }
            return http.postStream('/workbench/api/agent/function-loop', opt, handlers || {});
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
            var target = store.get('agentTarget') || 'auto';
            var ctx = {
                execTarget: 'local',
                dsId: '',
                db: '',
                root: ws.path || ide.rootDir || '',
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
