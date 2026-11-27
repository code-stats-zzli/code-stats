/* 浏览服务：网关 URL 构造 */
(function (global) {
    'use strict';
    var WP = global.WP;
    WP.services.viewer = {
        gwUrl: function (target, profileId) { return WP.http.gwUrl(target, profileId); },
        preview: function (url, id) { return WP.services.profile.preview(url, id); }
    };
})(window);
