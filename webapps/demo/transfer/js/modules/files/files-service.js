/* 文件清单服务 */
(function (global) {
    'use strict';
    var TR = global.TR;
    TR.services.files = {
        // 只列当前配置的工作目录，避免多配置时文件清单串到别的配置
        load: function () {
            var id = TR.store.get('activeConfigId') || '';
            return TR.http.getJson('/files?configId=' + encodeURIComponent(id));
        }
    };
})(window);
