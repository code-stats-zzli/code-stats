/* ============================================================
 * OmniCode · modules/sidebar/sidebar-controller.js
 * 左栏（功能单位）：工作区项目目录树（对话/开发） + 会话列表。
 * 目录来源：后端服务器项目目录 + 已配置 SSH 服务器目录树，
 * 不再出现"本地目录"字样。目录节点支持展开/折叠与懒加载。
 * 连接器模式的连接树由 connector-controller 渲染到 ocConnTree。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function SidebarController() {}

    SidebarController.prototype.init = function () {
        var self = this;

        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessions(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessions(); });
        bus.on(E.PROJECT_CHANGED, function () { self.renderProjects(); });

        U.$('ocNewSession').addEventListener('click', function () { OC.controllers.chat.newSession(); });
        U.$('ocRefreshSessions').addEventListener('click', function () { S.session.list(); });

        U.$('ocRefreshProjects').addEventListener('click', function () { self.refreshWorkspace(); });
        U.$('ocWsSource').addEventListener('change', function () { self.onSourceChange(this.value); });

        // 引导后加载来源下拉（服务器项目目录 + SSH 服务器）
        bus.on(E.BOOTSTRAP_OK, function () { self.loadSources(); });

        U.$('ocCollapseSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.add('is-collapsed');
            U.$('ocSidebarRail').hidden = false;
        });
        U.$('ocExpandSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.remove('is-collapsed');
            U.$('ocSidebarRail').hidden = true;
        });

        this.renderSessions();
    };

    /** 填充目录来源下拉：后端服务器项目目录 + SSH 服务器（无"本地目录"字样） */
    SidebarController.prototype.loadSources = function () {
        var sel = U.$('ocWsSource');
        if (!sel) return;
        var cur = sel.value || 'local';
        var self = this;

        S.file.rootInfo().then(function (info) {
            var abs = info.absolutePath || '';
            var name = info.name || (abs.split(/[\\/]/).pop() || '项目目录');
            var label = (name && name !== abs) ? name : '服务器项目目录';
            self._rootLabel = label;
            self._rootPath = abs;
            return S.file.sshConnections().then(function (list) {
                var html = '<option value="local" title="' + U.escapeHtml(abs) + '">🗂 ' + U.escapeHtml(label) + '</option>';
                (list || []).forEach(function (c) {
                    html += '<option value="ssh:' + U.escapeHtml(String(c.id)) + '">🖥 ' +
                        U.escapeHtml(c.name || (c.username + '@' + c.host)) + '</option>';
                });
                sel.innerHTML = html;
                sel.value = cur;
                if (!sel.value) sel.value = 'local';
                if (sel.value === 'local') self._setCrumb(self._rootPath || label);
            });
        }).catch(function () {
            // rootInfo 失败仍填充 SSH 列表
            S.file.sshConnections().then(function (list) {
                var html = '<option value="local">🗂 服务器项目目录</option>';
                (list || []).forEach(function (c) {
                    html += '<option value="ssh:' + U.escapeHtml(String(c.id)) + '">🖥 ' +
                        U.escapeHtml(c.name || (c.username + '@' + c.host)) + '</option>';
                });
                sel.innerHTML = html;
                sel.value = cur || 'local';
            }).catch(function () {});
        });
    };

    /** 来源切换：local 拉服务器项目目录树；ssh:id 加载该服务器根目录 */
    SidebarController.prototype.onSourceChange = function (value) {
        if (value === 'local') {
            store.set('wsSource', { type: 'local' }, true);
            S.file.loadProjects();
            this._setCrumb(this._rootPath || this._rootLabel || '服务器项目目录');
        } else if (value.indexOf('ssh:') === 0) {
            var id = value.substring(4);
            store.set('wsSource', { type: 'ssh', id: id }, true);
            this._loadSshRoot(id);
        }
    };

    SidebarController.prototype.refreshWorkspace = function () {
        var src = store.get('wsSource') || { type: 'local' };
        if (src.type === 'ssh' && src.id) this._loadSshRoot(src.id);
        else S.file.loadProjects();
    };

    SidebarController.prototype._loadSshRoot = function (id) {
        var self = this;
        var el = U.$('ocProjectList');
        if (el) el.innerHTML = '<div class="oc-empty">读取服务器目录…</div>';
        this._setCrumb('服务器 · 根目录 /');
        S.file.loadSshChildren(id, '/').then(function (children) {
            if (!el) return;
            if (!children.length) { el.innerHTML = '<div class="oc-empty">服务器目录为空或无法访问</div>'; return; }
            el.innerHTML = '';
            children.forEach(function (node) { self._appendTreeNode(el, node, 0); });
        }).catch(function (e) {
            if (el) el.innerHTML = '<div class="oc-empty">连接失败：' + U.escapeHtml(e.message || '未知错误') + '</div>';
        });
    };

    SidebarController.prototype._setCrumb = function (text) {
        var el = U.$('ocTreeCrumb');
        if (el) { el.textContent = text; el.title = text; }
    };

    /** 渲染服务器项目目录树根节点 */
    SidebarController.prototype.renderProjects = function () {
        var src = store.get('wsSource') || { type: 'local' };
        if (src.type === 'ssh') return;
        var el = U.$('ocProjectList');
        if (!el) return;
        var list = store.get('projects') || [];
        if (!list.length) { el.innerHTML = '<div class="oc-empty">未读取到项目目录</div>'; return; }
        var self = this;
        el.innerHTML = '';
        list.forEach(function (node) { self._appendTreeNode(el, node, 0); });
    };

    /** 追加一个树节点（目录节点带懒加载子容器） */
    SidebarController.prototype._appendTreeNode = function (container, node, depth) {
        var self = this;
        var isDir = node.type === 'directory' || node.isDirectory || node.dir;
        var name = node.name || node.path || '';
        var path = node.path || name;

        var row = document.createElement('div');
        row.className = 'oc-tree-node' + (isDir ? ' is-dir' : '');
        row.style.paddingLeft = (8 + depth * 15) + 'px';
        row.setAttribute('data-path', path);
        row.setAttribute('data-type', isDir ? 'directory' : 'file');
        row.title = path;
        row.innerHTML =
            '<span class="oc-tree-arrow">' + (isDir ? '▸' : '') + '</span>' +
            '<span class="oc-tree-ico">' + (isDir ? '▦' : '·') + '</span>' +
            '<span class="oc-tree-name">' + U.escapeHtml(name) + '</span>';
        container.appendChild(row);

        if (isDir) {
            var kids = document.createElement('div');
            kids.className = 'oc-tree-children';
            kids.hidden = true;
            container.appendChild(kids);
            row.addEventListener('click', function () {
                if (kids.hidden) {
                    if (row.getAttribute('data-loaded') !== '1') self._loadNodeChildren(row, kids, path, name, depth);
                    else { kids.hidden = false; row.classList.add('is-open'); row.querySelector('.oc-tree-arrow').textContent = '▾'; }
                } else {
                    kids.hidden = true; row.classList.remove('is-open'); row.querySelector('.oc-tree-arrow').textContent = '▸';
                }
            });
        } else {
            row.addEventListener('click', function () {
                if (store.get('mode') === 'ide') {
                    bus.emit(E.FILE_OPENED, { path: path });
                } else {
                    S.file.attach(path).then(function () { U.toast('已加入上下文：' + name); });
                }
            });
            row.addEventListener('dblclick', function () {
                bus.emit(E.FILE_OPENED, { path: path });
                bus.emit(E.MODE_CHANGED, { mode: 'ide', fromBus: true });
            });
        }
    };

    SidebarController.prototype._loadNodeChildren = function (row, kids, path, name, depth) {
        var self = this;
        var src = store.get('wsSource') || { type: 'local' };
        var promise = (src.type === 'ssh' && src.id)
            ? S.file.loadSshChildren(src.id, path)
            : S.file.loadChildren(path);
        promise.then(function (children) {
            row.setAttribute('data-loaded', '1');
            kids.innerHTML = '';
            children.forEach(function (c) { self._appendTreeNode(kids, c, depth + 1); });
            kids.hidden = false;
            row.classList.add('is-open');
            row.querySelector('.oc-tree-arrow').textContent = '▾';
        }).catch(function () { U.toast('目录加载失败：' + name); });
    };

    SidebarController.prototype.renderSessions = function () {
        var el = U.$('ocSessionList');
        if (!el) return;
        var list = store.get('sessions') || [];
        var cur = store.get('currentSession');
        if (U.$('ocSessionCount')) U.$('ocSessionCount').textContent = list.length;
        if (!list.length) { el.innerHTML = '<div class="oc-empty">暂无会话</div>'; return; }
        el.innerHTML = list.map(function (s) {
            var active = cur && s.id === cur.id;
            return '<div class="oc-item ' + (active ? 'is-active' : '') + '" data-id="' + U.escapeHtml(s.id) + '">' +
                '<span class="oc-item-ico">◌</span>' +
                '<span class="oc-item-text" title="' + U.escapeHtml(s.title) + '">' + U.escapeHtml(s.title) + '</span>' +
                '<span class="oc-item-del" data-del="' + U.escapeHtml(s.id) + '" title="删除">✕</span>' +
                '</div>';
        }).join('');
        U.qsa('.oc-item', el).forEach(function (item) {
            item.addEventListener('click', function (e) {
                var del = e.target.closest('[data-del]');
                if (del) { e.stopPropagation(); OC.controllers.chat.deleteSession(del.getAttribute('data-del')); return; }
                OC.controllers.chat.openSession(item.getAttribute('data-id'));
            });
        });
    };

    OC.controllers.sidebar = new SidebarController();
})(window.OC);
