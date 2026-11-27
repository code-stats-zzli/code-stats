/* 浏览控制器：iframe 嵌套加载 + URL 改写预览 */
(function (global) {
    'use strict';
    var WP = global.WP, U = WP.util;

    function currentTarget() {
        var p = WP.controllers.profile.collect();
        return p.url;
    }

    function open() {
        var p = WP.controllers.profile.collect();
        if (!p.url) { U.toast('请先填写入口地址'); return; }
        // 先保存，保证代理用的配置与界面一致
        WP.controllers.profile.save().then(function () {
            var target = p.url;
            var id = WP.store.get('currentId') || 'default';
            var url = WP.services.viewer.gwUrl(target, id);
            U.$('wpFrame').src = url;
            U.$('wpAddress').value = target;
            U.$('wpGatewayUrl').textContent = url;
            U.$('wpStatus').textContent = '已加载 · ' + target;
            U.toast('正在通过代理加载（伪造IP=' + (p.spoofEnabled ? p.fakeIp : '关闭') + '）');
        });
    }

    function showRewrite() {
        var url = currentTarget();
        var id = WP.store.get('currentId') || '';
        if (!url) { U.toast('请先填写入口地址'); return; }
        U.$('wpRewritePanel').classList.remove('hidden');
        U.$('wpRewriteOut').textContent = '分析中…';
        WP.services.viewer.preview(url, id).then(function (resp) {
            if (!resp || !resp.success) { U.$('wpRewriteOut').textContent = '失败: ' + ((resp && resp.error) || ''); return; }
            var lines = [
                '原始地址      : ' + resp.originalUrl,
                '替换后请求    : ' + resp.replacedUrl,
                '实际连接 Host : ' + resp.hostAfterReplace,
                '网关地址      : ' + resp.gatewayUrl,
                '伪造 IP 头    : ' + (Object.keys(resp.spoofHeaders || {}).length
                    ? Object.keys(resp.spoofHeaders).map(function (k) { return k + ': ' + resp.spoofHeaders[k]; }).join('\n                ')
                    : '（未启用）')
            ];
            U.$('wpRewriteOut').textContent = lines.join('\n');
        }).catch(function (e) { U.$('wpRewriteOut').textContent = '异常: ' + e.message; });
    }

    function navigate() {
        var target = U.$('wpAddress').value.trim();
        if (!target) { U.toast('请输入地址'); return; }
        var id = WP.store.get('currentId') || 'default';
        U.$('wpFrame').src = WP.services.viewer.gwUrl(target, id);
        U.$('wpStatus').textContent = '已加载 · ' + target;
    }

    WP.controllers.viewer = {
        init: function () {
            U.$('wpOpenBtn').addEventListener('click', open);
            U.$('wpGoBtn').addEventListener('click', navigate);
            U.$('wpAddress').addEventListener('keydown', function (e) { if (e.key === 'Enter') navigate(); });
            U.$('wpRewriteBtn').addEventListener('click', showRewrite);
            U.$('wpRewriteClose').addEventListener('click', function () { U.$('wpRewritePanel').classList.add('hidden'); });
            U.$('wpReloadBtn').addEventListener('click', function () {
                var f = U.$('wpFrame');
                try { f.contentWindow.location.reload(); } catch (e) { U.toast(' reload 失败: ' + e.message); }
            });
            WP.bus.on(WP.Events.PROFILES_LOADED, function () {
                var p = WP.store.current();
                if (p && p.url && !U.$('wpFrame').src) {
                    U.$('wpAddress').value = p.url;
                }
            });
        }
    };
})(window);
