/* 文件操作控制器：下载、带确认的隔离删除、恢复、隔离区列表 */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    function renderTrash(batches) {
        var host = U.$('dmTrashList');
        host.innerHTML = '';
        if (!batches || !batches.length) {
            host.innerHTML = '<div class="dm-scan-note">隔离区为空。删除的文件会移动到这里，可随时恢复。</div>';
            return;
        }
        batches.forEach(function (b) {
            var el = document.createElement('div');
            el.className = 'dm-trash-batch';
            el.innerHTML =
                '<div class="info"><b>批次 ' + U.esc(b.batchId) + '</b>' +
                '<span>' + b.count + ' 项 · ' + U.esc(b.time) + '</span></div>';
            var btn = document.createElement('button');
            btn.className = 'dm-btn dm-btn-primary';
            btn.textContent = '恢复此批次';
            btn.addEventListener('click', function () { restore(b.batchId); });
            el.appendChild(btn);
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

    var confirmState = { onOk: null };

    function closeConfirm() {
        var modal = U.$('dmConfirmModal');
        modal.hidden = true;
        confirmState.onOk = null;
    }

    function showConfirm(paths, onOk) {
        var modal = U.$('dmConfirmModal');
        U.$('dmConfirmCount').textContent = paths.length;
        var list = U.$('dmConfirmList');
        list.innerHTML = paths.map(function (p) { return '<li>' + U.esc(p) + '</li>'; }).join('');
        confirmState.onOk = onOk;
        modal.hidden = false;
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
                showConfirm(paths, function () {
                    U.toast('正在移动 ' + paths.length + ' 项到隔离区…');
                    DM.services.operate.remove(paths).then(function (resp) {
                        if (!resp || !resp.success) { U.toast('部分失败: ' + (resp && resp.message)); }
                        else U.toast(resp.message);
                        // 从结果表移除已成功项
                        var moved = new Set((resp.moved || []).map(function (m) { return m.originalPath; }));
                        var files = (DM.store.get('files') || []).filter(function (f) { return !moved.has(f.path); });
                        DM.store.set('files', files);
                        DM.store.clearSelection();
                        DM.controllers.search.renderTable(files);
                        loadTrash();
                    }).catch(function (e) { U.toast('删除失败: ' + e.message); });
                });
            });

            U.$('dmTrashRefresh').addEventListener('click', loadTrash);
            U.$('dmRestoreAllBtn').addEventListener('click', function () {
                if (!confirm('确认恢复隔离区中的全部文件到原路径？')) return;
                restore('');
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
        loadTrash: loadTrash
    };
})(window);
