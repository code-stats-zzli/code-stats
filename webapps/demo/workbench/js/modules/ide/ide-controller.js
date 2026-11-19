/* ============================================================
 * OmniCode · modules/ide/ide-controller.js
 * IDE 功能域视图逻辑：文件打开/编辑/保存、行号同步、Maven 编译打包、
 * 运行项目、自定义命令、构建日志轮询。遵循功能单位原则，独立自治。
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

        // 编辑器内容变化 → 行号 + 脏标记
        U.$('ocIdeEditor').addEventListener('input', function () { self._onEdit(); });
        U.$('ocIdeEditor').addEventListener('scroll', function () {
            var g = U.$('ocIdeGutter');
            if (g) g.scrollTop = this.scrollTop;
        });
        // Ctrl/Cmd + S 保存
        U.$('ocIdeEditor').addEventListener('keydown', function (e) {
            if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
                e.preventDefault();
                self.save();
            }
        });
        // Tab 缩进
        U.$('ocIdeEditor').addEventListener('keydown', function (e) {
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

        // Maven 生命周期按钮
        U.$('ocMavenList').addEventListener('click', function (e) {
            var item = e.target.closest('.oc-maven-item');
            if (!item) return;
            self.maven(item.dataset.cmd, item.querySelector('b').textContent);
        });
        // 自定义命令
        U.$('ocIdeCmdRun').addEventListener('click', function () { self.customCommand(); });
        U.$('ocIdeCustomCmd').addEventListener('keydown', function (e) {
            if (e.key === 'Enter') self.customCommand();
        });
        // 运行项目
        U.$('ocIdeRunApp').addEventListener('click', function () { self.runApp(); });

        // Maven 配置弹层：打开 / 关闭 / 预设 / 保存
        U.$('ocMavenCfgBtn').addEventListener('click', function () { self.openConfig(); });
        U.qsa('[data-close="ocMavenCfgOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocMavenCfgOverlay').hidden = true; });
        });
        U.$('ocMavenCfgOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocMavenCfgOverlay')) U.$('ocMavenCfgOverlay').hidden = true;
        });
        U.$('ocMavenCfgPreset').addEventListener('change', function () { self.applyPreset(this.value); });
        U.$('ocMavenCfgSave').addEventListener('click', function () { self.saveConfig(); });

        // 项目文件被点击 → 打开文件（在 sidebar 中触发 FILE_OPENED）
        bus.on(E.FILE_OPENED, function (p) { if (p && p.path) self.openFile(p.path); });

        // 加载 JDK 列表 + 恢复配置（引导后）
        bus.on(E.BOOTSTRAP_OK, function () {
            self._loadJdks();
            self.restoreConfig();
        });
    };

    /** 打开文件内容到编辑器 */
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
            bus.emit(E.FILE_OPENED, { path: path, opened: true });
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

    /** 执行 Maven 命令（异步任务 + 日志轮询） */
    IdeController.prototype.maven = function (command, label) {
        var ide = store.get('ide');
        var root = (ide.rootDir || '').trim();
        var jdk = ide.jdk || '';
        this._appendOutput('\n$ mvn ' + command + '  (于 ' + root + ')\n');
        U.setStatus('Maven ' + (label || '') + ' 执行中…', true);
        U.$('ocBuildStatus').textContent = '执行中';
        U.$('ocBuildStatus').className = 'oc-console-status is-running';

        var self = this;
        S.ide.maven(root, command, jdk).then(function (d) {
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

    /** 自定义命令：走 workbench exec（同步，适合 mvn -v 等快速命令） */
    IdeController.prototype.customCommand = function () {
        var cmd = U.$('ocIdeCustomCmd').value.trim();
        if (!cmd) return;
        var root = (store.get('ide').rootDir || '').trim();
        this._appendOutput('\n$ ' + cmd + '\n');
        U.$('ocBuildStatus').textContent = '执行中';
        U.$('ocBuildStatus').className = 'oc-console-status is-running';
        var self = this;
        S.ide.exec(cmd, root, 120).then(function (d) {
            self._appendOutput((d.output || '') + '\n');
            if (d.success === false) self._appendOutput('执行失败：' + (d.error || '') + '\n');
            self._buildDone(d.success !== false);
        }).catch(function (e) {
            self._appendOutput('异常：' + (e.message || e) + '\n');
            self._buildDone(false);
        });
    };

    /** 运行项目：优先 java/run（主类），失败提示用 Maven spring-boot:run */
    IdeController.prototype.runApp = function () {
        var ide = store.get('ide');
        var root = (ide.rootDir || '').trim();
        var jdk = ide.jdk || '';
        this._appendOutput('\n$ 运行项目（com.omni.Bootstrap）...\n');
        U.$('ocBuildStatus').textContent = '运行中';
        U.$('ocBuildStatus').className = 'oc-console-status is-running';
        var self = this;
        var classPath = root.replace(/\\/g, '/') + '/target/classes';
        S.ide.runJava(root, classPath, 'com.omni.Bootstrap', jdk).then(function (d) {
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

    /** 轮询异步任务日志，直到结束态 */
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
                if (Array.isArray(logs) && logs.length) {
                    U.$('ocIdeOutput').textContent = logs.join('\n');
                }
                var state = (d.state || '').toLowerCase();
                if (state === 'success' || state === 'failed' || state === 'finished' ||
                    state === 'done' || state === 'completed' || state === 'error' || state === 'stopped') {
                    clearInterval(self._pollTimer);
                    self._buildDone(state === 'success' || state === 'done' || state === 'finished' || state === 'completed');
                }
            });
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

    IdeController.prototype.clearOutput = function () {
        U.$('ocIdeOutput').textContent = '';
    };

    IdeController.prototype._loadJdks = function () {
        var self = this;
        S.ide.jdkList().then(function (list) {
            if (!Array.isArray(list)) return;
            var sel = U.$('ocMavenJdk');
            if (!sel) return;
            var cur = sel.value;
            sel.innerHTML = '<option value="">使用环境默认</option>' + list.map(function (j) {
                return '<option value="' + U.escapeHtml(j.path) + '">' +
                    U.escapeHtml((j.version || 'JDK') + ' · ' + (j.path || '')) + '</option>';
            }).join('');
            sel.value = cur || '';
        }).catch(function () {});
    };

    // ==================== Maven 配置弹层 ====================

    /** 打开配置弹层，回填当前配置 */
    IdeController.prototype.openConfig = function () {
        var ide = store.get('ide') || {};
        var root = U.$('ocMavenRootDir');
        var jdk = U.$('ocMavenJdk');
        var preset = U.$('ocMavenCfgPreset');
        if (root) root.value = ide.rootDir || 'D:/work/git/code-stats';
        if (preset) preset.value = ide.mavenPreset || 'default';
        // JDK 列表可能异步，稍后再回填选中值
        if (jdk) jdk.value = ide.jdk || '';
        this._applyPresetValue(ide.mavenPreset || 'default', false);
        U.$('ocMavenCfgOverlay').hidden = false;
    };

    /** 预设切换：default 用项目根，custom 保留用户输入 */
    IdeController.prototype.applyPreset = function (value) {
        this._applyPresetValue(value, true);
    };

    IdeController.prototype._applyPresetValue = function (value, overwrite) {
        var root = U.$('ocMavenRootDir');
        if (!root) return;
        if (value === 'default') {
            // 默认配置：使用内置项目根
            if (overwrite || !root.value.trim()) root.value = 'D:/work/git/code-stats';
        }
        // custom：保留用户当前输入，不做改动
    };

    /** 保存配置到 store（IDE 状态），并更新右栏摘要 */
    IdeController.prototype.saveConfig = function () {
        var ide = store.get('ide') || {};
        ide.rootDir = (U.$('ocMavenRootDir').value || '').trim() || 'D:/work/git/code-stats';
        ide.jdk = U.$('ocMavenJdk') ? U.$('ocMavenJdk').value : '';
        ide.mavenPreset = U.$('ocMavenCfgPreset') ? U.$('ocMavenCfgPreset').value : 'default';
        store.set('ide', ide, true);
        this._renderCfgSummary();
        U.$('ocMavenCfgOverlay').hidden = true;
        U.toast('Maven 配置已保存');
    };

    /** 引导后恢复配置到 store（默认值已在 store 中，这里只渲染摘要） */
    IdeController.prototype.restoreConfig = function () {
        this._renderCfgSummary();
    };

    IdeController.prototype._renderCfgSummary = function () {
        var el = U.$('ocMavenCfgSummary');
        if (!el) return;
        var ide = store.get('ide') || {};
        var root = ide.rootDir || 'D:/work/git/code-stats';
        var short = root.length > 28 ? '…' + root.substring(root.length - 27) : root;
        el.textContent = short + (ide.jdk ? ' · 指定JDK' : ' · 默认JDK');
        el.title = '项目根目录：' + root;
    };

    OC.controllers.ide = new IdeController();
})(window.OC);
