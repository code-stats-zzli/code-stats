/* 请求识别服务：curl / HAR / Postman / fetch / JSON / HTTP 报文 → 字段补丁 */
(function (global) {
    'use strict';
    var TR = global.TR;

    TR.services.importReq = {
        parse: function (text) {
            return TR.http.postJson('/parse', { text: text });
        }
    };
})(window);
