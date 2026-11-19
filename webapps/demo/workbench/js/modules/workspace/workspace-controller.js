/* ============================================================
 * OmniCode · controllers/workspace-controller.js
 * 服务器目录树选择器（本地 / SSH 统一）：
 *   工作区切换、Maven 目录、JDK 目录、项目根目录 共用同一个弹层。
 * 交互：来源切换 → 逐级浏览 → 可直接编辑路径回车跳转 → 确认选择。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function WorkspaceController() {
        this.state = null;        // {purpose, title, source, path, onPick}
        this.rootsData = null;    // 根节点缓存
    }

    WorkspaceController.prototype.init = function () {
        var self = this;

        U.qsa('[data-close="ocDirOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { self.close(); });
        });
        var overlay = U.$('ocDirOverlay');
        if (overlay) overlay.addEventListener('click', function (e) { if (e.target === overlay) self.close(); });

        U.$('ocDirUp').addEventListener('click', function () { self.up(); });
        U.$('ocDirHome').addEventListener('click', function () { self.goHome(); });
        U.$('ocDirGo').addEventListener('click', function () { self.load(self.state.source, U.$('ocDirPath').value.trim()); });
        U.$('ocDirPath').addEventListener('keydown', function (e) {
            if (e.key === 'Enter') { e.preventDefault(); self.load(self.state.source, this.value.trim()); }
        });
        U.$('ocDirConfirm').addEventListener('click', function () { self.confirm(); });
        U.$('ocDirCancel').addEventListener('click', function () { self.close(); });

        // 表单里「浏览」按钮：data-pick="输入框 id"
        U.qsa('[data-pick]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                var inputId = btn.getAttribute('data-pick');
                var input = U.$(inputId);
                self.open({
                    purpose: inputId,
                    title: inputId === 'ocMavenDir' ? '选择 Maven 目录'
                        : (inputId === 'ocJdkDir' ? '选择 JDK 目录' : '选择项目根目录'),
                    path: input ? input.value.trim() : '',
                    onPick: function (res) {
                        if (input) {
                            input.value = res.path;
                            input.dispatchEvent(new Event('input'));
                        }
                    }
                });
            });
        });

        // Esc 关闭
        document.addEventListener('keydown', function (e) {
            if (e.key === 'Escape' && overlay && !overlay.hidden) self.close();
        });
    };

    /** 打开选择器 */
    WorkspaceController.prototype.open = function (opts) {
        opts = opts || {};
        var ws = S.workspace.current();
        this.state = {
            purpose: opts.purpose || 'workspace',
            title: opts.title || '选择服务器目录',
            source: opts.source || ws.source || 'local',
            path: opts.path || '',
            onPick: opts.onPick || null,
            homePath: null
        };
        U.$('ocDirTitle').textContent = this.state.title;
        U.$('ocDirOverlay').hidden = false;
        U.$('ocDirList').innerHTML = '<div class="oc-empty">读取中…</div>';

        var self = this;
        this.loadRoots().then(function () {
            self.renderSources();
            var st = self.state;
            if (!st) return;
            if (!st.path) {
                // 默认定位：本地 → 当前工作区/项目根；SSH → 用户主目录
                var local = (self.rootsData.local || []).filter(function (r) { return r.kind === 'project'; })[0];
                st.path = st.source === 'local'
                    ? ((S.workspace.isLocal(ws.source) && ws.path) || (local ? local.path : ''))
                    : '';
                st.homePath = st.path;
            }
            self.load(st.source, st.path);
        });
    };

    WorkspaceController.prototype.close = function () {
        U.$('ocDirOverlay').hidden = true;
        this.state = null;
    };

    // ==================== 根节点 ====================

    WorkspaceController.prototype.loadRoots = function () {
        var self = this;
        if (this.rootsData) return Promise.resolve(this.rootsData);
        return S.workspace.roots().then(function (d) {
            self.rootsData = d || { local: [], ssh: [] };
            return self.rootsData;
        }).catch(function () {
            self.rootsData = { local: [], ssh: [] };
            return self.rootsData;
        });
    };

    WorkspaceController.prototype.renderSources = function () {
        var el = U.$('ocDirSources');
        if (!el) return;
        var data = this.rootsData || { local: [], ssh: [] };
        var self = this;
        var html = '<div class="oc-dir-group-title">本机 / 服务器</div>';
        (data.local || []).forEach(function (r, i) {
            html += '<button class="oc-dir-source" data-source="local" data-path="' + U.escapeHtml(r.path) + '">' +
                '<span class="oc-dir-source-ico">' + (r.kind === 'disk' ? '▤' : (r.kind === 'home' ? '⌂' : '▦')) + '</span>' +
                '<span class="oc-dir-source-text"><b>' + U.escapeHtml(r.label) + '</b><small>' + U.escapeHtml(r.path) + '</small></span>' +
                '</button>';
        });
        if ((data.ssh || []).length) {
            html += '<div class="oc-dir-group-title">SSH 服务器</div>';
            (data.ssh || []).forEach(function (c) {
                html += '<button class="oc-dir-source" data-source="ssh:' + U.escapeHtml(String(c.id)) + '" data-path="">' +
                    '<span class="oc-dir-source-ico">▣</span>' +
                    '<span class="oc-dir-source-text"><b>' + U.escapeHtml(c.name) + '</b><small>' +
                    U.escapeHtml((c.host || '') + (c.hasPassword || c.hasKeyPath ? '' : ' · 需重新保存密码')) +
                    '</small></span></button>';
            });
        }
        el.innerHTML = html;

        U.qsa('.oc-dir-source', el).forEach(function (btn) {
            btn.classList.toggle('is-active', btn.getAttribute('data-source') === self.state.source);
            btn.addEventListener('click', function () {
                var source = btn.getAttribute('data-source');
                var path = btn.getAttribute('data-path') || '';
                self.state.source = source;
                self.state.path = path;
                U.qsa('.oc-dir-source', el).forEach(function (b) { b.classList.remove('is-active'); });
                btn.classList.add('is-active');
                self.load(source, path);
            });
        });
    };

    // ==================== 目录列举 ====================

    WorkspaceController.prototype.load = function (source, path) {
        if (!this.state) return;
        var self = this;
        this.state.source = source;
        this.state.path = path || '';
        U.$('ocDirPath').value = this.state.path;
        U.$('ocDirPicked').textContent = this.state.path || '（根）';
        U.$('ocDirList').innerHTML = '<div class="oc-empty">读取中…</div>';

        S.workspace.list(source, this.state.path).then(function (d) {
            if (!self.state) return;
            if (d && d.success === false) {
                U.$('ocDirList').innerHTML = '<div class="oc-empty oc-empty-err">' +
                    U.escapeHtml(d.error || '目录不可访问') + '</div>';
                return;
            }
            self._renderList(d || {});
        }).catch(function (e) {
            U.$('ocDirList').innerHTML = '<div class="oc-empty oc-empty-err">' +
                U.escapeHtml('读取失败：' + (e.message || e)) + '</div>';
        });
    };

    WorkspaceController.prototype._renderList = function (res) {
        var el = U.$('ocDirList');
        var self = this;
        var items = res.items || [];
        this.state.path = res.path || this.state.path;
        this.state.parent = res.parent || null;
        this._renderCrumb(res.path);

        if (!items.length) {
            el.innerHTML = '<div class="oc-empty">该目录为空</div>';
            return;
        }
        el.innerHTML = items.map(function (it) {
            var dir = it.directory;
            return '<div class="oc-dir-item' + (dir ? ' is-dir' : ' is-file') + '" data-path="' + U.escapeHtml(it.path) +
                '" data-dir="' + (dir ? '1' : '0') + '" title="' + U.escapeHtml(it.path) + '">' +
                '<span class="oc-dir-item-ico">' + (dir ? '▸' : '·') + '</span>' +
                '<span class="oc-dir-item-name">' + U.escapeHtml(it.name) + '</span>' +
                (dir ? '' : '<span class="oc-dir-item-size">' + fmtSize(it.size) + '</span>') +
                '</div>';
        }).join('');

        U.qsa('.oc-dir-item', el).forEach(function (row) {
            row.addEventListener('click', function () {
                if (row.getAttribute('data-dir') === '1') {
                    self.load(self.state.source, row.getAttribute('data-path'));
                } else {
                    U.toast('请选择目录，而不是文件');
                }
            });
        });
    };

    WorkspaceController.prototype._renderCrumb = function (path) {
        var shown = path === '.' ? '（用户目录）' : (path || '（根）');
        U.$('ocDirPath').value = path === '.' ? '' : (path || '');
        U.$('ocDirPath').setAttribute('placeholder', shown);
        U.$('ocDirPicked').textContent = shown;
        U.$('ocDirUp').disabled = !this.state.parent;
    };

    WorkspaceController.prototype.up = function () {
        if (!this.state || !this.state.parent) return;
        this.load(this.state.source, this.state.parent);
    };

    WorkspaceController.prototype.goHome = function () {
        if (!this.state) return;
        var path = this.state.homePath;
        if (path == null) {
            var local = ((this.rootsData || {}).local || []).filter(function (r) { return r.kind === 'project'; })[0];
            path = local ? local.path : '';
        }
        this.load(this.state.source, this.state.source === 'local' ? path : '');
    };

    WorkspaceController.prototype.confirm = function () {
        if (!this.state) return;
        var res = {
            source: this.state.source,
            path: this.state.path,
            name: S.workspace.label(this.state.source, this.state.path),
            purpose: this.state.purpose
        };
        if (this.state.purpose === 'workspace') {
            S.workspace.set(res);
            U.toast('工作区已切换：' + res.name);
        }
        if (typeof this.state.onPick === 'function') this.state.onPick(res);
        bus.emit(E.DIR_PICKED, res);
        this.close();
    };

    function fmtSize(size) {
        var n = Number(size) || 0;
        if (n <= 0) return '';
        if (n < 1024) return n + 'B';
        if (n < 1024 * 1024) return (n / 1024).toFixed(1) + 'K';
        return (n / 1024 / 1024).toFixed(1) + 'M';
    }

    OC.controllers.workspace = new WorkspaceController();
})(window.OC);
