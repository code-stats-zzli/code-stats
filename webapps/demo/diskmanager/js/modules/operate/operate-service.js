/* 文件操作服务：下载 / 删除进隔离区 / 恢复 / 隔离区列表 */
(function (global) {
    'use strict';
    var DM = global.DM;
    DM.services.operate = {
        download: function (paths, fileName) {
            return DM.http.postDownload('/download', { paths: paths }, fileName);
        },
        remove: function (paths) { return DM.http.postJson('/delete', { paths: paths }); },
        restore: function (batchId) { return DM.http.postJson('/restore', { batchId: batchId || '' }); },
        purge: function (batchId) { return DM.http.postJson('/purge', { batchId: batchId || '' }); },
        trashList: function () { return DM.http.getJson('/trash'); }
    };
})(window);
