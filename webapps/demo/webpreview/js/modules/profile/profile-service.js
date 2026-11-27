/* 配置服务 */
(function (global) {
    'use strict';
    var WP = global.WP;
    WP.services.profile = {
        list: function () { return WP.http.getJson('/profiles'); },
        save: function (p) { return WP.http.postJson('/profile/save', { profile: p }); },
        remove: function (id) { return WP.http.postJson('/profile/delete', { id: id }); },
        importJson: function (json) { return WP.http.postJson('/profiles/import', { json: json }); },
        preview: function (url, id) {
            return WP.http.getJson('/rewrite?url=' + encodeURIComponent(url) + '&p=' + encodeURIComponent(id || ''));
        }
    };
})(window);
