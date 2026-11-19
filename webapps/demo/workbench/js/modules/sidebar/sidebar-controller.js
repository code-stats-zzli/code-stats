/* ============================================================
 * OmniCode · controllers/sidebar-controller.js
 * 负责：左栏会话列表、项目文件列表、新建/删除会话、折叠展开。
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

        U.$('ocNewSession').addEventListener('click', function () {
            OC.controllers.chat.newSession();
        });
        U.$('ocRefreshSessions').addEventListener('click', function () { S.session.list(); });
        U.$('ocRefreshProjects').addEventListener('click', function () { S.file.loadProjects(); });

        U.$('ocCollapseSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.add('is-collapsed');
            U.$('ocSidebarRail').hidden = false;
        });
        U.$('ocExpandSidebar').addEventListener('click', function () {
            U.$('ocSidebar').classList.remove('is-collapsed');
            U.$('ocSidebarRail').hidden = true;
        });
    };

    SidebarController.prototype.renderSessions = function () {
        var el = U.$('ocSessionList');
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
                if (del) { e.stopPropagation(); self._delete(del.getAttribute('data-del')); return; }
                OC.controllers.chat.openSession(item.getAttribute('data-id'));
            });
        });
    };

    SidebarController.prototype._delete = function (id) {
        OC.controllers.chat.deleteSession(id);
    };

    SidebarController.prototype.renderProjects = function () {
        var el = U.$('ocProjectList');
        var list = (store.get('projects') || []).slice(0, 30);
        if (!list.length) { el.innerHTML = '<div class="oc-empty">未读取到项目文件</div>'; return; }
        el.innerHTML = list.map(function (c) {
            var isDir = c.isDirectory || c.type === 'directory' || c.dir;
            return '<div class="oc-item oc-project-item" data-path="' + U.escapeHtml(c.path || c.name) + '" ' +
                'data-name="' + U.escapeHtml(c.name) + '" title="' + U.escapeHtml(c.path || c.name) + '">' +
                '<span class="oc-item-ico">' + (isDir ? '▸' : '·') + '</span>' +
                '<span class="oc-item-text">' + U.escapeHtml(c.name) + '</span></div>';
        }).join('');
        U.qsa('.oc-project-item', el).forEach(function (item) {
            var path = item.getAttribute('data-path');
            var name = item.getAttribute('data-name');
            var isDir = item.querySelector('.oc-item-ico') &&
                item.querySelector('.oc-item-ico').textContent === '▸';
            item.addEventListener('click', function () {
                if (isDir) return; // 目录暂不支持展开，仅文件可操作
                // 依据当前模式：IDE 模式直接打开编辑；否则加入对话上下文
                if (store.get('mode') === 'ide') {
                    bus.emit(E.FILE_OPENED, { path: path });
                } else {
                    S.file.attach(path).then(function () {
                        U.toast('已加入上下文：' + name);
                    });
                }
            });
            item.addEventListener('dblclick', function () {
                if (isDir) return;
                // 双击始终在 IDE 打开文件
                bus.emit(E.FILE_OPENED, { path: path });
                bus.emit(E.MODE_CHANGED, { mode: 'ide', fromBus: true });
            });
        });
    };

    OC.controllers.sidebar = new SidebarController();
})(window.OC);
