/* 导出功能：元素编辑器 + 生成下载 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util, S = OS.services;

    var TYPES = {
        title: '标题', heading: '小标题', paragraph: '段落',
        list: '列表', table: '表格', code: '代码块', quote: '引用'
    };

    function ExportController() {}

    ExportController.prototype.init = function () {
        var self = this;

        // 添加元素菜单
        U.$('osAddMenuBtn').addEventListener('click', function (e) {
            e.stopPropagation();
            var menu = U.$('osAddMenu');
            menu.hidden = !menu.hidden;
        });
        document.addEventListener('click', function () { U.$('osAddMenu').hidden = true; });
        U.$('osAddMenu').addEventListener('click', function (e) {
            var btn = e.target.closest('[data-add]');
            if (!btn) return;
            self.addBlock(btn.getAttribute('data-add'));
            U.$('osAddMenu').hidden = true;
        });

        U.$('osClearBlocks').addEventListener('click', function () {
            OS.store.set('blocks', []);
            self.renderBlocks();
        });

        // 目标格式下拉
        U.$('osExportBtn').addEventListener('click', function () { self.doExport(false); });
        U.$('osPreviewBtn').addEventListener('click', function () { self.doExport(true); });

        this.renderBlocks();
    };

    ExportController.prototype.addBlock = function (type) {
        var b = { type: type, text: '', level: 2, items: [], rows: [['列1', '列2'], ['', '']], headerRow: true };
        if (type === 'heading') b.text = '小标题';
        if (type === 'list') b.items = ['第一项', '第二项'];
        if (type === 'paragraph') b.text = '在这里输入段落内容。';
        OS.store.get('blocks').push(b);
        this.renderBlocks();
    };

    ExportController.prototype.renderBlocks = function () {
        var self = this;
        var blocks = OS.store.get('blocks');
        var host = U.$('osBlockList');
        U.$('osBlockCount').textContent = blocks.length + ' 个元素';
        if (!blocks.length) {
            host.innerHTML = '<div class="os-empty">还没有元素<br>点击右上角「+ 添加元素」开始编排文档</div>';
            return;
        }
        host.innerHTML = '';
        blocks.forEach(function (b, idx) {
            var el = document.createElement('div');
            el.className = 'os-block';
            var head = document.createElement('div');
            head.className = 'os-block-head';
            head.innerHTML = '<span class="os-block-type">' + U.esc(TYPES[b.type] || b.type) + '</span>' +
                '<button class="os-block-del" title="删除">×</button>';
            head.querySelector('.os-block-del').addEventListener('click', function () {
                blocks.splice(idx, 1);
                self.renderBlocks();
            });
            el.appendChild(head);
            self.renderBlockBody(el, b, idx);
            host.appendChild(el);
        });
    };

    ExportController.prototype.renderBlockBody = function (el, b, idx) {
        var self = this;
        if (b.type === 'heading') {
            var row = document.createElement('div');
            row.className = 'os-block-row';
            row.innerHTML = '<select>' + [1, 2, 3, 4, 5, 6].map(function (n) {
                return '<option value="' + n + '"' + (b.level === n ? ' selected' : '') + '>H' + n + '</option>';
            }).join('') + '</select><input type="text" value="' + U.esc(b.text) + '" placeholder="标题文字">';
            row.querySelector('select').addEventListener('change', function () { b.level = +this.value; });
            row.querySelector('input').addEventListener('input', function () { b.text = this.value; });
            el.appendChild(row);
        } else if (b.type === 'list') {
            var ta = document.createElement('textarea');
            ta.rows = 3;
            ta.value = (b.items || []).join('\n');
            ta.placeholder = '每行一项';
            ta.addEventListener('input', function () { b.items = this.value.split('\n').filter(function (s) { return s.trim(); }); });
            el.appendChild(ta);
        } else if (b.type === 'table') {
            var wrap = document.createElement('div');
            (b.rows || []).forEach(function (row, r) {
                var line = document.createElement('div');
                line.className = 'os-block-row';
                row.forEach(function (cell, c) {
                    var inp = document.createElement('input');
                    inp.type = 'text';
                    inp.value = cell;
                    inp.addEventListener('input', function () { b.rows[r][c] = this.value; });
                    line.appendChild(inp);
                });
                var add = document.createElement('button');
                add.className = 'os-btn os-btn-sm';
                add.textContent = '+';
                add.addEventListener('click', function () { b.rows[r].push(''); self.renderBlocks(); });
                line.appendChild(add);
                wrap.appendChild(line);
            });
            var addRow = document.createElement('button');
            addRow.className = 'os-btn os-btn-ghost os-btn-sm';
            addRow.textContent = '+ 添加行';
            addRow.style.marginTop = '4px';
            addRow.addEventListener('click', function () {
                var cols = b.rows[0] ? b.rows[0].length : 2;
                b.rows.push(new Array(cols).fill(''));
                self.renderBlocks();
            });
            var headChk = document.createElement('label');
            headChk.style.cssText = 'display:flex;align-items:center;gap:6px;font-size:11px;margin-top:6px;color:var(--os-ink-2)';
            headChk.innerHTML = '<input type="checkbox"' + (b.headerRow ? ' checked' : '') + '> 首行为表头';
            headChk.querySelector('input').addEventListener('change', function () { b.headerRow = this.checked; });
            wrap.appendChild(addRow);
            wrap.appendChild(headChk);
            el.appendChild(wrap);
        } else {
            var text = document.createElement('textarea');
            text.rows = b.type === 'code' ? 4 : 3;
            text.value = b.text || '';
            text.placeholder = '输入内容…';
            text.addEventListener('input', function () { b.text = this.value; });
            el.appendChild(text);
        }
    };

    ExportController.prototype.doExport = function (preview) {
        var self = this;
        var target = U.$('osExportTarget').value || 'html';
        var payload = {
            target: target,
            title: U.$('osDocTitle').value || '文档',
            fileName: U.$('osFileName').value || '',
            blocks: OS.store.get('blocks'),
            options: {
                font: U.$('osExportFont').value || '微软雅黑',
                fontSize: +U.$('osExportFontSize').value || 11
            }
        };
        if (!payload.blocks.length) { OS.bus.emit(OS.Events.TOAST, '请先添加至少一个元素'); return; }
        var btn = preview ? U.$('osPreviewBtn') : U.$('osExportBtn');
        btn.disabled = true;
        var result = U.$('osExportResult');
        result.hidden = false;
        result.className = 'os-result';
        result.textContent = '正在生成 ' + target.toUpperCase() + ' …';

        S.export.exportDoc(payload).then(function (resp) {
            btn.disabled = false;
            if (!resp.success) {
                result.className = 'os-result error';
                result.textContent = '生成失败：' + (resp.error || '未知错误');
                return;
            }
            if (preview && resp.text !== undefined) {
                U.$('osPreview').hidden = false;
                U.$('osPreview').textContent = resp.text;
            }
            var url = S.export.downloadUrl(resp);
            result.innerHTML = '✓ 已生成 <b>' + U.esc(resp.fileName || '') + '</b>（' +
                (resp.size || 0) + ' 字节）<br>' +
                (url ? '<a href="' + url + '" download>点击下载文件</a>' : '（文本结果见下方预览）');
            if (!preview && url) {
                var a = document.createElement('a');
                a.href = url;
                a.download = resp.fileName || 'document.' + target;
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
            }
        }).catch(function (e) {
            btn.disabled = false;
            result.className = 'os-result error';
            result.textContent = '生成异常：' + e.message;
        });
    };

    OS.controllers.export = new ExportController();
})(window);
