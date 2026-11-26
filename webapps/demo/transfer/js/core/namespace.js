/* 下载管理命名空间 */
(function (global) {
    'use strict';
    var TR = global.TR = global.TR || {};
    TR.services = TR.services || {};
    TR.controllers = TR.controllers || {};

    TR.bus = {
        _h: {},
        on: function (evt, fn) { (this._h[evt] = this._h[evt] || []).push(fn); },
        emit: function (evt, payload) {
            (this._h[evt] || []).forEach(function (fn) {
                try { fn(payload); } catch (e) { console.error('[TR bus]', evt, e); }
            });
        }
    };

    TR.Events = {
        TOAST: 'toast',
        CONFIG_LOADED: 'config-loaded',
        FILES_LOADED: 'files-loaded',
        JOBS_LOADED: 'jobs-loaded'
    };
})(window);
