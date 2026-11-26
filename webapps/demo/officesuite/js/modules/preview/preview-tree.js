/* 目录树：支持项目目录 / 资源目录 / 本机磁盘（逐级展开），点击文档触发预览 */
(function (global) {
    'use strict';
    var OS = global.OS, U = OS.util;

    // 可预览的扩展名（与后端 capabilities 对应；未加载能力时作为兜底）
    var DEFAULT_EXTS = ['docx', 'xlsx', 'pptx', 'pdf', 'html', 'md', 'txt'];

    function PreviewTree(hostId, onSelect) {
        this.host = U.$(hostId);
        this.onSelect = onSelect;
        this.rootType = 'local';      // local / resources / disk
        this.activeDiskRoot = null;   // 选中盘符后的 rootType，形如 disk:C:\
        this.exts = DEFAULT_EXTS.slice();
        this.selectedPath = null;
        this.expanded = {};           // path -> true
    }

    PreviewTree.prototype.setRootType = function (rt) {
        this.rootType = rt;
        this.activeDiskRoot = null;
        this.expanded = {};
        this.selectedPath = null;
    };

    PreviewTree.prototype.setExts = function (exts) {
        if (exts && exts.length) this.exts = exts;
    };

    /** 当前用于请求的 rootType（磁盘模式下为已选盘符） */
    PreviewTree.prototype._requestRootType = function () {
        return this.rootType === 'disk'
            ? (this.activeDiskRoot || 'disk')
            : this.rootType;
    };

    /** 按当前根类型分派目录树请求 */
    PreviewTree.prototype._fetchTree = function (path) {
        var rt = this._requestRootType();
        if (rt.indexOf('disk:') === 0) return OS.services.preview.diskTree(rt, path);
        return OS.services.preview.tree(rt, path);
    };

    PreviewTree.prototype.load = function () {
        // 磁盘根模式且尚未选盘：先列出所有盘符
        if (this.rootType === 'disk' && !this.activeDiskRoot) {
            this._loadDiskRoots();
            return;
        }
        var self = this;
        this.host.innerHTML = '<div class="pv-tree-empty">加载中…</div>';
        this._fetchTree('').then(function (resp) {
            if (!resp || resp.success === false) {
                self.host.innerHTML = '<div class="pv-tree-empty">目录加载失败：' +
                    U.esc((resp && resp.error) || '未知错误') + '</div>';
                return;
            }
            var root = resp.data || resp;
            self.host.innerHTML = '';
            self._renderDiskBackRow();
            if (!root || !root.children || !root.children.length) {
                self.host.innerHTML += '<div class="pv-tree-empty">该目录为空</div>';
                return;
            }
            root.children.forEach(function (child) { self._renderNode(child, self.host, 0); });
        }).catch(function (e) {
            self.host.innerHTML = '<div class="pv-tree-empty">目录加载异常：' + U.esc(e.message) + '</div>';
        });
    };

    /** 列出所有磁盘根 */
    PreviewTree.prototype._loadDiskRoots = function () {
        var self = this;
        this.host.innerHTML = '<div class="pv-tree-empty">读取磁盘列表…</div>';
        OS.services.preview.diskRoots().then(function (resp) {
            if (!resp || resp.success === false) {
                self.host.innerHTML = '<div class="pv-tree-empty">磁盘列表失败：' +
                    U.esc((resp && resp.error) || '未知错误') + '</div>';
                return;
            }
            var roots = resp.roots || [];
            self.host.innerHTML = '';
            var head = document.createElement('div');
            head.className = 'pv-tree-section';
            head.textContent = '本机磁盘（' + roots.length + '）';
            self.host.appendChild(head);
            if (!roots.length) {
                self.host.innerHTML += '<div class="pv-tree-empty">未检测到磁盘</div>';
                return;
            }
            roots.forEach(function (d) { self._renderDiskRow(d); });
        }).catch(function (e) {
            self.host.innerHTML = '<div class="pv-tree-empty">磁盘列表异常：' + U.esc(e.message) + '</div>';
        });
    };

    /** 磁盘行：点击进入该盘根目录 */
    PreviewTree.prototype._renderDiskRow = function (disk) {
        var self = this;
        var row = document.createElement('div');
        row.className = 'pv-tree-row pv-tree-disk';
        row.style.paddingLeft = '10px';

        var arrow = document.createElement('span');
        arrow.className = 'pv-tree-arrow';
        arrow.textContent = '▸';
        row.appendChild(arrow);

        var icon = document.createElement('span');
        icon.className = 'pv-tree-icon dir';
        icon.textContent = '▤';
        row.appendChild(icon);

        var name = document.createElement('span');
        name.className = 'pv-tree-name';
        name.textContent = disk.name;
        row.appendChild(name);

        var size = document.createElement('span');
        size.className = 'pv-tree-size';
        size.textContent = self._fmtSize(disk.usableSpace) + ' 可用';
        row.appendChild(size);

        row.addEventListener('click', function () {
            self.activeDiskRoot = disk.rootType;
            self.expanded = {};
            self.selectedPath = null;
            self.load();
        });
        this.host.appendChild(row);
    };

    /** 已在某个磁盘内：顶部提供"返回磁盘列表" */
    PreviewTree.prototype._renderDiskBackRow = function () {
        if (this.rootType !== 'disk' || !this.activeDiskRoot) return;
        var self = this;
        var row = document.createElement('div');
        row.className = 'pv-tree-row pv-tree-back';
        row.style.paddingLeft = '10px';
        row.innerHTML = '<span class="pv-tree-arrow">◂</span>' +
            '<span class="pv-tree-icon dir">↩</span>' +
            '<span class="pv-tree-name">返回磁盘列表</span>';
        row.addEventListener('click', function () {
            self.activeDiskRoot = null;
            self.expanded = {};
            self.selectedPath = null;
            self._loadDiskRoots();
        });
        this.host.appendChild(row);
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
                self.onSelect(self._requestRootType(), node.path, node.name);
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
        this._fetchTree(node.path).then(function (resp) {
            var root = resp && (resp.data || resp);
            var children = (root && root.children) || [];
            children.forEach(function (c) { self._renderNode(c, host, depth + 1); });
        }).catch(function () {});
    };

    /** 目录是否含可预览文件（浅层判断，避免空目录刷屏） */
    PreviewTree.prototype._visibleHasDoc = function (dir) {
        var self = this;
        var children = dir.children || [];
        for (var i = 0; i < children.length; i++) {
            var c = children[i];
            if (c.type === 'file' && self._isPreviewable(c.name)) return true;
            if (c.type === 'directory' && self.expanded[c.path]) return true;
        }
        return children.length === 0; // 未加载 children 的目录默认保留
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

    PreviewTree.prototype._fmtSize = function (bytes) {
        if (!bytes && bytes !== 0) return '—';
        if (bytes < 1024) return bytes + 'B';
        if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(0) + 'KB';
        if (bytes < 1024 * 1024 * 1024) return (bytes / 1024 / 1024).toFixed(1) + 'MB';
        return (bytes / 1024 / 1024 / 1024).toFixed(1) + 'GB';
    };

    OS.previewTree = PreviewTree;
})(window);
