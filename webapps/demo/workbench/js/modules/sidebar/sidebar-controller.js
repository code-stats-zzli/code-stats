/* ============================================================
 * OmniCode · controllers/sidebar-controller.js
 * 左栏（功能单位）：
 *  功能面板=项目列表 + 当前项目目录树 + 上下文概览
 *  连接树  =由 connector-controller 渲染到 ocConnTree（连接器模式）
 * 项目树支持懒加载（逐级展开，绝对路径浏览）。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function SidebarController() {}

    SidebarController.prototype.init = function () {
        var self = this;

        bus.on(E.PROJECT_CHANGED, function () { self.renderProjects(); });
        bus.on(E.SESSION_LIST_CHANGED, function () { self.renderSessions(); });
        bus.on(E.SESSION_CHANGED, function () { self.renderSessions(); });
        bus.on(E.CONTEXT_CHANGED, function () { self.renderPanelContext(); });
        bus.on(E.CHIPS_CHANGED, function () { self.renderPanelContext(); });

        U.$('ocNewSession').addEventListener('click', function () { OC.controllers.chat.newSession(); });
        var rp = U.$('ocRefreshProjects');
        if (rp) rp.addEventListener('click', function () { self.refreshProjects(); });
        var rs = U.$('ocRefreshSessions');
        if (rs) rs.addEventListener('click', function () { S.session.list(); });
        var rt = U.$('ocRefreshTree');
        if (rt) rt.addEventListener('click', function () { self.renderProjectTree(); });
        var ap = U.$('ocAddProject');
        if (ap) ap.addEventListener('click', function () { self.openDrivePicker(); });
        var closeBtns = U.qsa('[data-close="ocProjectDirOverlay"]');
        closeBtns.forEach(function (b) { b.addEventListener('click', function () { self.closeDrivePicker(); }); });
        var pOverlay = U.$('ocProjectDirOverlay');
        if (pOverlay) pOverlay.addEventListener('click', function (e) { if (e.target === pOverlay) self.closeDrivePicker(); });
        var pUp = U.$('ocProjectDirUp');
        if (pUp) pUp.addEventListener('click', function () { self._projectDirUp(); });
        var pHome = U.$('ocProjectDirHome');
        if (pHome) pHome.addEventListener('click', function () { self._projectDirHome(); });
        var pGo = U.$('ocProjectDirGo');
        if (pGo) pGo.addEventListener('click', function () { self._goProjectPath(); });
        var pPath = U.$('ocProjectDirPath');
        if (pPath) pPath.addEventListener('keydown', function (e) {
            if (e.key === 'Enter') { e.preventDefault(); self._goProjectPath(); }
        });
        var pCancel = U.$('ocProjectDirCancel');
        if (pCancel) pCancel.addEventListener('click', function () { self.closeDrivePicker(); });
        var pConfirm = U.$('ocProjectDirConfirm');
        if (pConfirm) pConfirm.addEventListener('click', function () {
            var p = (U.$('ocProjectDirPath') || {}).value || '';
            self._addProject(p.trim());
        });

        bus.on(E.BOOTSTRAP_OK, function () { self.loadInitial(); });

        U.$('ocCollapseSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.add('is-collapsed');
            U.$('ocSidebarRail').hidden = false;
        });
        U.$('ocExpandSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.remove('is-collapsed');
            U.$('ocSidebarRail').hidden = true;
        });

        this.renderPanelContext();
        this.renderProjects();
    };

    SidebarController.prototype.loadInitial = function () {
        this.renderProjects();
    };

    // ==================== 项目列表 ====================

    SidebarController.prototype.renderProjects = function () {
        var el = U.$('ocPanelProjects');
        if (!el) return;
        var list = store.get('projectList') || [];
        var cur = store.get('currentProject');
        if (!list.length) {
            el.innerHTML = '<div class="oc-empty">暂无项目，点 ＋ 从磁盘选择目录新增</div>';
            this.renderSessions();
            return;
        }
        el.innerHTML = list.map(function (p) {
            var active = cur && p.id === cur.id;
            return '<div class="oc-item oc-project-item ' + (active ? 'is-active' : '') + '" data-pid="' +
                U.escapeHtml(p.id) + '" title="' + U.escapeHtml(p.path || '') + '">' +
                '<span class="oc-item-ico">▦</span>' +
                '<span class="oc-item-text">' + U.escapeHtml(p.shortName || p.name || '项目') + '</span>' +
                '<span class="oc-item-del" data-delp="' + U.escapeHtml(p.id) + '" title="删除项目">✕</span>' +
                '</div>';
        }).join('');
        U.qsa('.oc-project-item', el).forEach(function (item) {
            item.addEventListener('click', function (e) {
                var del = e.target.closest('[data-delp]');
                if (del) {
                    e.stopPropagation();
                    if (!window.confirm('删除该项目及其全部会话？')) return;
                    S.project.remove(del.getAttribute('data-delp')).then(function () {
                        U.toast('项目已删除');
                        self.renderProjects();
                        self.renderProjectTree();
                        self.renderSessions();
                    }).catch(function (err) { U.toast(err.message || '删除失败'); });
                    return;
                }
                var pid = item.getAttribute('data-pid');
                var proj = null;
                (store.get('projectList') || []).forEach(function (p) { if (p.id === pid) proj = p; });
                if (!proj) return;
                S.project.select(proj).then(function () {
                    OC.controllers.chat.newSession(true);
                    self.renderProjects();
                    self.renderProjectTree();
                    self.renderSessions();
                });
            });
        });
        this.renderSessions();
        this.renderProjectTree();
    };

    // ==================== 当前项目会话 ====================

    /** 会话列表：显示当前项目下的会话，点击打开/删除 */
    SidebarController.prototype.renderSessions = function () {
        var el = U.$('ocSessionList');
        if (!el) return;
        var cur = store.get('currentProject');
        if (!cur) { el.innerHTML = '<div class="oc-empty">选择项目后显示其会话</div>'; return; }
        var list = store.get('sessions') || [];
        var curSession = store.get('currentSession');
        if (!list.length) {
            el.innerHTML = '<div class="oc-empty">暂无会话，点击头顶 ＋ 新建</div>';
            return;
        }
        el.innerHTML = list.map(function (s) {
            var active = curSession && s.id === curSession.id;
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

    SidebarController.prototype.refreshProjects = function () {
        var self = this;
        S.project.list().then(function () { self.renderProjects(); });
    };

    // ==================== 当前项目目录树 ====================

    /** 渲染当前项目根目录第一层（懒加载展开） */
    SidebarController.prototype.renderProjectTree = function () {
        var el = U.$('ocPanelTree');
        if (!el) return;
        var proj = store.get('currentProject');
        if (!proj) { el.innerHTML = '<div class="oc-empty">选择项目后显示目录</div>'; return; }
        var self = this;
        el.innerHTML = '<div class="oc-empty">读取目录…</div>';
        S.project.dir(proj.path).then(function (items) {
            if (!items || items.length === 0) {
                el.innerHTML = '<div class="oc-empty">目录为空</div>';
                return;
            }
            if (items[0] && items[0].error) {
                el.innerHTML = '<div class="oc-empty oc-empty-err">' + U.escapeHtml(items[0].error) + '</div>';
                return;
            }
            el.innerHTML = '';
            items.forEach(function (node) { self._appendTreeItem(el, node, 0); });
        }).catch(function (e) {
            el.innerHTML = '<div class="oc-empty oc-empty-err">' + U.escapeHtml(e.message || '') + '</div>';
        });
    };

    /** 追加项目树节点（目录可展开，文件点击加入上下文） */
    SidebarController.prototype._appendTreeItem = function (container, node, depth) {
        var self = this;
        var isDir = node.type === 'directory' || node.isDirectory || node.directory;
        var name = node.name || node.path || '';
        var path = node.path || name;

        var row = document.createElement('div');
        row.className = 'oc-tree-node' + (isDir ? ' is-dir' : '');
        row.style.paddingLeft = (6 + depth * 14) + 'px';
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
                    if (row.getAttribute('data-loaded') !== '1') self._loadTreeChildren(row, kids, path, depth);
                    else { kids.hidden = false; row.classList.add('is-open'); row.querySelector('.oc-tree-arrow').textContent = '▾'; }
                } else {
                    kids.hidden = true; row.classList.remove('is-open'); row.querySelector('.oc-tree-arrow').textContent = '▸';
                }
            });
        } else {
            row.addEventListener('click', function () {
                S.file.attach(path).then(function () { U.toast('已加入上下文：' + name); })
                    .catch(function () { U.toast('读取失败：' + name); });
            });
        }
    };

    SidebarController.prototype._loadTreeChildren = function (row, kids, path, depth) {
        var self = this;
        S.project.dir(path).then(function (items) {
            if (!items) { row.setAttribute('data-loaded', '1'); return; }
            if (items[0] && items[0].error) { return; }
            row.setAttribute('data-loaded', '1');
            kids.innerHTML = '';
            items.forEach(function (c) { self._appendTreeItem(kids, c, depth + 1); });
            kids.hidden = false;
            row.classList.add('is-open');
            row.querySelector('.oc-tree-arrow').textContent = '▾';
        }).catch(function () {});
    };

    // ==================== 项目：磁盘目录弹窗 ====================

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

    // ==================== 项目：磁盘目录弹窗 ====================

    SidebarController.prototype.refreshProjects = function () {
        var self = this;
        S.project.list().then(function () { self.renderProjects(); });
    };

    /** 打开项目目录选择弹窗：先加载磁盘根 */
    SidebarController.prototype.openDrivePicker = function () {
        var el = U.$('ocProjectDirOverlay');
        if (!el) return;
        el.hidden = false;
        U.$('ocProjectDirPicked').textContent = '未选择';
        this._projState = { path: '' };
        this._loadDrives();
    };

    SidebarController.prototype.closeDrivePicker = function () {
        var el = U.$('ocProjectDirOverlay');
        if (el) el.hidden = true;
        this._projState = null;
    };

    SidebarController.prototype._loadDrives = function () {
        var self = this;
        var listEl = U.$('ocProjectDirList');
        var srcEl = U.$('ocProjectDrives');
        if (!listEl || !srcEl) return;
        listEl.innerHTML = '<div class="oc-empty">读取磁盘…</div>';
        U.$('ocProjectDirPath').value = '';
        S.project.drives().then(function (drives) {
            // 左侧：磁盘根节点
            srcEl.innerHTML = drives.map(function (d) {
                return '<button class="oc-dir-source" data-path="' + U.escapeHtml(d.path || '') + '">' +
                    '<span class="oc-dir-source-ico">💽</span>' +
                    '<span class="oc-dir-source-text"><b>' + U.escapeHtml(d.name || d.path) + '</b>' +
                    '<small>' + U.escapeHtml(d.path || '') + '</small></span></button>';
            }).join('');
            U.qsa('.oc-dir-source', srcEl).forEach(function (b) {
                b.addEventListener('click', function () { self._loadDriveDir(b.getAttribute('data-path')); });
            });
            if (!drives.length) listEl.innerHTML = '<div class="oc-empty">未检测到磁盘</div>';
        }).catch(function (e) {
            listEl.innerHTML = '<div class="oc-empty oc-empty-err">读取失败：' + U.escapeHtml(e.message || '') + '</div>';
        });
    };

    SidebarController.prototype._loadDriveDir = function (path) {
        var self = this;
        if (!this._projState) return;
        this._projState.path = path || '';
        this._projState.parent = null;
        var listEl = U.$('ocProjectDirList');
        if (!listEl) return;
        U.$('ocProjectDirPath').value = this._projState.path;
        U.$('ocProjectDirPicked').textContent = this._projState.path || '（根）';
        listEl.innerHTML = '<div class="oc-empty">读取目录…</div>';
        S.project.dir(this._projState.path).then(function (items) {
            if (!self._projState) return;
            if (items[0] && items[0].error) {
                listEl.innerHTML = '<div class="oc-empty oc-empty-err">' + U.escapeHtml(items[0].error) + '</div>';
                return;
            }
            var dirs = items.filter(function (it) { return it.type === 'directory' || it.isDirectory; });
            var anyErr = items.filter(function (it) { return !!it.error; });
            if (anyErr.length) {
                listEl.innerHTML = '<div class="oc-empty oc-empty-err">' + U.escapeHtml(anyErr[0].error) + '</div>';
                return;
            }
            if (!dirs.length || !items.length) {
                listEl.innerHTML = '<div class="oc-empty">目录为空</div>';
                return;
            }
            listEl.innerHTML = dirs.map(function (it) {
                return '<div class="oc-dir-item is-dir" data-path="' + U.escapeHtml(it.path) + '" title="' +
                    U.escapeHtml(it.path) + '">' +
                    '<span class="oc-dir-item-ico">▸</span>' +
                    '<span class="oc-dir-item-name">' + U.escapeHtml(it.name || '') + '</span></div>';
            }).join('');
            U.qsa('.oc-dir-item', listEl).forEach(function (row) {
                row.addEventListener('click', function () {
                    self._loadDriveDir(row.getAttribute('data-path'));
                });
            });
        }).catch(function (e) {
            listEl.innerHTML = '<div class="oc-empty oc-empty-err">读取失败：' + U.escapeHtml(e.message || '') + '</div>';
        });
    };

    SidebarController.prototype._projectDirUp = function () {
        if (!this._projState) return;
        var p = (this._projState.path || '').replace(/[\\/]+$/, '');
        var idx = p.lastIndexOf('/');
        var parent = idx < 0 ? '' : p.substring(0, idx);
        if (parent === '' ) { this._loadDrives(); } else { this._loadDriveDir(parent); }
    };

    SidebarController.prototype._projectDirHome = function () {
        this._loadDrives();
    };

    SidebarController.prototype._goProjectPath = function () {
        var v = U.$('ocProjectDirPath').value.trim();
        if (!v) { this._loadDrives(); return; }
        this._loadDriveDir(v);
    };

    SidebarController.prototype._addProject = function (path) {
        if (!path) { U.toast('请先选择目录'); return; }
        var self = this;
        S.project.add(path).then(function (proj) {
            self.closeDrivePicker();
            S.project.select(proj).then(function () {
                OC.controllers.chat.newSession(true);
                self.renderProjects();
                self.renderProjectTree();
            });
        }).catch(function (e) {
            U.toast((e && e.message) || '新增项目失败');
        });
    };

    OC.controllers.sidebar = new SidebarController();
})(window.OC);
