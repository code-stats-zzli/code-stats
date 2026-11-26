/* 预览服务：封装目录树与 SuiteDoc→HTML 预览请求 */
(function (global) {
    'use strict';
    var OS = global.OS;

    OS.services = OS.services || {};
    OS.services.preview = {
        /** 加载支持预览的格式清单 */
        capabilities: function () {
            return fetch(window.apiUrl('/officesuite/api/preview-capabilities'), { cache: 'no-store' })
                .then(function (r) { return r.json(); });
        },

        /** 读取目录树节点（复用文件管理 API） */
        tree: function (rootType, path) {
            var q = '?rootType=' + encodeURIComponent(rootType) +
                    '&path=' + encodeURIComponent(path || '');
            return fetch(window.apiUrl('/files/api/tree') + q, { cache: 'no-store' })
                .then(function (r) { return r.json(); });
        },

        /** 按 rootType + path 生成预览（后端统一用 SuiteDoc → HTML） */
        render: function (rootType, path) {
            var q = '?rootType=' + encodeURIComponent(rootType) +
                    '&path=' + encodeURIComponent(path);
            return fetch(window.apiUrl('/officesuite/api/preview') + q, { cache: 'no-store' })
                .then(function (r) { return r.json(); });
        }
    };
})(window);
