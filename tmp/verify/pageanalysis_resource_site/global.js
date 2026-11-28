window.CONTEXT_PATH = '';
window.apiUrl = function (path) {
    return path && path.charAt(0) === '/' ? path : '/' + path;
};
