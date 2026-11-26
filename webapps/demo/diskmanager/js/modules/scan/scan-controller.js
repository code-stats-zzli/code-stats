/* 扫描分析控制器：只读报告渲染（分类 / 大文件 / 垃圾文件） */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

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

    function renderFileList(host, files, emptyMsg) {
        host.innerHTML = '';
        if (!files || !files.length) { host.innerHTML = '<div class="dm-scan-note">' + emptyMsg + '</div>'; return; }
        files.forEach(function (f) {
            var row = document.createElement('div');
            row.className = 'dm-file-row';
            row.innerHTML =
                '<div class="n">' + U.esc(f.name) + '</div>' +
                '<div class="m">' + U.size(f.size) + ' · ' + U.esc(f.reason || f.category) + ' · ' + U.esc(f.path) + '</div>';
            host.appendChild(row);
        });
    }

    DM.controllers.scan = {
        init: function () {
            U.$('dmScanBtn').addEventListener('click', this.run.bind(this));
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
