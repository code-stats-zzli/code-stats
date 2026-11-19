/* ============================================================
 * OmniCode · core/http.js
 * 统一 HTTP 封装：解析 apiUrl 前缀，GET/POST JSON，统一错误。
 * 新增 postStream：基于 fetch ReadableStream 解析 SSE，支持中止。
 * ============================================================ */
(function (OC) {
    'use strict';

    function apiUrl(path) {
        return typeof window.apiUrl === 'function' ? window.apiUrl(path) : path;
    }

    function parse(r) {
        return r.json().catch(function () { return { success: false, error: '响应不是合法 JSON' }; });
    }

    /**
     * SSE 流式 POST。
     * @param {string} path 接口路径
     * @param {object} body 请求体
     * @param {object} handlers { onDelta(text, full), onDone(full, durationMs), onError(msg), onOpen() }
     * @returns {{abort: Function, promise: Promise}}
     */
    function postStream(path, body, handlers) {
        handlers = handlers || {};
        var controller = (typeof AbortController !== 'undefined') ? new AbortController() : null;
        var aborted = false;

        var promise = fetch(apiUrl(path), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body || {}),
            signal: controller ? controller.signal : undefined
        }).then(function (resp) {
            if (!resp.ok && !resp.body) {
                throw new Error('HTTP ' + resp.status);
            }
            if (!resp.body || !resp.body.getReader) {
                // 不支持流式读取时降级：整包解析
                return resp.json().then(function (d) {
                    if (handlers.onOpen) handlers.onOpen();
                    var text = d.response || d.text || '';
                    if (handlers.onDelta) handlers.onDelta(text, text);
                    if (handlers.onDone) handlers.onDone(text, d.durationMs);
                    return text;
                });
            }

            var reader = resp.body.getReader();
            var decoder = new TextDecoder('utf-8');
            var buffer = '';
            var full = '';
            var doneCalled = false;

            function processLine(line) {
                if (line.indexOf('data:') !== 0) return;
                var data = line.slice(5).trim();
                if (!data) return;
                var evt;
                try { evt = JSON.parse(data); } catch (e) { return; }
                if (evt.type === 'delta') {
                    full += (evt.text || '');
                    if (handlers.onDelta) handlers.onDelta(evt.text || '', full);
                } else if (evt.type === 'done') {
                    doneCalled = true;
                    var finalText = (typeof evt.text === 'string' && evt.text.length) ? evt.text : full;
                    if (handlers.onDone) handlers.onDone(finalText, evt.durationMs);
                } else if (evt.type === 'error') {
                    if (handlers.onError) handlers.onError(evt.message || '流式响应错误');
                }
                // 通用事件通道：供 agent 的 plan / step / step_delta 使用
                if (handlers.onEvent) handlers.onEvent(evt);
            }

            function pump() {
                return reader.read().then(function (result) {
                    if (result.done) {
                        if (!doneCalled && handlers.onDone) handlers.onDone(full, undefined);
                        return full;
                    }
                    buffer += decoder.decode(result.value, { stream: true });
                    var idx;
                    while ((idx = buffer.indexOf('\n')) >= 0) {
                        var line = buffer.slice(0, idx).replace(/\r$/, '');
                        buffer = buffer.slice(idx + 1);
                        processLine(line);
                    }
                    return pump();
                });
            }

            if (handlers.onOpen) handlers.onOpen();
            return pump();
        }).catch(function (e) {
            if (aborted) return '';
            var msg = e.message || '网络错误';
            if (handlers.onError) handlers.onError(msg);
            return '';
        });

        return {
            promise: promise,
            abort: function () { aborted = true; if (controller) controller.abort(); }
        };
    }

    var Http = {
        get: function (path) {
            return fetch(apiUrl(path)).then(parse).catch(function (e) {
                return { success: false, error: e.message || '网络错误' };
            });
        },
        post: function (path, body) {
            return fetch(apiUrl(path), {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(body || {})
            }).then(parse).catch(function (e) {
                return { success: false, error: e.message || '网络错误' };
            });
        },
        postStream: postStream,
        full: apiUrl
    };

    OC.http = Http;
})(window.OC);
