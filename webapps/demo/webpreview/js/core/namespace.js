/* 网页预览命名空间：WP.services.* / WP.controllers.* */
(function (global) {
    'use strict';
    var WP = global.WP = global.WP || {};
    WP.services = WP.services || {};
    WP.controllers = WP.controllers || {};

    WP.bus = {
        _handlers: {},
        on: function (evt, fn) { (this._handlers[evt] = this._handlers[evt] || []).push(fn); },
        emit: function (evt, payload) {
            (this._handlers[evt] || []).forEach(function (fn) {
                try { fn(payload); } catch (e) { console.error('[WP bus]', evt, e); }
            });
        }
    };
    WP.Events = { TOAST: 'toast', PROFILES_LOADED: 'profiles-loaded' };
})(window);
