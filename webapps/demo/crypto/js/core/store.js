/* 全局状态 */
(function (global) {
    'use strict';
    var CY = global.CY;
    var state = {};

    CY.store = {
        get: function (key) { return state[key]; },
        set: function (key, value) { state[key] = value; CY.bus.emit('store:' + key, value); },
        init: function () {
            CY.http.getJson('/algorithms').then(function (resp) {
                if (!resp || !resp.success) return;
                CY.store.set('defaults', resp.defaults || {});
                CY.store.set('groups', resp.groups || []);
                CY.bus.emit(CY.Events.DEFAULTS, resp.defaults || {});
            }).catch(function (e) {
                CY.util.toast('加载算法示例失败: ' + e.message);
            });
        }
    };
})(window);
