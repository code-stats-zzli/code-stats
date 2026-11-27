/* ============================================================
 * OmniCode · services/chat-service.js
 * 对话领域：发送问题（携带上下文与附件），返回结果。
 * 不碰 DOM，只负责数据请求与副作用（用量/会话由调用方编排）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, U = OC.util, E = OC.Events;

    OC.services.chat = {
        /** 组装请求体：会话 + 消息历史（窗口化+历史/当前标记+剥离meta+当前问题最后）+ 附件仅传路径 + 模型参数 */
        buildBody: function (question) {
            var q = String(question || '');
            var msgs = (store.get('messages') || []).slice();

            // 窗口化：只取最近 N 条，剥离 meta；历史 user 消息标记为【历史任务·已完成】，避免模型再执行
            var WINDOW = 12;
            var trimmed = msgs.slice(-(WINDOW - 1)).map(function (m) {
                var role = m.role, content = m.content == null ? '' : String(m.content);
                if (role === 'user' && content.trim() && content.indexOf('【当前任务】') !== 0
                        && content.indexOf('【历史任务·已完成') !== 0) {
                    // 历史提问加前缀 → 模型只作背景，不执行
                    content = '【历史任务·已完成，仅供参考】' + content;
                }
                return { role: role, content: content };
            }).filter(function (m) {
                return (m.role === 'user' || m.role === 'assistant') && m.content.trim();
            });

            // 强制当前问题作为最后一条 user（唯一执行对象，加【当前任务】标记）
            var attachments = (store.get('attachments') || []).map(function (a) {
                return { path: a.path, name: a.name };
            });
            var showQ = q;
            if (attachments.length) {
                var names = attachments.map(function (a) { return a.name || a.path; }).join('、');
                showQ = q + '\n\n(已附加文件：' + names + ')';
            }
            trimmed.push({ role: 'user', content: '【当前任务】' + String(showQ || '') });

            var sel = U.$('ocModelSelect');
            var opt = sel && sel.options[sel.selectedIndex];
            var model = opt ? opt.value : (store.get('selectedModel') || 'deepseek-r1:1.5b');
            var backend = (opt && opt.dataset.backend) || store.get('backend') || 'ollama';

            var body = {
                sessionId: store.get('currentSession') ? store.get('currentSession').id : U.uid(),
                question: q,
                attachments: attachments,
                messages: trimmed,
                backend: backend,
                model: model,
                temperature: store.get('temperature') || 0.7
            };
            if (backend === 'custom') {
                body.customUrl = U.$('ocCustomUrl') ? U.$('ocCustomUrl').value.trim() : '';
                body.customKey = U.$('ocCustomKey') ? U.$('ocCustomKey').value.trim() : '';
            }
            return { body: body, sentQuestion: showQ };
        },

        /** 兼容入口：与 buildBody 一致（不再前端读文件，内容由后端读取） */
        buildReady: function (question) {
            var that = this;
            return Promise.resolve(that.buildBody(question));
        },

        send: function (question) {
            var that = this;
            var built = that.buildBody(question);
            return that.httpPost('/workbench/api/chat', built.body).then(function (d) {
                return { data: d, sentQuestion: built.sentQuestion };
            });
        },

        /** 流式发送：body 附件仅路径，后端读取拼接；返回 { built, stream } */
        sendStream: function (question, handlers) {
            var that = this;
            var built = that.buildBody(question);
            var stream = that.httpStream('/workbench/api/chat/stream', built.body, handlers || {});
            return { built: built, stream: stream };
        },

        httpPost: function (url, body) { return OC.http.post(url, body); },
        httpStream: function (url, body, handlers) { return OC.http.postStream(url, body, handlers); },

        /** Ollama 本地服务状态探测（AI 部署 / 工作流用） */
        ollamaStatus: function () {
            return http.get('/agent/api/ollama/status');
        }
    };
})(window.OC);
