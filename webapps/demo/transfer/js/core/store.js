/* 单一状态源 */
(function (global) {
    'use strict';
    var TR = global.TR;

    var state = {
        view: 'files',
        config: null,
        configPath: '',
        dirs: [],
        jobs: [],
        status: null,
        toastTimer: null,
        busy: false
    };

    TR.store = {
        get: function (k) { return state[k]; },
        set: function (k, v) { state[k] = v; },
        state: state
    };
})(window);
