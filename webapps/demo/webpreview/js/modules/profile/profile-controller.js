/* 配置控制器：列表 / 编辑 / 伪造IP / 目标IP替换 / 自定义头 */
(function (global) {
    'use strict';
    var WP = global.WP, U = WP.util;

    function blank() {
        return {
            id: '', name: '新预览', url: '',
            spoofEnabled: false, fakeIp: '', spoofHeaders: 'X-Forwarded-For,X-Real-IP', forwardedFor: '',
            replaceRules: [], headers: {}, rewrite: true, passCookie: true,
            timeoutSeconds: 20, maxBodyMb: 20
        };
    }

    function renderList() {
        var host = U.$('wpProfileList');
        var list = WP.store.get('profiles');
        host.innerHTML = '';
        if (!list.length) { host.innerHTML = '<div class="wp-empty">暂无配置</div>'; return; }
        list.forEach(function (p) {
            var el = document.createElement('div');
            var active = p.id === WP.store.get('currentId');
            el.className = 'wp-profile' + (active ? ' active' : '');
            el.innerHTML = '<div class="wp-profile-name">' + U.esc(p.name || p.id) + '</div>' +
                '<div class="wp-profile-meta">' + U.esc(p.url || '未设置地址') + '</div>' +
                '<div class="wp-profile-tags">' +
                (p.spoofEnabled ? '<span class="wp-tag spoof">伪造IP ' + U.esc(p.fakeIp) + '</span>' : '') +
                ((p.replaceRules || []).some(function (r) { return r.enabled; }) ? '<span class="wp-tag replace">目标替换</span>' : '') +
                '</div>';
            el.addEventListener('click', function () { fill(p); });
            host.appendChild(el);
        });
    }

    function fill(p) {
        WP.store.set('currentId', p.id);
        U.$('wpName').value = p.name || '';
        U.$('wpUrl').value = p.url || '';
        U.$('wpSpoofEnabled').checked = !!p.spoofEnabled;
        U.$('wpFakeIp').value = p.fakeIp || '';
        U.$('wpSpoofHeaders').value = p.spoofHeaders || 'X-Forwarded-For,X-Real-IP';
        U.$('wpForwardedFor').value = p.forwardedFor || '';
        U.$('wpRewrite').checked = p.rewrite !== false;
        U.$('wpPassCookie').checked = p.passCookie !== false;
        U.$('wpTimeout').value = p.timeoutSeconds || 20;
        U.$('wpMaxBody').value = p.maxBodyMb || 20;
        U.$('wpEditorTitle').textContent = '编辑配置 · ' + (p.name || p.id);
        renderRules(p.replaceRules || []);
        renderHeaders(p.headers || {});
        renderList();
    }

    function renderRules(rules) {
        var host = U.$('wpRules');
        host.innerHTML = '';
        rules.forEach(function (r, i) {
            var row = document.createElement('div');
            row.className = 'wp-rule-row';
            row.dataset.idx = i;
            row.innerHTML =
                '<input type="checkbox" class="wp-rule-on" title="启用"' + (r.enabled !== false ? ' checked' : '') + '>' +
                '<input type="text" class="wp-rule-from" placeholder="原地址 host[:port]" value="' + U.esc(r.from || '') + '">' +
                '<span class="wp-arrow">→</span>' +
                '<input type="text" class="wp-rule-to" placeholder="目标地址 host[:port]" value="' + U.esc(r.to || '') + '">' +
                '<label class="wp-check"><input type="checkbox" class="wp-rule-host"' + (r.keepHost !== false ? ' checked' : '') + '> 保留Host</label>' +
                '<button class="wp-btn wp-btn-ghost wp-rule-del" title="删除">✕</button>';
            row.querySelector('.wp-rule-del').addEventListener('click', function () { row.remove(); });
            host.appendChild(row);
        });
    }

    function renderHeaders(headers) {
        var host = U.$('wpHeaders');
        host.innerHTML = '';
        Object.keys(headers).forEach(function (k) {
            var row = document.createElement('div');
            row.className = 'wp-header-row';
            row.innerHTML =
                '<input type="text" class="wp-h-name" placeholder="Header 名" value="' + U.esc(k) + '">' +
                '<input type="text" class="wp-h-val" placeholder="值" value="' + U.esc(headers[k]) + '">' +
                '<button class="wp-btn wp-btn-ghost wp-h-del" title="删除">✕</button>';
            row.querySelector('.wp-h-del').addEventListener('click', function () { row.remove(); });
            host.appendChild(row);
        });
    }

    function collectRules() {
        return U.qsa('#wpRules .wp-rule-row').map(function (row) {
            return {
                enabled: row.querySelector('.wp-rule-on').checked,
                from: row.querySelector('.wp-rule-from').value.trim(),
                to: row.querySelector('.wp-rule-to').value.trim(),
                keepHost: row.querySelector('.wp-rule-host').checked
            };
        }).filter(function (r) { return r.from && r.to; });
    }

    function collectHeaders() {
        var h = {};
        U.qsa('#wpHeaders .wp-header-row').forEach(function (row) {
            var n = row.querySelector('.wp-h-name').value.trim();
            var v = row.querySelector('.wp-h-val').value.trim();
            if (n) h[n] = v;
        });
        return h;
    }

    function collect() {
        var id = WP.store.get('currentId');
        var p = id ? WP.store.current() : null;
        var out = p ? JSON.parse(JSON.stringify(p)) : blank();
        out.name = U.$('wpName').value.trim() || '未命名';
        out.url = U.$('wpUrl').value.trim();
        out.spoofEnabled = U.$('wpSpoofEnabled').checked;
        out.fakeIp = U.$('wpFakeIp').value.trim();
        out.spoofHeaders = U.$('wpSpoofHeaders').value.trim();
        out.forwardedFor = U.$('wpForwardedFor').value.trim();
        out.rewrite = U.$('wpRewrite').checked;
        out.passCookie = U.$('wpPassCookie').checked;
        out.timeoutSeconds = parseInt(U.$('wpTimeout').value, 10) || 20;
        out.maxBodyMb = parseInt(U.$('wpMaxBody').value, 10) || 20;
        out.replaceRules = collectRules();
        out.headers = collectHeaders();
        return out;
    }

    function save() {
        var p = collect();
        if (!p.url) { U.toast('请先填写入口地址'); return Promise.resolve(false); }
        return WP.services.profile.save(p).then(function (resp) {
            if (!resp || !resp.success) { U.toast('保存失败: ' + ((resp && resp.error) || '')); return false; }
            U.toast('配置已保存');
            return load();
        }).catch(function (e) { U.toast('保存异常: ' + e.message); return false; });
    }

    function load() {
        return WP.services.profile.list().then(function (resp) {
            if (!resp || !resp.success) { U.toast('配置加载失败'); return; }
            var list = resp.profiles || [];
            WP.store.set('profiles', list);
            var cur = WP.store.get('currentId');
            var found = list.some(function (p) { return p.id === cur; });
            if (!found && list.length) cur = list[0].id;
            WP.store.set('currentId', cur);
            if (cur) {
                var p = list.filter(function (x) { return x.id === cur; })[0];
                if (p) fill(p);
            }
            renderList();
            WP.bus.emit(WP.Events.PROFILES_LOADED, list);
        }).catch(function (e) { U.toast('配置加载异常: ' + e.message); });
    }

    WP.controllers.profile = {
        init: function () {
            U.$('wpNewBtn').addEventListener('click', function () { fill(blank()); U.$('wpName').focus(); });
            U.$('wpSaveBtn').addEventListener('click', save);
            U.$('wpDeleteBtn').addEventListener('click', function () {
                var id = WP.store.get('currentId');
                if (!id) { U.toast('无可删除的配置'); return; }
                if (!window.confirm('确认删除该配置？')) return;
                WP.services.profile.remove(id).then(function (resp) {
                    if (resp && resp.success) { U.toast('已删除'); WP.store.set('currentId', ''); load(); }
                }).catch(function (e) { U.toast('删除失败: ' + e.message); });
            });
            U.$('wpAddRule').addEventListener('click', function () {
                renderRules((collectRules()).concat([{ enabled: true, from: '', to: '', keepHost: true }]));
            });
            U.$('wpAddHeader').addEventListener('click', function () {
                var h = collectHeaders(); h[''] = ''; renderHeaders(h);
            });
            U.$('wpImportBtn').addEventListener('click', function () {
                var text = U.$('wpImportText').value.trim();
                if (!text) { U.toast('请先粘贴配置 JSON'); return; }
                WP.services.profile.importJson(text).then(function (resp) {
                    if (!resp || !resp.success) { U.toast('导入失败: ' + ((resp && resp.error) || '')); return; }
                    U.toast(resp.message); U.$('wpImportText').value = ''; load();
                }).catch(function (e) { U.toast('导入异常: ' + e.message); });
            });
            this.load = load;
            this.collect = collect;
            this.save = save;
            load();
        },
        load: load,
        collect: collect,
        save: save,
        fill: fill,
        renderList: renderList
    };
})(window);
