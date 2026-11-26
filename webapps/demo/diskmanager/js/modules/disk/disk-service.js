/* 磁盘服务：封装磁盘列表请求 */
(function (global) {
    'use strict';
    var DM = global.DM;
    DM.services.disk = {
        volumes: function () { return DM.http.getJson('/volumes'); }
    };
})(window);
