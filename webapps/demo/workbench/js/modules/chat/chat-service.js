/* ============================================================
 * OmniCode · services/chat-service.js
 * 对话领域：发送问题（携带上下文与附件），返回结果。
 * 不碰 DOM，只负责数据请求与副作用（用量/会话由调用方编排）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, U = OC.util, E = OC.Events;

    OC.services.chat = {
        /** 组装请求体：会话 + 消息历史 + 附件上下文 + 模型参数 */
        buildBody: function (question) {
            var msgs = store.get('messages').slice();
            var attachments = store.get('attachments') || [];
            if (attachments.length) {
                var ctx = attachments.map(function (a) {
                    return '【文件: ' + a.name + '】\n' + (a.content || '');
                }).join('\n\n');
                question = question + '\n\n--- 附加文件上下文 ---\n' + ctx;
            }
            var sel = U.$('ocModelSelect');
            var opt = sel && sel.options[sel.selectedIndex];
            var model = opt ? opt.value : (store.get('selectedModel') || 'deepseek-r1:1.5b');
            var backend = (opt && opt.dataset.backend) || store.get('backend') || 'ollama';

            var body = {
                sessionId: store.get('currentSession') ? store.get('currentSession').id : U.uid(),
                question: question,
                messages: msgs,
                backend: backend,
                model: model,
                temperature: store.get('temperature') || 0.7
            };
            if (backend === 'custom') {
                body.customUrl = U.$('ocCustomUrl') ? U.$('ocCustomUrl').value.trim() : '';
                body.customKey = U.$('ocCustomKey') ? U.$('ocCustomKey').value.trim() : '';
            }
            return { body: body, sentQuestion: question };
        },

        send: function (question) {
            var built = this.buildBody(question);
            return http.post('/workbench/api/chat', built.body).then(function (d) {
                return { data: d, sentQuestion: built.sentQuestion };
            });
        },

        /**
         * 流式发送：返回 { built, stream }
         * stream = { abort(), promise }，handlers 由调用方提供。
         */
        sendStream: function (question, handlers) {
            var built = this.buildBody(question);
            var stream = http.postStream('/workbench/api/chat/stream', built.body, handlers || {});
            return { built: built, stream: stream };
        },

        /** Ollama 本地服务状态探测（AI 部署 / 工作流用） */
        ollamaStatus: function () {
            return http.get('/agent/api/ollama/status');
        }
    };
})(window.OC);
