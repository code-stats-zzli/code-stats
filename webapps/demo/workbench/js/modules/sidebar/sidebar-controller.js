/* ============================================================
 * OmniCode · modules/sidebar/sidebar-controller.js
 * 左侧栏（功能单位）：双视图 —— 功能面板 / 目录树，默认功能面板。
 *  功能面板：WorkBuddy 风格的快捷功能 + 会话 + 上下文概览
 *  目录树  ：项目文件树，目录支持展开/折叠（懒加载子节点）
 * 负责：视图切换、会话列表、文件打开/加入上下文、折叠展开。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    // 功能面板快捷入口（复用 workflow 的 prompt 定义）
    var PANEL_ACTIONS = [
        { key: 'review', ico: '◫', label: '项目梳理', desc: '分析结构与依赖' },
        { key: 'code', ico: '⌘', label: '代码编写', desc: '生成/修改代码' },
        { key: 'database', ico: '▤', label: '数据库', desc: '查询与建模' },
        { key: 'run', ico: '▶', label: '运行', desc: '启动项目' },
        { key: 'build', ico: '⬡', label: '编译', desc: '构建打包' },
        { key: 'deploy', ico: '⇧', label: '部署', desc: '发布到目标' },
        { key: 'aideploy', ico: '◈', label: 'AI 部署', desc: '本地模型服务' }
    ];

    function SidebarController() {}

    SidebarController.prototype.init = function () {
        var self = this;

        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessions(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessions(); });
        bus.on(E.PROJECT_CHANGED, function () { self.renderProjects(); });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderPanelContext(); });
        bus.on(E.CHIPS_CHANGED, function () { self.renderPanelContext(); });

        // 侧栏视图切换：功能面板 / 目录树
        U.qsa('#ocSideTabs .oc-side-tab').forEach(function (tab) {
            tab.addEventListener('click', function () { self.setSideView(tab.dataset.side); });
        });

        U.$('ocNewSession').addEventListener('click', function () {
            OC.controllers.chat.newSession();
        });
        U.$('ocRefreshSessions').addEventListener('click', function () { S.session.list(); });

        // 工作区来源：本地 / SSH 服务器
        U.$('ocRefreshProjects').addEventListener('click', function () { self.refreshWorkspace(); });
        U.$('ocWsSource').addEventListener('change', function () { self.onSourceChange(this.value); });

        // 引导后加载 SSH 连接填充来源下拉（失败不影响本地使用）
        bus.on(E.BOOTSTRAP_OK, function () { self.loadSources(); });

        U.$('ocCollapseSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.add('is-collapsed');
            U.$('ocSidebarRail').hidden = false;
        });
        U.$('ocExpandSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.remove('is-collapsed');
            U.$('ocSidebarRail').hidden = true;
        });

        this.renderPanelActions();
        this.renderPanelContext();
        this.setSideView('panel'); // 默认功能面板
    };

    /** 切换左栏视图：panel / tree（默认 panel） */
    SidebarController.prototype.setSideView = function (view) {
        if (view !== 'panel' && view !== 'tree') return;
        U.$('ocSidePanel').hidden = (view !== 'panel');
        U.$('ocSideTree').hidden = (view !== 'tree');
        U.qsa('#ocSideTabs .oc-side-tab').forEach(function (t) {
            t.classList.toggle('is-active', t.dataset.side === view);
        });
        store.set('sideView', view, true);
    };

    /** 功能面板：WorkBuddy 风格快捷入口网格 */
    SidebarController.prototype.renderPanelActions = function () {
        var el = U.$('ocPanelActions');
        if (!el) return;
        var self = this;
        el.innerHTML = PANEL_ACTIONS.map(function (a) {
            return '<button class="oc-panel-action" data-action="' + a.key + '" title="' + a.label + '">' +
                '<span class="oc-panel-action-ico">' + a.ico + '</span>' +
                '<span class="oc-panel-action-text"><b>' + a.label + '</b></span>' +
                '</button>';
        }).join('');
        el.addEventListener('click', function (e) {
            var btn = e.target.closest('.oc-panel-action');
            if (!btn) return;
            var action = btn.dataset.action;
            var label = (btn.querySelector('b') || {}).textContent || '功能';
            S.workflow.promptFor(action).then(function (res) {
                bus.emit(E.MODE_CHANGED, { mode: 'chat', fromBus: true });
                setTimeout(function () {
                    OC.controllers.composer.fillInput(res.text);
                    U.setStatus('已填入「' + label + '」', true);
                }, 50);
            });
        });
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

    SidebarController.prototype.renderSessions = function () {
        var el = U.$('ocSessionList');
        if (!el) return;
        var list = store.get('sessions') || [];
        var cur = store.get('currentSession');
        var self = this;
        if (!list.length) { el.innerHTML = '<div class="oc-empty">暂无会话，点击 ＋ 新建</div>'; return; }
        el.innerHTML = list.map(function (s) {
            var active = cur && s.id === cur.id;
            return '<div class="oc-item ' + (active ? 'is-active' : '') + '" data-id="' + U.escapeHtml(s.id) + '">' +
                '<span class="oc-item-ico">◌</span>' +
                '<span class="oc-item-text" title="' + U.escapeHtml(s.title) + '">' + U.escapeHtml(s.title) + '</span>' +
                '<span class="oc-item-meta">' + U.fmtTime(s.updatedAt) + '</span>' +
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

    /** 填充工作区来源下拉（本地 + 已配置 SSH 连接） */
    SidebarController.prototype.loadSources = function () {
        var sel = U.$('ocWsSource');
        if (!sel) return;
        var cur = sel.value || 'local';
        S.file.sshConnections().then(function (list) {
            var html = '<option value="local">💻 本地项目</option>';
            (list || []).forEach(function (c) {
                html += '<option value="ssh:' + U.escapeHtml(String(c.id)) + '">🖥 ' +
                    U.escapeHtml(c.name || (c.username + '@' + c.host)) + '</option>';
            });
            sel.innerHTML = html;
            // 保留当前选择（若仍存在）
            sel.value = cur;
            if (!sel.value) sel.value = 'local';
        }).catch(function () { /* 保留默认本地 */ });
    };

    /** 来源切换：local 重新拉本地树；ssh:id 加载服务器根目录 */
    SidebarController.prototype.onSourceChange = function (value) {
        if (value === 'local') {
            store.set('wsSource', { type: 'local' }, true);
            S.file.loadProjects();
            this._setCrumb('本地项目根');
        } else if (value.indexOf('ssh:') === 0) {
            var id = value.substring(4);
            store.set('wsSource', { type: 'ssh', id: id }, true);
            this._loadSshRoot(id);
        }
    };

    /** 刷新当前工作区来源 */
    SidebarController.prototype.refreshWorkspace = function () {
        var src = store.get('wsSource') || { type: 'local' };
        if (src.type === 'ssh' && src.id) this._loadSshRoot(src.id);
        else S.file.loadProjects();
    };

    /** 加载 SSH 服务器根目录列表 */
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
        if (el) el.textContent = text;
    };

    /** 目录树：根目录直接子节点 → 可递归展开 */
    SidebarController.prototype.renderProjects = function () {
        // SSH 来源时不响应本地项目事件，避免覆盖服务器目录
        var src = store.get('wsSource') || { type: 'local' };
        if (src.type === 'ssh') return;
        var el = U.$('ocProjectList');
        if (!el) return;
        var list = store.get('projects') || [];
        if (!list.length) { el.innerHTML = '<div class="oc-empty">未读取到项目文件</div>'; return; }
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
                    if (row.getAttribute('data-loaded') !== '1') {
                        self._loadNodeChildren(row, kids, path, name, depth);
                    } else {
                        kids.hidden = false;
                        row.classList.add('is-open');
                        row.querySelector('.oc-tree-arrow').textContent = '▾';
                    }
                } else {
                    kids.hidden = true;
                    row.classList.remove('is-open');
                    row.querySelector('.oc-tree-arrow').textContent = '▸';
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

    /** 懒加载节点子节点：按来源走本地或 SSH */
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
        }).catch(function () {
            U.toast('目录加载失败：' + name);
        });
    };

    OC.controllers.sidebar = new SidebarController();
})(window.OC);
