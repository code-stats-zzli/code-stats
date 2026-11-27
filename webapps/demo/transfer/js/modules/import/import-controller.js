/* 请求识别控制器：粘贴 → 识别 → 选择请求 → 一键填充到对应表单 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    var SPECS = [
        { prefix: 'impDl', target: 'download', label: '下载配置' },
        { prefix: 'impUp', target: 'upload', label: '上传配置' },
        { prefix: 'impCn', target: 'connector', label: '连接器' }
    ];

    function stateKey(prefix) { return 'importResult.' + prefix; }

    function isPlainObject(v) {
        return !!v && Object.prototype.toString.call(v) === '[object Object]';
    }

    function clone(v) {
        if (v === undefined || v === null) return v;
        try { return JSON.parse(JSON.stringify(v)); } catch (e) { return v; }
    }

    function mergeDeep(dst, src) {
        Object.keys(src || {}).forEach(function (k) {
            var v = src[k];
            if (isPlainObject(v) && isPlainObject(dst[k])) mergeDeep(dst[k], v);
            else dst[k] = clone(v);
        });
        return dst;
    }

    function showSummary(s, resp, index) {
        var req = (resp.requests || [])[index] || {};
        var patch = ((resp.patches || [])[index] || {})[s.target] || {};
        var sum = U.$(s.prefix + 'Summary');
        var notes = U.$(s.prefix + 'Notes');
        if (sum) {
            var items = [
                '<span>方法 <b>' + U.esc(req.method || '-') + '</b></span>',
                '<span>地址 <b>' + U.esc(req.url || '-') + '</b></span>',
                '<span>查询参数 <b>' + (req.queryCount || 0) + '</b></span>',
                '<span>请求体参数 <b>' + (req.bodyCount || 0) + '</b></span>',
                '<span>请求头 <b>' + (req.headerCount || 0) + '</b></span>',
                '<span>token <b>' + U.esc(req.token || '未识别') + '</b></span>',
                '<span>填充字段 <b>' + Object.keys(patch).length + '</b></span>'
            ];
            sum.innerHTML = items.join('');
        }
        if (notes) {
            var list = req.notes || [];
            notes.innerHTML = list.map(function (n) { return '<li>' + U.esc(n) + '</li>'; }).join('');
        }
    }

    function render(s, resp) {
        var info = U.$(s.prefix + 'Info');
        var result = U.$(s.prefix + 'Result');
        var fillBtn = U.$(s.prefix + 'Fill');
        if (!resp || !resp.success) {
            if (info) info.textContent = resp && resp.error ? resp.error : '未识别到有效请求';
            if (result) result.innerHTML = '';
            if (fillBtn) fillBtn.disabled = true;
            return;
        }
        TR.store.set(stateKey(s.prefix), resp);
        if (info) info.textContent = '识别格式：' + (resp.format || '未知') + ' · ' + (resp.count || 0) + ' 个请求';
        if (fillBtn) fillBtn.disabled = false;
        if (!result) return;

        var count = resp.requests ? resp.requests.length : 0;
        var html = '<div class="tr-import-pick">选择请求：';
        if (count > 1) {
            html += '<select class="tr-input" id="' + s.prefix + 'Pick">' + resp.requests.map(function (r, i) {
                return '<option value="' + i + '">' + (i + 1) + '. ' + U.esc(r.method || '') + ' ' + U.esc(r.url || r.name || '') + '</option>';
            }).join('') + '</select>';
        } else {
            html += '<span>' + U.esc((resp.requests[0] || {}).url || '') + '</span>';
        }
        html += '</div><div class="tr-import-summary" id="' + s.prefix + 'Summary"></div><ul class="tr-import-notes" id="' + s.prefix + 'Notes"></ul>';
        result.innerHTML = html;

        var pick = U.$(s.prefix + 'Pick');
        if (pick) pick.addEventListener('change', function () { showSummary(s, resp, parseInt(pick.value, 10) || 0); });
        showSummary(s, resp, 0);
    }

    function bind(s) {
        var parseBtn = U.$(s.prefix + 'Parse');
        var fillBtn = U.$(s.prefix + 'Fill');
        if (!parseBtn || !fillBtn) return;

        parseBtn.addEventListener('click', function () {
            var text = U.raw(s.prefix + 'Text');
            if (!text.trim()) { U.toast('请先粘贴请求内容'); return; }
            parseBtn.disabled = true;
            parseBtn.textContent = '识别中…';
            TR.services.importReq.parse(text).then(function (resp) {
                parseBtn.disabled = false;
                parseBtn.textContent = '识别请求';
                render(s, resp);
                U.toast(resp && resp.success
                    ? ('识别成功：' + resp.format + '，共 ' + resp.count + ' 个请求')
                    : ('识别失败：' + ((resp && resp.error) || '未知错误')), !(resp && resp.success));
            }).catch(function (e) {
                parseBtn.disabled = false;
                parseBtn.textContent = '识别请求';
                render(s, { success: false, error: e.message || '请求异常' });
                U.toast('识别异常：' + (e.message || '请求异常'), true);
            });
        });

        fillBtn.addEventListener('click', function () {
            var resp = TR.store.get(stateKey(s.prefix));
            if (!resp || !resp.success) { U.toast('请先识别请求'); return; }
            var index = 0;
            var pick = U.$(s.prefix + 'Pick');
            if (pick) index = parseInt(pick.value, 10) || 0;
            var patch = ((resp.patches || [])[index] || {})[s.target];
            if (!patch || !Object.keys(patch).length) { U.toast('该请求没有可填充的字段'); return; }

            if (s.target === 'connector') {
                TR.controllers.connectors.apply(patch);
            } else {
                var cfg = TR.controllers.config.collect();
                mergeDeep(cfg, patch);
                TR.controllers.config.fill(cfg);
                TR.store.set('config', cfg);
            }
            U.toast('已填充 ' + Object.keys(patch).length + ' 组字段到' + s.label + '，请检查后保存');
        });
    }

    TR.controllers.importReq = {
        init: function () {
            SPECS.forEach(bind);
        }
    };
})(window);
