/* 单一状态源 */
(function (global) {
    'use strict';
    var WP = global.WP;
    var state = {
        profiles: [],
        currentId: '',
        currentUrl: '',
        toastTimer: null
    };
    WP.store = {
        get: function (key) { return state[key]; },
        set: function (key, v) { state[key] = v; },
        current: function () {
            for (var i = 0; i < state.profiles.length; i++) {
                if (state.profiles[i].id === state.currentId) return state.profiles[i];
            }
            return null;
        },
        state: state
    };
})(window);
