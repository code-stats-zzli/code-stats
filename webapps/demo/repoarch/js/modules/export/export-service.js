/* RepoArch · modules/export/export-service.js */
(function (RA) {
    'use strict';
    RA.services.export = {
        run: function (graph, format) {
            return RA.http.postJson('/repoarch/api/export', { graph: graph, format: format });
        }
    };
})(window.RA);
