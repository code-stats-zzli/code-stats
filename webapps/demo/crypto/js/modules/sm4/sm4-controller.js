/* SM4 快捷控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;
    CY.controllers.sm4 = {
        init: function () {
            U.$('cySm4Run').onclick = function () {
                var btn = U.$('cySm4Run'); btn.disabled = true; U.setStatus('处理中…');
                CY.services.sm4.run({
                    operation: U.val('cySm4Op'), text: U.raw('cySm4Text'), keyId: U.val('cySm4KeyId'),
                    outputFormat: 'BASE64'
                }).then(function (resp) {
                    btn.disabled = false; U.setStatus('就绪');
                    U.set('cySm4Result', resp && resp.success ? resp.result : ('失败: ' + ((resp && resp.error) || '未知')));
                }).catch(function (e) {
                    btn.disabled = false; U.setStatus('就绪'); U.set('cySm4Result', '异常: ' + e.message);
                });
            };
            U.$('cySm4ShowKey').onclick = function () {
                CY.services.sm4.key({ id: U.val('cySm4KeyId') || (CY.store.get('defaults') || {}).systemKeyId || '' })
                    .then(function (resp) {
                        U.set('cySm4Result', resp && resp.success
                            ? ('id=' + resp.id + '\nHEX=' + resp.keyHex + '\nBase64=' + resp.keyBase64)
                            : ('失败: ' + ((resp && resp.error) || '密钥不存在')));
                    }).catch(function (e) { U.set('cySm4Result', '异常: ' + e.message); });
            };
        }
    };
})(window);
