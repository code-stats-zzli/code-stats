/* 检索控制器：表单 → 请求 → 结果表 → 多选 */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    function renderTable(files) {
        var body = U.$('dmFileBody');
        if (!files.length) {
            body.innerHTML = '<tr class="dm-empty"><td colspan="6">没有匹配的文件（可尝试放宽条件）</td></tr>';
            return;
        }
        var sel = DM.store.get('selection');
        body.innerHTML = '';
        files.forEach(function (f) {
            var tr = document.createElement('tr');
            tr.innerHTML =
                '<td class="col-check"><input type="checkbox" class="dm-row-check" data-path="' + U.esc(f.path) + '"' + (sel.has(f.path) ? ' checked' : '') + '></td>' +
                '<td class="col-name">' + U.esc(f.name) + '</td>' +
                '<td class="col-cat"><span class="dm-cat-tag">' + U.esc(f.category) + '</span></td>' +
                '<td class="col-size">' + U.size(f.size) + '</td>' +
                '<td class="col-time">' + U.time(f.modified) + '</td>' +
                '<td class="col-path" title="' + U.esc(f.path) + '">' + U.esc(f.path) + '</td>';
            // 整行点击也能勾选，避免只能点小复选框
            tr.addEventListener('click', function (ev) {
                if (ev.target && ev.target.tagName === 'INPUT') return;
                var cb = tr.querySelector('.dm-row-check');
                if (!cb) return;
                cb.checked = !cb.checked;
                DM.store.toggleSelection(cb.getAttribute('data-path'));
            });
            body.appendChild(tr);
        });

        U.qsa('.dm-row-check').forEach(function (cb) {
            cb.addEventListener('change', function () {
                DM.store.toggleSelection(cb.getAttribute('data-path'));
            });
        });
    }

    DM.controllers.search = {
        init: function () {
            var self = this;
            U.$('dmSearchBtn').addEventListener('click', function () { self.search(); });
            U.$('dmKeyword').addEventListener('keydown', function (e) {
                if (e.key === 'Enter') self.search();
            });
            U.$('dmSelectAll').addEventListener('change', function (e) {
                var files = DM.store.get('files');
                if (e.target.checked) {
                    files.forEach(function (f) { DM.store.get('selection').add(f.path); });
                } else {
                    DM.store.clearSelection();
                }
                renderTable(files);
                DM.bus.emit(DM.Events.SELECTION_CHANGED, DM.store.get('selection'));
            });
            DM.bus.on(DM.Events.DISKS_LOADED, function () {
                U.$('dmResultInfo').textContent = '已就绪，输入关键字检索';
            });
        },

        search: function () {
            var rootType = DM.store.get('selectedDisk');
            if (!rootType) { U.toast('请先选择一个磁盘'); return; }
            var keyword = U.$('dmKeyword').value.trim();
            var ext = U.$('dmExt').value.trim();
            var minSize = U.$('dmSortSize').value;
            // 关键字可留空：只要给了扩展名或体积条件，就按条件浏览
            if (!keyword && !ext && !minSize) {
                U.toast('请输入关键字，或指定扩展名 / 体积条件');
                return;
            }
            var params = {
                rootType: rootType,
                keyword: keyword,
                ext: ext,
                minSize: minSize,
                nameOnly: U.$('dmNameOnly').checked ? 'true' : 'false',
                limit: 500,
                timeLimit: 10000
            };
            var btn = U.$('dmSearchBtn');
            btn.disabled = true;
            btn.textContent = '检索中…';
            U.$('dmResultInfo').textContent = '检索中，请稍候…';
            U.$('dmStatus').textContent = '检索中';
            DM.services.search.query(params).then(function (resp) {
                btn.disabled = false;
                btn.textContent = '检索';
                U.$('dmStatus').textContent = '就绪';
                if (!resp || !resp.success) {
                    U.$('dmResultInfo').textContent = '检索失败';
                    U.toast('检索失败: ' + ((resp && resp.error) || '未知错误'));
                    return;
                }
                var files = resp.files || [];
                DM.store.set('files', files);
                DM.store.clearSelection();
                U.$('dmSelectAll').checked = false;
                renderTable(files);
                U.$('dmResultInfo').textContent =
                    '找到 ' + resp.count + ' 项 · 扫描 ' + resp.scanned + ' 项 · 跳过 ' + resp.skipped +
                    ' · 耗时 ' + resp.elapsedMs + 'ms' + (resp.truncated ? '（达到时间/数量上限，结果可能不完整）' : '');
            }).catch(function (e) {
                btn.disabled = false;
                btn.textContent = '检索';
                U.$('dmResultInfo').textContent = '检索异常';
                U.$('dmStatus').textContent = '就绪';
                U.toast('检索异常: ' + e.message);
            });
        },

        renderTable: renderTable
    };
})(window);
