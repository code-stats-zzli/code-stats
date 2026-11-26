/* 解析功能：数据访问层 */
(function (global) {
    'use strict';
    var OS = global.OS;

    OS.services.parse = {
        parseFile: function (file, source) {
            return OS.http.upload('/parse', file, { source: source || '' });
        }
    };
})(window);
