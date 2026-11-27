/* 加解密工具命名空间 */
(function (global) {
    'use strict';
    var CY = global.CY = global.CY || {};
    CY.services = CY.services || {};
    CY.controllers = CY.controllers || {};

    CY.bus = {
        _h: {},
        on: function (evt, fn) { (this._h[evt] = this._h[evt] || []).push(fn); },
        emit: function (evt, payload) {
            (this._h[evt] || []).forEach(function (fn) {
                try { fn(payload); } catch (e) { console.error('[CY bus]', evt, e); }
            });
        }
    };

    CY.Events = {
        TOAST: 'toast',
        STATUS: 'status',
        DEFAULTS: 'defaults',
        KEYS_LOADED: 'keys-loaded'
    };
})(window);
