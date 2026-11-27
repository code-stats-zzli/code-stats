/* 编码控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;
    CY.controllers.encode = {
        init: function () {
            U.$('cyEncRun').onclick = function () {
                var btn = U.$('cyEncRun'); btn.disabled = true; U.setStatus('转换中…');
                CY.services.encode.run({
                    codec: U.val('cyEncCodec'), operation: U.val('cyEncOp'), text: U.raw('cyEncText')
                }).then(function (resp) {
                    btn.disabled = false; U.setStatus('就绪');
                    U.set('cyEncResult', resp && resp.success ? resp.result : ('失败: ' + ((resp && resp.error) || '未知')));
                }).catch(function (e) {
                    btn.disabled = false; U.setStatus('就绪'); U.set('cyEncResult', '异常: ' + e.message);
                });
            };
        }
    };
})(window);
