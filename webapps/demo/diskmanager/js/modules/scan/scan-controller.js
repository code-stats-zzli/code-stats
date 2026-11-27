/* 扫描分析控制器：只读报告渲染（分类 / 大文件 / 垃圾文件）+ 结果多选下载/删除 */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    // 扫描结果独立选择集（与检索视图的 selection 隔离，避免互相污染）
    var scanSelection = new Set();

    function renderCategories(cats) {
        var host = U.$('dmCategoryList');
        host.innerHTML = '';
        if (!cats || !cats.length) { host.innerHTML = '<div class="dm-scan-note">无数据</div>'; return; }
        cats.forEach(function (c) {
            var row = document.createElement('div');
            row.className = 'dm-cat-row';
            var pct = Number(c.percent) || 0;
            row.innerHTML =
                '<span class="label">' + U.esc(c.category) + '</span>' +
                '<span class="bar"><span style="width:' + Math.max(1, pct) + '%"></span></span>' +
                '<span class="val">' + c.count + ' 个 · ' + U.size(c.size) + ' · ' + pct + '%</span>';
            host.appendChild(row);
        });
    }

    /** 渲染可勾选的文件列表。tick(path) 用于把勾选状态同步到 scanSelection */
    function renderFileList(host, files, emptyMsg) {
        host.innerHTML = '';
        if (!files || !files.length) { host.innerHTML = '<div class="dm-scan-note">' + emptyMsg + '</div>'; return; }
        files.forEach(function (f) {
            var row = document.createElement('div');
            var checked = scanSelection.has(f.path);
            row.className = 'dm-file-row' + (checked ? ' selected' : '');
            row.innerHTML =
                '<input type="checkbox" class="dm-row-check" data-path="' + U.esc(f.path) + '"' + (checked ? ' checked' : '') + '>' +
                '<div class="info">' +
                '<div class="n">' + U.esc(f.name) + '</div>' +
                '<div class="m">' + U.size(f.size) + ' · ' + U.esc(f.reason || f.category) + ' · ' + U.esc(f.path) + '</div>' +
                '</div>';
            var cb = row.querySelector('.dm-row-check');
            function toggle() {
                var path = cb.getAttribute('data-path');
                if (cb.checked) scanSelection.add(path); else scanSelection.delete(path);
                row.classList.toggle('selected', cb.checked);
                syncSelectionInfo();
            }
            cb.addEventListener('change', toggle);
            // 整行点击也能勾选（点复选框本身时不再重复触发）
            row.addEventListener('click', function (ev) {
                if (ev.target === cb) return;
                cb.checked = !cb.checked;
                toggle();
            });
            host.appendChild(row);
        });
    }

    function syncSelectionInfo() {
        var n = scanSelection.size;
        U.$('dmScanSelectionInfo').textContent = '扫描结果已选 ' + n + ' 项（大文件 / 垃圾文件可混合勾选）';
        U.$('dmScanDownloadBtn').disabled = n === 0;
        U.$('dmScanDeleteBtn').disabled = n === 0;
    }

    /** 从报告和列表中移除已成功移入隔离区的路径 */
    function removeMovedFromReport(movedPaths) {
        var r = DM.store.get('report');
        if (!r || !movedPaths.length) return;
        var moved = new Set(movedPaths);
        r.largeFiles = (r.largeFiles || []).filter(function (f) { return !moved.has(f.path); });
        r.garbageFiles = (r.garbageFiles || []).filter(function (f) { return !moved.has(f.path); });
        moved.forEach(function (p) { scanSelection.delete(p); });
        DM.store.set('report', r);
        renderFileList(U.$('dmLargeList'), r.largeFiles, '未发现大文件');
        renderFileList(U.$('dmGarbageList'), r.garbageFiles, '未发现疑似垃圾文件');
        syncSelectionInfo();
    }

    function bindBatchActions() {
        U.$('dmScanDownloadBtn').addEventListener('click', function () {
            var paths = Array.from(scanSelection);
            if (!paths.length) { U.toast('请先勾选扫描结果'); return; }
            U.toast('正在打包下载 ' + paths.length + ' 项…');
            DM.services.operate.download(paths, 'diskmanager-scan-' + Date.now() + '.zip')
                .then(function () { U.toast('下载已开始'); })
                .catch(function (e) { U.toast('下载失败: ' + e.message); });
        });

        U.$('dmScanDeleteBtn').addEventListener('click', function () {
            var paths = Array.from(scanSelection);
            if (!paths.length) { U.toast('请先勾选扫描结果'); return; }
            DM.controllers.operate.confirmAndRemove(paths, function (resp) {
                var movedPaths = (resp.moved || []).map(function (m) { return m.originalPath; });
                removeMovedFromReport(movedPaths);
            });
        });
    }

    DM.controllers.scan = {
        init: function () {
            U.$('dmScanBtn').addEventListener('click', this.run.bind(this));
            bindBatchActions();
            syncSelectionInfo();
        },

        run: function () {
            var rootType = DM.store.get('scanDisk') || DM.store.get('selectedDisk');
            if (!rootType) { U.toast('请先选择一个磁盘'); return; }
            var body = {
                rootType: rootType,
                largeThreshold: (Number(U.$('dmLargeThreshold').value) || 100) * 1024 * 1024,
                scanLarge: U.$('dmScanLarge').checked,
                scanGarbage: U.$('dmScanGarbage').checked,
                scanCategory: U.$('dmScanCategory').checked,
                timeLimit: 20000
            };
            U.$('dmScanSummary').textContent = '扫描中（只读，不改动文件）…';
            U.$('dmScanSummary').classList.remove('hidden');
            U.$('dmStatus').textContent = '扫描中';
            var btn = U.$('dmScanBtn');
            btn.disabled = true;
            btn.textContent = '扫描中…';
            DM.services.scan.run(body).then(function (resp) {
                btn.disabled = false;
                btn.textContent = '开始扫描（只读）';
                U.$('dmStatus').textContent = '就绪';
                if (!resp || !resp.success) {
                    U.$('dmScanSummary').textContent = '扫描失败: ' + ((resp && resp.error) || '未知错误');
                    U.toast('扫描失败: ' + ((resp && resp.error) || '未知错误'));
                    return;
                }
                var r = resp.report;
                DM.store.set('report', r);
                scanSelection.clear();
                U.$('dmScanSummary').innerHTML =
                    '<span>范围 <b>' + U.esc(r.scope) + '</b></span>' +
                    '<span>文件 <b>' + r.scannedFiles + '</b></span>' +
                    '<span>目录 <b>' + r.scannedDirs + '</b></span>' +
                    '<span>总大小 <b>' + U.size(r.totalSize) + '</b></span>' +
                    '<span>耗时 <b>' + r.elapsedMs + 'ms</b></span>' +
                    (r.truncated ? '<span style="color:var(--dm-warn)">已截断（达到上限）</span>' : '');
                renderCategories(r.categories);
                renderFileList(U.$('dmLargeList'), r.largeFiles, '未发现大文件');
                renderFileList(U.$('dmGarbageList'), r.garbageFiles, '未发现疑似垃圾文件');
                syncSelectionInfo();
                U.$('dmStatus').textContent = '就绪';
                U.toast('扫描完成：' + r.scannedFiles + ' 个文件');
            }).catch(function (e) {
                btn.disabled = false;
                btn.textContent = '开始扫描（只读）';
                U.$('dmScanSummary').textContent = '扫描异常: ' + e.message;
                U.$('dmStatus').textContent = '就绪';
            });
        }
    };
})(window);
