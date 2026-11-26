/* 检索服务 */
(function (global) {
    'use strict';
    var DM = global.DM;
    DM.services.search = {
        query: function (params) {
            var qs = [];
            Object.keys(params).forEach(function (k) {
                if (params[k] !== undefined && params[k] !== null && params[k] !== '') {
                    qs.push(encodeURIComponent(k) + '=' + encodeURIComponent(params[k]));
                }
            });
            return DM.http.getJson('/search?' + qs.join('&'));
        }
    };
})(window);
