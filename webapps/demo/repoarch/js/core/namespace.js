/* ============================================================
 * RepoArch · js/core/namespace.js
 * 单一命名空间 + 极简事件总线，模块只通过 RA.services / RA.controllers 协作。
 * ============================================================ */
(function (global) {
    'use strict';
    var RA = global.RA = global.RA || {};
    RA.services = RA.services || {};
    RA.controllers = RA.controllers || {};
    RA.store = RA.store || {};
    RA.util = RA.util || {};

    var handlers = {};
    RA.bus = {
        on: function (evt, fn) {
            (handlers[evt] = handlers[evt] || []).push(fn);
        },
        emit: function (evt, payload) {
            (handlers[evt] || []).forEach(function (fn) { fn(payload); });
        }
    };

    RA.Events = {
        SCAN_DONE: 'scan:done',
        GRAPH_SELECT: 'graph:select',
        FORMAT_CHANGED: 'format:changed'
    };
})(window);
