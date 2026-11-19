/* ============================================================
 * OmniCode · modules/usage/usage-controller.js
 * 用量功能域视图逻辑：Token 弹窗（只展示信息）、顶栏用量按钮、重置。
 * 首次加载默认弹出一次（sessionStorage 记忆，仅本会话）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function UsageController() {}

    UsageController.prototype.init = function () {
        var self = this;

        U.$('ocTokenBtn').addEventListener('click', function () { self.open(); });
        U.qsa('[data-close="ocTokenOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { self.close(); });
        });
        U.$('ocTokenOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocTokenOverlay')) self.close();
        });
        U.$('ocTokenReset').addEventListener('click', function () {
            S.usage.reset().then(function () { U.toast('用量统计已重置'); });
        });
        bus.on(E.TOKEN_OPEN, function () { self.open(); });
        bus.on(E.USAGE_CHANGED, function () { self.render(); });
        bus.on(E.BOOTSTRAP_OK, function () {
            self.render();
            // 默认弹窗显示一次（本会话内）
            try {
                if (!sessionStorage.getItem('oc.token.shown')) {
                    sessionStorage.setItem('oc.token.shown', '1');
                    setTimeout(function () { self.open(); }, 500);
                }
            } catch (e) { /* 忽略隐私模式下的存储异常 */ }
        });
    };

    UsageController.prototype.open = function () {
        this.render();
        U.$('ocTokenOverlay').hidden = false;
    };

    UsageController.prototype.close = function () {
        U.$('ocTokenOverlay').hidden = true;
    };

    UsageController.prototype.render = function () {
        var u = store.get('usage') || {};
        var req = u.totalRequests || 0;
        var prompt = u.totalPromptChars || 0;
        var reply = u.totalReplyChars || 0;
        var ms = u.totalDurationMs || 0;
        var tok = Math.round((prompt + reply) / 2.5);

        if (U.$('ocTokenHeroValue')) U.$('ocTokenHeroValue').textContent = tok > 1000 ? (tok / 1000).toFixed(1) + 'k' : tok;
        if (U.$('ocTokenReq')) U.$('ocTokenReq').textContent = req;
        if (U.$('ocTokenPrompt')) U.$('ocTokenPrompt').textContent = prompt;
        if (U.$('ocTokenReply')) U.$('ocTokenReply').textContent = reply;
        if (U.$('ocTokenMs')) U.$('ocTokenMs').textContent = ms;

        // 按模型
        var byModel = u.byModel || {};
        var mKeys = Object.keys(byModel);
        if (U.$('ocTokenModels')) {
            U.$('ocTokenModels').innerHTML = mKeys.length
                ? mKeys.map(function (k) {
                    return '<div class="oc-token-model"><span>' + U.escapeHtml(k) + '</span><b>' + byModel[k] + ' 次</b></div>';
                }).join('')
                : '<div class="oc-empty">暂无数据</div>';
        }

        // 最近请求
        var recent = u.recent || [];
        if (U.$('ocTokenRecent')) {
            U.$('ocTokenRecent').innerHTML = recent.length
                ? recent.slice(0, 8).map(function (r) {
                    return '<div class="oc-token-recent-row">' +
                        '<span class="oc-token-recent-model">' + U.escapeHtml(r.model || '-') + '</span>' +
                        '<span class="oc-token-recent-chars">+' + (r.promptChars || 0) + ' / -' + (r.replyChars || 0) + '</span>' +
                        '<span class="oc-token-recent-ms">' + (r.durationMs || 0) + 'ms</span></div>';
                }).join('')
                : '<div class="oc-empty">暂无记录</div>';
        }
    };

    OC.controllers.usage = new UsageController();
})(window.OC);
