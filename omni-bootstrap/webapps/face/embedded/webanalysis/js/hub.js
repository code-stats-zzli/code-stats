(function () {
    'use strict';

    var API = window.apiUrl ? window.apiUrl('/webanalysis/api') : '/omni/webanalysis/api';

    var VIEWS = {
        analyze:{
            title: '网站分析',
            desc: '输入一个网页地址，自动遍历站点，汇总全部页面地址、接口地址与参数并分类分组',
            url: 'analyze/index.html'
        },
        pageanalysis:{
            title: '页面分析',
            desc: '只分析当前网页与一层 iframe，列出静态与交互 API，模拟交互后取消请求，不真正调用接口',
            url: 'pageanalysis/index.html'
        },
        connector:{
            title: 'Web 连接器',
            desc: '配置登录地址与凭据，供网站分析从登录页开始抓取；与下载管理共用同一套连接器',
            url: 'connectors.html'
        },
        discover:{
            title: '资产发现',
            desc: '选择预置站点、单个 IP 或网段，扫描端口与服务，连接成功后保存为连接器',
            url: 'discover/index.html'
        }
    };

    var frames = {
        analyze:document.getElementById('waFrameAnalyze'),
        pageanalysis: document.getElementById('waFramePageAnalysis'),
        connector: document.getElementById('waFrameConnector'),
        discover: document.getElementById('waFrameDiscover')
    };
    var titleEl = document.getElementById('waTitle');
    var descEl = document.getElementById('waDesc');
    var selectEl = document.getElementById('waConnectorSelect');
    var railConnector = document.getElementById('waRailConnector');
    var current = 'analyze';
    var connectorMap = {};

    function ensureFrame(view) {
        var frame = frames[view];
        if (!frame) return null;
        if (!frame.getAttribute('src')) {
            frame.setAttribute('src', frame.getAttribute('data-src') || '');
        }
        return frame;
    }

    function broadcastConnector() {
        var id = selectEl.value || '';
        try {
            Object.keys(frames).forEach(function (v) {
                var f = frames[v];
                if (f && f.contentWindow) {
                    f.contentWindow.postMessage({ type:'wa-connector-changed', connectorId: id }, '*');
                }
            });
        } catch (e) { /* ignore */ }
    }

    function setConnector(id, persist) {
        selectEl.value = id || '';
        if (persist !== false) localStorage.setItem('wa_connector', id || '');
        var label = id ? (selectEl.options[selectEl.selectedIndex] || {}).text:'未选连接器';
        var c = connectorMap[id];
        railConnector.textContent = id ? ('连接器：' + label) : '未选连接器';
        railConnector.title = c && c.accessHint ? c.accessHint : railConnector.textContent;
        broadcastConnector();
    }

    function switchView(view) {
        if (!VIEWS[view]) view = 'analyze';
        current = view;
        document.querySelectorAll('.wa-rail-tab').forEach(function (btn) {
            btn.classList.toggle('active', btn.getAttribute('data-view') === view);
        });
        Object.keys(frames).forEach(function (v) {
            if (frames[v]) frames[v].classList.toggle('active', v === view);
        });
        ensureFrame(view);
        titleEl.textContent = VIEWS[view].title;
        descEl.textContent = VIEWS[view].desc;
        localStorage.setItem('wa_view', view);
        if (view === 'analyze' || view === 'pageanalysis' || view === 'connector') {
            setTimeout(broadcastConnector, 150);
        }
    }

    function loadConnectors() {
        fetch(API + '/connectors', { credentials:'same-origin' })
            .then(function (r) { return r.json(); })
            .then(function (data) {
                var list = (data && data.connectors) || [];
                connectorMap = {};
                list.forEach(function (c) { connectorMap[c.id] = c; });
                var keep = localStorage.getItem('wa_connector') || '';
                selectEl.innerHTML = '<option value="">（不使用 / 匿名抓取）</option>';
                list.forEach(function (c) {
                    var opt = document.createElement('option');
                    opt.value = c.id;
                    var name = c.name || c.id;
                    opt.textContent = name + (c.loginUrl ? ' · ' + c.loginUrl:'');
                    selectEl.appendChild(opt);
                });
                var exists = list.some(function (c) { return c.id === keep; });
                setConnector(exists ? keep:'', false);
            })
            .catch(function () {
                selectEl.innerHTML = '<option value="">（连接器加载失败）</option>';
                railConnector.textContent = '连接器加载失败';
            });
    }

    document.getElementById('waTabs').addEventListener('click', function (e) {
        var btn = e.target.closest('.wa-rail-tab');
        if (btn) switchView(btn.getAttribute('data-view'));
    });

    selectEl.addEventListener('change', function () { setConnector(selectEl.value); });

    document.getElementById('waRefreshConnectors').addEventListener('click', loadConnectors);

    document.getElementById('waOpenBtn').addEventListener('click', function () {
        window.open(VIEWS[current].url, '_blank');
    });

    window.addEventListener('message', function (e) {
        var data = e.data || {};
        if (data.type === 'wa-switch-view' && VIEWS[data.view]) switchView(data.view);
        if (data.type === 'wa-connector-changed') setConnector(data.connectorId);
    });

    loadConnectors();
    switchView(localStorage.getItem('wa_view') || 'analyze');
})();
