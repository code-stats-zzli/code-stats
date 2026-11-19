/* ============================================================
 * OmniCode · modules/ide/ide-controller.js
 * IDE 功能域：文件打开/编辑/保存、行号同步、Maven 生命周期构建、
 * 运行项目、异步任务日志轮询、运行与构建配置（项目根/Maven 目录/JDK 目录/主类）。
 * 遵循功能单位原则，独立自治，只通过事件与外界协作。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function IdeController() {
        this._pollTimer = null;
        this._taskId = null;
    }

    IdeController.prototype.init = function () {
        var self = this;

        // 编辑器：行号 / 脏标记 / 保存 / Tab 缩进
        U.$('ocIdeEditor').addEventListener('input', function () { self._onEdit(); });
        U.$('ocIdeEditor').addEventListener('scroll', function () {
            var g = U.$('ocIdeGutter');
            if (g) g.scrollTop = this.scrollTop;
        });
        U.$('ocIdeEditor').addEventListener('keydown', function (e) {
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') { e.preventDefault(); self.save(); }
            if (e.key === 'Tab') {
                e.preventDefault();
                var t = this, s = t.selectionStart, en = t.selectionEnd;
                t.value = t.value.substring(0, s) + '    ' + t.value.substring(en);
                t.selectionStart = t.selectionEnd = s + 4;
                self._onEdit();
            }
        });

        U.$('ocIdeSave').addEventListener('click', function () { self.save(); });
        U.$('ocIdeFormat').addEventListener('click', function () { self.format(); });
        U.$('ocIdeOutputClear').addEventListener('click', function () { self.clearOutput(); });

        // Maven 生命周期按钮（右栏，仅生命周期，无自定义命令）
        U.$('ocMavenList').addEventListener('click', function (e) {
            var item = e.target.closest('.oc-maven-item');
            if (!item) return;
            self.maven(item.dataset.cmd, item.querySelector('b').textContent);
        });

        // 顶层运行按钮
        U.$('ocIdeRunApp').addEventListener('click', function () { self.runApp(); });

        // 运行与构建配置弹层
        U.$('ocMavenCfgBtn').addEventListener('click', function () { self.openConfig(); });
        U.qsa('[data-close="ocMavenCfgOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocMavenCfgOverlay').hidden = true; });
        });
        U.$('ocMavenCfgOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocMavenCfgOverlay')) U.$('ocMavenCfgOverlay').hidden = true;
        });
        U.$('ocMavenCfgSave').addEventListener('click', function () { self.saveConfig(); });

        // 文件被点击 → 打开
        bus.on(E.FILE_OPENED, function (p) { if (p && p.path) self.openFile(p.path); });

        // 引导后恢复配置 + 渲染主类 + 解析 pom 项目信息
        bus.on(E.BOOTSTRAP_OK, function () { self.restoreConfig(); self.renderPom(); });
    };

    /** 解析 pom.xml 显示当前项目（右栏，单行不换行） */
    IdeController.prototype.renderPom = function () {
        var nameEl = U.$('ocPomProject'), modEl = U.$('ocPomModules');
        S.ide.loadPom().then(function (p) {
            if (!p) { if (nameEl) nameEl.textContent = '未读取到 pom.xml'; return; }
            var label = p.name || p.artifactId || '未命名项目';
            var coord = [p.groupId, p.artifactId, p.version].filter(Boolean).join(':');
            if (nameEl) {
                nameEl.textContent = label + (coord ? '  ·  ' + coord : '');
                nameEl.title = coord || label;
            }
            if (modEl) {
                var mods = p.modules || [];
                if (mods.length) {
                    modEl.hidden = false;
                    modEl.innerHTML = '<span class="oc-pom-mod-label">模块</span>' +
                        mods.map(function (m) { return '<span class="oc-pom-mod">' + U.escapeHtml(m) + '</span>'; }).join('');
                } else { modEl.hidden = true; modEl.innerHTML = ''; }
            }
        });
    };

    IdeController.prototype.openFile = function (path) {
        var self = this;
        U.setStatus('读取文件…', true);
        S.ide.readFile(path).then(function (d) {
            if (d.success === false) { U.toast('读取失败：' + (d.error || '未知错误')); return; }
            var content = d.content || '';
            var ide = store.get('ide');
            ide.path = path; ide.content = content; ide.dirty = false;
            store.set('ide', ide, true);
            U.$('ocIdeFilePath').textContent = path;
            U.$('ocIdeEditor').value = content;
            U.$('ocIdeDirty').hidden = true;
            self._renderGutter();
            U.setStatus('已打开', true);
        }).catch(function (e) { U.toast('读取异常：' + (e.message || e)); });
    };

    IdeController.prototype._onEdit = function () {
        var ide = store.get('ide');
        ide.content = U.$('ocIdeEditor').value;
        if (!ide.dirty) { ide.dirty = true; U.$('ocIdeDirty').hidden = false; }
        store.set('ide', ide, true);
        this._renderGutter();
    };

    IdeController.prototype._renderGutter = function () {
        var lines = U.$('ocIdeEditor').value.split('\n').length;
        var g = U.$('ocIdeGutter');
        if (!g) return;
        var html = '';
        for (var i = 1; i <= lines; i++) html += i + '\n';
        g.textContent = html;
    };

    IdeController.prototype.save = function () {
        var ide = store.get('ide');
        if (!ide.path) { U.toast('未打开文件，无法保存'); return; }
        var self = this;
        U.setStatus('保存中…', true);
        S.ide.saveFile(ide.path, U.$('ocIdeEditor').value).then(function (d) {
            if (d.success === false) { U.toast('保存失败：' + (d.error || '未知错误')); return; }
            ide.dirty = false;
            store.set('ide', ide, true);
            U.$('ocIdeDirty').hidden = true;
            U.setStatus('已保存', true);
            U.toast('已保存：' + ide.path);
        }).catch(function (e) { U.toast('保存异常：' + (e.message || e)); });
    };

    IdeController.prototype.format = function () {
        var editor = U.$('ocIdeEditor');
        var lines = editor.value.split('\n');
        var out = [], indent = 0;
        var open = /[{([]\s*$/, close = /^\s*[})\]]/;
        lines.forEach(function (line) {
            var t = line.trim();
            if (close.test(t)) indent = Math.max(0, indent - 1);
            out.push('    '.repeat(indent) + t);
            if (open.test(t)) indent++;
        });
        editor.value = out.join('\n');
        this._onEdit();
        U.toast('已做简单缩进格式化');
    };

    /** 执行 Maven 生命周期命令（异步任务 + 日志轮询） */
    IdeController.prototype.maven = function (command, label) {
        var ide = store.get('ide');
        var root = (ide.rootDir || '').trim();
        var jdk = ide.jdkDir || '';
        var mavenDir = ide.mavenDir || '';
        this._appendOutput('\n$ mvn ' + command + '  (于 ' + root + ')\n');
        U.setStatus('Maven ' + (label || '') + ' 执行中…', true);
        U.$('ocBuildStatus').textContent = '执行中';
        U.$('ocBuildStatus').className = 'oc-console-status is-running';

        var self = this;
        S.ide.maven(root, command, jdk, mavenDir).then(function (d) {
            if (d.success === false) {
                self._appendOutput('启动失败：' + (d.error || '未知错误') + '\n');
                self._buildDone(false);
                return;
            }
            self._taskId = d.taskId;
            self._pollLog();
        }).catch(function (e) {
            self._appendOutput('异常：' + (e.message || e) + '\n');
            self._buildDone(false);
        });
    };

    /** 运行项目：按配置的主类通过 java/run 启动 */
    IdeController.prototype.runApp = function () {
        var ide = store.get('ide');
        var root = (ide.rootDir || '').trim();
        var jdk = ide.jdkDir || '';
        var mainClass = (ide.mainClass || 'com.omni.Bootstrap').trim();
        this._appendOutput('\n$ 运行项目（' + mainClass + '）...\n');
        U.$('ocBuildStatus').textContent = '运行中';
        U.$('ocBuildStatus').className = 'oc-console-status is-running';
        var self = this;
        var classPath = root.replace(/\\/g, '/') + '/target/classes';
        S.ide.runJava(root, classPath, mainClass, jdk).then(function (d) {
            if (d.success === false) {
                self._appendOutput('启动失败：' + (d.error || '未知错误') + '\n');
                self._appendOutput('提示：可先执行 package 打包，再运行目标 jar。\n');
                self._buildDone(false);
                return;
            }
            self._taskId = d.taskId;
            self._appendOutput('已启动，任务 ' + d.taskId + '，输出见下方。\n');
            self._pollLog();
        }).catch(function (e) {
            self._appendOutput('异常：' + (e.message || e) + '\n');
            self._buildDone(false);
        });
    };

    /** 轮询异步任务日志直到结束态 */
    IdeController.prototype._pollLog = function () {
        var self = this;
        if (this._pollTimer) clearInterval(this._pollTimer);
        this._pollTimer = setInterval(function () {
            if (!self._taskId) { clearInterval(self._pollTimer); return; }
            S.ide.taskLog(self._taskId).then(function (d) {
                if (d.success === false) {
                    clearInterval(self._pollTimer);
                    self._appendOutput((d.error || '') + '\n');
                    self._buildDone(false);
                    return;
                }
                var logs = d.logs || [];
                if (Array.isArray(logs) && logs.length) U.$('ocIdeOutput').textContent = logs.join('\n');
                var state = (d.state || '').toLowerCase();
                if (state === 'success' || state === 'failed' || state === 'finished' ||
                    state === 'done' || state === 'completed' || state === 'error' || state === 'stopped') {
                    clearInterval(self._pollTimer);
                    self._buildDone(state === 'success' || state === 'done' || state === 'finished' || state === 'completed');
                }
            }).catch(function () {});
        }, 1200);
    };

    IdeController.prototype._buildDone = function (ok) {
        U.$('ocBuildStatus').textContent = ok ? '成功' : '结束/失败';
        U.$('ocBuildStatus').className = 'oc-console-status ' + (ok ? 'is-ok' : 'is-fail');
        U.setStatus(ok ? '执行完成' : '执行结束', ok);
        bus.emit(E.BUILD_DONE, { success: ok });
    };

    IdeController.prototype._appendOutput = function (text) {
        var el = U.$('ocIdeOutput');
        if (!el) return;
        if (el.textContent.indexOf('等待执行') === 0) el.textContent = '';
        el.textContent += text;
        el.scrollTop = el.scrollHeight;
    };

    IdeController.prototype.clearOutput = function () { U.$('ocIdeOutput').textContent = ''; };

    // ==================== 运行与构建配置弹层 ====================

    IdeController.prototype.openConfig = function () {
        var ide = store.get('ide') || {};
        if (U.$('ocMavenRootDir')) U.$('ocMavenRootDir').value = ide.rootDir || 'D:/work/git/code-stats';
        if (U.$('ocMavenDir')) U.$('ocMavenDir').value = ide.mavenDir || '';
        if (U.$('ocJdkDir')) U.$('ocJdkDir').value = ide.jdkDir || '';
        if (U.$('ocMainClass')) U.$('ocMainClass').value = ide.mainClass || 'com.omni.Bootstrap';
        U.$('ocMavenCfgOverlay').hidden = false;
    };

    IdeController.prototype.saveConfig = function () {
        var ide = store.get('ide') || {};
        ide.rootDir = (U.$('ocMavenRootDir').value || '').trim() || 'D:/work/git/code-stats';
        ide.mavenDir = (U.$('ocMavenDir') ? U.$('ocMavenDir').value : '').trim();
        ide.jdkDir = (U.$('ocJdkDir') ? U.$('ocJdkDir').value : '').trim();
        ide.mainClass = (U.$('ocMainClass') ? U.$('ocMainClass').value : '').trim() || 'com.omni.Bootstrap';
        store.set('ide', ide, true);
        this._renderRunBar();
        U.$('ocMavenCfgOverlay').hidden = true;
        U.toast('运行与构建配置已保存');
    };

    IdeController.prototype.restoreConfig = function () { this._renderRunBar(); };

    IdeController.prototype._renderRunBar = function () {
        var el = U.$('ocIdeMainClass');
        if (!el) return;
        var ide = store.get('ide') || {};
        var mainClass = ide.mainClass || 'com.omni.Bootstrap';
        el.textContent = mainClass;
        el.title = '项目根：' + (ide.rootDir || '') + (ide.jdkDir ? ' · JDK：' + ide.jdkDir : '') +
                   (ide.mavenDir ? ' · Maven：' + ide.mavenDir : '');
    };

    OC.controllers.ide = new IdeController();
})(window.OC);
