/* 磁盘管理命名空间：DM.services.* / DM.controllers.* */
(function (global) {
    'use strict';
    var DM = global.DM = global.DM || {};
    DM.services = DM.services || {};
    DM.controllers = DM.controllers || {};

    DM.bus = {
        _handlers: {},
        on: function (evt, fn) {
            (this._handlers[evt] = this._handlers[evt] || []).push(fn);
        },
        emit: function (evt, payload) {
            (this._handlers[evt] || []).forEach(function (fn) {
                try { fn(payload); } catch (e) { console.error('[DM bus]', evt, e); }
            });
        }
    };

    DM.Events = {
        TOAST: 'toast',
        SELECTION_CHANGED: 'selection-changed',
        DISKS_LOADED: 'disks-loaded',
        TRASH_CHANGED: 'trash-changed'
    };
})(window);
