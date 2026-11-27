/* 非对称控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    CY.controllers.asymmetric = {
        init: function () {
            U.$('cyAsymAlgo').onchange = function () {
                U.$('cyAsymBits').disabled = (U.val('cyAsymAlgo') === 'SM2');
            };
            U.$('cyAsymGen').onclick = function () {
                var btn = U.$('cyAsymGen'); btn.disabled = true; U.setStatus('生成密钥对中…');
                CY.services.asymmetric.gen({
                    algorithm: U.val('cyAsymAlgo'), bits: U.val('cyAsymBits')
                }).then(function (resp) {
                    btn.disabled = false; U.setStatus('就绪');
                    if (!resp || !resp.success) { U.toast('生成失败: ' + ((resp && resp.error) || '')); return; }
                    U.$('cyAsymKp').hidden = false;
                    U.set('cyAsymPubOut', resp.publicKey);
                    U.set('cyAsymPriOut', resp.privateKey);
                    U.toast('密钥对已生成');
                }).catch(function (e) { btn.disabled = false; U.setStatus('就绪'); U.toast('异常: ' + e.message); });
            };
            U.$('cyAsymUseKp').onclick = function () {
                U.$('cyAsymPub').value = U.raw('cyAsymPubOut');
                U.$('cyAsymPri').value = U.raw('cyAsymPriOut');
                U.toast('已填入公私钥');
            };
            U.$('cyAsymRun').onclick = function () {
                var btn = U.$('cyAsymRun'); btn.disabled = true; U.setStatus('处理中…');
                CY.services.asymmetric.run({
                    algorithm: U.val('cyAsymAlgo'), operation: U.val('cyAsymOp'),
                    bits: U.val('cyAsymBits'), text: U.raw('cyAsymText'),
                    publicKey: U.raw('cyAsymPub'), privateKey: U.raw('cyAsymPri'),
                    signature: U.raw('cyAsymSig'), inputFormat: U.val('cyAsymInFormat'),
                    outputFormat: 'BASE64'
                }).then(function (resp) {
                    btn.disabled = false; U.setStatus('就绪');
                    if (!resp || !resp.success) { U.set('cyAsymResult', '失败: ' + ((resp && resp.error) || '未知')); return; }
                    U.set('cyAsymResult', resp.result || ('验证结果: ' + resp.verified));
                }).catch(function (e) {
                    btn.disabled = false; U.setStatus('就绪'); U.set('cyAsymResult', '异常: ' + e.message);
                });
            };
        }
    };
})(window);
