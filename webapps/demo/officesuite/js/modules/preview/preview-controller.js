/* 预览控制器：目录树选择 → 请求 SuiteDoc→HTML → iframe 渲染 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util;

    function PreviewController() {
        this.tree = new OS.previewTree('pvTree', this.onSelect.bind(this));
    }

    PreviewController.prototype.init = function () {
        var self = this;
        // 根类型切换
        U.$('pvRootType').addEventListener('change', function () {
            self.tree.setRootType(this.value);
            self.resetStage();
            self.tree.load();
        });
        // 刷新目录
        U.$('pvRefreshBtn').addEventListener('click', function () { self.tree.load(); });
        // 新窗口打开当前预览 HTML
        U.$('pvOpenBtn').addEventListener('click', function () {
            var html = OS.store.get('previewHtml');
            if (!html) return;
            var blob = new Blob([html], { type: 'text/html;charset=utf-8' });
            window.open(URL.createObjectURL(blob), '_blank');
        });

        // 能力清单：填充可预览格式，过滤目录树
        OS.services.preview.capabilities().then(function (resp) {
            if (resp && resp.success) {
                var exts = (resp.formats || []).map(function (f) { return f.ext; });
                self.tree.setExts(exts);
                U.$('pvCapSummary').textContent = '支持 ' + exts.length + ' 种格式预览';
            } else {
                U.$('pvCapSummary').textContent = '能力加载失败';
            }
            self.tree.load();
        }).catch(function (e) {
            U.$('pvCapSummary').textContent = '能力加载异常';
            self.tree.load();
        });
    };

    PreviewController.prototype.onSelect = function (rootType, path, name) {
        var self = this;
        U.$('pvDocTitle').textContent = name;
        U.$('pvDocMeta').textContent = '正在生成预览…';
        U.$('pvPlaceholder').hidden = true;
        U.$('pvFrame').hidden = true;

        OS.services.preview.render(rootType, path).then(function (resp) {
            if (!resp || !resp.success) {
                self.showError((resp && resp.error) || '未知错误');
                return;
            }
            // 用 srcdoc 渲染后端生成的自包含 HTML，无需任何 JS 依赖
            var frame = U.$('pvFrame');
            frame.srcdoc = resp.html;
            frame.hidden = false;
            OS.store.set('previewHtml', resp.html);

            var meta = '格式：' + (resp.format || '').toUpperCase();
            if (resp.blocks) meta += ' · 内容块：' + resp.blocks;
            if (resp.mode === 'text') meta += ' · 纯文本';
            var m = resp.meta || {};
            if (m.pages) meta += ' · 页数：' + m.pages;
            U.$('pvDocMeta').textContent = meta;
            var badge = U.$('pvFormatBadge');
            badge.textContent = (resp.format || '').toUpperCase();
            badge.hidden = false;
            U.$('pvOpenBtn').hidden = false;
        }).catch(function (e) {
            self.showError(e.message);
        });
    };

    PreviewController.prototype.showError = function (msg) {
        U.$('pvDocMeta').textContent = '预览失败';
        U.$('pvFrame').hidden = true;
        U.$('pvPlaceholder').hidden = false;
        U.$('pvPlaceholder').querySelector('p').textContent = '无法预览该文件';
        U.$('pvPlaceholder').querySelector('span').textContent = msg;
        OS.bus.emit(OS.Events.TOAST, '预览失败：' + msg);
    };

    PreviewController.prototype.resetStage = function () {
        U.$('pvDocTitle').textContent = '预览';
        U.$('pvDocMeta').textContent = '从左侧目录选择一个文档开始预览';
        U.$('pvFrame').hidden = true;
        U.$('pvPlaceholder').hidden = false;
        U.$('pvPlaceholder').querySelector('p').textContent = '选择左侧目录中的文档';
        U.$('pvPlaceholder').querySelector('span').textContent = '支持 Word / Excel / PPT / PDF / HTML / Markdown / TXT';
        U.$('pvFormatBadge').hidden = true;
        U.$('pvOpenBtn').hidden = true;
        OS.store.set('previewHtml', null);
    };

    OS.controllers = OS.controllers || {};
    OS.controllers.preview = new PreviewController();
})(window);
