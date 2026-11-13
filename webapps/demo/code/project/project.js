(function () {
    'use strict';

    const API = window.apiUrl('/project/api');
    
    // 状态
    let currentProjectRoot = localStorage.getItem('ide_project_root') || '';
    let currentEditingPath = null;
    let pollTimer = null;
    let jdkList = [];

    // DOM
    const jdkSelect = document.getElementById('jdkSelect');
    const mainClassInput = document.getElementById('mainClassInput');
    const runJavaBtn = document.getElementById('runJavaBtn');
    const refreshTreeBtn = document.getElementById('refreshTreeBtn');
    const projectTree = document.getElementById('projectTree');
    const codeEditor = document.getElementById('codeEditor');
    const currentFileName = document.getElementById('currentFileName');
    const saveFileBtn = document.getElementById('saveFileBtn');
    const consoleOutput = document.getElementById('consoleOutput');
    const clearConsoleBtn = document.getElementById('clearConsoleBtn');
    const mavenLifecycleList = document.getElementById('mavenLifecycleList');

    // ================= 初始化 =================
    function init() {
        loadJdks();
        // 默认尝试加载项目根目录
        if (!currentProjectRoot) {
            currentProjectRoot = prompt('请输入项目根目录绝对路径（例如 D:/work/git/code-stats）', 'D:/work/git/code-stats');
            if (currentProjectRoot) {
                localStorage.setItem('ide_project_root', currentProjectRoot);
            }
        }
        if (currentProjectRoot) {
            loadProjectTree();
        }

        bindEvents();
    }

    function bindEvents() {
        refreshTreeBtn.addEventListener('click', () => {
            const path = prompt('重新选择项目根目录', currentProjectRoot);
            if (path) {
                currentProjectRoot = path;
                localStorage.setItem('ide_project_root', path);
                loadProjectTree();
            }
        });

        saveFileBtn.addEventListener('click', saveFile);
        clearConsoleBtn.addEventListener('click', () => consoleOutput.textContent = '');
        runJavaBtn.addEventListener('click', runJava);
        
        // Maven 生命周期点击
        mavenLifecycleList.addEventListener('click', (e) => {
            const li = e.target.closest('li');
            if (li && li.dataset.cmd) {
                runMaven(li.dataset.cmd);
            }
        });
    }

    // ================= API 交互 =================
    async function loadJdks() {
        try {
            const resp = await fetch(API + '/jdk/list');
            jdkList = await resp.json();
            jdkSelect.innerHTML = jdkList.map(j => 
                `<option value="${j.path}">${j.version} - ${j.path}</option>`
            ).join('');
        } catch (e) {
            jdkSelect.innerHTML = '<option value="">加载失败</option>';
        }
    }

    async function loadProjectTree() {
        projectTree.innerHTML = '<div class="ide-empty">加载中...</div>';
        try {
            const resp = await fetch(`${API}/tree?rootDir=${encodeURIComponent(currentProjectRoot)}`);
            const treeData = await resp.json();
            if (!treeData || treeData.length === 0) {
                projectTree.innerHTML = '<div class="ide-empty">目录为空或无权限</div>';
                return;
            }
            projectTree.innerHTML = '';
            projectTree.appendChild(renderTreeNodes(treeData));
        } catch (e) {
            projectTree.innerHTML = `<div class="ide-empty" style="color:red;">加载失败: ${e.message}</div>`;
        }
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
            div.innerHTML = `<span class="icon">${node.isDir ? '📁' : '📄'}</span>${node.name}`;
            div.title = node.path;
            
            if (node.isDir) {
                div.style.fontWeight = '500';
                div.addEventListener('click', (e) => {
                    e.stopPropagation();
                    const childUl = li.querySelector('.tree-children');
                    if (childUl) childUl.classList.toggle('open');
                });
            } else {
                div.addEventListener('click', (e) => {
                    e.stopPropagation();
                    // 选中高亮
                    document.querySelectorAll('.tree-item.active').forEach(el => el.classList.remove('active'));
                    div.classList.add('active');
                    openFile(node.path, node.name);
                });
            }

            li.appendChild(div);
            if (node.isDir && node.children) {
                li.appendChild(renderTreeNodes(node.children));
            }
            ul.appendChild(li);
        });
        return ul;
    }

    async function openFile(path, name) {
        currentEditingPath = path;
        currentFileName.textContent = name;
        saveFileBtn.style.display = 'inline-block';
        codeEditor.value = '加载中...';
        try {
            const resp = await fetch(`${API}/file/read?path=${encodeURIComponent(path)}`);
            const data = await resp.json();
            if (data.success) {
                codeEditor.value = data.content;
            } else {
                codeEditor.value = '// 读取失败: ' + data.error;
            }
        } catch (e) {
            codeEditor.value = '// 读取失败: ' + e.message;
        }
    }

    async function saveFile() {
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
                alert('保存失败: ' + data.error);
                saveFileBtn.textContent = '💾 保存';
            }
        } catch (e) {
            alert('保存请求异常');
            saveFileBtn.textContent = '💾 保存';
        }
    }

    // ================= Maven & Java 执行 =================
    function appendConsole(text) {
        consoleOutput.textContent += text + '\n';
        consoleOutput.scrollTop = consoleOutput.scrollHeight;
    }

    function clearConsole() {
        consoleOutput.textContent = '';
    }

    async function runMaven(cmd) {
        if (!currentProjectRoot) { alert('请先选择项目根目录'); return; }
        clearConsole();
        appendConsole(`▶ 正在执行 Maven: mvn ${cmd} ...`);
        runJavaBtn.disabled = true;

        const javaHome = jdkSelect.value;
        try {
            const resp = await fetch(API + '/maven/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ 
                    rootDir: currentProjectRoot, 
                    command: `mvn ${cmd}`,
                    javaHome: javaHome
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) {
                startPollingLog(data.taskId);
            } else {
                appendConsole('❌ 启动失败');
            }
        } catch (e) {
            appendConsole('❌ 请求异常: ' + e.message);
        }
    }

    async function runJava() {
        if (!currentProjectRoot) { alert('请先选择项目根目录'); return; }
        const mainClass = mainClassInput.value.trim();
        if (!mainClass) { alert('请输入主类名'); return; }

        clearConsole();
        appendConsole(`▶ 正在启动 Java 进程: ${mainClass} ...`);
        runJavaBtn.disabled = true;

        const javaHome = jdkSelect.value;
        try {
            const resp = await fetch(API + '/java/run', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ 
                    rootDir: currentProjectRoot,
                    classPath: `target/classes;lib/*`, // 默认 classpath
                    mainClass: mainClass,
                    javaHome: javaHome
                })
            });
            const data = await resp.json();
            if (data.success && data.taskId) {
                startPollingLog(data.taskId);
            } else {
                appendConsole('❌ 启动失败');
            }
        } catch (e) {
            appendConsole('❌ 请求异常: ' + e.message);
        }
    }

    // ================= 日志轮询 =================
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
                    // 增量追加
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

    // 启动
    init();
})();