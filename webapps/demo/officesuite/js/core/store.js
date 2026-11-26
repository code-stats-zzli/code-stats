/* 单一状态源 */
(function (global) {
    'use strict';
    var OS = global.OS;

    var state = {
        capabilities: [],
        formats: [],
        parseable: [],
        exportable: [],
        blocks: [],
        tab: 'export',
        toastTimer: null
    };

    OS.store = {
        get: function (key) { return state[key]; },
        set: function (key, value) { state[key] = value; },
        state: state
    };
})(window);
