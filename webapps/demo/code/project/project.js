(function () {
    'use strict';

    const API       = window.apiUrl('/project/api');
    const CON_KEY   = 'ide_console_state_v1';
    const ROOT_KEY  = 'ide_project_root';

    let cfg = {
        projectRoot: '',
        jdkPath: '',
        mvnPath: 'mvn',
        mainClass: 'com.omni.Bootstrap',
        classPath: 'target/classes;lib/*',
        externalLibraries: [],
        mavenDependencies: []
    };

    let currentEditingPath = null;
    let pollTimer = null;
    let currentLogIndex = 0;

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
    const externalLibraries  = $('externalLibraries');
    const scanMvnBtn         = $('scanMvnBtn');
    const addLibBtn          = $('addLibBtn');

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

    // 配置弹窗
    const configModal        = $('configModal');
    const configModalClose   = $('configModalClose');
    const configSaveBtn      = $('configSaveBtn');
    const configCancelBtn    = $('configCancelBtn');
    const cfgJdkPath         = $('cfgJdkPath');
    const cfgMvnPath         = $('cfgMvnPath');
    const cfgMainClass       = $('cfgMainClass');
    const cfgClassPath       = $('cfgClassPath');

    // 选择项目弹窗
    const projectModal        = $('projectModal');
    const projectModalClose   = $('projectModalClose');
    const projectPathInput    = $('projectPathInput');
    const projectPathLoadBtn  = $('projectPathLoadBtn');
    const projectDirTree      = $('projectDirTree');
    const projectConfirmBtn   = $('projectConfirmBtn');
    const projectCancelBtn    = $('projectCancelBtn');

    // 外部库弹窗
    const libModal       = $('libModal');
    const libModalClose  = $('libModalClose');
    const libPathInput   = $('libPathInput');
    const libPathLoadBtn = $('libPathLoadBtn');
    const libDirTree     = $('libDirTree');
    const libConfirmBtn  = $('libConfirmBtn');
    const libCancelBtn   = $('libCancelBtn');

    /* ==================== 工具 ==================== */
    function escapeHtml(s) {
        if (s == null) return '';
        return String(s).replace(/[&<>"']/g, m => ({
            '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
        }[m]));
    }

    /* ==================== 控制台折叠 + 拖拽 ==================== */
    let consoleState = { height: 240, collapsed: false };
    try {
        const raw = localStorage.getItem(CON_KEY);
        if (raw) consoleState = JSON.parse(raw);
    } catch (e) {}

    function applyConsoleState() {
        if (consoleState.collapsed) {
            consolePanel.classList.add('collapsed');
            consolePanel.style.height = '';
            toggleConsoleBtn.textContent = '▲';
        } else {
            consolePanel.classList.remove('collapsed');
            consolePanel.style.height = consoleState.height + 'px';
            toggleConsoleBtn.textContent = '▼';
        }
    }
    toggleConsoleBtn.addEventListener('click', () => {
        consoleState.collapsed = !consoleState.collapsed;
        applyConsoleState();
        localStorage.setItem(CON_KEY, JSON.stringify(consoleState));
    });

    let resizing = false, dragStartY = 0, dragStartH = 0;
    consoleResizer.addEventListener('mousedown', (e) => {
        if (consoleState.collapsed) return;
        resizing = true; dragStartY = e.clientY; dragStartH = consolePanel.offsetHeight;
        consoleResizer.classList.add('dragging'); document.body.style.cursor = 'ns-resize';
    });
    document.addEventListener('mousemove', (e) => {
        if (!resizing) return;
        let h = dragStartH + (dragStartY - e.clientY);
        h = Math.max(60, Math.min(window.innerHeight - 120, h));
        consolePanel.style.height = h + 'px';
    });
    document.addEventListener('mouseup', () => {
        if (!resizing) return;
        resizing = false; consoleResizer.classList.remove('dragging'); document.body.style.cursor = '';
        consoleState.height = consolePanel.offsetHeight;
        localStorage.setItem(CON_KEY, JSON.stringify(consoleState));
    });

    function appendConsole(text) {
        consoleOutput.textContent += text + '\n';
        consoleOutput.scrollTop = consoleOutput.scrollHeight;
    }

    /* ==================== 配置加载与保存 ==================== */
    async function loadProjectConfig() {
        if (!cfg.projectRoot) return;
        try {
            const resp = await fetch(`${API}/config/load?rootDir=${encodeURIComponent(cfg.projectRoot)}`);
            const data = await resp.json();
            Object.assign(cfg, data);
            projectRootDisplay.value = cfg.projectRoot;
            mainClassInput.value = cfg.mainClass || '';
            cfgJdkPath.value = cfg.jdkPath || '';
            cfgMvnPath.value = cfg.mvnPath || 'mvn';
            cfgMainClass.value = cfg.mainClass || '';
            cfgClassPath.value = cfg.classPath || '';
            renderExternalLibs();
        } catch (e) {
            console.error('加载项目配置失败', e);
        }
    }

    async function saveProjectConfig() {
        if (!cfg.projectRoot) return;
        try {
            await fetch(`${API}/config/save`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ rootDir: cfg.projectRoot, config: cfg })
            });
        } catch (e) {
            console.error('保存项目配置失败', e);
        }
    }

    /* ==================== 外部库管理 ==================== */
    function renderExternalLibs() {
        if (!cfg.externalLibraries || cfg.externalLibraries.length === 0) {
            externalLibraries.innerHTML =
                '<div class="ide-empty">暂无外部依赖，可点击右上角「扫描 Maven」或「➕」添加</div>';
            return;
        }
        let html = '';
        cfg.externalLibraries.forEach((lib, idx) => {
            const name = lib.split(/[\\/]/).pop();
            html += `
                <div class="lib-item">
                    <span class="lib-name" title="${escapeHtml(lib)}">📦 ${escapeHtml(name)}</span>
                    <span class="lib-del" data-idx="${idx}" title="移除">✖</span>
                </div>
            `;
        });
        externalLibraries.innerHTML = html;

        externalLibraries.querySelectorAll('.lib-del').forEach(btn => {
            btn.addEventListener('click', () => {
                const idx = parseInt(btn.dataset.idx, 10);
                cfg.externalLibraries.splice(idx, 1);
                renderExternalLibs();
                saveProjectConfig();
            });
        });
    }

    addLibBtn.addEventListener('click', () => {
        if (!cfg.projectRoot) { alert('请先选择项目'); return; }
        libPathInput.value = '';
        libDirTree.innerHTML = '';
        libModal.style.display = 'flex';
    });
    libModalClose.addEventListener('click', () => libModal.style.display = 'none');
    libCancelBtn.addEventListener('click', () => libModal.style.display = 'none');

    libPathLoadBtn.addEventListener('click', async () => {
        const path = libPathInput.value.trim();
        if (!path) return;
        libDirTree.innerHTML = '加载中...';
        try {
            const resp = await fetch(`${API}/tree?rootDir=${encodeURIComponent(path)}`);
            const data = await resp.json();
            libDirTree.innerHTML = '';

            const rootLi = createTreeNode(
                { name: path, path: '', isDir: true, hasChildren: true, children: data },
                0,
                (n) => { if (!n.isDir) libPathInput.value = n.path; },
                null
            );
            libDirTree.appendChild(rootLi);
            const toggle = rootLi.querySelector(':scope > .tree-item > .toggle');
            if (toggle && toggle.textContent === '▶') toggle.click();
        } catch (e) {
            libDirTree.innerHTML = '加载失败: ' + e.message;
        }
    });

    libConfirmBtn.addEventListener('click', () => {
        const path = libPathInput.value.trim();
        if (!path) { alert('请选择或输入 Jar 路径'); return; }
        if (!cfg.externalLibraries.includes(path)) {
            cfg.externalLibraries.push(path);
            renderExternalLibs();
            saveProjectConfig();
        }
        libModal.style.display = 'none';
    });

    /* ==================== Maven 扫描 ==================== */
    scanMvnBtn.addEventListener('click', async () => {
        if (!cfg.projectRoot) { alert('请先选择项目'); return; }
        scanMvnBtn.disabled = true;
        scanMvnBtn.textContent = '⏳ 扫描中';

        appendConsole('> 正在扫描 Maven 依赖...');
        try {
            const resp = await fetch(API + '/maven/scan', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    rootDir: cfg.projectRoot,
                    mvnPath: cfg.mvnPath,
                    javaHome: cfg.jdkPath
                })
            });
            const data = await resp.json();
            if (data.success && data.dependencies) {
                cfg.mavenDependencies = data.dependencies;
                saveProjectConfig();

                cfg.externalLibraries = cfg.externalLibraries.filter(lib => !lib.includes('.m2'));
                data.dependencies.forEach(dep => {
                    if (!cfg.externalLibraries.includes(dep)) cfg.externalLibraries.push(dep);
                });
                renderExternalLibs();
                saveProjectConfig();

                appendConsole(`✅ 扫描完成，新增 ${data.dependencies.length} 个依赖`);
            } else {
                appendConsole('❌ 扫描失败: ' + (data.error || '未知错误'));
            }
        } catch (e) {
            appendConsole('❌ 扫描异常: ' + e.message);
        } finally {
            scanMvnBtn.disabled = false;
            scanMvnBtn.textContent = '🔄 扫描 Maven';
        }
    });

    /* ==================== 树渲染 ==================== */
    /**
     * 渲染「已选项目」的结构树。
     * 项目树中的目录点击只做展开，不切换项目根。
     */
    async function loadProjectTree() {
        if (!cfg.projectRoot) {
            initDefaultServerTree();
            return;
        }
        projectTree.innerHTML = '<div class="ide-empty">加载中...</div>';
        try {
            const resp = await fetch(`${API}/tree?rootDir=${encodeURIComponent(cfg.projectRoot)}`);
            const data = await resp.json();
            if (!Array.isArray(data)) return;

            const rootNode = { name: cfg.projectRoot, path: '', isDir: true, hasChildren: true, children: data };
            projectTree.innerHTML = '';
            const rootLi = createTreeNode(
                rootNode, 0,
                (n) => openFile(n.path, n.name),
                null
            );
            projectTree.appendChild(rootLi);
            const toggle = rootLi.querySelector(':scope > .tree-item > .toggle');
            if (toggle && toggle.textContent === '▶') toggle.click();
        } catch (e) {
            projectTree.innerHTML =
                `<div class="ide-empty" style="color:#dc2626;">加载失败：${escapeHtml(e.message)}</div>`;
        }
    }

    /**
     * 默认展示服务器工作目录（user.dir），
     * 点击目录直接设为项目根。
     */
    async function initDefaultServerTree() {
        projectTree.innerHTML = '<div class="ide-empty">加载服务器目录中...</div>';
        try {
            const resp = await fetch(`${API}/tree`);
            const data = await resp.json();
            if (!Array.isArray(data)) throw new Error('加载失败');

            const rootNode = {
                name: '服务器工作目录（点击目录设为项目根）',
                path: '',
                isDir: true,
                hasChildren: true,
                children: data
            };
            projectTree.innerHTML = '';
            const rootLi = createTreeNode(
                rootNode, 0,
                (n) => openFile(n.path, n.name),
                (n) => {
                    if (!n.path) return;
                    cfg.projectRoot = n.path;
                    projectRootDisplay.value = n.path;
                    localStorage.setItem(ROOT_KEY, n.path);
                    loadProjectConfig().then(() => loadProjectTree());
                }
            );
            projectTree.appendChild(rootLi);
            const toggle = rootLi.querySelector(':scope > .tree-item > .toggle');
            if (toggle && toggle.textContent === '▶') toggle.click();
        } catch (e) {
            projectTree.innerHTML =
                `<div class="ide-empty" style="color:#dc2626;">加载失败：${escapeHtml(e.message)}</div>`;
        }
    }

    /**
     * 通用树节点渲染。
     * @param {*} node          节点数据
     * @param {number} level    层级
     * @param {Function} onFileClick 文件点击回调
     * @param {Function} onDirClick  目录点击回调（可为 null）
     */
    function createTreeNode(node, level, onFileClick, onDirClick) {
        const li = document.createElement('li');
        li.className = 'tree-node';
        const div = document.createElement('div');
        div.className = 'tree-item';
        div.style.paddingLeft = (level * 16 + 8) + 'px';

        const isDir = node.isDir || node.type === 'directory';
        const hasChildren = (node.children && node.children.length > 0) || node.hasChildren === true;

        const toggle = document.createElement('span');
        toggle.className = 'toggle';
        toggle.textContent = (isDir && hasChildren) ? '▶' : ' ';

        const icon = document.createElement('span');
        icon.className = 'icon';
        icon.textContent = isDir ? '📁' : '📄';

        const nameSpan = document.createElement('span');
        nameSpan.className = 'name';
        nameSpan.textContent = node.name;

        div.appendChild(toggle);
        div.appendChild(icon);
        div.appendChild(nameSpan);
        li.appendChild(div);

        let childrenUl = null;
        if (isDir && hasChildren) {
            childrenUl = document.createElement('ul');
            childrenUl.className = 'tree-children';
            li.appendChild(childrenUl);
        }

        function expandOrCollapse() {
            if (!isDir || !hasChildren || !childrenUl) return;
            const isOpen = childrenUl.classList.contains('open');
            if (!isOpen) {
                if (childrenUl.children.length === 0 && node.children) {
                    childrenUl.innerHTML = '';
                    node.children.forEach(child =>
                        childrenUl.appendChild(
                            createTreeNode(child, level + 1, onFileClick, onDirClick)
                        )
                    );
                }
                childrenUl.classList.add('open');
                toggle.textContent = '▼';
            } else {
                childrenUl.classList.remove('open');
                toggle.textContent = '▶';
            }
        }

        toggle.addEventListener('click', (e) => { e.stopPropagation(); expandOrCollapse(); });
        div.addEventListener('click', (e) => {
            e.stopPropagation();
            if (isDir) {
                expandOrCollapse();
                if (typeof onDirClick === 'function') onDirClick(node);
            } else if (typeof onFileClick === 'function') {
                onFileClick(node);
            }
        });
        return li;
    }

    /* ==================== 项目选择 ==================== */
    selectProjectBtn.addEventListener('click', () => {
        projectPathInput.value = cfg.projectRoot || '';
        projectDirTree.innerHTML = '';
        projectModal.style.display = 'flex';
        loadProjectDirTree(cfg.projectRoot || null);
    });
    projectModalClose.addEventListener('click', () => projectModal.style.display = 'none');
    projectCancelBtn.addEventListener('click', () => projectModal.style.display = 'none');

    projectPathLoadBtn.addEventListener('click', () => {
        const p = projectPathInput.value.trim();
        loadProjectDirTree(p || null);
    });

    /**
     * 加载目录树。
     * path 为空时展示服务器工作目录，这样用户第一次打开就能看到可选项。
     */
    async function loadProjectDirTree(path) {
        projectDirTree.innerHTML = '加载中...';
        try {
            const url = path
                ? `${API}/tree?rootDir=${encodeURIComponent(path)}`
                : `${API}/tree`;
            const resp = await fetch(url);
            const data = await resp.json();
            projectDirTree.innerHTML = '';

            const rootName = path || '服务器工作目录';
            const rootNode = { name: rootName, path: '', isDir: true, hasChildren: true, children: data };
            const rootLi = createTreeNode(
                rootNode, 0,
                (n) => { if (n.path) projectPathInput.value = n.path; },
                (n) => { if (n.path) projectPathInput.value = n.path; }
            );
            projectDirTree.appendChild(rootLi);
            const toggle = rootLi.querySelector(':scope > .tree-item > .toggle');
            if (toggle && toggle.textContent === '▶') toggle.click();
        } catch (e) {
            projectDirTree.innerHTML = '加载失败: ' + escapeHtml(e.message);
        }
    }

    projectConfirmBtn.addEventListener('click', async () => {
        const p = projectPathInput.value.trim();
        if (!p) { alert('请输入路径'); return; }
        cfg.projectRoot = p;
        localStorage.setItem(ROOT_KEY, p);
        projectRootDisplay.value = p;
        projectModal.style.display = 'none';
        await loadProjectConfig();
        loadProjectTree();
    });

    /* ==================== 文件编辑与执行 ==================== */
    async function openFile(path, name) {
        currentEditingPath = path;
        currentFileName.textContent = name;
        saveFileBtn.style.display = 'inline-block';
        codeEditor.value = '加载中...';
        try {
            const resp = await fetch(`${API}/file/read?path=${encodeURIComponent(path)}`);
            const data = await resp.json();
            codeEditor.value = data.success ? data.content : '// 读取失败';
        } catch (e) { codeEditor.value = '// 读取失败'; }
    }

    saveFileBtn.addEventListener('click', async () => {
        if (!currentEditingPath) return;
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
            }
        } catch (e) { alert('保存失败'); }
    });

    async function runJava() {
        if (!cfg.projectRoot) { alert('请选择项目'); return; }
        const mainClass = mainClassInput.value.trim();
        if (!mainClass) { alert('请输入主类名'); return; }

        cfg.mainClass = mainClass;
        saveProjectConfig();

        runJavaBtn.disabled = true;
        try {
            const resp = await fetch(API + '/java/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    rootDir: cfg.projectRoot,
                    classPath: cfg.classPath,
                    mainClass: mainClass,
                    javaHome: cfg.jdkPath
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) startPollingLog(data.taskId);
        } catch (e) {
            runJavaBtn.disabled = false;
        }
    }

    async function runMaven(cmd) {
        if (!cfg.projectRoot) { alert('请选择项目'); return; }
        const mvn = cfg.mvnPath || 'mvn';
        const command = `"${mvn}" ${cmd}`;

        runJavaBtn.disabled = true;
        try {
            const resp = await fetch(API + '/maven/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    rootDir: cfg.projectRoot,
                    command: command,
                    javaHome: cfg.jdkPath
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) startPollingLog(data.taskId);
        } catch (e) {
            runJavaBtn.disabled = false;
        }
    }

    function startPollingLog(taskId) {
        if (pollTimer) clearInterval(pollTimer);
        currentLogIndex = 0;
        consoleOutput.textContent = '';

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
                        runJavaBtn.disabled = false;
                    }
                }
            } catch (e) { console.error(e); }
        }, 1000);
    }

    /* ==================== 事件绑定 ==================== */
    mavenLifecycleList.addEventListener('click', (e) => {
        const li = e.target.closest('li');
        if (li && li.dataset.cmd) runMaven(li.dataset.cmd);
    });

    runJavaBtn.addEventListener('click', runJava);
    configBtn.addEventListener('click', () => configModal.style.display = 'flex');
    mavenConfigBtn.addEventListener('click', () => configModal.style.display = 'flex');
    configModalClose.addEventListener('click', () => configModal.style.display = 'none');
    configCancelBtn.addEventListener('click', () => configModal.style.display = 'none');

    configSaveBtn.addEventListener('click', () => {
        cfg.jdkPath = cfgJdkPath.value.trim();
        cfg.mvnPath = cfgMvnPath.value.trim() || 'mvn';
        cfg.mainClass = cfgMainClass.value.trim() || 'com.omni.Bootstrap';
        cfg.classPath = cfgClassPath.value.trim() || 'target/classes;lib/*';
        saveProjectConfig();
        configModal.style.display = 'none';
    });

    refreshTreeBtn.addEventListener('click', () => {
        if (cfg.projectRoot) loadProjectTree();
        else initDefaultServerTree();
    });

    async function loadJdks() {
        try {
            const resp = await fetch(API + '/jdk/list');
            const list = await resp.json();
            jdkSelect.innerHTML = list.map(j =>
                `<option value="${j.path}">${j.version} - ${j.path}</option>`
            ).join('');
        } catch (e) {}
    }

    /* ==================== 启动 ==================== */
    applyConsoleState();
    loadJdks();

    // ★ 关键：优先从 localStorage 恢复上次选择的项目；否则展示服务器工作目录
    const savedRoot = localStorage.getItem(ROOT_KEY);
    if (savedRoot) {
        cfg.projectRoot = savedRoot;
        projectRootDisplay.value = savedRoot;
        loadProjectConfig().then(() => loadProjectTree());
    } else {
        initDefaultServerTree();
    }
})();