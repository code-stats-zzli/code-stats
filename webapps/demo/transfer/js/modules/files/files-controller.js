/* 文件清单控制器：工作目录卡片 + 文件表 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    function dirData(configured) {
        var dirs = TR.store.get('dirs') || [];
        for (var i = 0; i < dirs.length; i++) {
            if (dirs[i].configured === configured) return dirs[i];
        }
        return null;
    }

    function renderDirs() {
        var host = U.$('trDirList');
        if (!host) return;
        var cfg = TR.store.get('config') || {};
        var dirs = cfg.workDirs || [];
        U.$('trDirCount').textContent = '(' + dirs.length + ')';
        host.innerHTML = '';
        if (!dirs.length) {
            host.innerHTML = '<div class="tr-side-foot">尚未配置工作目录</div>';
            return;
        }
        dirs.forEach(function (raw) {
            var data = dirData(raw);
            var card = document.createElement('div');
            card.className = 'tr-dir-card' + (data && !data.exists ? ' missing' : '');
            var count = data ? data.fileCount : 0;
            var size = data ? data.totalSize : 0;
            card.innerHTML =
                '<div class="p">' + U.esc(raw) + '</div>' +
                '<div class="m"><span>' + (data && !data.exists ? '<span style="color:var(--tr-err)">目录不存在</span>'
                    : count + ' 个文件 · ' + U.size(size)) + '</span>' +
                '<button class="tr-btn tr-btn-ghost tr-btn-sm">移除</button></div>';
            card.querySelector('button').addEventListener('click', function () {
                if (!confirm('从工作目录移除 ' + raw + '？（不会删除磁盘文件）')) return;
                TR.controllers.config.removeDir(raw);
                TR.controllers.config.save();
            });
            host.appendChild(card);
        });
    }

    function renderTable() {
        var body = U.$('trFileBody');
        var dirs = TR.store.get('dirs') || [];
        var keyword = (U.$('trFileFilter').value || '').trim().toLowerCase();
        var rows = [];
        dirs.forEach(function (d) {
            (d.files || []).forEach(function (f) {
                if (keyword && f.name.toLowerCase().indexOf(keyword) < 0
                        && (f.relPath || '').toLowerCase().indexOf(keyword) < 0) return;
                rows.push({ dir: d.configured, f: f });
            });
        });
        rows.sort(function (a, b) { return (b.f.modified || 0) - (a.f.modified || 0); });

        var totalFiles = 0, totalSize = 0;
        dirs.forEach(function (d) { totalFiles += d.fileCount || 0; totalSize += d.totalSize || 0; });
        U.$('trFileSummary').textContent = '共 ' + totalFiles + ' 个文件 · ' + U.size(totalSize)
            + (rows.length > 500 ? ' · 仅显示最近 500 条' : '');

        body.innerHTML = '';
        if (!rows.length) {
            body.innerHTML = '<tr class="tr-empty"><td colspan="5">没有文件</td></tr>';
            return;
        }
        rows.slice(0, 500).forEach(function (r) {
            var tr = document.createElement('tr');
            tr.innerHTML =
                '<td class="col-dir">' + U.esc(r.dir) + '</td>' +
                '<td class="col-name">' + U.esc(r.f.name) + '</td>' +
                '<td class="col-size">' + U.size(r.f.size) + '</td>' +
                '<td class="col-time">' + U.time(r.f.modified) + '</td>' +
                '<td class="col-path">' + U.esc(r.f.relPath || r.f.name) + '</td>';
            body.appendChild(tr);
        });
    }

    TR.controllers.files = {
        init: function () {
            var self = this;
            U.$('trRefreshFiles').addEventListener('click', function () { self.load(); });
            U.$('trFileFilter').addEventListener('input', renderTable);
        },

        load: function () {
            return TR.services.files.load().then(function (resp) {
                if (!resp || !resp.success) {
                    U.toast('文件清单加载失败: ' + ((resp && resp.error) || '未知错误'));
                    return;
                }
                TR.store.set('dirs', resp.dirs || []);
                renderDirs();
                renderTable();
                TR.bus.emit(TR.Events.FILES_LOADED, resp);
            }).catch(function (e) {
                U.toast('文件清单异常: ' + e.message);
            });
        },

        renderDirs: renderDirs,
        renderTable: renderTable
    };
})(window);
