/* 密钥管理控制器 */
(function (global) {
    'use strict';
    var CY = global.CY, U = CY.util;

    CY.controllers.keys = {
        load: function () {
            CY.services.keys.list().then(function (resp) {
                if (!resp || !resp.success) return;
                CY.store.set('keys', resp.keys || []);
                CY.bus.emit(CY.Events.KEYS_LOADED, resp);
                U.set('cyKeyPath', resp.path || '');
                U.set('cySideKeyPath', resp.path || '');
                render(resp.keys || [], resp.activeId);
            }).catch(function (e) { U.set('cyKeyPath', '加载失败: ' + e.message); });
        },
        init: function () {
            U.$('cyKeyGen').onclick = function () {
                var btn = this; btn.disabled = true;
                CY.services.keys.gen({ algorithm: 'SM4', note: '界面生成' }).then(function (resp) {
                    btn.disabled = false;
                    if (!resp || !resp.success) { U.toast('生成失败: ' + ((resp && resp.error) || '')); return; }
                    U.toast('已生成 ' + resp.key.id + '，请点击「设为当前」生效');
                    CY.controllers.keys.load();
                }).catch(function (e) { btn.disabled = false; U.toast('异常: ' + e.message); });
            };
            CY.bus.on(CY.Events.KEYS_LOADED, function () {});
            CY.controllers.keys.load();
        }
    };

    function render(keys, activeId) {
        var body = U.$('cyKeyBody');
        if (!keys.length) { body.innerHTML = '<tr><td colspan="7" class="cy-empty">暂无密钥</td></tr>'; return; }
        body.innerHTML = keys.map(function (k) {
            var active = k.id === activeId;
            return '<tr>' +
                '<td class="mono">' + U.esc(k.id) + '</td>' +
                '<td>' + U.esc(k.algorithm) + '</td>' +
                '<td class="mono">' + U.esc(k.keyHex) + '</td>' +
                '<td>' + U.esc(k.source) + '</td>' +
                '<td>' + U.esc(k.createdAt) + '</td>' +
                '<td class="' + (active ? 'cy-active' : '') + '">' + (active ? '当前密钥' : '-') + '</td>' +
                '<td>' + (active ? '' : '<button class="cy-link" data-activate="' + U.esc(k.id) + '">设为当前</button>') +
                '<button class="cy-link" data-viewkey="' + U.esc(k.id) + '">查看完整</button></td>' +
                '</tr>';
        }).join('');
        U.qsa('#cyKeyBody [data-activate]').forEach(function (btn) {
            btn.onclick = function () {
                var id = btn.getAttribute('data-activate');
                if (!window.confirm('切换当前密钥为 ' + id + '？\n注意：切换后用旧密钥加密的数据需要用旧密钥解密。')) return;
                CY.services.keys.activate({ id: id }).then(function (resp) {
                    if (!resp || !resp.success) { U.toast('切换失败: ' + ((resp && resp.error) || '')); return; }
                    U.toast('已切换当前密钥');
                    CY.controllers.keys.load();
                    CY.store.set('defaults', null);
                    CY.store.init();
                });
            };
        });
        U.qsa('#cyKeyBody [data-viewkey]').forEach(function (btn) {
            btn.onclick = function () {
                var id = btn.getAttribute('data-viewkey');
                CY.services.keys.full({ id: id }).then(function (resp) {
                    if (!resp || !resp.success) { U.toast('读取失败'); return; }
                    window.prompt('密钥 ' + id + '（请勿外泄）', resp.keyHex || '');
                });
            };
        });
    }
})(window);
