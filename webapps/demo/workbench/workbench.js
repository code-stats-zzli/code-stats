(function () {
    'use strict';

    // ==================== 状态 ====================
    var state = {
        sessions: [],
        currentSession: null,
        models: [],
        usage: null,
        config: {},
        messages: [],
        attachments: [],
        sending: false,
        projects: []
    };

    var $ = function (id) { return document.getElementById(id); };
    var api = function (path) { return window.apiUrl ? window.apiUrl(path) : path; };

    // ==================== 工具函数 ====================
    function toast(msg) {
        var el = $('wbToast');
        el.textContent = msg;
        el.classList.add('show');
        clearTimeout(el._t);
        el._t = setTimeout(function () { el.classList.remove('show'); }, 2400);
    }

    function setStatus(text, ok) {
        var s = $('wbTopStatus');
        if (!s) return;
        s.querySelector('.wb-status-dot').style.background = ok === false ? '#ef4444' : '#22c55e';
        s.querySelector('.wb-status-text').textContent = text;
    }

    function escapeHtml(s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    function fmtTime(ts) {
        if (!ts) return '';
        var d = new Date(ts);
        var now = new Date();
        var hm = ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
        if (d.toDateString() === now.toDateString()) return '今天 ' + hm;
        return (d.getMonth() + 1) + '/' + d.getDate() + ' ' + hm;
    }

    function uid() { return 's-' + Date.now() + '-' + Math.floor(Math.random() * 900 + 100); }

    function post(path, body) {
        return fetch(api(path), {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body || {})
        }).then(function (r) { return r.json(); });
    }

    function get(path) {
        return fetch(api(path)).then(function (r) { return r.json(); });
    }

    // ==================== 初始化 ====================
    function init() {
        bindTopNav();
        bindChat();
        bindTools();
        bindRight();
        bindSessionPanel();
        bootstrapData();
    }

    function bootstrapData() {
        setStatus('加载中…', true);
        get('/workbench/api/bootstrap').then(function (data) {
            if (!data.success) throw new Error(data.error || '加载失败');
            state.sessions = data.sessions || [];
            state.models = data.models || [];
            state.usage = data.usage || {};
            state.config = data.config || {};
            renderModels();
            renderUsage();
            renderSessions();
            renderContextInfo();
            applyConfig();
            loadProjects();
            loadDbSources();
            loadApiList();
            loadSshConns();
            // 恢复上次会话
            var lastId = state.config.lastSessionId;
            var target = lastId ? state.sessions.find(function (s) { return s.id === lastId; }) : state.sessions[0];
            if (target) openSession(target.id); else newSession(false);
            setStatus('就绪', true);
        }).catch(function (e) {
            setStatus('加载失败', false);
            toast('初始化失败: ' + e.message);
        });
    }

    // ==================== 顶栏核心功能 ====================
    function bindTopNav() {
        $('wbCoreNav').addEventListener('click', function (e) {
            var btn = e.target.closest('.wb-core-btn');
            if (!btn) return;
            var action = btn.dataset.action;
            document.querySelectorAll('.wb-core-btn').forEach(function (b) { b.classList.toggle('active', b === btn); });
            handleCoreAction(action);
        });
    }

    function handleCoreAction(action) {
        switch (action) {
            case 'chat':
                $('wbUserInput').focus();
                break;
            case 'review':
                switchTool('file');
                $('wbFilePath').value = 'README.md';
                doFileRead();
                toast('项目梳理：已加载 README.md，可继续查看核心源码');
                break;
            case 'run':
                switchTool('exec');
                $('wbExecCmd').value = 'java -cp target/CodeStats-1.0.jar com.omni.Bootstrap';
                toast('已填入运行命令，确认后点击执行');
                break;
            case 'build':
                switchTool('exec');
                $('wbExecCmd').value = 'mvn clean package -DskipTests';
                toast('已填入编译命令，确认后点击执行');
                break;
            case 'deploy':
                switchTool('ssh');
                toast('部署：选择 SSH 连接后执行远程部署命令');
                break;
            case 'aideploy':
                get('/agent/api/ollama/status').then(function (d) {
                    var msg = d.status === 'ok'
                        ? 'AI 部署：Ollama 已就绪 (' + (d.version || '') + ')，可在模型选择中切换本地模型'
                        : 'AI 部署：Ollama 未运行，请在「系统管理」或本地启动 Ollama';
                    toast(msg);
                }).catch(function () { toast('AI 部署：无法检测 Ollama 服务'); });
                break;
        }
    }

    // ==================== 对话 ====================
    function bindChat() {
        $('wbSendBtn').addEventListener('click', sendMessage);
        $('wbUserInput').addEventListener('keydown', function (e) {
            if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); sendMessage(); }
        });
        $('wbAttachBtn').addEventListener('click', openFileModal);
    }

    function currentModel() {
        var sel = $('wbModelSelect');
        var opt = sel.options[sel.selectedIndex];
        return opt ? { value: sel.value, backend: opt.dataset.backend || $('wbBackendSelect').value, label: opt.textContent } : null;
    }

    function sendMessage() {
        if (state.sending) return;
        var input = $('wbUserInput');
        var text = input.value.trim();
        if (!text) return;

        // 附加上下文
        if (state.attachments.length) {
            var ctx = state.attachments.map(function (a) { return '【文件: ' + a.name + '】\n' + (a.content || ''); }).join('\n\n');
            text = text + '\n\n--- 附加文件上下文 ---\n' + ctx;
        }

        input.value = '';
        state.messages.push({ role: 'user', content: text });
        appendMsg('user', text, true);
        var loading = appendLoading();
        state.sending = true;
        $('wbSendBtn').disabled = true;

        var model = currentModel() || {};
        var body = {
            sessionId: state.currentSession ? state.currentSession.id : uid(),
            question: text,
            messages: state.messages,
            backend: $('wbBackendSelect').value,
            model: model.value,
            temperature: parseFloat($('wbTemperature').value) || 0.7
        };
        if ($('wbBackendSelect').value === 'custom') {
            body.customUrl = $('wbCustomUrl').value.trim();
            body.customKey = $('wbCustomKey').value.trim();
        }

        post('/workbench/api/chat', body).then(function (data) {
            loading.remove();
            state.sending = false;
            $('wbSendBtn').disabled = false;
            if (data.success === false) {
                appendMsg('assistant', '❌ 错误: ' + (data.error || '未知错误'));
                return;
            }
            var reply = data.response || '';
            state.messages.push({ role: 'assistant', content: reply });
            appendMsg('assistant', reply, true);
            saveCurrentSession();
            refreshUsage();
        }).catch(function (e) {
            loading.remove();
            state.sending = false;
            $('wbSendBtn').disabled = false;
            appendMsg('assistant', '❌ 请求失败: ' + e.message);
        });
    }

    function appendMsg(role, content, raw) {
        var box = $('wbMessages');
        var wrap = document.createElement('div');
        wrap.className = 'wb-msg ' + role;
        var avatar = document.createElement('div');
        avatar.className = 'wb-avatar';
        avatar.textContent = role === 'user' ? '我' : '◆';
        var body = document.createElement('div');
        body.className = 'wb-msg-body';
        var name = document.createElement('div');
        name.className = 'wb-msg-name';
        name.textContent = role === 'user' ? '我' : 'CodeBuddy';
        var contentEl = document.createElement('div');
        contentEl.className = 'wb-msg-content';
        contentEl.innerHTML = raw ? formatContent(content) : escapeHtml(content);
        body.appendChild(name); body.appendChild(contentEl);
        wrap.appendChild(avatar); wrap.appendChild(body);
        box.appendChild(wrap);
        box.scrollTop = box.scrollHeight;
        return wrap;
    }

    function formatContent(s) {
        return escapeHtml(s)
            .replace(/```([\s\S]*?)```/g, function (m, code) { return '<code>' + code + '</code>'; })
            .replace(/`([^`]+)`/g, '<code>$1</code>');
    }

    function appendLoading() {
        var box = $('wbMessages');
        var wrap = document.createElement('div');
        wrap.className = 'wb-msg assistant';
        wrap.innerHTML = '<div class="wb-avatar">◆</div><div class="wb-msg-body"><div class="wb-msg-name">CodeBuddy</div>' +
            '<div class="wb-msg-content loading-dots">思考中</div></div>';
        box.appendChild(wrap);
        box.scrollTop = box.scrollHeight;
        return wrap;
    }

    // ==================== 会话 ====================
    function bindSessionPanel() {
        $('wbNewSession').addEventListener('click', function () { newSession(true); });
        $('wbNewSessionTop').addEventListener('click', function () { newSession(true); });
        $('wbDeleteSession').addEventListener('click', deleteCurrentSession);
        $('wbRenameSession').addEventListener('click', renameCurrentSession);
        $('wbCollapseLeft').addEventListener('click', function () {
            $('wbLeft').classList.add('collapsed');
            $('wbLeftRail').style.display = 'flex';
        });
        $('wbExpandLeft').addEventListener('click', function () {
            $('wbLeft').classList.remove('collapsed');
            $('wbLeftRail').style.display = 'none';
        });
        $('wbRefreshProjects').addEventListener('click', loadProjects);
    }

    function renderSessions() {
        var el = $('wbSessionList');
        if (!state.sessions.length) { el.innerHTML = '<div class="wb-hint">暂无会话，点击新建</div>'; return; }
        el.innerHTML = state.sessions.map(function (s) {
            var active = state.currentSession && s.id === state.currentSession.id;
            return '<div class="wb-item ' + (active ? 'active' : '') + '" data-id="' + s.id + '">' +
                '<span class="wb-item-icon">💬</span>' +
                '<span class="wb-item-text" title="' + escapeHtml(s.title) + '">' + escapeHtml(s.title) + '</span>' +
                '<span class="wb-item-del" data-del="' + s.id + '" title="删除">✕</span>' +
                '<span style="font-size:10px;color:#94a3b8">' + fmtTime(s.updatedAt) + '</span></div>';
        }).join('');
        el.querySelectorAll('.wb-item').forEach(function (item) {
            item.addEventListener('click', function (e) {
                var del = e.target.closest('[data-del]');
                if (del) {
                    e.stopPropagation();
                    deleteSession(del.getAttribute('data-del'));
                    return;
                }
                openSession(item.getAttribute('data-id'));
            });
        });
    }

    function openSession(id) {
        var s = state.sessions.find(function (x) { return x.id === id; });
        if (!s) return;
        state.currentSession = s;
        state.messages = (s.messages || []).slice();
        $('wbChatTitle').textContent = s.title || '未命名会话';
        $('wbChatMeta').textContent = fmtTime(s.updatedAt);
        var box = $('wbMessages');
        box.innerHTML = '';
        if (!state.messages.length) {
            box.innerHTML = '<div class="wb-msg assistant"><div class="wb-avatar">◆</div><div class="wb-msg-body">' +
                '<div class="wb-msg-name">CodeBuddy</div><div class="wb-msg-content md-body">已打开会话，输入你的需求开始对话。</div></div></div>';
        } else {
            state.messages.forEach(function (m) { appendMsg(m.role, m.content, true); });
        }
        renderSessions();
        saveConfig();
    }

    function newSession(refresh) {
        state.currentSession = { id: uid(), title: '新会话', createdAt: Date.now(), updatedAt: Date.now() };
        state.messages = [];
        $('wbChatTitle').textContent = '新会话';
        $('wbChatMeta').textContent = '';
        $('wbMessages').innerHTML = '<div class="wb-msg assistant"><div class="wb-avatar">◆</div><div class="wb-msg-body">' +
            '<div class="wb-msg-name">CodeBuddy</div><div class="wb-msg-content md-body">新会话已创建，请问有什么可以帮你？</div></div></div>';
        if (refresh !== false) renderSessions();
        saveConfig();
    }

    function saveCurrentSession() {
        if (!state.currentSession) return;
        state.currentSession.messages = state.messages.slice(-40);
        state.currentSession.updatedAt = Date.now();
        post('/workbench/api/session/save', { session: state.currentSession }).then(function (data) {
            if (data.success && data.session) {
                var idx = state.sessions.findIndex(function (s) { return s.id === data.session.id; });
                if (idx >= 0) state.sessions[idx] = data.session; else state.sessions.unshift(data.session);
                state.currentSession = data.session;
                $('wbChatTitle').textContent = data.session.title || '新会话';
                renderSessions();
                saveConfig();
            }
        });
    }

    function deleteSession(id) {
        if (!confirm('确定删除该会话？')) return;
        post('/workbench/api/session/delete', { id: id }).then(function () {
            state.sessions = state.sessions.filter(function (s) { return s.id !== id; });
            if (state.currentSession && state.currentSession.id === id) newSession(false);
            renderSessions();
            toast('会话已删除');
        });
    }

    function deleteCurrentSession() {
        if (!state.currentSession) return;
        deleteSession(state.currentSession.id);
    }

    function renameCurrentSession() {
        if (!state.currentSession) return;
        var name = prompt('重命名会话', state.currentSession.title || '');
        if (!name || !name.trim()) return;
        post('/workbench/api/session/rename', { id: state.currentSession.id, title: name.trim() }).then(function () {
            state.currentSession.title = name.trim();
            $('wbChatTitle').textContent = name.trim();
            var s = state.sessions.find(function (x) { return x.id === state.currentSession.id; });
            if (s) s.title = name.trim();
            renderSessions();
        });
    }

    // ==================== 工具区 ====================
    function bindTools() {
        $('wbToolsTabs').addEventListener('click', function (e) {
            var tab = e.target.closest('.wb-tool-tab');
            if (tab) switchTool(tab.dataset.tool);
        });
        $('wbToggleTools').addEventListener('click', function () {
            $('wbTools').classList.toggle('collapsed');
        });
        // 命令
        $('wbExecRun').addEventListener('click', doExec);
        $('wbExecCmd').addEventListener('keydown', function (e) { if (e.key === 'Enter') doExec(); });
        // SSH
        $('wbSshRefresh').addEventListener('click', loadSshConns);
        $('wbSshTest').addEventListener('click', function () { doSsh('echo SSH_OK'); });
        $('wbSshExec').addEventListener('click', function () { doSsh($('wbSshCmd').value.trim()); });
        // 文件
        $('wbFileRead').addEventListener('click', doFileRead);
        $('wbFileSave').addEventListener('click', doFileSave);
        // 数据库
        $('wbDbRefresh').addEventListener('click', loadDbSources);
    }

    function switchTool(tool) {
        document.querySelectorAll('.wb-tool-tab').forEach(function (t) { t.classList.toggle('active', t.dataset.tool === tool); });
        document.querySelectorAll('.wb-tool-pane').forEach(function (p) { p.classList.toggle('active', p.getAttribute('data-pane') === tool); });
        $('wbTools').classList.remove('collapsed');
    }

    function doExec() {
        var cmd = $('wbExecCmd').value.trim();
        if (!cmd) { toast('请输入命令'); return; }
        var out = $('wbExecOutput');
        out.textContent = '$ ' + cmd + '\n执行中…';
        post('/workbench/api/exec', {
            cmd: cmd, cwd: $('wbExecCwd').value.trim(), timeout: parseInt($('wbExecTimeout').value) || 30
        }).then(function (d) {
            if (d.blocked) { out.textContent = '$ ' + cmd + '\n⛔ ' + d.error; return; }
            var head = '$ ' + cmd + (d.success ? '' : '  [退出码 ' + d.exitCode + ']') + '\n';
            out.textContent = head + (d.output || d.error || '(无输出)') + '\n—— 耗时 ' + (d.durationMs || 0) + 'ms · cwd=' + (d.cwd || '');
        }).catch(function (e) { out.textContent = '$ ' + cmd + '\n❌ 请求失败: ' + e.message; });
    }

    function loadSshConns() {
        get('/sys/api/ssh/connections').then(function (d) {
            var sel = $('wbSshConn');
            var list = (d && d.success && d.data) || (d && d.data) || [];
            if (!Array.isArray(list)) list = [];
            sel.innerHTML = '<option value="">选择 SSH 连接…</option>' + list.map(function (c) {
                return '<option value="' + c.id + '">' + escapeHtml(c.name || c.host) + ' (' + c.username + '@' + c.host + ')</option>';
            }).join('');
        }).catch(function () {
            $('wbSshConn').innerHTML = '<option value="">加载失败</option>';
        });
    }

    function doSsh(cmd) {
        if (!cmd) { toast('请输入远程命令'); return; }
        var id = $('wbSshConn').value;
        if (!id) { toast('请先选择 SSH 连接'); return; }
        var out = $('wbSshOutput');
        out.textContent = '$ ' + cmd + '\n执行中…';
        post('/sys/api/ssh/exec', { id: id, cmd: cmd }).then(function (d) {
            var data = d.data || d;
            if (d.success === false) { out.textContent = '$ ' + cmd + '\n❌ ' + (d.error || '执行失败'); return; }
            out.textContent = '$ ' + cmd + '\n' + (data.stdout || '') + (data.stderr || '\n' + data.stderr) +
                '\n—— 退出码 ' + data.exitCode + ' · 耗时 ' + data.durationMs + 'ms';
        }).catch(function (e) { out.textContent = '$ ' + cmd + '\n❌ ' + e.message; });
    }

    function doFileRead() {
        var path = $('wbFilePath').value.trim();
        if (!path) { toast('请输入文件路径'); return; }
        get('/files/api/read?path=' + encodeURIComponent(path)).then(function (d) {
            if (d.content !== undefined) {
                $('wbFileContent').value = d.content;
                $('wbFileStatus').textContent = '✓ 已读取 ' + path + ' (' + d.content.length + ' 字符)';
            } else {
                $('wbFileStatus').textContent = '✕ ' + (d.error || '读取失败');
            }
        }).catch(function (e) { $('wbFileStatus').textContent = '✕ ' + e.message; });
    }

    function doFileSave() {
        var path = $('wbFilePath').value.trim();
        if (!path) { toast('请输入文件路径'); return; }
        if (!confirm('确定保存修改到 ' + path + ' ?')) return;
        post('/files/api/save', { path: path, content: $('wbFileContent').value }).then(function (d) {
            $('wbFileStatus').textContent = d.success !== false ? '✓ 已保存 ' + path : '✕ ' + (d.error || '保存失败');
        }).catch(function (e) { $('wbFileStatus').textContent = '✕ ' + e.message; });
    }

    function loadDbSources() {
        get('/datasource/api/list').then(function (d) {
            var list = d.data || d.sources || (Array.isArray(d) ? d : []);
            if (!Array.isArray(list)) list = [];
            var sel = $('wbDbSource');
            sel.innerHTML = '<option value="">选择数据源…</option>' + list.map(function (s) {
                return '<option value="' + (s.id || '') + '">' + escapeHtml(s.name || s.jdbcUrl || ('数据源 ' + s.id)) + '</option>';
            }).join('');
            $('wbDbList').innerHTML = list.length ? list.map(function (s) {
                return '<div class="wb-db-item"><span>🗄️</span><span>' + escapeHtml(s.name || s.jdbcUrl || s.id) +
                    '</span><span style="margin-left:auto;color:#94a3b8;font-size:11px">' + escapeHtml(s.dbType || '') + '</span></div>';
            }).join('') : '<div class="wb-tool-note">暂无已配置的数据源，请在「数据库」页签添加。</div>';
        }).catch(function () { $('wbDbList').textContent = '加载失败'; });
    }

    function loadApiList() {
        get('/api/publish/api/list').then(function (d) {
            var list = d.data || d.list || (Array.isArray(d) ? d : []);
            if (!Array.isArray(list)) list = [];
            $('wbApiList').innerHTML = list.length ? list.slice(0, 30).map(function (a) {
                return '<div class="wb-db-item"><span>🔌</span><span>' + escapeHtml(a.name || a.path) +
                    '</span><span style="margin-left:auto;color:#0066ff;font-size:11px">' + escapeHtml(a.method || '') + ' ' + escapeHtml(a.path || '') + '</span></div>';
            }).join('') : '<div class="wb-tool-note">暂无已发布的 API，请在「API 调试 / 接口发布」页签创建。</div>';
        }).catch(function () { $('wbApiList').textContent = '加载失败'; });
    }

    function loadProjects() {
        get('/files/api/tree?rootType=local&path=').then(function (d) {
            var children = d.children || (d.data && d.data.children) || [];
            if (!Array.isArray(children)) children = [];
            state.projects = children.filter(function (c) { return c.isDirectory || c.type === 'directory' || c.dir; });
            var el = $('wbProjectList');
            var list = children.slice(0, 20);
            el.innerHTML = list.length ? list.map(function (c) {
                var isDir = c.isDirectory || c.type === 'directory' || c.dir;
                return '<div class="wb-item" data-path="' + escapeHtml(c.path || c.name) + '">' +
                    '<span class="wb-item-icon">' + (isDir ? '📁' : '📄') + '</span>' +
                    '<span class="wb-item-text" title="' + escapeHtml(c.path || c.name) + '">' + escapeHtml(c.name) + '</span></div>';
            }).join('') : '<div class="wb-hint">无法读取项目根目录</div>';
            el.querySelectorAll('.wb-item').forEach(function (item) {
                item.addEventListener('click', function () {
                    var p = item.getAttribute('data-path');
                    $('wbExecCwd').value = p;
                    switchTool('exec');
                    toast('工作目录已设为 ' + p);
                });
            });
        }).catch(function () { $('wbProjectList').innerHTML = '<div class="wb-hint">加载失败</div>'; });
    }

    // ==================== 右栏 ====================
    function bindRight() {
        $('wbModelSelect').addEventListener('change', function () {
            var m = currentModel();
            $('wbModelDesc').textContent = m ? (m.desc || '') : '';
            if (m) $('wbBackendSelect').value = m.backend;
            onBackendChange();
            saveConfig();
        });
        $('wbBackendSelect').addEventListener('change', onBackendChange);
        $('wbTemperature').addEventListener('change', saveConfig);
        $('wbUsageReset').addEventListener('click', function () {
            post('/workbench/api/usage/reset', {}).then(function () {
                state.usage = { totalRequests: 0, totalPromptChars: 0, totalReplyChars: 0, totalDurationMs: 0 };
                renderUsage();
                toast('用量统计已重置');
            });
        });
    }

    function onBackendChange() {
        $('wbCustomCfg').style.display = $('wbBackendSelect').value === 'custom' ? 'flex' : 'none';
    }

    function renderModels() {
        var sel = $('wbModelSelect');
        sel.innerHTML = state.models.map(function (m) {
            return '<option value="' + escapeHtml(m.value) + '" data-backend="' + m.backend + '"' +
                (m.isDefault ? ' selected' : '') + '>' + escapeHtml(m.label) + '</option>';
        }).join('');
        var def = state.models.find(function (m) { return m.isDefault; });
        if (def) { $('wbModelDesc').textContent = def.desc || ''; $('wbBackendSelect').value = def.backend; }
        onBackendChange();
    }

    function renderUsage() {
        var u = state.usage || {};
        $('wbUsageReq').textContent = u.totalRequests || 0;
        var tok = Math.round(((u.totalPromptChars || 0) + (u.totalReplyChars || 0)) / 2.5);
        $('wbUsageTok').textContent = tok > 1000 ? (tok / 1000).toFixed(1) + 'k' : tok;
        $('wbUsageMs').textContent = u.totalDurationMs || 0;
        var pct = Math.min(100, (u.totalRequests || 0) * 5);
        $('wbUsageBar').style.width = pct + '%';
    }

    function refreshUsage() {
        get('/workbench/api/usage').then(function (d) {
            if (d.usage) { state.usage = d.usage; renderUsage(); }
        });
    }

    function renderContextInfo() {
        var msgs = state.messages.length;
        var chars = state.messages.reduce(function (a, m) { return a + (m.content || '').length; }, 0);
        $('wbContextInfo').innerHTML =
            '当前会话消息：<b>' + msgs + '</b> 条<br>' +
            '上下文字符：<b>' + chars + '</b><br>' +
            '附加文件：<b>' + state.attachments.length + '</b> 个<br>' +
            '项目根：<b>' + escapeHtml(state.config.projectRoot || './') + '</b>';
    }

    function applyConfig() {
        if (state.config.model) {
            var sel = $('wbModelSelect');
            for (var i = 0; i < sel.options.length; i++) {
                if (sel.options[i].value === state.config.model) { sel.selectedIndex = i; break; }
            }
        }
        if (state.config.temperature) $('wbTemperature').value = state.config.temperature;
        if (state.config.backend) $('wbBackendSelect').value = state.config.backend;
        onBackendChange();
    }

    function saveConfig() {
        var m = currentModel() || {};
        state.config = {
            model: m.value,
            backend: $('wbBackendSelect').value,
            temperature: parseFloat($('wbTemperature').value) || 0.7,
            lastSessionId: state.currentSession ? state.currentSession.id : null,
            projectRoot: $('wbExecCwd').value || './'
        };
        post('/workbench/api/config/save', { config: state.config });
    }

    // ==================== 文件引用弹窗 ====================
    function openFileModal() {
        $('wbFileModal').style.display = 'flex';
        $('wbFileSearch').value = '';
        renderFilePicker('');
        $('wbFileSearch').focus();
    }

    function closeFileModal() { $('wbFileModal').style.display = 'none'; }

    function renderFilePicker(keyword) {
        // 从已知项目路径或常用路径检索
        var roots = ['README.md', 'pom.xml', 'src/main/java/com/omni/Bootstrap.java',
            'src/main/resources/application.properties', 'webapps/demo/index.html'];
        state.projects.forEach(function (p) { roots.push(p.path || p.name); });
        var list = roots.filter(function (p) { return !keyword || p.toLowerCase().indexOf(keyword.toLowerCase()) >= 0; });
        $('wbFilePicker').innerHTML = list.map(function (p) {
            return '<div class="wb-pick-item" data-path="' + escapeHtml(p) + '">📄 ' + escapeHtml(p) + '</div>';
        }).join('') || '<div class="wb-hint">无匹配文件，可直接输入路径后按回车</div>';
        $('wbFilePicker').querySelectorAll('.wb-pick-item').forEach(function (item) {
            item.addEventListener('click', function () { attachFile(item.getAttribute('data-path')); });
        });
    }

    function attachFile(path) {
        get('/files/api/read?path=' + encodeURIComponent(path)).then(function (d) {
            var content = d.content || '';
            if (content.length > 6000) content = content.substring(0, 6000) + '\n...(已截断)';
            state.attachments.push({ name: path, path: path, content: content });
            renderChips();
            renderContextInfo();
            closeFileModal();
            toast('已添加文件: ' + path);
        }).catch(function (e) { toast('读取文件失败: ' + e.message); });
    }

    function renderChips() {
        $('wbContextChips').innerHTML = state.attachments.map(function (a, i) {
            return '<span class="wb-chip">📎 ' + escapeHtml(a.name) + ' <span class="wb-chip-x" data-i="' + i + '">✕</span></span>';
        }).join('');
        $('wbContextChips').querySelectorAll('.wb-chip-x').forEach(function (x) {
            x.addEventListener('click', function () {
                state.attachments.splice(parseInt(x.getAttribute('data-i')), 1);
                renderChips(); renderContextInfo();
            });
        });
    }

    // 弹窗事件
    $('wbFileModalMask').addEventListener('click', closeFileModal);
    $('wbFileModalClose').addEventListener('click', closeFileModal);
    $('wbFileSearch').addEventListener('input', function () { renderFilePicker(this.value.trim()); });
    $('wbFileSearch').addEventListener('keydown', function (e) {
        if (e.key === 'Enter' && this.value.trim()) attachFile(this.value.trim());
    });

    init();
})();
