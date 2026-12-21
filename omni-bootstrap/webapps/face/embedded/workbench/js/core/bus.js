/* ============================================================
 * OmniCode · core/bus.js
 * 轻量事件总线：on / off / once / emit。控制器之间仅通过事件通信。
 * ============================================================ */
(function (OC) {
    'use strict';

    function EventBus() {
        this._handlers = Object.create(null);
    }

    EventBus.prototype.on = function (event, handler) {
        if (!this._handlers[event]) this._handlers[event] = [];
        this._handlers[event].push(handler);
        var self = this;
        return function off() { self.off(event, handler); };
    };

    EventBus.prototype.once = function (event, handler) {
        var self = this;
        var wrap = function (payload) {
            self.off(event, wrap);
            handler(payload);
        };
        return this.on(event, wrap);
    };

    EventBus.prototype.off = function (event, handler) {
        var list = this._handlers[event];
        if (!list) return;
        if (!handler) { delete this._handlers[event]; return; }
        var idx = list.indexOf(handler);
        if (idx >= 0) list.splice(idx, 1);
    };

    EventBus.prototype.emit = function (event, payload) {
        var list = this._handlers[event];
        if (!list || !list.length) return;
        // 复制一份，允许回调中增删监听
        list.slice().forEach(function (h) {
            try { h(payload); }
            catch (e) { console.error('[OC.bus] handler error on "' + event + '":', e); }
        });
    };

    OC.bus = new EventBus();
})(window.OC);
