/* 转换功能：数据访问层 */
(function (global) {
    'use strict';
    var OS = global.OS;

    OS.services.convert = {
        convertFile: function (file, source, target, title) {
            return OS.http.upload('/convert', file, {
                source: source || '', target: target, title: title || ''
            });
        },
        downloadUrl: function (resp) {
            return resp && resp.downloadUrl ? window.apiUrl(resp.downloadUrl) : null;
        }
    };
})(window);
