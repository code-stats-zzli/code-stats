/* RepoArch · modules/scan/scan-service.js */
(function (RA) {
    'use strict';
    RA.services.scan = {
        analyze: function (options) { return RA.http.postJson('/repoarch/api/analyze', options); }
    };
})(window.RA);
