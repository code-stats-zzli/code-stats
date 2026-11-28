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

    window.PA_API = {
        BASE: BASE,
        CONNECTORS_BASE: CONNECTORS_BASE,
        get: get,
        post: post,
        loadConnectors: loadConnectors,
        exportUrl: exportUrl
    };
})();
