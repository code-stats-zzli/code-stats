/* ============================================================
 * OmniCode · controllers/sidebar-controller.js
 * 左栏（功能单位），三种视图：
 *  功能面板：项目 / 对话 / 开发 三入口 + 当前工作区 + Agent 能力 + 会话
 *  目录树  ：服务器项目目录 + 已配置 SSH 服务器目录树（对话 / 运行）
 *  连接树  ：由 connector-controller 渲染到 ocConnTree（连接器模式）
 * 目录节点支持展开/折叠与懒加载。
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
        bus.on(E.CONTEXT_CHANGED, function () { self.renderPanelContext(); });
        bus.on(E.CHIPS_CHANGED, function () { self.renderPanelContext(); });
        bus.on(E.WORKSPACE_CHANGED, function (ws) { self._onWorkspace(ws); });
        bus.on(E.DIR_PICKED, function (res) {
            if (res && res.purpose === 'workspace') self._onWorkspace(res);
        });

        // 侧栏视图切换：功能面板 / 目录树
        U.qsa('#ocSideTabs .oc-side-tab').forEach(function (tab) {
            tab.addEventListener('click', function () { self.setSideView(tab.dataset.side); });
        });

        U.$('ocNewSession').addEventListener('click', function () { OC.controllers.chat.newSession(); });
        U.$('ocRefreshSessions').addEventListener('click', function () { S.session.list(); });
        U.$('ocRefreshProjects').addEventListener('click', function () { self.refreshWorkspace(); });
        U.$('ocWsSource').addEventListener('change', function () { self.onSourceChange(this.value); });
        U.$('ocSwitchWorkspace').addEventListener('click', function () { self.pickWorkspace(); });

        bus.on(E.BOOTSTRAP_OK, function () { self.loadSources(); });

        U.$('ocCollapseSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.add('is-collapsed');
            U.$('ocSidebarRail').hidden = false;
        });
        U.$('ocExpandSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.remove('is-collapsed');
            U.$('ocSidebarRail').hidden = true;
        });

        this.renderLaunch();
        this.renderWorkspaceCard();
        this.renderPanelContext();
        this.renderSessions();
        this.setSideView('panel');
    };

    /** 切换左栏视图：panel / tree */
    SidebarController.prototype.setSideView = function (view) {
        if (view !== 'panel' && view !== 'tree') return;
        var panel = U.$('ocSidePanel'), tree = U.$('ocSideTree');
        if (panel) panel.hidden = (view !== 'panel');
        if (tree) tree.hidden = (view !== 'tree');
        U.qsa('#ocSideTabs .oc-side-tab').forEach(function (t) {
            t.classList.toggle('is-active', t.dataset.side === view);
        });
        store.set('sideView', view, true);
        if (store.get('mode') === 'chat') store.set('chatSideView', view, true);
        if (view === 'tree') this.refreshWorkspace();
    };

    // ==================== 快捷功能：项目 / 对话 / 开发 ====================

    SidebarController.prototype.renderLaunch = function () {
        var el = U.$('ocPanelActions');
        if (!el) return;
        var self = this;
        el.innerHTML = (OC.Const.LAUNCH || []).map(function (a) {
            return '<div class="oc-launch-card" data-launch="' + a.key + '">' +
                '<span class="oc-launch-ico">' + a.ico + '</span>' +
                '<span class="oc-launch-text"><b>' + a.label + '</b><small>' + a.desc + '</small></span>' +
                '<button class="oc-launch-pick" data-pickdir="' + a.key + '" title="选择服务器目录">⤢</button>' +
                '</div>';
        }).join('');

        U.qsa('.oc-launch-card', el).forEach(function (card) {
            card.addEventListener('click', function (e) {
                if (e.target.closest('[data-pickdir]')) return;
                self.launch(card.getAttribute('data-launch'));
            });
        });
        U.qsa('[data-pickdir]', el).forEach(function (btn) {
            btn.addEventListener('click', function (e) {
                e.stopPropagation();
                self.pickWorkspace();
            });
        });
    };

    /** 三入口行为：都基于当前工作区（可随时从服务器目录树切换） */
    SidebarController.prototype.launch = function (key) {
        var self = this;
        var ws = S.workspace.current();
        if (!ws.path) {
            this.pickWorkspace(function () { self.launch(key); });
            return;
        }
        if (key === 'project') {
            this.setSideView('tree');
            this.refreshWorkspace();
            bus.emit(E.MODE_CHANGED, { mode: 'chat', fromBus: true });
            U.toast('当前项目：' + S.workspace.label(ws.source, ws.path));
            return;
        }
        if (key === 'chat') {
            bus.emit(E.MODE_CHANGED, { mode: 'chat', fromBus: true });
            var input = U.$('ocInput');
            if (input) {
                input.focus();
                input.value = '围绕当前工作区「' + S.workspace.label(ws.source, ws.path) + '」：';
                input.setSelectionRange(input.value.length, input.value.length);
            }
            return;
        }
        if (key === 'dev') {
            var ide = store.get('ide') || {};
            if (S.workspace.isLocal(ws.source)) {
                ide.rootDir = ws.path;
                store.set('ide', ide, true);
                if (OC.controllers.ide) OC.controllers.ide.renderEnvChip();
            }
            bus.emit(E.MODE_CHANGED, { mode: 'ide', fromBus: true });
            U.toast('开发工作区：' + S.workspace.label(ws.source, ws.path));
        }
    };

    SidebarController.prototype.pickWorkspace = function (after) {
        OC.controllers.workspace.open({
            purpose: 'workspace',
            title: '选择服务器目录（项目工作区）',
            onPick: function (res) {
                if (typeof after === 'function') after(res);
            }
        });
    };

    /** 当前工作区卡片 */
    SidebarController.prototype.renderWorkspaceCard = function () {
        var el = U.$('ocWorkspaceCard');
        if (!el) return;
        var ws = S.workspace.current();
        var isSsh = ws.source && ws.source.indexOf('ssh:') === 0;
        el.innerHTML =
            '<div class="oc-ws-card">' +
                '<div class="oc-ws-card-head">' +
                    '<span class="oc-ws-dot ' + (isSsh ? 'is-remote' : 'is-local') + '"></span>' +
                    '<b>当前工作区</b>' +
                    '<span class="oc-ws-kind">' + (isSsh ? 'SSH' : '服务器本地') + '</span>' +
                '</div>' +
                '<div class="oc-ws-path" title="' + U.escapeHtml(ws.path || '') + '">' +
                    U.escapeHtml(ws.path || '未选择目录') + '</div>' +
                '<button class="oc-ws-switch">切换服务器目录</button>' +
            '</div>';
        var btn = el.querySelector('.oc-ws-switch');
        if (btn) btn.addEventListener('click', function () { OC.controllers.sidebar.pickWorkspace(); });
    };

    SidebarController.prototype._onWorkspace = function (ws) {
        this.renderWorkspaceCard();
        var src = ws.source || 'local';
        var sel = U.$('ocWsSource');
        if (sel) sel.value = src;
        store.set('wsSource', src.indexOf('ssh:') === 0
            ? { type: 'ssh', id: src.substring(4) }
            : { type: 'local' }, true);
        if (src.indexOf('ssh:') === 0) this._loadSshRoot(src.substring(4));
        else {
            if (ws.path) {
                var ide = store.get('ide') || {};
                ide.rootDir = String(ws.path).replace(/\\/g, '/');
                store.set('ide', ide, true);
                S.config.save();
            }
            S.file.loadProjects();
        }
    };

    /** 功能面板：上下文概览 */
    SidebarController.prototype.renderPanelContext = function () {
        var el = U.$('ocPanelContextInfo');
        if (!el) return;
        var msgs = store.get('messages') || [];
        var chars = msgs.reduce(function (a, m) { return a + (m.content || '').length; }, 0);
        var att = (store.get('attachments') || []).length;
        el.innerHTML =
            '会话消息：<b>' + msgs.length + '</b> 条<br>' +
            '上下文字符：<b>' + chars + '</b><br>' +
            '附加文件：<b>' + att + '</b> 个';
    };

    // ==================== 目录来源 ====================

    SidebarController.prototype.loadSources = function () {
        var sel = U.$('ocWsSource');
        if (!sel) return;
        var ws = S.workspace.current();
        var cur = ws.source || 'local';
        var self = this;

        S.file.rootInfo().then(function (info) {
            var abs = info.absolutePath || '';
            var name = info.name || (abs.split(/[\\/]/).pop() || '项目目录');
            var label = (name && name !== abs) ? name : '服务器项目目录';
            self._rootLabel = label;
            self._rootPath = abs;
            var now = S.workspace.current();
            if (!now.path && abs) {
                S.workspace.set({ source: 'local', path: abs, name: label });
            }
            return S.file.sshConnections().then(function (list) {
                self._fillSources(list);
            });
        }).catch(function () {
            S.file.sshConnections().then(function (list) { self._fillSources(list); }).catch(function () {});
        });
    };

    SidebarController.prototype._fillSources = function (list) {
        var sel = U.$('ocWsSource');
        if (!sel) return;
        var ws = S.workspace.current();
        var cur = ws.source || 'local';
        var html = '<option value="local" title="' + U.escapeHtml(ws.path || '') + '">🗂 ' +
            U.escapeHtml(ws.source === 'local' && ws.name ? ws.name : (this._rootLabel || '服务器项目目录')) + '</option>';
        (list || []).forEach(function (c) {
            html += '<option value="ssh:' + U.escapeHtml(String(c.id)) + '">🖥 ' +
                U.escapeHtml(c.name || (c.username + '@' + c.host)) + '</option>';
        });
        sel.innerHTML = html;
        sel.value = cur || 'local';
        if (!sel.value) sel.value = 'local';
        if (sel.value === 'local') this._setCrumb(ws.path || this._rootPath || this._rootLabel || '服务器项目目录');
    };

    SidebarController.prototype.onSourceChange = function (value) {
        if (value === 'local') {
            store.set('wsSource', { type: 'local' }, true);
            S.workspace.set({ source: 'local', path: this._rootPath || '', name: this._rootLabel || '服务器项目目录' });
            S.file.loadProjects();
            this._setCrumb(this._rootPath || this._rootLabel || '服务器项目目录');
        } else if (value.indexOf('ssh:') === 0) {
            var id = value.substring(4);
            store.set('wsSource', { type: 'ssh', id: id }, true);
            this._loadSshRoot(id);
        }
    };

    SidebarController.prototype.refreshWorkspace = function () {
        var ws = S.workspace.current();
        if (ws.source && ws.source.indexOf('ssh:') === 0) this._loadSshRoot(ws.source.substring(4));
        else S.file.loadProjects();
    };

    SidebarController.prototype._loadSshRoot = function (id) {
        var self = this;
        var el = U.$('ocProjectList');
        if (el) el.innerHTML = '<div class="oc-empty">读取服务器目录…</div>';
        this._setCrumb('SSH · 用户目录');
        S.file.loadSshChildren(id, '.').then(function (children) {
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
        var ws = S.workspace.current();
        if (ws.source && ws.source.indexOf('ssh:') === 0) return;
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
        var isDir = node.type === 'directory' || node.isDirectory || node.directory;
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
        var ws = S.workspace.current();
        var promise = (ws.source && ws.source.indexOf('ssh:') === 0)
            ? S.file.loadSshChildren(ws.source.substring(4), path)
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
        if (!list.length) { el.innerHTML = '<div class="oc-empty">暂无会话，点击 ＋ 新建</div>'; return; }
        el.innerHTML = list.map(function (s) {
            var active = cur && s.id === cur.id;
            return '<div class="oc-item ' + (active ? 'is-active' : '') + '" data-id="' + U.escapeHtml(s.id) + '">' +
                '<span class="oc-item-ico">◌</span>' +
                '<span class="oc-item-text" title="' + U.escapeHtml(s.title) + '">' + U.escapeHtml(s.title) + '</span>' +
                '<span class="oc-item-meta">' + (U.fmtTime ? U.fmtTime(s.updatedAt) : '') + '</span>' +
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
