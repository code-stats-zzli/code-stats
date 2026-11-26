/* 配置服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.config = {
        load: function () { return TR.http.getJson('/config'); },
        save: function (cfg) { return TR.http.postJson('/config/save', cfg); }
    };
})(window);
