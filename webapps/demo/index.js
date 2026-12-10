(function () {
    'use strict';

    const DEFAULT_TAB = 'intro';

    const topbarTabs = document.getElementById('topbarTabs');
    const toastContainer = document.getElementById('toastContainer');
    const topbarStatus = document.getElementById('topbarStatus');

    let activeTab = DEFAULT_TAB;

    function $$(selector, context = document) {
        return Array.from(context.querySelectorAll(selector));
    }

    function showToast(message, type = 'info', duration = 3000) {
        const toast = document.createElement('div');
        toast.className = `toast toast-${type}`;
        toast.textContent = message;
        toastContainer.appendChild(toast);
        setTimeout(() => {
            toast.classList.add('toast-fade-out');
            toast.addEventListener('transitionend', () => toast.remove());
            setTimeout(() => { if (toast.parentNode) toast.remove(); }, 500);
        }, duration);
    }

    function updateStatus(text, ok = true) {
        if (!topbarStatus) return;
        const dot = topbarStatus.querySelector('.status-dot');
        const label = topbarStatus.querySelector('.status-text');
        if (dot) dot.style.backgroundColor = ok ? '#17815f' : '#bf3b3b';
        if (label) label.textContent = text;
    }

    function switchTab(tabName) {
        if (tabName === activeTab) return;

        $$('.topbar-tab').forEach(btn => {
            btn.classList.toggle('active', btn.dataset.tab === tabName);
        });
        $$('.tab-panel').forEach(panel => {
            panel.classList.toggle('active', panel.id === `panel-${tabName}`);
        });
        activeTab = tabName;

        // 特殊面板的初始化
        if (tabName === 'database') {
            initDatabasePanel();
        } else if (tabName === 'zlang') {
            const iframeZlang = document.getElementById('iframeZlang');
            if (iframeZlang) {
                iframeZlang.onload = () => updateStatus('ZLang 引擎面板已加载', true);
                iframeZlang.onerror = () => updateStatus('ZLang 面板加载异常', false);
            }
        } else if (tabName === 'zdb') {
            const iframeZdb = document.getElementById('iframeZdb');
            if (iframeZdb) {
                iframeZdb.onload = () => updateStatus('ZDB 内存库已加载', true);
                iframeZdb.onerror = () => updateStatus('ZDB 面板加载异常', false);
            }
        } else if (tabName === 'codestats') {
            initCodeStatsPanel();
        }
        // 脚本引擎不需要特殊初始化
    }

    function initDatabasePanel() {
        const iframeDB = document.getElementById('iframeDatabase');
        if (!iframeDB) return;
        iframeDB.onload = () => updateStatus('数据库已加载', true);
        iframeDB.onerror = () => {
            updateStatus('数据库加载失败', false);
            showToast('数据库面板加载异常', 'error');
        };
    }

    function initCodeStatsPanel() {
        const iframeCS = document.getElementById('iframeCodeStats');
        if (!iframeCS) return;
        iframeCS.onload = () => updateStatus('代码分析已加载', true);
        iframeCS.onerror = () => {
            updateStatus('代码分析加载失败', false);
            showToast('代码分析面板加载异常', 'error');
        };
    }

    async function loadIntroPanel() {
        updateStatus('项目介绍已加载', true);
    }

    if (topbarTabs) {
        topbarTabs.addEventListener('click', (e) => {
            const tabBtn = e.target.closest('.topbar-tab');
            if (!tabBtn) return;
            const tabName = tabBtn.dataset.tab;
            if (tabName) switchTab(tabName);
        });
    }

    // MUCP 端口探测 → 连接器中心：切换 Tab 并把探测结果预填给连接器页
    function forwardToConnector(payload) {
        switchTab('connector');
        const frame = document.getElementById('iframeConnector');
        if (!frame) return;
        if (frame.dataset.loaded !== '1') {
            frame.addEventListener('load', () => { frame.dataset.loaded = '1'; }, { once: true });
        }
        const send = () => {
            if (frame.contentWindow) {
                frame.contentWindow.postMessage({ source: 'mucp', action: 'add-connector', payload }, '*');
            }
        };
        if (frame.dataset.loaded === '1') send();
        else frame.addEventListener('load', send, { once: true });
    }
    window.addEventListener('message', (e) => {
        const d = e.data;
        if (!d || d.source !== 'mucp' || d.action !== 'add-connector') return;
        forwardToConnector(d.payload);
    });

    async function init() {
        const connectorFrame = document.getElementById('iframeConnector');
        if (connectorFrame) {
            if (connectorFrame.contentDocument && connectorFrame.contentDocument.readyState === 'complete') {
                connectorFrame.dataset.loaded = '1';
            } else {
                connectorFrame.addEventListener('load', () => { connectorFrame.dataset.loaded = '1'; }, { once: true });
            }
        }
        const hashTab = window.location.hash.replace('#', '');
        const startTab = hashTab || DEFAULT_TAB;
        switchTab(startTab);
        await loadIntroPanel();
        if (startTab === 'database') {
            initDatabasePanel();
        } else if (startTab === 'codestats') {
            initCodeStatsPanel();
        }
        updateStatus('就绪', true);
    }

    window.Platform = { switchTab, showToast, updateStatus, getActiveTab:() => activeTab };
    init().catch(err => {
        console.error('初始化失败', err);
        updateStatus('启动失败', false);
        showToast('首页初始化异常', 'error');
    });
})();