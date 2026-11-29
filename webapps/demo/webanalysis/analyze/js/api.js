(function () {
    'use strict';
    var BASE = window.apiUrl ? window.apiUrl('/webanalysis/api') : '/omni/webanalysis/api';

    function get(path) {
        return fetch(BASE + path, { credentials: 'same-origin' }).then(function (r) {
            return r.json();
        });
    }

    function post(path, body) {
        return fetch(BASE + path, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
            body: JSON.stringify(body || {})
        }).then(function (r) {
            return r.json();
        });
    }

    function exportUrl(taskId, format) {
        return BASE + '/export?taskId=' + encodeURIComponent(taskId) + '&format=' + encodeURIComponent(format);
    }

    window.WA_API = {
        BASE: BASE, get: get, post: post, exportUrl: exportUrl
    };
})();
