/* 目录树：按目录浏览文件，点击文档触发预览 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util;

    // 可预览的扩展名（与后端 capabilities 对应；未加载能力时作为兜底）
    var DEFAULT_EXTS = ['docx', 'xlsx', 'pptx', 'pdf', 'html', 'md', 'txt'];

    function PreviewTree(hostId, onSelect) {
        this.host = U.$(hostId);
        this.onSelect = onSelect;
        this.rootType = 'local';
        this.exts = DEFAULT_EXTS.slice();
        this.selectedPath = null;
        this.expanded = {}; // path -> true
    }

    PreviewTree.prototype.setRootType = function (rt) {
        this.rootType = rt;
        this.expanded = {};
        this.selectedPath = null;
    };

    PreviewTree.prototype.setExts = function (exts) {
        if (exts && exts.length) this.exts = exts;
    };

    PreviewTree.prototype.load = function () {
        var self = this;
        this.host.innerHTML = '<div class="pv-tree-empty">加载中…</div>';
        OS.services.preview.tree(this.rootType, '').then(function (resp) {
            if (!resp || resp.success === false) {
                self.host.innerHTML = '<div class="pv-tree-empty">目录加载失败：' +
                    U.esc((resp && resp.error) || '未知错误') + '</div>';
                return;
            }
            // /files/api/tree 直接返回节点对象（name/path/type/hasChildren/children）
            var root = resp.data || resp;
            self.host.innerHTML = '';
            if (!root || !root.children || !root.children.length) {
                self.host.innerHTML = '<div class="pv-tree-empty">该目录为空</div>';
                return;
            }
            root.children.forEach(function (child) { self._renderNode(child, self.host, 0); });
        }).catch(function (e) {
            self.host.innerHTML = '<div class="pv-tree-empty">目录加载异常：' + U.esc(e.message) + '</div>';
        });
    };

    PreviewTree.prototype._renderNode = function (node, host, depth) {
        var self = this;
        if (node.type === 'directory' && !self._visibleHasDoc(node)) return;
        if (node.type === 'file' && !self._isPreviewable(node.name)) return;

        var row = document.createElement('div');
        row.className = 'pv-tree-row';
        row.style.paddingLeft = (10 + depth * 16) + 'px';

        if (node.type === 'directory') {
            var arrow = document.createElement('span');
            arrow.className = 'pv-tree-arrow' + (self.expanded[node.path] ? ' open' : '');
            arrow.textContent = '▸';
            row.appendChild(arrow);
            var icon = document.createElement('span');
            icon.className = 'pv-tree-icon dir';
            icon.textContent = '▣';
            row.appendChild(icon);
            var name = document.createElement('span');
            name.className = 'pv-tree-name';
            name.textContent = node.name;
            row.appendChild(name);
            row.addEventListener('click', function () {
                var isOpen = !!self.expanded[node.path];
                if (isOpen) { delete self.expanded[node.path]; }
                else { self.expanded[node.path] = true; if (!node.children) node.children = null; }
                self.load();
            });
            // 展开时递归加载子节点
            if (self.expanded[node.path]) {
                host.appendChild(row);
                self._loadChildren(node, host, depth);
                return;
            }
        } else {
            var spacer = document.createElement('span');
            spacer.className = 'pv-tree-arrow';
            row.appendChild(spacer);
            var ficon = document.createElement('span');
            ficon.className = 'pv-tree-icon file';
            ficon.textContent = self._extIcon(node.name);
            row.appendChild(ficon);
            var fname = document.createElement('span');
            fname.className = 'pv-tree-name';
            fname.textContent = node.name;
            row.appendChild(fname);
            if (self.selectedPath === node.path) row.classList.add('selected');
            row.addEventListener('click', function () {
                self.selectedPath = node.path;
                self.host.querySelectorAll('.pv-tree-row').forEach(function (r) { r.classList.remove('selected'); });
                row.classList.add('selected');
                self.onSelect(self.rootType, node.path, node.name);
            });
        }
        host.appendChild(row);
    };

    PreviewTree.prototype._loadChildren = function (node, host, depth) {
        var self = this;
        if (node.children && node.children.length) {
            node.children.forEach(function (c) { self._renderNode(c, host, depth + 1); });
            return;
        }
        OS.services.preview.tree(this.rootType, node.path).then(function (resp) {
            var root = resp && (resp.data || resp);
            var children = (root && root.children) || [];
            children.forEach(function (c) { self._renderNode(c, host, depth + 1); });
        }).catch(function () {});
    };

    /** 目录是否含可预览文件（含子目录，浅层判断即可避免空目录刷屏） */
    PreviewTree.prototype._visibleHasDoc = function (dir) {
        var self = this;
        var children = dir.children || [];
        for (var i = 0; i < children.length; i++) {
            var c = children[i];
            if (c.type === 'file' && self._isPreviewable(c.name)) return true;
            if (c.type === 'directory' && self.expanded[c.path]) return true;
        }
        // 未加载 children 的目录默认保留（点开后再判断）
        return children.length === 0;
    };

    PreviewTree.prototype._isPreviewable = function (name) {
        if (!name) return false;
        var dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        var ext = name.substring(dot + 1).toLowerCase();
        return this.exts.indexOf(ext) >= 0;
    };

    PreviewTree.prototype._extIcon = function (name) {
        var dot = name.lastIndexOf('.');
        var ext = dot > 0 ? name.substring(dot + 1).toLowerCase() : '';
        var map = { docx: 'W', xlsx: 'X', pptx: 'P', pdf: 'F', html: 'H', md: 'M', txt: 'T' };
        return map[ext] || '·';
    };

    OS.previewTree = PreviewTree;
})(window);
