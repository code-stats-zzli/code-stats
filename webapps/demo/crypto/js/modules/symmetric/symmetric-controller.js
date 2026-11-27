/* 对称加密控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    function collect() {
        return {
            operation: U.val('cySymOp'), algorithm: U.val('cySymAlgo'),
            mode: U.val('cySymMode'), padding: U.val('cySymPadding'),
            text: U.raw('cySymText'), key: U.val('cySymKey'), iv: U.val('cySymIv'),
            outputFormat: U.val('cySymFormat'), inputFormat: U.val('cySymFormat')
        };
    }

    CY.controllers.symmetric = {
        init: function () {
            var modeEl = U.$('cySymMode');
            modeEl.onchange = function () { U.$('cySymIv').disabled = (U.val('cySymMode') === 'ECB'); };
            U.$('cySymGenKey').onclick = function () {
                var btn = U.$('cySymGenKey'); btn.disabled = true;
                CY.services.symmetric.genKey({
                    algorithm: U.val('cySymAlgo'), mode: U.val('cySymMode'), bits: U.val('cySymBits')
                }).then(function (resp) {
                    btn.disabled = false;
                    if (!resp || !resp.success) { U.toast('生成失败: ' + ((resp && resp.error) || '')); return; }
                    U.$('cySymKey').value = resp.key;
                    U.$('cySymIv').value = resp.iv;
                    U.set('cySymIvOut', resp.iv);
                    U.toast('已生成随机密钥与 IV');
                }).catch(function (e) { btn.disabled = false; U.toast('异常: ' + e.message); });
            };
            U.$('cySymDefault').onclick = function () {
                var d = CY.store.get('defaults') || {};
                U.$('cySymKey').value = d.defaultSm4KeyHex || '';
                U.$('cySymIv').value = d.defaultIvHex || '';
                U.toast('已填入默认口令派生密钥');
            };
            U.$('cySymSwap').onclick = function () {
                var a = U.raw('cySymResult');
                if (!a || a === '-') { U.toast('暂无结果可交换'); return; }
                U.$('cySymText').value = a;
                U.$('cySymOp').value = (U.val('cySymOp') === 'ENCRYPT') ? 'DECRYPT' : 'ENCRYPT';
                U.toast('已将结果填入输入框并切换操作');
            };
            U.$('cySymRun').onclick = function () {
                var btn = U.$('cySymRun'); btn.disabled = true; U.setStatus('处理中…');
                var body = collect();
                var op = body.operation; delete body.operation;
                CY.services.symmetric.run(op === 'DECRYPT' ? 'decrypt' : 'encrypt', body)
                    .then(function (resp) {
                        btn.disabled = false; U.setStatus('就绪');
                        U.set('cySymResult', resp && resp.success ? resp.result : ('失败: ' + ((resp && resp.error) || '未知')));
                        if (resp && resp.success && resp.iv) U.set('cySymIvOut', resp.iv);
                    }).catch(function (e) {
                        btn.disabled = false; U.setStatus('就绪'); U.set('cySymResult', '异常: ' + e.message);
                    });
            };
        }
    };
})(window);
