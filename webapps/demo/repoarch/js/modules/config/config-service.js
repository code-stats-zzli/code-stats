/* RepoArch · modules/config/config-service.js */
(function (RA) {
    'use strict';
    RA.services.config = {
        load: function () { return RA.http.getJson('/repoarch/api/config'); }
    };
})(window.RA);
