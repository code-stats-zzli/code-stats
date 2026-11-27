/* 文件操作控制器：下载、带确认的隔离删除、恢复、隔离区列表、彻底清除 */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    function renderTrash(batches) {
        var host = U.$('dmTrashList');
        host.innerHTML = '';
        if (!batches || !batches.length) {
            host.innerHTML = '<div class="dm-scan-note">隔离区为空。删除的文件会移动到这里，可随时恢复或彻底清除。</div>';
            return;
        }
        batches.forEach(function (b) {
            var el = document.createElement('div');
            el.className = 'dm-trash-batch';
            el.innerHTML =
                '<div class="info"><b>批次 ' + U.esc(b.batchId) + '</b>' +
                '<span>' + b.count + ' 项 · ' + U.esc(b.time) + '</span></div>' +
                '<div class="dm-batch-actions">' +
                '<button class="dm-btn dm-btn-primary js-restore">恢复此批次</button>' +
                '<button class="dm-btn dm-btn-danger js-purge">彻底清除</button>' +
                '</div>';
            el.querySelector('.js-restore').addEventListener('click', function () { restore(b.batchId); });
            el.querySelector('.js-purge').addEventListener('click', function () {
                var names = [b.batchId + '（' + b.count + ' 项）'];
                showConfirm(names, function () { purge(b.batchId); }, {
                    title: '⚠ 彻底清除该批次（不可恢复）',
                    desc: '以下隔离批次的物理文件将被 <b>永久删除</b>，无法恢复。请确认：',
                    okText: '彻底清除'
                });
            });
            host.appendChild(el);
        });
    }

    function loadTrash() {
        DM.services.operate.trashList().then(function (resp) {
            if (resp && resp.success) {
                DM.store.set('trashBatches', resp.batches || []);
                renderTrash(resp.batches || []);
            }
        }).catch(function (e) { U.toast('隔离区加载失败: ' + e.message); });
    }

    function restore(batchId) {
        U.toast('恢复中…');
        DM.services.operate.restore(batchId).then(function (resp) {
            U.toast(resp.message || '恢复完成');
            loadTrash();
            DM.bus.emit(DM.Events.TRASH_CHANGED);
        }).catch(function (e) { U.toast('恢复失败: ' + e.message); });
    }

    function purge(batchId) {
        U.toast('清除中…');
        DM.services.operate.purge(batchId).then(function (resp) {
            if (!resp || !resp.success) { U.toast('清除部分失败: ' + ((resp && resp.message) || '未知错误')); }
            else U.toast(resp.message || '清除完成');
            loadTrash();
            DM.bus.emit(DM.Events.TRASH_CHANGED);
        }).catch(function (e) { U.toast('清除异常: ' + e.message); });
    }

    var confirmState = { onOk: null };

    function closeConfirm() {
        var modal = U.$('dmConfirmModal');
        modal.hidden = true;
        confirmState.onOk = null;
    }

    /** 通用确认弹窗；opts: {title, desc, okText} */
    function showConfirm(paths, onOk, opts) {
        opts = opts || {};
        var modal = U.$('dmConfirmModal');
        U.$('dmConfirmTitle').textContent = opts.title || '⚠ 确认移入隔离区';
        var desc = U.$('dmConfirmDesc');
        if (opts.descHtml) desc.innerHTML = opts.descHtml;
        else desc.innerHTML = (opts.desc || '以下 <b>' + paths.length + '</b> 项将被移动到隔离区（不是物理删除，可恢复）。请确认路径无误：');
        U.$('dmConfirmOk').textContent = opts.okText || '确认移动';
        var list = U.$('dmConfirmList');
        list.innerHTML = paths.map(function (p) { return '<li>' + U.esc(p) + '</li>'; }).join('');
        confirmState.onOk = onOk;
        modal.hidden = false;
    }

    /** 供扫描模块复用：确认后移入隔离区，成功回调由调用方处理 */
    function confirmAndRemove(paths, onDone) {
        showConfirm(paths, function () {
            U.toast('正在移动 ' + paths.length + ' 项到隔离区…');
            DM.services.operate.remove(paths).then(function (resp) {
                if (!resp || !resp.success) U.toast('部分失败: ' + (resp && resp.message));
                else U.toast(resp.message);
                var moved = new Set((resp.moved || []).map(function (m) { return m.originalPath; }));
                var files = (DM.store.get('files') || []).filter(function (f) { return !moved.has(f.path); });
                DM.store.set('files', files);
                // 同步检索视图的选择集：移除已成功项（若检索表当前可见）
                moved.forEach(function (p) { DM.store.get('selection').delete(p); });
                DM.bus.emit(DM.Events.SELECTION_CHANGED, DM.store.get('selection'));
                if (U.$('dmFileBody')) DM.controllers.search.renderTable(files);
                loadTrash();
                if (onDone) onDone(resp);
            }).catch(function (e) { U.toast('删除失败: ' + e.message); });
        });
    }

    DM.controllers.operate = {
        init: function () {
            // 弹窗关闭：取消按钮 / 点击遮罩 / Esc 三种方式都能关掉
            U.$('dmConfirmCancel').addEventListener('click', closeConfirm);
            U.$('dmConfirmModal').addEventListener('click', function (e) {
                if (e.target === U.$('dmConfirmModal')) closeConfirm();
            });
            document.addEventListener('keydown', function (e) {
                if (e.key === 'Escape' && !U.$('dmConfirmModal').hidden) closeConfirm();
            });
            U.$('dmConfirmOk').addEventListener('click', function () {
                var fn = confirmState.onOk;
                closeConfirm();
                if (fn) fn();
            });

            U.$('dmDownloadBtn').addEventListener('click', function () {
                var paths = DM.store.selectedPaths();
                if (!paths.length) { U.toast('请先选择文件'); return; }
                U.toast('正在打包下载 ' + paths.length + ' 项…');
                DM.services.operate.download(paths, 'diskmanager-' + Date.now() + '.zip')
                    .then(function () { U.toast('下载已开始'); })
                    .catch(function (e) { U.toast('下载失败: ' + e.message); });
            });

            U.$('dmDeleteBtn').addEventListener('click', function () {
                var paths = DM.store.selectedPaths();
                if (!paths.length) { U.toast('请先选择文件'); return; }
                confirmAndRemove(paths);
            });

            U.$('dmTrashRefresh').addEventListener('click', loadTrash);
            U.$('dmRestoreAllBtn').addEventListener('click', function () {
                if (!confirm('确认恢复隔离区中的全部文件到原路径？')) return;
                restore('');
            });
            U.$('dmPurgeAllBtn').addEventListener('click', function () {
                var batches = DM.store.get('trashBatches') || [];
                if (!batches.length) { U.toast('隔离区为空，无需清除'); return; }
                var total = batches.reduce(function (s, b) { return s + (Number(b.count) || 0); }, 0);
                showConfirm(batches.map(function (b) { return b.batchId + '（' + b.count + ' 项）'; }), function () {
                    purge('');
                }, {
                    title: '⚠ 彻底清空隔离区（不可恢复）',
                    descHtml: '隔离区共 <b>' + batches.length + '</b> 个批次、<b>' + total + '</b> 个文件将被 <b>永久删除</b>，无法恢复。请确认以下批次：',
                    okText: '彻底清空'
                });
            });

            DM.bus.on(DM.Events.SELECTION_CHANGED, function (sel) {
                var n = sel.size;
                U.$('dmSelectionInfo').textContent = '已选 ' + n + ' 项';
                U.$('dmDownloadBtn').disabled = n === 0;
                U.$('dmDeleteBtn').disabled = n === 0;
            });

            this.loadTrash = loadTrash;
            loadTrash();
        },
        loadTrash: loadTrash,
        confirmAndRemove: confirmAndRemove,
        showConfirm: showConfirm,
        purge: purge
    };
})(window);
