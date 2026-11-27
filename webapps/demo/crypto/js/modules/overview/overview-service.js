/* 概览：算法清单 */
(function (global) {
    'use strict';
    var CY = global.CY;
    CY.services.overview = {
        load: function () { return CY.http.getJson('/algorithms'); }
    };
})(window);
