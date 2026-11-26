/* 转换功能：先解析再导出，展示两步流程与下载 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util, S = OS.services;

    var selected = null;

    function ConvertController() {}

    ConvertController.prototype.init = function () {
        var self = this;
        var drop = U.$('osConvertDrop');
        var input = U.$('osConvertFile');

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

        U.$('osConvertBtn').addEventListener('click', function () { self.doConvert(); });
    };

    ConvertController.prototype.selectFile = function (file) {
        selected = file;
        U.$('osConvertFileInfo').textContent = file.name + '（' + Math.round(file.size / 1024) + ' KB）';
        var src = U.$('osConvertSource');
        var ext = U.ext(file.name);
        if (src.querySelector('option[value="' + ext + '"]')) src.value = ext;
    };

    ConvertController.prototype.doConvert = function () {
        var self = this;
        if (!selected) { OS.bus.emit(OS.Events.TOAST, '请先选择要转换的文件'); return; }
        var target = U.$('osConvertTarget').value;
        if (!target) { OS.bus.emit(OS.Events.TOAST, '请选择目标格式'); return; }

        var btn = U.$('osConvertBtn');
        btn.disabled = true;
        btn.textContent = '转换中…';
        var flow = U.$('osConvertFlow');
        var result = U.$('osConvertResult');
        flow.hidden = false;
        result.hidden = false;
        result.className = 'os-result';
        result.textContent = '正在处理…';
        U.$('osFlowParse').textContent = '解析中…';
        U.$('osFlowExport').textContent = '等待中';
        U.$('osFlowExportStep').classList.remove('done');

        S.convert.convertFile(selected, U.$('osConvertSource').value, target, U.$('osConvertTitle').value)
            .then(function (resp) {
                btn.disabled = false;
                btn.textContent = '开始转换';
                if (!resp.success) {
                    U.$('osFlowParse').textContent = '失败';
                    result.className = 'os-result error';
                    result.textContent = '转换失败：' + (resp.error || '未知错误');
                    return;
                }
                var parsed = resp.parsed || {};
                U.$('osFlowParse').textContent = (parsed.sourceFormat || '?') + ' · ' +
                    (parsed.blocks || 0) + ' 个内容块';
                U.$('osFlowExport').textContent = target.toUpperCase() + ' · ' + (resp.size || 0) + ' 字节';
                U.$('osFlowExportStep').classList.add('done');
                var url = S.convert.downloadUrl(resp);
                result.innerHTML = '✓ 转换完成：<b>' + U.esc(resp.fileName || '') + '</b><br>' +
                    (url ? '<a href="' + url + '" download>点击下载</a>' : '');
                if (url) {
                    var a = document.createElement('a');
                    a.href = url;
                    a.download = resp.fileName || ('document.' + target);
                    document.body.appendChild(a);
                    a.click();
                    document.body.removeChild(a);
                }
            }).catch(function (e) {
                btn.disabled = false;
                btn.textContent = '开始转换';
                U.$('osFlowParse').textContent = '异常';
                result.className = 'os-result error';
                result.textContent = '转换异常：' + e.message;
            });
    };

    OS.controllers.convert = new ConvertController();
})(window);
