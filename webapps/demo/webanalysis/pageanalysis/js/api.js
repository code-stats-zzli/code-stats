(function () {
    'use strict';

    // 页面分析后端接口前缀（禁止从 location.pathname 截出 demo）
    var BASE = window.apiUrl ? window.apiUrl('/pageanalysis/api') : '/omni/pageanalysis/api';
    var CONNECTORS_BASE = window.apiUrl ? window.apiUrl('/webanalysis/api') : '/omni/webanalysis/api';

    function parse(r) {
        return r.json();
    }

    function get(path) {
        return fetch(BASE + path, { credentials: 'same-origin' }).then(parse);
    }

    function post(path, body) {
        return fetch(BASE + path, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify(body || {})
        }).then(parse);
    }

    function loadConnectors() {
        return fetch(CONNECTORS_BASE + '/connectors', { credentials: 'same-origin' }).then(parse);
    }

    function exportUrl(taskId, format) {
        return BASE + '/export?taskId=' + encodeURIComponent(taskId) + '&format=' + encodeURIComponent(format);
    }

    // ---------- 页面 API 目录 ----------
    function catalogPages(connectorId) {
        return get('/catalog/pages?connectorId=' + encodeURIComponent(connectorId || ''));
    }

    function catalogTree(connectorId) {
        return get('/catalog/tree?connectorId=' + encodeURIComponent(connectorId || ''));
    }

    function catalogPage(connectorId, pageId) {
        return get('/catalog/page?connectorId=' + encodeURIComponent(connectorId || '')
            + '&pageId=' + encodeURIComponent(pageId || ''));
    }

    function catalogs() {
        return get('/catalog/catalogs');
    }

    window.PA_API = {
        BASE: BASE,
        CONNECTORS_BASE: CONNECTORS_BASE,
        get: get,
        post: post,
        loadConnectors: loadConnectors,
        exportUrl: exportUrl,
        catalogPages: catalogPages,
        catalogTree: catalogTree,
        catalogPage: catalogPage,
        catalogs: catalogs
    };
})();
