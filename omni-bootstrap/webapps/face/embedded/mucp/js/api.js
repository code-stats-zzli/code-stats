/* MUCP 功能页 · 统一请求封装：所有接口走当前应用 context path */
(function (window) {
    'use strict';

    function parse(resp) {
        return resp.text().then(function (text) {
            try {
                return JSON.parse(text);
            } catch (e) {
                return { success: false, error: { message: text || '服务端返回空响应' } };
            }
        });
    }

    function request(path, options) {
        var init = Object.assign({}, options || {});
        if (!init.headers) init.headers = {};
        if (init.body && typeof init.body !== 'string') {
            init.headers['Content-Type'] = 'application/json';
            init.body = JSON.stringify(init.body);
        }
        if (!init.method) init.method = 'GET';
        return window.Auth.apiFetch(path, init).then(parse).catch(function (e) {
            return { success: false, error: { message: e && e.message ? e.message : '网络请求失败' } };
        });
    }

    function errorText(err) {
        if (!err) return '未知错误';
        if (typeof err === 'string') return err;
        if (err.type || err.code) return (err.type || err.code) + ' · ' + (err.message || '');
        return err.message || JSON.stringify(err);
    }

    window.MucpApi = {
        get: function (path) { return request(path, { method: 'GET' }); },
        post: function (path, body, options) {
            return request(path, Object.assign({ method: 'POST', body: body || {} }, options || {}));
        },
        errorText: errorText
    };

    // 统一底层探测 zprobe 的可视化：结论 + 完整流程（设备探针 + 交互式探测步骤链）。
    // fingerprint / scenario 共用，保持 MUCP 功能页两处探测展示一致。
    function esc(v) {
        return String(v == null ? '' : v)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }
    window.MucpZprobeView = function (z) {
        if (!z) return '';
        var ok = z.success === true;
        var layerName = { L0: '守卫', L1: '照形', L2: '照性', L3: '补照', L4: '尽力照', L5: '归明' };
        var html = '<div class="mp-zp">';
        html += '<div class="mp-zp-head"><b>统一底层探测 · zprobe（照形→照性→补照→尽力照→归明）</b>' +
            '<span class="mp-zp-state ' + (ok ? 'ok' : 'err') + '">' + (ok ? '完成' : '失败') + '</span></div>';
        if (ok) {
            html += '<div class="mp-zp-sum">' +
                '<span>服务 <b>' + esc(z.serviceType || '-') + '</b></span>' +
                '<span>认证 <b>' + esc(z.authMode || '-') + '</b></span>' +
                '<span>授权策略 <b>' + esc(z.authStrategy || '-') + '</b></span>' +
                '<span>置信度 <b>' + esc(z.overallConfidence == null ? '-' : Math.round(z.overallConfidence * 100) + '%') + '</b></span>' +
                (z.bestEffort ? '<span>尽力探测</span>' : '') + '</div>';
        } else if (z.error) {
            html += '<div class="mp-zp-conclusion">' + esc(z.error) + '</div>';
        }
        if (z.conclusion) {
            html += '<div class="mp-zp-conclusion"><b>结论</b>' + esc(z.conclusion) + '</div>';
        }
        var flow = z.flow || z.trace || [];
        if (flow.length) {
            var misses = flow.filter(function (s) { return /^未命中/.test(s.summary || ''); });
            var key = flow.filter(function (s) { return !/^未命中/.test(s.summary || ''); });
            html += '<div class="mp-zp-steps">';
            key.forEach(function (s, i) {
                var layer = s.layer || 'L?';
                var phase = s.phase === 'interactive' ? '交互' : (layerName[layer] || layer);
                html += '<div class="mp-zp-step ' + esc(s.status || 'info') + '">' +
                    '<span class="mp-zp-idx">' + (i + 1) + '</span>' +
                    '<span class="mp-zp-layer">' + esc(phase) + '</span>' +
                    '<span class="mp-zp-src">' + esc(s.source || '') + '</span>' +
                    '<span class="mp-zp-summary">' + esc(s.summary || '') + '</span>' +
                    (s.raw ? '<span class="mp-zp-raw">' + esc(s.raw) + '</span>' : '') +
                    '</div>';
            });
            if (misses.length) {
                html += '<div class="mp-zp-foot">另探测 ' + misses.length + ' 个协议探针未命中：' +
                    esc(misses.map(function (s) { return (s.source || '').replace(/^probe:/, ''); }).join('、')) + '</div>';
            }
            html += '</div>';
        }
        if (z.elapsedMs != null) html += '<div class="mp-zp-foot">耗时 ' + z.elapsedMs + ' ms</div>';
        html += '</div>';
        return html;
    };
})(window);
