/* 数据库密码工具控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    function show(resp, infoId) {
        if (!resp) { U.set('cyDbConsole', '无响应'); return; }
        U.set('cyDbConsole', resp.console || (resp.success
            ? (resp.message || '执行成功') : ('失败: ' + (resp.error || '未知'))));
        if (infoId && resp.success) {
            var box = U.$('cyDbInspectInfo'); box.hidden = false;
            var pairs = [
                ['配置路径', resp.configPath], ['密钥库', resp.keyStorePath],
                ['当前密钥 id', resp.activeKeyId], ['配置密钥 id', resp.configuredKeyId],
                ['配置密钥', resp.configuredKey], ['db.username', resp.dbUsername],
                ['db.password 原文', resp.dbPasswordRaw], ['是否密文', resp.dbPasswordEncrypted],
                ['解密结果', resp.dbPasswordDecrypted]
            ];
            box.innerHTML = pairs.filter(function (p) { return p[1] !== undefined; }).map(function (p) {
                return '<div><b>' + U.esc(p[0]) + '</b><br>' + U.esc(p[1]) + '</div>';
            }).join('');
        }
    }
    function run(btn, fn, infoId) {
        btn.disabled = true; U.setStatus('执行中…');
        fn().then(function (resp) { btn.disabled = false; U.setStatus('就绪'); show(resp, infoId); })
            .catch(function (e) { btn.disabled = false; U.setStatus('就绪'); U.set('cyDbConsole', '异常: ' + e.message); });
    }

    CY.controllers.db = {
        init: function () {
            U.$('cyDbInspect').onclick = function () { run(this, CY.services.db.inspect, true); };
            U.$('cyDbDecrypt').onclick = function () { run(this, CY.services.db.decrypt, false); };
            U.$('cyDbEncrypt').onclick = function () { run(this, CY.services.db.encrypt, false); };
            U.$('cyDbNewKey').onclick = function () {
                var self = this;
                if (!window.confirm('将生成新 SM4 密钥、加密 db.username/db.password 并写回 application.properties。\n旧密钥仍保留用于解密历史数据。\n写回后必须重启服务才生效。确定继续？')) return;
                run(self, function () {
                    return CY.services.db.newKey({ encryptUsername: U.checked('cyDbEncUser') });
                }, false);
                CY.controllers.keys.load && setTimeout(CY.controllers.keys.load, 500);
            };
        }
    };
})(window);
