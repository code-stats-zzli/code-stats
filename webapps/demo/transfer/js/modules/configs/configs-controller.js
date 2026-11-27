/* 配置管理控制器：列表 + 新增/复制/删除/导入/导出 + 切换当前配置 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    function activeId() { return TR.store.get('activeConfigId') || ''; }

    function setActive(id) {
        TR.store.set('activeConfigId', id);
        var source = (TR.store.get('configs') || []).filter(function (c) { return c.id === id; })[0];
        if (!source) {
            // 配置已删除：清空当前缓存，避免下次保存时按旧 id "幽灵复活"
            TR.store.set('config', {});
            TR.store.set('activeConfigId', '');
            return;
        }
        // 深拷贝：表单编辑只改副本，绝不污染配置列表中的对象
        var cfg;
        try { cfg = JSON.parse(JSON.stringify(source)); } catch (e) { cfg = {}; }
        TR.store.set('config', cfg);
        var sel = U.$('trActiveConfig');
        if (sel) sel.value = id;
        TR.bus.emit(TR.Events.CONFIG_LOADED, cfg);
    }

    function renderSelect(configs) {
        var sel = U.$('trActiveConfig');
        if (!sel) return;
        var old = activeId();
        sel.innerHTML = '';
        (configs || []).forEach(function (c) {
            var o = document.createElement('option');
            o.value = c.id;
            o.textContent = c.name || c.id;
            sel.appendChild(o);
        });
        var exists = (configs || []).some(function (c) { return c.id === old; });
        if (!exists && configs && configs.length) old = configs[0].id;
        if (old) setActive(old);
    }

    function renderList(configs) {
        var body = U.$('cfgBody');
        if (!body) return;
        if (!configs || !configs.length) {
            body.innerHTML = '<tr class="tr-empty"><td colspan="6">暂无配置，点「新增配置」创建</td></tr>';
            return;
        }
        var connectors = TR.store.get('connectors') || [];
        body.innerHTML = configs.map(function (c) {
            var cn = connectors.filter(function (x) { return x.id === c.connectorId; })[0];
            var dirs = (c.workDirs || []).join(', ');
            return '<tr data-id="' + U.esc(c.id) + '" class="' + (c.id === activeId() ? 'tr-row-active' : '') + '">' +
                '<td><b>' + U.esc(c.name || '(未命名)') + '</b></td>' +
                '<td class="tr-ink-3">' + U.esc(c.id) + '</td>' +
                '<td>' + U.esc(cn ? cn.name : (c.connectorId ? c.connectorId : '—')) + '</td>' +
                '<td class="tr-ink-3">' + U.esc(dirs) + '</td>' +
                '<td>' + U.time(c.updatedAt) + '</td>' +
                '<td><button class="tr-btn tr-btn-ghost tr-btn-sm cfg-edit">编辑</button> ' +
                '<button class="tr-btn tr-btn-ghost tr-btn-sm cfg-switch">切为当前</button></td>' +
                '</tr>';
        }).join('');

        U.qsa('#cfgBody .cfg-edit').forEach(function (btn) {
            btn.addEventListener('click', function () {
                var id = btn.closest('tr').getAttribute('data-id');
                setActive(id);
                TR.bus.emit(TR.Events.TOAST, '已载入配置到下载/上传表单，可直接修改并保存');
                switchView('download');
            });
        });
        U.qsa('#cfgBody .cfg-switch').forEach(function (btn) {
            btn.addEventListener('click', function () {
                setActive(btn.closest('tr').getAttribute('data-id'));
                U.toast('已切换当前配置');
                renderList(TR.store.get('configs') || []);
            });
        });
    }

    function switchView(view) {
        var tab = U.qsa('#trTabs .tr-tab').filter(function (t) { return t.getAttribute('data-view') === view; })[0];
        if (tab) tab.click();
    }

    function selectedId() {
        var row = U.qsa('#cfgBody tr[data-id]').filter(function (r) { return r.classList.contains('tr-row-active'); })[0];
        return row ? row.getAttribute('data-id') : activeId();
    }

    function fillMeta() {
        var cfg = (TR.store.get('configs') || []).filter(function (c) { return c.id === activeId(); })[0];
        if (!cfg) return;
        var name = U.$('cfgName'); if (name) name.value = cfg.name || '';
        var sel = U.$('cfgConnector'); if (sel) sel.value = cfg.connectorId || '';
    }

    function renderConnectorOptions() {
        var sel = U.$('cfgConnector');
        if (!sel) return;
        var old = sel.value;
        sel.innerHTML = '<option value="">（不绑定）</option>';
        (TR.store.get('connectors') || []).forEach(function (c) {
            var o = document.createElement('option');
            o.value = c.id;
            o.textContent = c.name || c.id;
            sel.appendChild(o);
        });
        sel.value = old;
    }

    TR.controllers.configs = {
        init: function () {
            var self = this;
            var sel = U.$('trActiveConfig');
            if (sel) sel.addEventListener('change', function () { self.switchTo(sel.value); });

            U.$('cfgNew').addEventListener('click', function () {
                // collect() 现在返回深拷贝，不会清空当前配置的内存对象
                var cfg = TR.controllers.config.collect();
                cfg.id = '';
                cfg.createdAt = 0; cfg.updatedAt = 0;
                cfg.name = '新配置 ' + new Date().toLocaleTimeString();
                cfg.createdAt = 0; cfg.updatedAt = 0;
                TR.services.configs.save(cfg).then(function (r) {
                    if (!r.success) { U.toast('新增失败: ' + r.error, true); return; }
                    U.toast('配置已新增');
                    self.load().then(function () { self.switchTo(r.config.id); });
                });
            });
            U.$('cfgDuplicate').addEventListener('click', function () {
                TR.services.configs.duplicate(selectedId()).then(function (r) {
                    U.toast(r.duplicated ? '已复制配置' : '复制失败', !r.duplicated);
                    self.load();
                });
            });
            U.$('cfgDelete').addEventListener('click', function () {
                var id = selectedId();
                if (!id) { U.toast('请先选择配置'); return; }
                if (!window.confirm('确定删除该配置？任务仍绑定它的将标记为配置缺失。')) return;
                TR.services.configs.remove(id).then(function (r) {
                    U.toast(r.deleted ? '已删除' : '删除失败', !r.deleted);
                    if (r.deleted && id === activeId()) {
                        // 删除当前配置后必须重置 active，否则保存会把已删 id 写回去
                        TR.store.set('activeConfigId', '');
                        TR.store.set('config', {});
                    }
                    self.load().then(function (configs) {
                        if (r.deleted && configs.length) self.switchTo(configs[0].id);
                    });
                });
            });
            U.$('cfgExport').addEventListener('click', function () {
                TR.services.configs.export(selectedId(), false).then(function (r) {
                    if (!r.success) return;
                    var blob = new Blob([r.json], { type: 'application/json;charset=utf-8' });
                    var a = document.createElement('a');
                    a.href = URL.createObjectURL(blob);
                    a.download = 'transfer-config-' + (selectedId() || 'all') + '.json';
                    a.click();
                    setTimeout(function () { URL.revokeObjectURL(a.href); }, 1000);
                });
            });
            U.$('cfgImport').addEventListener('click', function () {
                var text = window.prompt('粘贴配置 JSON（单个对象或数组）：');
                if (!text) return;
                TR.services.configs.importJson(text).then(function (r) {
                    U.toast(r.success ? ('已导入 ' + r.imported + ' 套配置') : ('导入失败: ' + r.error), !r.success);
                    if (r.success) self.load();
                });
            });

            // 名称/连接器只写当前编辑副本，统一由「保存配置」落盘
            var nameEl = U.$('cfgName');
            if (nameEl) nameEl.addEventListener('change', function () {
                var cfg = TR.store.get('config');
                if (cfg) cfg.name = nameEl.value.trim();
            });
            var connEl = U.$('cfgConnector');
            if (connEl) connEl.addEventListener('change', function () {
                var cfg = TR.store.get('config');
                if (cfg) cfg.connectorId = connEl.value;
            });

            TR.bus.on('connectors-loaded', function () { renderConnectorOptions(); });
        },

        load: function () {
            return TR.services.configs.list().then(function (r) {
                var configs = (r && r.success) ? (r.configs || []) : [];
                TR.store.set('configs', configs);
                renderSelect(configs);
                renderList(configs);
                var count = U.$('trConfigCount'); if (count) count.textContent = '共 ' + configs.length + ' 套';
                renderConnectorOptions();
                fillMeta();
                TR.bus.emit('configs-loaded', configs);
                return configs;
            });
        },

        switchTo: function (id) {
            setActive(id);
            TR.controllers.config.fill(TR.store.get('config'));
            var connectors = TR.store.get('connectors') || [];
            var cfg = TR.store.get('config');
            renderConnectorOptions();
            var sel = U.$('cfgConnector'); if (sel && cfg) sel.value = cfg.connectorId || '';
            renderList(TR.store.get('configs') || []);
            fillMeta();
        },

        activeId: activeId,
        setActive: setActive
    };
})(window);
