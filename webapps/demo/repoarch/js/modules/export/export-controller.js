/* RepoArch · modules/export/export-controller.js
 * 格式选择、导出下载、内容预览。
 */
(function (RA) {
    'use strict';
    var MIME = { json: 'application/json', mermaid: 'text/plain', graphviz: 'text/plain', html: 'text/html' };

    function ExportController() {
        this.formats = [
            { key: 'html', ico: 'H', name: '自包含 HTML（单文件，可直接打开）' },
            { key: 'mermaid', ico: 'M', name: 'Mermaid 图（graph LR）' },
            { key: 'graphviz', ico: 'G', name: 'Graphviz DOT' },
            { key: 'json', ico: 'J', name: 'JSON 数据' }
        ];
    }

    ExportController.prototype.init = function () {
        var self = this;
        this._renderFormats();

        document.getElementById('raExportBtn').addEventListener('click', function () { self.exportAndDownload(); });
        document.getElementById('raPreviewBtn').addEventListener('click', function () { self.preview(); });
        RA.bus.on(RA.Events.FORMAT_CHANGED, function () { document.getElementById('raPreview').hidden = true; });
    };

    ExportController.prototype._renderFormats = function () {
        var self = this;
        var el = document.getElementById('raFormatList');
        el.innerHTML = this.formats.map(function (f) {
            return '<div class="ra-format' + (f.key === RA.store.format ? ' is-active' : '') + '" data-fmt="' + f.key + '">' +
                '<span class="ra-format-ico">' + f.ico + '</span>' +
                '<span class="ra-format-name">' + f.name + '</span></div>';
        }).join('');
        Array.prototype.forEach.call(el.querySelectorAll('.ra-format'), function (item) {
            item.addEventListener('click', function () { self.pick(item.getAttribute('data-fmt')); });
        });
    };

    ExportController.prototype.pick = function (fmt) {
        RA.store.format = fmt;
        Array.prototype.forEach.call(document.querySelectorAll('.ra-format'), function (item) {
            item.classList.toggle('is-active', item.getAttribute('data-fmt') === fmt);
        });
        RA.bus.emit(RA.Events.FORMAT_CHANGED, fmt);
    };

    ExportController.prototype._doExport = function () {
        if (!RA.store.graph) { RA.util.toast('请先执行扫描'); return null; }
        return RA.services.export.run(RA.store.graph, RA.store.format);
    };

    ExportController.prototype.exportAndDownload = function () {
        var p = this._doExport();
        if (!p) return;
        RA.util.setStatus('导出中…', 'busy');
        p.then(function (res) {
            RA.util.download(res.data.filename, res.data.content, MIME[res.data.format] || 'text/plain');
            RA.util.setStatus('已导出', 'ok');
            RA.util.toast('已下载：' + res.data.filename);
        }).catch(function (e) {
            RA.util.setStatus('导出失败', 'error');
            RA.util.toast('导出失败：' + e.message);
        });
    };

    ExportController.prototype.preview = function () {
        var p = this._doExport();
        if (!p) return;
        p.then(function (res) {
            var box = document.getElementById('raPreview');
            var text = res.data.content;
            box.textContent = text.length > 20000 ? text.substring(0, 20000) + '\n…（已截断预览）' : text;
            box.hidden = false;
        }).catch(function (e) { RA.util.toast('预览失败：' + e.message); });
    };

    RA.controllers.export = new ExportController();
})(window.RA);
