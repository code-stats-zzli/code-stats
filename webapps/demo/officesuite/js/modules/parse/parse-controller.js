/* 解析功能：上传文件 + 结构化结果预览 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util, S = OS.services;

    var selected = null;

    function ParseController() {}

    ParseController.prototype.init = function () {
        var self = this;
        var drop = U.$('osParseDrop');
        var input = U.$('osParseFile');

        drop.addEventListener('click', function () { input.click(); });
        input.addEventListener('change', function () {
            if (input.files[0]) self.selectFile(input.files[0]);
        });
        ['dragenter', 'dragover'].forEach(function (e) {
            drop.addEventListener(e, function (ev) { ev.preventDefault(); drop.classList.add('dragover'); });
        });
        ['dragleave', 'drop'].forEach(function (e) {
            drop.addEventListener(e, function (ev) { ev.preventDefault(); drop.classList.remove('dragover'); });
        });
        drop.addEventListener('drop', function (ev) {
            if (ev.dataTransfer.files[0]) self.selectFile(ev.dataTransfer.files[0]);
        });

        U.$('osParseBtn').addEventListener('click', function () { self.doParse(); });
    };

    ParseController.prototype.selectFile = function (file) {
        selected = file;
        U.$('osParseFileInfo').textContent = file.name + '（' + Math.round(file.size / 1024) + ' KB）';
        var src = U.$('osParseSource');
        var ext = U.ext(file.name);
        if (src.querySelector('option[value="' + ext + '"]')) src.value = ext;
    };

    ParseController.prototype.doParse = function () {
        var self = this;
        if (!selected) { OS.bus.emit(OS.Events.TOAST, '请先选择要解析的文件'); return; }
        var btn = U.$('osParseBtn');
        btn.disabled = true;
        btn.textContent = '解析中…';
        var result = U.$('osParseResult');
        result.hidden = false;
        U.$('osParseMeta').textContent = '正在解析 ' + selected.name + ' …';
        U.$('osParseBlocks').innerHTML = '';

        S.parse.parseFile(selected, U.$('osParseSource').value).then(function (resp) {
            btn.disabled = false;
            btn.textContent = '开始解析';
            if (!resp.success) {
                U.$('osParseMeta').textContent = '解析失败：' + (resp.error || '未知错误');
                return;
            }
            self.renderDoc(resp.doc);
        }).catch(function (e) {
            btn.disabled = false;
            btn.textContent = '开始解析';
            U.$('osParseMeta').textContent = '解析异常：' + e.message;
        });
    };

    ParseController.prototype.renderDoc = function (doc) {
        if (!doc) return;
        var meta = U.$('osParseMeta');
        meta.innerHTML = '<span>标题：<b>' + U.esc(doc.title) + '</b></span>' +
            '<span>源格式：<b>' + U.esc(doc.sourceFormat) + '</b></span>' +
            '<span>内容块：<b>' + (doc.blocks || []).length + '</b></span>' +
            Object.keys(doc.meta || {}).map(function (k) {
                return '<span>' + U.esc(k) + '：<b>' + U.esc(doc.meta[k]) + '</b></span>';
            }).join('');
        var host = U.$('osParseBlocks');
        host.innerHTML = '';
        (doc.blocks || []).forEach(function (b) {
            var el = document.createElement('div');
            el.className = 'os-pb';
            el.innerHTML = '<span class="os-pb-tag">' + U.esc(b.type) + '</span>';
            if (b.type === 'heading' || b.type === 'title') {
                el.appendChild(document.createTextNode('H' + (b.level || 1) + ' · ' + (b.text || '')));
            } else if (b.type === 'list') {
                el.appendChild(document.createTextNode((b.items || []).join('；')));
            } else if (b.type === 'table') {
                var table = document.createElement('table');
                table.className = 'os-pb-table';
                (b.rows || []).forEach(function (row, r) {
                    var tr = document.createElement('tr');
                    row.forEach(function (cell) {
                        var td = document.createElement(r === 0 && b.headerRow ? 'th' : 'td');
                        td.textContent = cell;
                        tr.appendChild(td);
                    });
                    table.appendChild(tr);
                });
                el.appendChild(table);
            } else {
                el.appendChild(document.createTextNode(b.text || ''));
            }
            host.appendChild(el);
        });
    };

    OS.controllers.parse = new ParseController();
})(window);
