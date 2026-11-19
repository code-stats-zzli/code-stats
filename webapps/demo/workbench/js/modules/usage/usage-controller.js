/* ============================================================
 * OmniCode · modules/usage/usage-controller.js
 * 用量功能域视图逻辑：Token 用量整合在对话输入框内（ocTokenMeter）。
 *  - 常驻显示估算 token 数
 *  - 鼠标悬浮弹出概况浮层（请求数 / 字符 / 耗时 / 按模型）
 *  - 点击打开完整详情弹窗
 * 不再首次自动弹窗。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function UsageController() {}

    UsageController.prototype.init = function () {
        var self = this;

        // 输入框内 Token 指示器：悬浮概况 + 点击详情
        var meter = U.$('ocTokenMeter');
        if (meter) {
            meter.addEventListener('mouseenter', function () { self.showPopover(); });
            meter.addEventListener('mouseleave', function () { self.hidePopover(); });
            meter.addEventListener('focus', function () { self.showPopover(); });
            meter.addEventListener('blur', function () { self.hidePopover(); });
            meter.addEventListener('click', function () { self.open(); });
        }

        // 详情弹窗关闭
        U.qsa('[data-close="ocTokenOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { self.close(); });
        });
        var ov = U.$('ocTokenOverlay');
        if (ov) ov.addEventListener('click', function (e) { if (e.target === ov) self.close(); });
        var reset = U.$('ocTokenReset');
        if (reset) reset.addEventListener('click', function () {
            S.usage.reset().then(function () { U.toast('用量统计已重置'); });
        });

        bus.on(E.TOKEN_OPEN, function () { self.open(); });
        bus.on(E.USAGE_CHANGED, function () { self.render(); });
        bus.on(E.BOOTSTRAP_OK, function () { self.render(); });
    };

    /** 当前统计概览（派生数据，供指示器和浮层共用） */
    UsageController.prototype._summary = function () {
        var u = store.get('usage') || {};
        var prompt = u.totalPromptChars || 0;
        var reply = u.totalReplyChars || 0;
        return {
            usage: u,
            req: u.totalRequests || 0,
            prompt: prompt,
            reply: reply,
            ms: u.totalDurationMs || 0,
            tok: Math.round((prompt + reply) / 2.5),
            byModel: u.byModel || {}
        };
    };

    UsageController.prototype._fmtTok = function (tok) {
        return tok > 1000 ? (tok / 1000).toFixed(1) + 'k' : String(tok);
    };

    /** 渲染常驻指示器 + 浮层（若打开）+ 详情弹窗数值 */
    UsageController.prototype.render = function () {
        var s = this._summary();
        var val = U.$('ocTokenMeterVal');
        if (val) val.textContent = this._fmtTok(s.tok);

        var pop = U.$('ocTokenPopover');
        if (pop && !pop.hidden) this._renderPopover(s, pop);
        this._renderModal(s);
    };

    /** 悬浮概况浮层（body 层定位，避免被输入框 overflow 裁剪） */
    UsageController.prototype.showPopover = function () {
        var pop = U.$('ocTokenPopover');
        var meter = U.$('ocTokenMeter');
        if (!pop) return;
        this._renderPopover(this._summary(), pop);
        pop.hidden = false;
        if (meter) {
            var r = meter.getBoundingClientRect();
            var pw = pop.offsetWidth || 290;
            var ph = pop.offsetHeight || 230;
            var left = Math.min(Math.max(12, r.right - pw), window.innerWidth - pw - 12);
            var top = r.top - ph - 12;
            if (top < 12) top = r.bottom + 12; // 上方空间不足则落到下方
            pop.style.left = left + 'px';
            pop.style.top = top + 'px';
        }
    };

    UsageController.prototype.hidePopover = function () {
        var pop = U.$('ocTokenPopover');
        if (pop) pop.hidden = true;
    };

    UsageController.prototype._renderPopover = function (s, pop) {
        var mKeys = Object.keys(s.byModel);
        var modelHtml = mKeys.length
            ? mKeys.slice(0, 4).map(function (k) {
                return '<div class="oc-pop-row"><span>' + U.escapeHtml(k) + '</span><b>' + s.byModel[k] + ' 次</b></div>';
            }).join('')
            : '<div class="oc-pop-row oc-pop-muted"><span>暂无模型记录</span></div>';
        pop.innerHTML =
            '<div class="oc-pop-head"><span>用量概况</span><small>本地推理 · 无费用</small></div>' +
            '<div class="oc-pop-hero"><b>' + this._fmtTok(s.tok) + '</b><span>估算 Tokens</span></div>' +
            '<div class="oc-pop-grid">' +
                '<div><b>' + s.req + '</b><span>请求</span></div>' +
                '<div><b>' + s.prompt + '</b><span>提示字符</span></div>' +
                '<div><b>' + s.reply + '</b><span>回复字符</span></div>' +
                '<div><b>' + s.ms + '</b><span>耗时(ms)</span></div>' +
            '</div>' +
            '<div class="oc-pop-sub">按模型</div>' + modelHtml +
            '<div class="oc-pop-foot">点击查看完整统计 ›</div>';
    };

    /** 详情弹窗数值 */
    UsageController.prototype._renderModal = function (s) {
        if (U.$('ocTokenHeroValue')) U.$('ocTokenHeroValue').textContent = this._fmtTok(s.tok);
        if (U.$('ocTokenReq')) U.$('ocTokenReq').textContent = s.req;
        if (U.$('ocTokenPrompt')) U.$('ocTokenPrompt').textContent = s.prompt;
        if (U.$('ocTokenReply')) U.$('ocTokenReply').textContent = s.reply;
        if (U.$('ocTokenMs')) U.$('ocTokenMs').textContent = s.ms;

        var mKeys = Object.keys(s.byModel);
        if (U.$('ocTokenModels')) {
            U.$('ocTokenModels').innerHTML = mKeys.length
                ? mKeys.map(function (k) {
                    return '<div class="oc-token-model"><span>' + U.escapeHtml(k) + '</span><b>' + s.byModel[k] + ' 次</b></div>';
                }).join('')
                : '<div class="oc-empty">暂无数据</div>';
        }
        var recent = s.usage.recent || [];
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

    UsageController.prototype.open = function () {
        this.hidePopover();
        this._renderModal(this._summary());
        var ov = U.$('ocTokenOverlay');
        if (ov) ov.hidden = false;
    };

    UsageController.prototype.close = function () {
        var ov = U.$('ocTokenOverlay');
        if (ov) ov.hidden = true;
    };

    OC.controllers.usage = new UsageController();
})(window.OC);
