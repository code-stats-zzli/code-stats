/* 摘要/HMAC 控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    var HASH = ['MD5', 'SHA-1', 'SHA-224', 'SHA-256', 'SHA-384', 'SHA-512', 'SM3'];
    var HMAC = ['HmacMD5', 'HmacSHA1', 'HmacSHA256', 'HmacSHA512', 'HmacSM3'];

    function syncAlgos() {
        var mode = U.val('cyHashMode');
        var list = mode === 'hmac' ? HMAC : HASH;
        U.$('cyHashAlgo').innerHTML = list.map(function (a) {
            return '<option value="' + a + '">' + a + '</option>';
        }).join('');
        U.$('cyHashKeyField').hidden = (mode !== 'hmac');
    }

    CY.controllers.hash = {
        init: function () {
            U.$('cyHashMode').onchange = syncAlgos;
            syncAlgos();
            U.$('cyHashFill').onclick = function () {
                var d = CY.store.get('defaults') || {};
                U.$('cyHashText').value = d.defaultPassword || 'CodeStats';
            };
            U.$('cyHashRun').onclick = function () {
                var btn = U.$('cyHashRun');
                btn.disabled = true; U.setStatus('计算中…');
                CY.services.hash.run({
                    mode: U.val('cyHashMode'), algorithm: U.val('cyHashAlgo'),
                    text: U.raw('cyHashText'), key: U.val('cyHashKey'),
                    keyFormat: U.val('cyHashKeyFormat'), outputFormat: U.val('cyHashOutFormat')
                }).then(function (resp) {
                    btn.disabled = false; U.setStatus('就绪');
                    U.set('cyHashResult', resp && resp.success ? resp.result : ('失败: ' + ((resp && resp.error) || '未知')));
                }).catch(function (e) {
                    btn.disabled = false; U.setStatus('就绪'); U.set('cyHashResult', '异常: ' + e.message);
                });
            };
        }
    };
})(window);
