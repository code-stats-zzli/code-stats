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
        var buildBtn = U.$('ocIdeBuild');
        if (buildBtn) buildBtn.addEventListener('click', function () { self.maven('clean package -DskipTests', 'package'); });

        // 运行与构建配置弹层
        U.$('ocMavenCfgBtn').addEventListener('click', function () { self.openConfig(); });
        U.qsa('[data-close="ocMavenCfgOverlay"]').forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocMavenCfgOverlay').hidden = true; });
        });
        U.$('ocMavenCfgOverlay').addEventListener('click', function (e) {
            if (e.target === U.$('ocMavenCfgOverlay')) U.$('ocMavenCfgOverlay').hidden = true;
        });
        U.$('ocMavenCfgSave').addEventListener('click', function () { self.saveConfig(); });
        U.$('ocEnvRescan').addEventListener('click', function () { self.scanEnv(true); });
        U.$('ocEnvApply').addEventListener('click', function () { self.applyDetected(); });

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

    /** 当前项目根：优先工作区（本地），其次已保存配置 */
    IdeController.prototype._defaultRoot = function () {
        var ws = S.workspace.current();
        var ide = store.get('ide') || {};
        if (ws.path && S.workspace.isLocal(ws.source)) return ws.path;
        return ide.rootDir || '';
    };

    IdeController.prototype.openConfig = function () {
        var ide = store.get('ide') || {};
        if (U.$('ocMavenRootDir')) U.$('ocMavenRootDir').value = this._defaultRoot();
        if (U.$('ocMavenDir')) U.$('ocMavenDir').value = ide.mavenDir || '';
        if (U.$('ocJdkDir')) U.$('ocJdkDir').value = ide.jdkDir || '';
        if (U.$('ocMainClass')) U.$('ocMainClass').value = ide.mainClass || 'com.omni.Bootstrap';
        U.$('ocMavenCfgOverlay').hidden = false;
        this.scanEnv(false);
    };

    /** 扫描本机 JDK / Maven 并填充候选 */
    IdeController.prototype.scanEnv = function (force) {
        var self = this;
        var root = U.$('ocMavenRootDir') ? U.$('ocMavenRootDir').value.trim() : '';
        if (U.$('ocEnvBannerText')) U.$('ocEnvBannerText').textContent = '正在扫描本机 JDK / Maven…';
        return S.env.scan(root, force).then(function (d) {
            self._envData = d || {};
            self._renderEnvOptions(d || {});
            return d;
        });
    };

    IdeController.prototype._renderEnvOptions = function (d) {
        var jdks = d.jdks || [], mavens = d.mavens || [];
        var jdkList = U.$('ocJdkOptions'), mavenList = U.$('ocMavenOptions');
        if (jdkList) {
            jdkList.innerHTML = jdks.map(function (j) {
                return '<option value="' + U.escapeHtml(j.path) + '">' + U.escapeHtml(j.label || j.version || '') + '</option>';
            }).join('');
        }
        if (mavenList) {
            mavenList.innerHTML = mavens.map(function (m) {
                return '<option value="' + U.escapeHtml(m.path) + '">' + U.escapeHtml(m.label || m.version || '') + '</option>';
            }).join('');
        }
        if (U.$('ocEnvBannerText')) {
            U.$('ocEnvBannerText').textContent = '检测到 ' + jdks.length + ' 个 JDK · ' +
                mavens.length + ' 个 Maven' + (d.project && d.project.hasPom ? ' · 项目含 pom.xml' : '');
        }

        // 未配置时自动填入最佳候选
        var ide = store.get('ide') || {};
        if (!ide.jdkDir && jdks.length) {
            var bestJ = S.env.bestJdk(d);
            if (bestJ && U.$('ocJdkDir') && !U.$('ocJdkDir').value) U.$('ocJdkDir').value = bestJ.path;
        }
        if (!ide.mavenDir && mavens.length) {
            var bestM = S.env.bestMaven(d);
            if (bestM && U.$('ocMavenDir') && !U.$('ocMavenDir').value) U.$('ocMavenDir').value = bestM.path;
        }

        var box = U.$('ocEnvDetected');
        if (!box) return;
        if (!jdks.length && !mavens.length) {
            box.hidden = false;
            box.innerHTML = '<div class="oc-env-empty">未自动发现安装路径，可点击「浏览」从服务器目录树手动选择。</div>';
            return;
        }
        box.hidden = false;
        box.innerHTML =
            (jdks.length ? '<div class="oc-env-row"><span class="oc-env-label">JDK</span>' +
                jdks.map(function (j) {
                    return '<button class="oc-env-chip-item" data-use-jdk="' + U.escapeHtml(j.path) + '">' +
                        U.escapeHtml(j.label || j.path) + '</button>';
                }).join('') + '</div>' : '') +
            (mavens.length ? '<div class="oc-env-row"><span class="oc-env-label">Maven</span>' +
                mavens.map(function (m) {
                    return '<button class="oc-env-chip-item" data-use-maven="' + U.escapeHtml(m.path) + '">' +
                        U.escapeHtml(m.label || m.path) + '</button>';
                }).join('') + '</div>' : '');

        U.qsa('[data-use-jdk]', box).forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocJdkDir').value = b.getAttribute('data-use-jdk'); });
        });
        U.qsa('[data-use-maven]', box).forEach(function (b) {
            b.addEventListener('click', function () { U.$('ocMavenDir').value = b.getAttribute('data-use-maven'); });
        });
    };

    /** 一键使用检测到的最佳 JDK / Maven */
    IdeController.prototype.applyDetected = function () {
        var d = this._envData || {};
        var j = S.env.bestJdk(d), m = S.env.bestMaven(d);
        if (j && U.$('ocJdkDir')) U.$('ocJdkDir').value = j.path;
        if (m && U.$('ocMavenDir')) U.$('ocMavenDir').value = m.path;
        U.toast(j || m ? '已填入检测结果' : '没有可用的检测结果');
    };

    IdeController.prototype.saveConfig = function () {
        var ide = store.get('ide') || {};
        ide.rootDir = (U.$('ocMavenRootDir').value || '').trim() || this._defaultRoot();
        ide.mavenDir = (U.$('ocMavenDir') ? U.$('ocMavenDir').value : '').trim();
        ide.jdkDir = (U.$('ocJdkDir') ? U.$('ocJdkDir').value : '').trim();
        ide.mainClass = (U.$('ocMainClass') ? U.$('ocMainClass').value : '').trim() || 'com.omni.Bootstrap';
        store.set('ide', ide, true);
        this._renderRunBar();
        S.config.save();
        U.$('ocMavenCfgOverlay').hidden = true;
        U.toast('运行与构建配置已保存');
    };

    IdeController.prototype.restoreConfig = function () {
        var self = this;
        this._renderRunBar();
        // 首次进入时静默扫描，填充默认 JDK / Maven
        S.env.scan(this._defaultRoot(), false).then(function (d) {
            var ide = store.get('ide') || {};
            var changed = false;
            if (!ide.jdkDir) {
                var j = S.env.bestJdk(d);
                if (j) { ide.jdkDir = j.path; changed = true; }
            }
            if (!ide.mavenDir) {
                var m = S.env.bestMaven(d);
                if (m) { ide.mavenDir = m.path; changed = true; }
            }
            if (!ide.rootDir) { ide.rootDir = self._defaultRoot(); changed = changed || !!ide.rootDir; }
            if (changed) {
                store.set('ide', ide, true);
                self._renderRunBar();
            }
        }).catch(function () {});
    };

    IdeController.prototype._renderRunBar = function () {
        var el = U.$('ocIdeMainClass');
        if (!el) return;
        var ide = store.get('ide') || {};
        var mainClass = ide.mainClass || 'com.omni.Bootstrap';
        el.textContent = mainClass;
        el.title = '项目根：' + (ide.rootDir || '') + (ide.jdkDir ? ' · JDK：' + ide.jdkDir : '') +
                   (ide.mavenDir ? ' · Maven：' + ide.mavenDir : '');
        this.renderEnvChip();
    };

    /** 运行条上的环境摘要 */
    IdeController.prototype.renderEnvChip = function () {
        var el = U.$('ocIdeEnvChip');
        if (!el) return;
        var ide = store.get('ide') || {};
        var jdk = ide.jdkDir ? shortName(ide.jdkDir) : '未配置';
        var mvn = ide.mavenDir ? shortName(ide.mavenDir) : 'PATH';
        el.textContent = 'JDK ' + jdk + ' · Maven ' + mvn;
        el.title = 'JDK：' + (ide.jdkDir || '跟随运行环境') + '\nMaven：' + (ide.mavenDir || 'PATH 中的 mvn');
        el.classList.toggle('is-missing', !ide.jdkDir);
    };

    function shortName(p) {
        if (!p) return '';
        var s = String(p).replace(/[\\/]+$/, '').split(/[\\/]/);
        return s[s.length - 1] || p;
    }

    OC.controllers.ide = new IdeController();
})(window.OC);
