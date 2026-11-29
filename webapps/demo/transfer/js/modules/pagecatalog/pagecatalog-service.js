/* 页面分析 API 目录服务：读取页面分析模块产出的连接器→页面→API 目录 */
(function (global) {
    'use strict';
    var TR = global.TR;
    var BASE = window.apiUrl ? window.apiUrl('/pageanalysis/api') : '/omni/pageanalysis/api';

    function get(path) {
        return fetch(BASE + path, { cache: 'no-store' }).then(function (r) { return r.json(); });
    }

    TR.services.pageCatalog = {
        base: BASE,
        connectors: function () {
            return TR.store.get('connectors') || [];
        },
        pages: function (connectorId) {
            return get('/catalog/pages?connectorId=' + encodeURIComponent(connectorId || ''));
        },
        catalog: function (connectorId) {
            return get('/catalog?connectorId=' + encodeURIComponent(connectorId || ''));
        },
        page: function (connectorId, pageId) {
            return get('/catalog/page?connectorId=' + encodeURIComponent(connectorId || '')
                + '&pageId=' + encodeURIComponent(pageId || ''));
        },
        tree: function (connectorId) {
            return get('/catalog/tree?connectorId=' + encodeURIComponent(connectorId || ''));
        }
    };
})(window);
