/* 任务管理控制器：CRUD + 多选提交 + 独立提交 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    var editingId = null;

    function checkedIds() {
        return U.qsa('#taskBody input.task-check:checked').map(function (c) {
            return c.getAttribute('data-id');
        });
    }

    function configName(id) {
        var cfg = (TR.store.get('configs') || []).filter(function (c) { return c.id === id; })[0];
        return cfg ? cfg.name : (id || '—');
    }

    function render(tasks) {
        var body = U.$('taskBody');
        if (!body) return;
        if (!tasks || !tasks.length) {
            body.innerHTML = '<tr class="tr-empty"><td colspan="8">暂无任务，点「新增任务」创建</td></tr>';
            return;
        }
        body.innerHTML = tasks.map(function (t) {
            var sched = t.scheduleEnabled
                ? ('每 ' + Math.max(10, t.intervalSeconds) + 's' + (t.requireConfirm ? ' · 需确认' : ''))
                : '关闭';
            return '<tr data-id="' + U.esc(t.id) + '">' +
                '<td class="tr-check-cell"><input type="checkbox" class="task-check" data-id="' + U.esc(t.id) + '"></td>' +
                '<td><b>' + U.esc(t.name || '(未命名)') + '</b>' + (t.enabled ? '' : ' <span class="tr-badge">已禁用</span>') + '</td>' +
                '<td>' + U.esc(configName(t.configId)) + '</td>' +
                '<td>' + U.esc(t.action) + '</td>' +
                '<td>' + U.esc(sched) + '</td>' +
                '<td>' + U.time(t.lastTriggerAt) + '</td>' +
                '<td class="tr-ink-3">' + U.esc(t.lastResult || '-') + '</td>' +
                '<td><button class="tr-btn tr-btn-ghost tr-btn-sm task-run">执行</button> ' +
                '<button class="tr-btn tr-btn-ghost tr-btn-sm task-edit">编辑</button></td>' +
                '</tr>';
        }).join('');

        U.qsa('#taskBody .task-run').forEach(function (b) {
            b.addEventListener('click', function () {
                submit([b.closest('tr').getAttribute('data-id')], 'AUTO');
            });
        });
        U.qsa('#taskBody .task-edit').forEach(function (b) {
            b.addEventListener('click', function () {
                var id = b.closest('tr').getAttribute('data-id');
                var t = (TR.store.get('tasks') || []).filter(function (x) { return x.id === id; })[0];
                if (t) fill(t);
            });
        });
    }

    function fill(t) {
        editingId = t.id || null;
        setVal('tkName', t.name);
        setVal('tkConfig', t.configId);
        setVal('tkAction', t.action || 'BOTH');
        setVal('tkNote', t.note);
        var en = U.$('tkEnabled'); if (en) en.checked = t.enabled !== false;
        var se = U.$('tkScheduleEnabled'); if (se) se.checked = !!t.scheduleEnabled;
        setVal('tkInterval', t.intervalSeconds || 60);
        var rc = U.$('tkRequireConfirm'); if (rc) rc.checked = !!t.requireConfirm;
        var title = U.$('taskEditorTitle'); if (title) title.textContent = '编辑任务 · ' + (t.name || t.id);
    }

    function setVal(id, v) { var el = U.$(id); if (el) el.value = (v === null || v === undefined) ? '' : v; }

    function collect() {
        var t = editingId ? (TR.store.get('tasks') || []).filter(function (x) { return x.id === editingId; })[0] : null;
        if (!t) t = {};
        t.id = editingId || '';
        t.name = U.val('tkName') || '未命名任务';
        t.configId = U.val('tkConfig');
        t.action = U.val('tkAction') || 'BOTH';
        t.note = U.val('tkNote');
        t.enabled = U.checked('tkEnabled');
        t.scheduleEnabled = U.checked('tkScheduleEnabled');
        t.intervalSeconds = U.num('tkInterval', 60);
        t.requireConfirm = U.checked('tkRequireConfirm');
        return t;
    }

    function reset() {
        editingId = null;
        fill({ name: '', configId: (TR.store.get('configs') || [])[0] ? (TR.store.get('configs') || [])[0].id : '',
            action: 'BOTH', intervalSeconds: 60, enabled: true });
        var title = U.$('taskEditorTitle'); if (title) title.textContent = '新增任务';
    }

    function submit(ids, action) {
        if (!ids || !ids.length) { U.toast('请先勾选任务'); return; }
        TR.services.tasks.submit(ids, action).then(function (r) {
            U.toast(r.success ? r.message : ('提交失败: ' + r.error), !r.success);
            if (r.success && TR.controllers.executions) TR.controllers.executions.load();
        });
    }

    function fillConfigOptions() {
        var sel = U.$('tkConfig');
        if (!sel) return;
        var old = sel.value;
        sel.innerHTML = '<option value="">（请选择配置）</option>';
        (TR.store.get('configs') || []).forEach(function (c) {
            var o = document.createElement('option');
            o.value = c.id;
            o.textContent = c.name || c.id;
            sel.appendChild(o);
        });
        var first = (TR.store.get('configs') || [])[0];
        sel.value = old || (first ? first.id : '');
    }

    TR.controllers.tasks = {
        init: function () {
            var self = this;
            U.$('taskNew').addEventListener('click', reset);
            U.$('taskReset').addEventListener('click', reset);
            U.$('taskEdit').addEventListener('click', function () {
                var ids = checkedIds();
                if (!ids.length) { U.toast('请先勾选任务'); return; }
                var t = (TR.store.get('tasks') || []).filter(function (x) { return x.id === ids[0]; })[0];
                if (t) fill(t);
            });
            U.$('taskDelete').addEventListener('click', function () {
                var ids = checkedIds();
                if (!ids.length) { U.toast('请先勾选任务'); return; }
                if (!window.confirm('确定删除所选 ' + ids.length + ' 个任务？')) return;
                Promise.all(ids.map(function (id) { return TR.services.tasks.remove(id); })).then(function () {
                    U.toast('已删除');
                    self.load();
                });
            });
            U.$('taskSave').addEventListener('click', function () {
                var t = collect();
                TR.services.tasks.save(t).then(function (r) {
                    U.toast(r.success ? '任务已保存' : ('保存失败: ' + r.error), !r.success);
                    if (r.success) { editingId = r.task.id; self.load(); }
                });
            });
            U.$('taskRunOne').addEventListener('click', function () {
                var t = collect();
                if (t.id) submit([t.id], 'AUTO');
                else U.toast('请先保存任务再执行');
            });
            U.$('taskSubmitSelected').addEventListener('click', function () {
                submit(checkedIds(), U.val('taskBatchAction'));
            });
            U.$('trSubmitSelected').addEventListener('click', function () {
                submit(checkedIds(), U.val('taskBatchAction'));
            });
            U.$('taskCheckAll').addEventListener('change', function (e) {
                U.qsa('#taskBody .task-check').forEach(function (c) { c.checked = e.target.checked; });
            });
            TR.bus.on('configs-loaded', fillConfigOptions);
        },

        load: function () {
            return TR.services.tasks.list().then(function (r) {
                var tasks = (r && r.success) ? (r.tasks || []) : [];
                TR.store.set('tasks', tasks);
                render(tasks);
                var c = U.$('trTaskCount'); if (c) c.textContent = '共 ' + tasks.length + ' 个';
                fillConfigOptions();
                if (!editingId) reset();
                return tasks;
            });
        },

        submit: submit
    };
})(window);
