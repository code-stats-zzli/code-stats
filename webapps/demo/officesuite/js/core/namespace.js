/* OfficeSuite 命名空间：OS.services.* / OS.controllers.* */
(function (global) {
    'use strict';
    var OS = global.OS = global.OS || {};
    OS.services = OS.services || {};
    OS.controllers = OS.controllers || {};

    OS.bus = {
        _handlers: {},
        on: function (evt, fn) {
            (this._handlers[evt] = this._handlers[evt] || []).push(fn);
        },
        emit: function (evt, payload) {
            (this._handlers[evt] || []).forEach(function (fn) {
                try { fn(payload); } catch (e) { console.error('[OS bus]', evt, e); }
            });
        }
    };

    OS.Events = {
        CAPABILITIES: 'capabilities',
        TOAST: 'toast'
    };
})(window);
