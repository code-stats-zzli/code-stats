(function () {
    'use strict';

    const API       = window.apiUrl('/project/api');
    const FILES_API = window.apiUrl('/files/api');
    const CFG_KEY   = 'ide_project_config_v1';
    const CON_KEY   = 'ide_console_state_v1';

    /* ==================== 默认配置 ==================== */
    const DEFAULT_CONFIG = {
        projectRoot: '',
        jdkPath:     '',
        mvnPath:     'mvn',
        mainClass:   'com.omni.Bootstrap',
        classPath:   'target/classes;lib/*'
    };

    let cfg = loadConfig();
    let currentEditingPath = null;
    let pollTimer = null;

    function loadConfig() {
        try {
            const raw = localStorage.getItem(CFG_KEY);
            if (raw) return Object.assign({}, DEFAULT_CONFIG, JSON.parse(raw));
        } catch (e) { /* ignore */ }
        return Object.assign({}, DEFAULT_CONFIG);
    }
    function saveConfig() {
        try { localStorage.setItem(CFG_KEY, JSON.stringify(cfg)); } catch (e) { /* ignore */ }
    }
    function applyConfigToUI() {
        projectRootDisplay.value = cfg.projectRoot || '';
        mainClassInput.value = cfg.mainClass || DEFAULT_CONFIG.mainClass;
    }

    /* ==================== DOM ==================== */
    const $ = id => document.getElementById(id);

    const projectRootDisplay = $('projectRootDisplay');
    const mainClassInput     = $('mainClassInput');
    const jdkSelect          = $('jdkSelect');
    const runJavaBtn         = $('runJavaBtn');
    const configBtn          = $('configBtn');
    const selectProjectBtn   = $('selectProjectBtn');
    const refreshTreeBtn     = $('refreshTreeBtn');
    const projectTree        = $('projectTree');
    const codeEditor         = $('codeEditor');
    const currentFileName    = $('currentFileName');
    const saveFileBtn        = $('saveFileBtn');
    const consoleOutput      = $('consoleOutput');
    const clearConsoleBtn    = $('clearConsoleBtn');
    const toggleConsoleBtn   = $('toggleConsoleBtn');
    const consolePanel       = $('consolePanel');
    const consoleResizer     = $('consoleResizer');
    const mavenLifecycleList = $('mavenLifecycleList');
    const mavenConfigBtn     = $('mavenConfigBtn');

    const configModal        = $('configModal');
    const configModalClose   = $('configModalClose');
    const configSaveBtn      = $('configSaveBtn');
    const configResetBtn     = $('configResetBtn');
    const configCancelBtn    = $('configCancelBtn');
    const cfgJdkPath         = $('cfgJdkPath');
    const cfgMvnPath         = $('cfgMvnPath');
    const cfgMainClass       = $('cfgMainClass');
    const cfgClassPath       = $('cfgClassPath');

    const projectModal        = $('projectModal');
    const projectModalClose   = $('projectModalClose');
    const projectPathInput    = $('projectPathInput');
    const projectPathLoadBtn  = $('projectPathLoadBtn');
    const projectDirTree      = $('projectDirTree');
    const projectConfirmBtn   = $('projectConfirmBtn');
    const projectCancelBtn    = $('projectCancelBtn');

    /* ==================== 工具 ==================== */
    function escapeHtml(s) {
        if (s == null) return '';
        return String(s).replace(/[&<>"']/g, m => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
        }[m]));
    }
    function getFileIcon(name) {
        const ext = (name.split('.').pop() || '').toLowerCase();
        const map = {
            java: '☕', xml: '📄', yml: '⚙️', yaml: '⚙️',
            properties: '⚙️', json: '{}', md: '📝', txt: '📄',
            js: '📜', css: '🎨', html: '🌐', jar: '📦'
        };
        return map[ext] || '📄';
    }

    /* ==================== ★ 控制台折叠 + 拖拽 ==================== */
    let consoleState = loadConsoleState();

    function loadConsoleState() {
        try {
            const raw = localStorage.getItem(CON_KEY);
            if (raw) {
                const s = JSON.parse(raw);
                return { height: s.height || 240, collapsed: !!s.collapsed };
            }
        } catch (e) { /* ignore */ }
        return { height: 240, collapsed: false };
    }
    function saveConsoleState() {
        try { localStorage.setItem(CON_KEY, JSON.stringify(consoleState)); } catch (e) { /* ignore */ }
    }
    function applyConsoleState() {
        if (consoleState.collapsed) {
            consolePanel.classList.add('collapsed');
            consolePanel.style.height = '';
            toggleConsoleBtn.textContent = '▲';
            toggleConsoleBtn.title = '展开';
        } else {
            consolePanel.classList.remove('collapsed');
            consolePanel.style.height = consoleState.height + 'px';
            toggleConsoleBtn.textContent = '▼';
            toggleConsoleBtn.title = '折叠';
        }
    }

    toggleConsoleBtn.addEventListener('click', () => {
        consoleState.collapsed = !consoleState.collapsed;
        applyConsoleState();
        saveConsoleState();
    });

    // 拖拽 resizer 调整高度
    let resizing = false;
    let dragStartY = 0;
    let dragStartH = 0;
    consoleResizer.addEventListener('mousedown', (e) => {
        if (consoleState.collapsed) return;
        resizing = true;
        dragStartY = e.clientY;
        dragStartH = consolePanel.offsetHeight;
        consoleResizer.classList.add('dragging');
        document.body.style.cursor = 'ns-resize';
        e.preventDefault();
    });
    document.addEventListener('mousemove', (e) => {
        if (!resizing) return;
        const delta = dragStartY - e.clientY; // 向上 = 正 = 变高
        let h = dragStartH + delta;
        h = Math.max(60, Math.min(window.innerHeight - 120, h));
        consolePanel.style.height = h + 'px';
    });
    document.addEventListener('mouseup', () => {
        if (!resizing) return;
        resizing = false;
        consoleResizer.classList.remove('dragging');
        document.body.style.cursor = '';
        consoleState.height = consolePanel.offsetHeight;
        saveConsoleState();
    });

    /* ==================== 控制台输出 ==================== */
    function appendConsole(text) {
        consoleOutput.textContent += text + '\n';
        consoleOutput.scrollTop = consoleOutput.scrollHeight;
        if (consoleState.collapsed) {
            consoleState.collapsed = false;
            applyConsoleState();
            saveConsoleState();
        }
    }
    function clearConsole() { consoleOutput.textContent = ''; }
    clearConsoleBtn.addEventListener('click', clearConsole);

    /* ==================== 配置弹窗 ==================== */
    function openConfigModal() {
        cfgJdkPath.value   = cfg.jdkPath || '';
        cfgMvnPath.value   = cfg.mvnPath || 'mvn';
        cfgMainClass.value = cfg.mainClass || '';
        cfgClassPath.value = cfg.classPath || '';
        configModal.style.display = 'flex';
    }
    function closeConfigModal() { configModal.style.display = 'none'; }

    configBtn.addEventListener('click', openConfigModal);
    mavenConfigBtn.addEventListener('click', openConfigModal);
    configModalClose.addEventListener('click', closeConfigModal);
    configCancelBtn.addEventListener('click', closeConfigModal);
    configModal.addEventListener('click', (e) => {
        if (e.target === configModal) closeConfigModal();
    });

    configSaveBtn.addEventListener('click', () => {
        cfg.jdkPath   = cfgJdkPath.value.trim();
        cfg.mvnPath   = cfgMvnPath.value.trim() || 'mvn';
        cfg.mainClass = cfgMainClass.value.trim() || DEFAULT_CONFIG.mainClass;
        cfg.classPath = cfgClassPath.value.trim() || DEFAULT_CONFIG.classPath;
        saveConfig();
        applyConfigToUI();
        if (cfg.jdkPath) {
            const exists = Array.from(jdkSelect.options).some(o => o.value === cfg.jdkPath);
            if (!exists) {
                const opt = document.createElement('option');
                opt.value = cfg.jdkPath;
                opt.textContent = 'custom - ' + cfg.jdkPath;
                jdkSelect.appendChild(opt);
            }
            jdkSelect.value = cfg.jdkPath;
        }
        closeConfigModal();
    });
    configResetBtn.addEventListener('click', () => {
        cfg = Object.assign({}, DEFAULT_CONFIG);
        saveConfig();
        cfgJdkPath.value   = '';
        cfgMvnPath.value   = 'mvn';
        cfgMainClass.value = DEFAULT_CONFIG.mainClass;
        cfgClassPath.value = DEFAULT_CONFIG.classPath;
        applyConfigToUI();
    });

    /* ==================== 选择项目 ==================== */
    async function openProjectModal() {
        projectPathInput.value = cfg.projectRoot || '';
        projectDirTree.innerHTML = '<div class="ide-empty">输入路径后点击「📥 加载」以浏览目录</div>';
        projectModal.style.display = 'flex';

        if (cfg.projectRoot) {
            loadProjectDirTree(cfg.projectRoot);
        } else {
            try {
                const resp = await fetch(`${FILES_API}/root?rootType=local`);
                const data = await resp.json();
                if (data && data.absolutePath) {
                    projectPathInput.value = data.absolutePath;
                    loadProjectDirTree(data.absolutePath);
                }
            } catch (e) { /* ignore */ }
        }
    }
    function closeProjectModal() { projectModal.style.display = 'none'; }

    selectProjectBtn.addEventListener('click', openProjectModal);
    projectModalClose.addEventListener('click', closeProjectModal);
    projectCancelBtn.addEventListener('click', closeProjectModal);
    projectModal.addEventListener('click', (e) => {
        if (e.target === projectModal) closeProjectModal();
    });

    projectPathLoadBtn.addEventListener('click', () => {
        const p = projectPathInput.value.trim();
        if (!p) { alert('请输入路径'); return; }
        loadProjectDirTree(p);
    });

    projectConfirmBtn.addEventListener('click', () => {
        const p = projectPathInput.value.trim();
        if (!p) { alert('请选择或输入项目根目录'); return; }
        cfg.projectRoot = p;
        saveConfig();
        applyConfigToUI();
        closeProjectModal();
        loadProjectTree();
    });

    /* ==================== 项目树（左侧主视图） ==================== */
    async function loadProjectTree() {
        if (!cfg.projectRoot) {
            projectTree.innerHTML = '<div class="ide-empty">请先点击「📂 选择项目」</div>';
            return;
        }
        projectTree.innerHTML = '<div class="ide-empty">加载中...</div>';
        try {
            const resp = await fetch(`${API}/tree?rootDir=${encodeURIComponent(cfg.projectRoot)}`);
            const data = await resp.json();
            if (!Array.isArray(data) || data.length === 0) {
                projectTree.innerHTML = '<div class="ide-empty">目录为空或无权限</div>';
                return;
            }
            // 先递归排序
            sortTree(data);
            projectTree.innerHTML = '';
            projectTree.appendChild(renderTreeNodes(data));
        } catch (e) {
            projectTree.innerHTML =
                `<div class="ide-empty" style="color:#dc2626;">加载失败：${escapeHtml(e.message)}</div>`;
        }
    }

    // 递归排序：目录优先，文件在后
    function sortTree(nodes) {
        nodes.sort((a, b) => {
            if (a.isDir && !b.isDir) return -1;
            if (!a.isDir && b.isDir) return 1;
            return a.name.localeCompare(b.name, 'zh-CN');
        });
        nodes.forEach(n => {
            if (n.children && n.children.length) {
                sortTree(n.children);
            }
        });
    }

    function renderTreeNodes(nodes) {
        const ul = document.createElement('ul');
        ul.className = 'tree-children open';
        ul.style.paddingLeft = '0';

        nodes.forEach(node => {
            const li = document.createElement('li');
            li.className = 'tree-node';

            const div = document.createElement('div');
            div.className = 'tree-item';
            const hasChildren = node.isDir && node.children && node.children.length;
            
            // ★ 默认全部展开
            div.innerHTML = `
                <span class="tree-toggle expanded">${hasChildren ? '▼' : ' '}</span>
                <span class="tree-icon">${node.isDir ? '📁' : getFileIcon(node.name)}</span>
                <span class="tree-name">${escapeHtml(node.name)}</span>
            `;
            div.title = node.path;

            if (node.isDir) {
                div.addEventListener('click', (e) => {
                    e.stopPropagation();
                    const childUl = li.querySelector(':scope > .tree-children');
                    const toggle = div.querySelector('.tree-toggle');
                    if (!childUl) return;
                    const open = childUl.classList.toggle('open');
                    toggle.textContent = open ? '▼' : '▶';
                    toggle.classList.toggle('expanded', open);
                });
            } else {
                div.addEventListener('click', (e) => {
                    e.stopPropagation();
                    document.querySelectorAll('.tree-item.active')
                        .forEach(el => el.classList.remove('active'));
                    div.classList.add('active');
                    openFile(node.path, node.name);
                });
            }

            li.appendChild(div);
            if (hasChildren) {
                const childUl = renderTreeNodes(node.children);
                childUl.classList.add('open'); // 确保默认展开
                li.appendChild(childUl);
            }
            ul.appendChild(li);
        });
        return ul;
    }

    /* ==================== 项目选择弹窗内的树 ==================== */
    async function loadProjectDirTree(path) {
        projectDirTree.innerHTML = '<div class="ide-empty">加载中...</div>';
        try {
            const resp = await fetch(`${API}/tree?rootDir=${encodeURIComponent(path)}`);
            let data = await resp.json();
            if (!Array.isArray(data) || data.length === 0) {
                projectDirTree.innerHTML = '<div class="ide-empty">目录为空或无权限</div>';
                return;
            }
            sortTree(data); // 保证选择弹窗里的树也是目录在前
            projectDirTree.innerHTML = '';

            // 顶部「当前目录」可点击选择
            const curDiv = document.createElement('div');
            curDiv.className = 'tree-item';
            curDiv.innerHTML = `
                <span class="tree-toggle"> </span>
                <span class="tree-icon">📂</span>
                <span class="tree-name" style="color:#0066ff;font-weight:600;">
                    当前目录: ${escapeHtml(path)}（点击选择）
                </span>`;
            curDiv.addEventListener('click', () => {
                projectPathInput.value = path;
                projectDirTree.querySelectorAll('.tree-item.active')
                    .forEach(el => el.classList.remove('active'));
                curDiv.classList.add('active');
            });
            projectDirTree.appendChild(curDiv);

            const ul = document.createElement('ul');
            ul.className = 'tree-children open';
            ul.style.paddingLeft = '0';
            data.forEach(node => ul.appendChild(renderDirNode(node)));
            projectDirTree.appendChild(ul);
        } catch (e) {
            projectDirTree.innerHTML =
                `<div class="ide-empty" style="color:#dc2626;">加载失败：${escapeHtml(e.message)}</div>`;
        }
    }

    function renderDirNode(node) {
        const li = document.createElement('li');
        li.className = 'tree-node';

        const div = document.createElement('div');
        div.className = 'tree-item';
        const hasChildren = node.isDir && node.children && node.children.length;
        div.innerHTML = `
            <span class="tree-toggle">${hasChildren ? '▼' : ' '}</span>
            <span class="tree-icon">${node.isDir ? '📁' : getFileIcon(node.name)}</span>
            <span class="tree-name">${escapeHtml(node.name)}</span>
        `;
        div.title = node.path;

        if (node.isDir) {
            div.addEventListener('click', (e) => {
                e.stopPropagation();
                projectPathInput.value = node.path;
                projectDirTree.querySelectorAll('.tree-item.active')
                    .forEach(el => el.classList.remove('active'));
                div.classList.add('active');
                const childUl = li.querySelector(':scope > .tree-children');
                const toggle = div.querySelector('.tree-toggle');
                if (childUl) {
                    const open = childUl.classList.toggle('open');
                    toggle.textContent = open ? '▼' : '▶';
                    toggle.classList.toggle('expanded', open);
                }
            });
        }

        li.appendChild(div);
        if (hasChildren) {
            const childUl = document.createElement('ul');
            childUl.className = 'tree-children open'; // 选择弹窗内默认展开
            node.children.forEach(c => childUl.appendChild(renderDirNode(c)));
            li.appendChild(childUl);
        }
        return li;
    }

    /* ==================== 文件读取 / 保存 ==================== */
    async function openFile(path, name) {
        currentEditingPath = path;
        currentFileName.textContent = name;
        saveFileBtn.style.display = 'inline-block';
        codeEditor.value = '加载中...';
        try {
            const resp = await fetch(`${API}/file/read?path=${encodeURIComponent(path)}`);
            const data = await resp.json();
            if (data.success) {
                codeEditor.value = data.content || '';
            } else {
                codeEditor.value = '// 读取失败: ' + (data.error || '');
            }
        } catch (e) {
            codeEditor.value = '// 读取失败: ' + e.message;
        }
    }

    saveFileBtn.addEventListener('click', async () => {
        if (!currentEditingPath) return;
        saveFileBtn.textContent = '保存中...';
        try {
            const resp = await fetch(API + '/file/save', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ path: currentEditingPath, content: codeEditor.value })
            });
            const data = await resp.json();
            if (data.success) {
                saveFileBtn.textContent = '✅ 已保存';
                setTimeout(() => saveFileBtn.textContent = '💾 保存', 2000);
            } else {
                alert('保存失败: ' + (data.error || ''));
                saveFileBtn.textContent = '💾 保存';
            }
        } catch (e) {
            alert('保存请求异常: ' + e.message);
            saveFileBtn.textContent = '💾 保存';
        }
    });

    refreshTreeBtn.addEventListener('click', loadProjectTree);

    /* ==================== Maven / Java 运行 ==================== */
    function buildMvnCmd(cmd) {
        const mvn = (cfg.mvnPath || 'mvn').trim();
        return `"${mvn}" ${cmd}`;
    }

    async function runMaven(cmd) {
        if (!cfg.projectRoot) { alert('请先选择项目根目录'); return; }
        clearConsole();
        appendConsole(`▶ 执行: ${buildMvnCmd(cmd)}`);
        runJavaBtn.disabled = true;
        try {
            const resp = await fetch(API + '/maven/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    rootDir: cfg.projectRoot,
                    command: buildMvnCmd(cmd),
                    javaHome: cfg.jdkPath || ''
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) {
                startPollingLog(data.taskId);
            } else {
                appendConsole('❌ 启动失败');
                runJavaBtn.disabled = false;
            }
        } catch (e) {
            appendConsole('❌ 请求异常: ' + e.message);
            runJavaBtn.disabled = false;
        }
    }

    async function runJava() {
        if (!cfg.projectRoot) { alert('请先选择项目根目录'); return; }
        const mainClass = mainClassInput.value.trim();
        if (!mainClass) { alert('请输入主类名'); return; }
        cfg.mainClass = mainClass;
        saveConfig();

        clearConsole();
        appendConsole(`▶ 启动 Java: ${mainClass}`);
        runJavaBtn.disabled = true;
        try {
            const resp = await fetch(API + '/java/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    rootDir: cfg.projectRoot,
                    classPath: cfg.classPath || DEFAULT_CONFIG.classPath,
                    mainClass: mainClass,
                    javaHome: cfg.jdkPath || ''
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) {
                startPollingLog(data.taskId);
            } else {
                appendConsole('❌ 启动失败');
                runJavaBtn.disabled = false;
            }
        } catch (e) {
            appendConsole('❌ 请求异常: ' + e.message);
            runJavaBtn.disabled = false;
        }
    }

    /* ==================== 日志轮询 ==================== */
    let currentLogIndex = 0;
    function startPollingLog(taskId) {
        if (pollTimer) clearInterval(pollTimer);
        currentLogIndex = 0;
        pollTimer = setInterval(async () => {
            try {
                const resp = await fetch(`${API}/task/log?taskId=${taskId}`);
                const data = await resp.json();
                if (data.success) {
                    const logs = data.logs || [];
                    if (logs.length > currentLogIndex) {
                        const newLines = logs.slice(currentLogIndex);
                        newLines.forEach(line => appendConsole(line));
                        currentLogIndex = logs.length;
                    }
                    if (data.state === 'COMPLETED' || data.state === 'FAILED') {
                        clearInterval(pollTimer);
                        pollTimer = null;
                        runJavaBtn.disabled = false;
                        appendConsole(data.state === 'COMPLETED' ? '✅ 执行成功' : '❌ 执行失败');
                    }
                }
            } catch (e) {
                console.error('轮询日志失败', e);
            }
        }, 1000);
    }

    /* ==================== JDK 加载 ==================== */
    async function loadJdks() {
        try {
            const resp = await fetch(API + '/jdk/list');
            const list = await resp.json();
            jdkSelect.innerHTML = '';
            if (!Array.isArray(list) || list.length === 0) {
                jdkSelect.innerHTML = '<option value="">未找到 JDK</option>';
                return;
            }
            list.forEach(j => {
                const opt = document.createElement('option');
                opt.value = j.path;
                opt.textContent = `${j.version} - ${j.path}`;
                jdkSelect.appendChild(opt);
            });
            if (cfg.jdkPath) {
                const exists = Array.from(jdkSelect.options).some(o => o.value === cfg.jdkPath);
                if (!exists) {
                    const opt = document.createElement('option');
                    opt.value = cfg.jdkPath;
                    opt.textContent = 'custom - ' + cfg.jdkPath;
                    jdkSelect.appendChild(opt);
                }
                jdkSelect.value = cfg.jdkPath;
            } else if (jdkSelect.options.length > 0) {
                cfg.jdkPath = jdkSelect.options[0].value;
                saveConfig();
            }
        } catch (e) {
            jdkSelect.innerHTML = '<option value="">加载失败</option>';
        }
    }

    /* ==================== 事件绑定 ==================== */
    jdkSelect.addEventListener('change', () => {
        cfg.jdkPath = jdkSelect.value;
        saveConfig();
    });

    mainClassInput.addEventListener('change', () => {
        cfg.mainClass = mainClassInput.value.trim();
        saveConfig();
    });

    mavenLifecycleList.addEventListener('click', (e) => {
        const li = e.target.closest('li');
        if (!li || !li.dataset.cmd) return;
        if (!cfg.projectRoot) { alert('请先选择项目根目录'); return; }
        runMaven(li.dataset.cmd);
    });

    runJavaBtn.addEventListener('click', runJava);

    /* ==================== 启动 ==================== */
    async function init() {
        applyConfigToUI();
        applyConsoleState();
        await loadJdks();
        if (cfg.projectRoot) loadProjectTree();
    }
    init();
})();