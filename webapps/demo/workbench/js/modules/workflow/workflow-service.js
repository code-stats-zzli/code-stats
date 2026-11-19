/* ============================================================
 * OmniCode · services/workflow-service.js
 * 工作流领域：把右侧「动作」转成一条可发送的需求文本 + 上下文探针。
 * 业务操作不直接执行，而是写入输入框由用户确认后通过对话编排底层能力。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, U = OC.util, C = OC.Const;

    OC.services.workflow = {
        /** 返回动作对应的预置提示词（可带本机探测信息） */
        promptFor: function (action) {
            var base = C.WORKFLOW_PROMPT[action] || ('请帮我完成：' + action);
            if (action === 'aideploy') return this._aiDeployPrompt(base);
            if (action === 'database') return this._databasePrompt(base);
            return Promise.resolve({ text: base });
        },

        _aiDeployPrompt: function (base) {
            return http.get('/agent/api/ollama/status').then(function (d) {
                var online = d && (d.status === 'ok' || d.online === true);
                var extra = online
                    ? '\n\n检测到本机 Ollama 服务已就绪' + (d.version ? '（版本 ' + d.version + '）' : '') +
                      '。请给出拉取并运行 deepseek-r1:1.5b 的具体命令与验证方式。'
                    : '\n\n当前未检测到 Ollama 服务。请给出从零安装 Ollama 并部署 deepseek-r1:1.5b 的完整步骤。';
                return { text: base + extra };
            }).catch(function () {
                return { text: base + '\n\n（未能探测 Ollama 状态，请给出通用部署步骤。）' };
            });
        },

        _databasePrompt: function (base) {
            var db = (OC.store.get('connectors') || {}).database || [];
            var extra = db.length
                ? '\n\n已配置的数据源：' + db.map(function (s) { return s.name || s.databaseName; }).join('、') + '。'
                : '\n\n当前尚未配置数据源，可点击输入框「连接器」添加数据库。';
            return Promise.resolve({ text: base + extra });
        }
    };
})(window.OC);
