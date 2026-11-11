(function () {
    function getContextPath() {
        var path = window.location.pathname;
        var parts = path.split('/');
        if (parts.length > 1 && parts[1]) return '/' + parts[1];
        return '';
    }
    window.CONTEXT_PATH = getContextPath();
    window.apiUrl = function (path) {
        if (path.startsWith('/')) return window.CONTEXT_PATH + path;
        return window.CONTEXT_PATH + '/' + path;
    };
    console.log('[Face] global.js loaded, CONTEXT_PATH =', window.CONTEXT_PATH);
})();