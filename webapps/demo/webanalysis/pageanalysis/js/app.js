(function () {
    'use strict';

    var API = window.PA_API;
    var MAX_ROWS = 600;
    var MAX_RAW = 2000;

    // 目录变更广播：网站分析完成后立即刷新"已分析页面"下拉
    var CATALOG_CHANNEL = 'omni-catalog';
    var catalogChannel = null;
    try {
        if (window.BroadcastChannel) catalogChannel = new BroadcastChannel(CATALOG_CHANNEL);
    } catch (e) { /* ignore */ }

    var state = {
        taskId:null,
        status: null,
        result: null,
        items: [],
        assets: [],
        groups: [],
        connectors: [],
        pendingConnector: '',
        catalogPages: [],
        loadingCatalog: false,
        catalogDirty: false,
        filter: { kind: 'all', q: '' },
        selected:null,
        selectedHtml: '',
        selectedJs: '',
        timer: null,
        tick: 0,
        busy: false
    };

    var KIND_LABEL = { API: '接口', FILE: '文件', WS: '实时', FORM: '表单' };
    var SOURCE_LABEL = {
        STATIC_HTML: '静态HTML', STATIC_JS: '静态JS', FORM: '表单',
        BROWSER_LOAD: '页面加载', INTERACTION: '交互', IFRAME: 'iframe'
    };
    var STATE_LABEL = {
        PENDING: '排队中', RUNNING: '分析中', STOPPING: '停止中',
        COMPLETED: '已完成', STOPPED: '已停止', ERROR: '失败'
    };
    var LOCATION_LABEL = {
        query:'query', path: 'path', body: 'body', header: 'header',
        cookie: 'cookie', form: 'form', multipart: 'multipart'
    };
    var CONF_LABEL = { HIGH: '高', MEDIUM: '中', LOW: '低' };
    var REQUIRED_LABEL = { UNKNOWN: '未知', YES: '是', NO: '否' };

    function $(id) { return document.getElementById(id); }

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m];
        });
    }

    function fmtNum(n) { return n == null ? '0' : String(n); }

    function fmtElapsed(ms) {
        if (!ms || ms < 0) return '';
        var s = Math.floor(ms / 1000);
        var m = Math.floor(s / 60);
        return m > 0 ? (m + ' 分 ' + (s % 60) + ' 秒') : (s + ' 秒');
    }

    function fmtSize(n) {
        if (!n || n < 0) return '';
        if (n < 1024) return n + ' B';
        if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB';
        return (n / 1024 / 1024).toFixed(1) + ' MB';
    }

    function pathOf(url) {
        try {
            var u = new URL(url);
            return u.pathname + (u.search || '');
        } catch (e) { return String(url || ''); }
    }

    function hostOf(url) {
        try { return new URL(url).host; } catch (e) { return ''; }
    }

    function truncate(s, n) {
        var text = String(s == null ? '' : s);
        return text.length > n ? text.slice(0, n) + '\n…（已截断，共 ' + text.length + ' 字符）' : text;
    }

    function setStateLabel(text, cls) {
        var el = $('paState');
        el.textContent = text;
        el.className = 'pa-state' + (cls ? ' ' + cls:'');
    }

    function setCurrent(text) { $('paCurrent').textContent = text; }

    // ==================== 配置 ====================

    function parseHeaderLines(text) {
        var out = [];
        (text || '').split('\n').forEach(function (line) {
            var t = line.trim();
            if (!t) return;
            var idx = t.indexOf(':');
            if (idx <= 0) return;
            out.push({ enabled:true, name: t.slice(0, idx).trim(), value: t.slice(idx + 1).trim() });
        });
        return out;
    }

    function readConfig() {
        return {
            startUrl:$('paStartUrl').value.trim(),
            name: $('paName').value.trim(),
            connectorId: $('paConnector').value,
            useBrowser: $('paUseBrowser').checked,
            interactions: $('paInteractions').checked,
            includeIframes: $('paIncludeIframes').checked,
            showJs: $('paShowJs').checked,
            maxInteractions: +$('paMaxInteractions').value || 0,
            interactionDepth: +$('paInteractionDepth').value || 2,
            iframeDepth: $('paIframeDepth').value === '' ? 1 : +$('paIframeDepth').value,
            allowSafeGet: $('paAllowSafeGet').checked,
            interactionWaitMs: +$('paInteractionWaitMs').value || 0,
            timeoutSeconds: +$('paTimeout').value || 25,
            headers: parseHeaderLines($('paHeaders').value)
        };
    }

    function writeConfig(cfg) {
        if (!cfg) return;
        $('paStartUrl').value = cfg.startUrl || '';
        $('paName').value = cfg.name || '';
        if (cfg.connectorId) $('paConnector').value = cfg.connectorId;
        $('paUseBrowser').checked = cfg.useBrowser !== false;
        $('paInteractions').checked = cfg.interactions !== false;
        $('paIncludeIframes').checked = cfg.includeIframes !== false;
        $('paShowJs').checked = cfg.showJs !== false;
        $('paMaxInteractions').value = cfg.maxInteractions == null ? 40 : cfg.maxInteractions;
        $('paInteractionDepth').value = cfg.interactionDepth == null ? 2 : cfg.interactionDepth;
        $('paIframeDepth').value = cfg.iframeDepth == null ? 1 : cfg.iframeDepth;
        $('paAllowSafeGet').checked = cfg.allowSafeGet !== false;
        $('paInteractionWaitMs').value = cfg.interactionWaitMs == null ? 400 : cfg.interactionWaitMs;
        $('paTimeout').value = cfg.timeoutSeconds || 25;
        $('paHeaders').value = (cfg.headers || []).map(function (h) {
            return h.name + ': ' + h.value;
        }).join('\n');
    }

    function saveConfig() {
        try {
            localStorage.setItem('wa_pageanalysis_config', JSON.stringify(readConfig()));
        } catch (e) { /* ignore */ }
    }

    function syncShowJs() {
        var show = $('paShowJs').checked;
        var tab = $('paTabJs');
        tab.hidden = !show;
        $('paPaneJs').hidden = !show;
        if (!show && $('paTabJs').classList.contains('active')) switchPane('apis');
    }

    // ==================== 连接器 ====================

    function findConnector(id) {
        return state.connectors.filter(function (c) { return c.id === id; })[0] || null;
    }

    function updateConnectorHint() {
        var c = findConnector($('paConnector').value);
        var hint = $('paConnectorHint');
        if (!c) {
            hint.textContent = '未选择连接器，按匿名会话分析';
            return;
        }
        var home = c.homeUrl || c.baseUrl || '';
        if (home && !$('paStartUrl').value) $('paStartUrl').value = home;
        var parts = ['连接器：' + (c.name || c.id)];
        if (home) parts.push(home);
        parts.push('认证=' + (c.authMode || '未识别'));
        if (c.keyPlacement) parts.push(c.keyPlacement.toUpperCase() + ' ' + (c.keyName || '') + (c.hasKey ? '=***' : ''));
        if (c.cookieCount) parts.push('Cookie ' + c.cookieCount + ' 个');
        if (c.headerNames && c.headerNames.length) parts.push('Header ' + c.headerNames.length + ' 个');
        if (c.lastTestMessage) parts.push(c.lastTestMessage);
        hint.textContent = parts.join(' · ');
        hint.title = c.accessHint || hint.textContent;
    }

    function loadConnectors(done) {
        API.loadConnectors().then(function (data) {
            var list = (data && data.connectors) || [];
            state.connectors = list;
            var sel = $('paConnector');
            var keep = state.pendingConnector || sel.value || localStorage.getItem('wa_connector') || '';
            sel.innerHTML = '<option value="">（不使用 / 匿名抓取）</option>';
            list.forEach(function (c) {
                var opt = document.createElement('option');
                opt.value = c.id;
                var home = c.homeUrl || c.baseUrl || '';
                opt.textContent = (c.name || c.id) + (home ? ' · ' + home:'');
                sel.appendChild(opt);
            });
            var exists = list.some(function (c) { return c.id === keep; });
            sel.value = exists ? keep:'';
            state.pendingConnector = '';
            updateConnectorHint();
            loadCatalogPages();
            if (done) done();
        }).catch(function () {
            $('paConnectorHint').textContent = '连接器加载失败，可继续匿名抓取';
            if (done) done();
        });
    }

    // ==================== 已分析页面下拉 ====================

    function loadCatalogPages(done) {
        var connectorId = $('paConnector').value;
        var field = $('paCatalogPageField');
        var sel = $('paCatalogPage');
        var hint = $('paCatalogPageHint');
        if (!field || !sel || !hint) { if (done) done(); return; }
        if (!connectorId) {
            state.catalogPages = [];
            sel.innerHTML = '<option value="">（选择已分析页面）</option>';
            field.hidden = true;
            hint.textContent = '';
            if (done) done();
            return;
        }
        state.loadingCatalog = true;
        API.catalogPages(connectorId).then(function (data) {
            state.loadingCatalog = false;
            var list = (data && data.pages) || [];
            state.catalogPages = list;
            field.hidden = false;
            var keep = sel.value;
            sel.innerHTML = '<option value="">（选择已分析页面）</option>';
            list.forEach(function (p) {
                var opt = document.createElement('option');
                opt.value = p.id;
                var label = p.name || p.path || p.url;
                var src = p.source === 'SITE' ? '整站' : '单页';
                opt.textContent = '[' + src + '] ' + label + (p.apiCount ? ' · ' + p.apiCount + ' API' : '');
                sel.appendChild(opt);
            });
            if (list.some(function (p) { return p.id === keep; })) sel.value = keep;
            hint.textContent = list.length
                ? '该连接器已分析 ' + list.length + ' 个页面，选择后自动回填起始地址'
                : '该连接器尚无已分析页面，先分析一个页面后会自动出现在这里';
            if (done) done();
        }).catch(function () {
            state.loadingCatalog = false;
            hint.textContent = '已分析页面列表加载失败';
            if (done) done();
        });
    }

    /** 收到网站分析/其它页面写入目录的通知：立即重新拉取，选中连接器的页面列表保持更新 */
    function onCatalogChanged(data) {
        var cid = $('paConnector').value || '';
        var changedCid = (data && data.connectorId) || '';
        // 只刷新当前连接器（空表示匿名目录）；其它连接器变更不影响本页
        if (changedCid && cid && changedCid !== cid) return;
        loadCatalogPages();
        var hint = $('paCatalogPageHint');
        if (hint) hint.textContent = '目录已更新，已重新拉取页面列表';
    }

    function watchCatalogChanges() {
        if (catalogChannel) {
            catalogChannel.onmessage = function (e) {
                var data = e.data || {};
                if (data.type === 'catalog-changed') onCatalogChanged(data);
            };
        }
        window.addEventListener('storage', function (e) {
            if (e.key !== 'omni_catalog_changed' || !e.newValue) return;
            try { onCatalogChanged(JSON.parse(e.newValue)); } catch (err) { /* ignore */ }
        });
    }

    /** 页面分析完成后广播，下载管理据此刷新页面 API 目录 */
    function notifyCatalogChanged(connectorId, taskId) {
        var msg = { type:'catalog-changed', connectorId: connectorId || '', taskId: taskId || '', at: Date.now() };
        try { if (catalogChannel) catalogChannel.postMessage(msg); } catch (e) { /* ignore */ }
        try { localStorage.setItem('omni_catalog_changed', JSON.stringify(msg)); } catch (e) { /* ignore */ }
    }

    function applyCatalogPage() {
        var sel = $('paCatalogPage');
        if (!sel || !sel.value || state.loadingCatalog) return;
        var page = state.catalogPages.filter(function (p) { return p.id === sel.value; })[0];
        if (!page) return;
        if (page.url) $('paStartUrl').value = page.url;
        if (page.name && !$('paName').value) $('paName').value = page.name;
        $('paCatalogPageHint').textContent = '已回填：' + (page.url || page.path)
            + (page.apiCount ? '（已有 ' + page.apiCount + ' 个 API，重新分析将覆盖）' : '');
        saveConfig();
    }

    // ==================== 任务控制 ====================

    function start() {
        var cfg = readConfig();
        if (!cfg.startUrl) {
            $('paStartUrl').focus();
            setCurrent('请先填写起始地址');
            return;
        }
        saveConfig();
        $('paStartBtn').disabled = true;
        $('paStopBtn').disabled = false;
        setStateLabel('启动中', 'running');
        setCurrent('正在创建任务…');
        resetResults();

        API.post('/start', cfg).then(function (data) {
            if (!data || !data.success) {
                setStateLabel('失败', 'err');
                setCurrent(data && data.error ? data.error:'启动失败');
                $('paStartBtn').disabled = false;
                $('paStopBtn').disabled = true;
                return;
            }
            state.taskId = data.taskId;
            state.result = null;
            startPolling();
            loadHistory();
        }).catch(function (e) {
            setStateLabel('失败', 'err');
            setCurrent('启动失败：' + (e && e.message ? e.message:'网络错误'));
            $('paStartBtn').disabled = false;
            $('paStopBtn').disabled = true;
        });
    }

    function stop() {
        if (!state.taskId) return;
        $('paStopBtn').disabled = true;
        setCurrent('正在停止…');
        API.post('/stop', { taskId:state.taskId }).catch(function () {
            setCurrent('停止请求发送失败，请稍后重试');
            $('paStopBtn').disabled = false;
        });
    }

    function startPolling() {
        stopPolling();
        state.tick = 0;
        state.timer = setInterval(poll, 900);
        poll();
    }

    function stopPolling() {
        if (state.timer) {
            clearInterval(state.timer);
            state.timer = null;
        }
    }

    function poll() {
        if (!state.taskId || state.busy) return;
        state.busy = true;
        API.get('/status?taskId=' + encodeURIComponent(state.taskId)).then(function (st) {
            state.busy = false;
            if (!st || !st.state) {
                stopPolling();
                setCurrent('任务状态读取失败');
                return;
            }
            state.status = st;
            renderStatus();
            var running = st.running === true || st.state === 'RUNNING' ||
                st.state === 'STOPPING' || st.state === 'PENDING';
            state.tick++;
            if (running && state.tick % 3 === 0) loadResult(false);
            if (!running) {
                stopPolling();
                loadResult(true);
                loadHistory();
                // 分析完成后刷新该连接器的已分析页面列表（新增/覆盖都会体现）
                loadCatalogPages();
                // 通知下载管理同步刷新页面 API 目录
                if (st.state === 'COMPLETED') {
                    notifyCatalogChanged(($('paConnector') || {}).value || '', state.taskId);
                }
                $('paStartBtn').disabled = false;
                $('paStopBtn').disabled = true;
            }
        }).catch(function () {
            state.busy = false;
        });
    }

    function loadResult(showAll) {
        if (!state.taskId) return;
        API.get('/result?taskId=' + encodeURIComponent(state.taskId)).then(function (res) {
            if (!res || res.success === false) return;
            applyResult(res);
            if (showAll) {
                if (res.error) setCurrent(res.error);
                else if (state.status && state.status.state === 'ERROR') setCurrent(state.status.error || '任务失败');
                else if (res.loginMessage) setCurrent(res.loginMessage);
            }
        }).catch(function () { /* ignore */ });
    }

    function applyResult(res) {
        state.result = res;
        state.items = res.items || [];
        state.assets = res.assets || [];
        state.groups = res.groups || [];
        renderSummary();
        renderTable();
        renderDetail();
        renderAssetSources();
        updateExportNote();
    }

    function resetResults() {
        stopPolling();
        state.status = null;
        state.result = null;
        state.items = [];
        state.assets = [];
        state.groups = [];
        state.selected = null;
        state.selectedHtml = '';
        state.selectedJs = '';
        state.filter = { kind:'all', q: '' };
        $('paSearch').value = '';
        document.querySelectorAll('#paKindFilter button').forEach(function (b) {
            b.classList.toggle('active', b.getAttribute('data-kind') === 'all');
        });
        $('paLog').textContent = '';
        $('paElapsed').textContent = '';
        $('paStage').textContent = '';
        $('paBar').classList.remove('running');
        $('paBarFill').style.width = '0';
        $('paCounters').textContent = '接口 0 · 静态 0 · 交互接口 0 · 参数 0 · 资源 0 · 交互动作 0';
        renderSummary();
        renderTable();
        renderDetail();
        renderAssetSources();
        updateExportNote();
        switchPane('apis');
    }

    // ==================== 渲染：进度 / 概览 ====================

    function renderStatus() {
        var st = state.status;
        if (!st) return;
        var label = STATE_LABEL[st.state] || st.state;
        var cls = st.state === 'RUNNING' || st.state === 'PENDING' || st.state === 'STOPPING' ? 'running'
            : st.state === 'COMPLETED' ? 'done'
                : st.state === 'ERROR' ? 'err' : '';
        setStateLabel(label, cls);
        $('paStage').textContent = st.stage ? ('阶段：' + st.stage) : '';
        $('paCounters').textContent = '接口 ' + fmtNum(st.apiCount) +
            ' · 静态 ' + fmtNum(st.staticApiCount) +
            ' · 交互接口 ' + fmtNum(st.interactionApiCount) +
            ' · 参数 ' + fmtNum(st.paramCount) +
            ' · 资源 ' + fmtNum(st.assetCount) +
            ' · 交互动作 ' + fmtNum(st.interactionCount);
        $('paElapsed').textContent = fmtElapsed(st.elapsedMs);
        var running = st.running === true || st.state === 'RUNNING' ||
            st.state === 'STOPPING' || st.state === 'PENDING';
        $('paBar').classList.toggle('running', running);
        if (!running) {
            $('paBarFill').style.width = (st.state === 'COMPLETED' || st.state === 'STOPPED' || st.state === 'ERROR') ? '100%' : '0';
        }
        if (st.error) setCurrent(st.error);
        else if (st.currentUrl) setCurrent(st.currentUrl);
        if (st.loginMessage) $('paCurrent').title = st.loginMessage;
        var logs = st.logs || [];
        if (logs.length) {
            var box = $('paLog');
            box.textContent = logs.slice(-60).join('\n');
            box.scrollTop = box.scrollHeight;
        }
    }

    function renderSummary() {
        var s = (state.result && state.result.summary) || null;
        var box = $('paSummary');
        if (!s) {
            box.innerHTML = '<div class="pa-summary-empty">分析完成后显示汇总数据</div>';
            return;
        }
        var defs = [
            ['接口总数', fmtNum(s.apis), true],
            ['静态接口', fmtNum(s.staticApis), false],
            ['交互接口', fmtNum(s.interactionApis), false],
            ['参数', fmtNum(s.params), false],
            ['资源', fmtNum(s.assets), false],
            ['HTML', fmtNum(s.htmlAssets), false],
            ['JS', fmtNum(s.jsAssets), false],
            ['交互动作', fmtNum(s.interactions), false],
            ['iframe', fmtNum(s.frames), false],
            ['取消请求', fmtNum(s.canceledRequests), false],
            ['耗时', fmtElapsed(s.elapsedMs) || '—', false]
        ];
        box.innerHTML = '<div class="pa-summary-grid">' + defs.map(function (d) {
            return '<div class="pa-summary-item' + (d[2] ? ' hl' : '') + '">' +
                '<span class="k">' + esc(d[0]) + '</span>' +
                '<span class="v">' + esc(d[1]) + '</span></div>';
        }).join('') + '</div>';
    }

    // ==================== 渲染：API 列表 ====================

    function matchKind(it, kind) {
        if (kind === 'file') return it.kind === 'FILE';
        var src = String(it.source || '') + ' ' + String(it.sourceLabel || '');
        if (kind === 'static') {
            if (it.canceled) return false;
            return /静态|STATIC|HTTP|FORM|iframe/i.test(src);
        }
        if (kind === 'interaction') {
            return it.canceled === true || /INTERACTION|交互|BROWSER_LOAD|IFRAME/i.test(src);
        }
        return true;
    }

    function filteredItems() {
        var q = state.filter.q.trim().toLowerCase();
        return state.items.filter(function (it) {
            if (!matchKind(it, state.filter.kind)) return false;
            if (!q) return true;
            if ((it.url || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.group || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.category || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.action || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.source || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.sourceLabel || '').toLowerCase().indexOf(q) >= 0) return true;
            return (it.params || []).some(function (p) {
                return (p.name || '').toLowerCase().indexOf(q) >= 0 ||
                    (p.sample || '').toLowerCase().indexOf(q) >= 0;
            });
        });
    }

    function renderTable() {
        var tbody = $('paRows');
        var empty = $('paEmpty');
        var list = filteredItems();
        if (!state.items.length) {
            tbody.innerHTML = '';
            empty.hidden = false;
            empty.textContent = (state.status && state.status.state === 'RUNNING')
                ? '正在分析，发现的接口会实时出现在这里…'
                : '填写左侧起始地址，点击「开始分析」';
            $('paResultCount').textContent = '';
            return;
        }
        if (!list.length) {
            tbody.innerHTML = '';
            empty.hidden = false;
            empty.textContent = '当前筛选条件下没有匹配的接口';
            $('paResultCount').textContent = '筛选 0 / ' + state.items.length;
            return;
        }
        empty.hidden = true;
        $('paResultCount').textContent = '筛选 ' + list.length + ' / ' + state.items.length +
            (list.length > MAX_ROWS ? ' · 仅显示前 ' + MAX_ROWS + ' 条' : '');
        var rows = list.slice(0, MAX_ROWS).map(function (it) {
            var params = it.params || [];
            var chips = params.slice(0, 4).map(function (p) {
                var cls = p.location === 'body' ? ' body' : (p.location === 'path' ? ' path' : '');
                return '<span class="pa-param' + cls + '" title="' +
                    esc(p.location + ' · ' + (p.sample || '')) + '">' + esc(p.name) + '</span>';
            }).join('');
            if (params.length > 4) chips += '<span class="pa-param">+' + (params.length - 4) + '</span>';
            var statusCls = it.status >= 400 ? ' bad' : (it.status >= 200 && it.status < 400 ? ' ok' : '');
            var active = state.selected && state.selected.id === it.id;
            var src = it.sourceLabel || SOURCE_LABEL[it.source] || it.source || '—';
            return '<tr data-id="' + esc(it.id) + '"' + (active ? ' class="active"' : '') + '>' +
                '<td><span class="pa-method ' + esc(it.method) + '">' + esc(it.method || '—') + '</span></td>' +
                '<td><div class="pa-url">' +
                '<span class="pa-kind-tag ' + esc(it.kind) + '">' +
                esc(KIND_LABEL[it.kind] || it.kind || '其它') + '</span>' +
                '<span class="path">' + esc(pathOf(it.url)) + '</span>' +
                '<span class="host">' + esc(hostOf(it.url)) + '</span>' +
                (it.action ? '<div class="host" style="margin:2px 0 0">' + esc(it.action) + '</div>' : '') +
                '</div></td>' +
                '<td><div class="pa-params">' + (chips || '<span class="pa-src">—</span>') + '</div></td>' +
                '<td><span class="pa-src">' + esc(src) + (it.canceled ? ' · 已取消' : '') + '</span></td>' +
                '<td><span class="pa-status-code' + statusCls + '">' + (it.status || '—') + '</span></td>' +
                '</tr>';
        }).join('');
        if (list.length > MAX_ROWS) {
            rows += '<tr><td colspan="5" class="pa-src" style="text-align:center;cursor:default">' +
                '仅显示前 ' + MAX_ROWS + ' 条，请用搜索或筛选进一步缩小范围</td></tr>';
        }
        tbody.innerHTML = rows;
    }

    // ==================== 渲染：详情 ====================

    function detailRow(k, v) {
        if (!v) return '';
        return '<div class="pa-detail-row"><span class="k">' + esc(k) +
            '</span><span class="v">' + esc(v) + '</span></div>';
    }

    function confCls(v) {
        return v === 'HIGH' ? 'high' : (v === 'LOW' ? 'low' : '');
    }

    function renderDetail() {
        var box = $('paDetail');
        var it = state.selected;
        if (!it) {
            box.innerHTML = '<div class="pa-detail-empty">点击左侧任意一行，查看接口参数详情</div>';
            return;
        }
        var params = it.params || [];
        var headers = it.headers || [];
        var meta = [
            '方法 ' + (it.method || '—'),
            '类型 ' + (KIND_LABEL[it.kind] || it.kind || '—'),
            '来源 ' + (it.source || '—') + ' · ' + (it.sourceLabel || SOURCE_LABEL[it.source] || '—'),
            '分组 ' + (it.group || '—')
        ];
        if (it.status) meta.push('状态 ' + it.status);
        if (it.contentType) meta.push(String(it.contentType).split(';')[0]);

        var pRows = params.map(function (p) {
            var loc = p.location || '';
            var locCls = loc === 'body' ? ' body' : (loc === 'path' ? ' path' : '');
            return '<tr>' +
                '<td class="name">' + esc(p.name) + '</td>' +
                '<td><span class="pa-loc' + locCls + '">' + esc(LOCATION_LABEL[loc] || loc || '—') + '</span></td>' +
                '<td>' + esc(p.sample) + '</td>' +
                '<td>' + esc(p.type) + '</td>' +
                '<td>' + esc(p.source) + '</td>' +
                '<td><span class="pa-loc ' + confCls(p.confidence) + '">' +
                esc(CONF_LABEL[p.confidence] || p.confidence || '—') + '</span></td>' +
                '<td>' + esc(REQUIRED_LABEL[p.required] || p.required || '—') + '</td>' +
                '<td>' + esc(p.fileName) + '</td>' +
                '<td>' + esc(p.partIndex == null ? '' : p.partIndex) + '</td>' +
                '</tr>';
        }).join('');

        var hRows = headers.map(function (h) {
            return '<tr><td class="name">' + esc(h.name) + '</td><td>' + esc(h.value) + '</td></tr>';
        }).join('');

        var metaHtml = meta.map(function (m) {
            return '<span>' + esc(m) + '</span>';
        }).join('');
        if (it.canceled) metaHtml += '<span class="bad">请求已取消</span>';
        if (it.firstSeenAt) metaHtml += '<span>' + esc('首次 ' + it.firstSeenAt) + '</span>';

        box.innerHTML = '<h3>' + esc(it.group || it.url || '接口详情') + '</h3>' +
            '<div class="pa-detail-url">' + esc(it.url) + '</div>' +
            '<div class="pa-detail-meta">' + metaHtml + '</div>' +
            detailRow('动作', it.action) +
            detailRow('来源页', it.referer) +
            detailRow('iframe', it.frameUrl) +
            detailRow('内容类型', it.contentType) +
            detailRow('备注', it.note) +
            '<h4>参数（' + params.length + '）</h4>' +
            (params.length
                ? '<table class="pa-param-table"><thead><tr>' +
                '<th>名称</th><th>位置</th><th>示例</th><th>类型</th><th>来源</th>' +
                '<th>置信度</th><th>必填</th><th>文件名</th><th>part</th>' +
                '</tr></thead><tbody>' + pRows + '</tbody></table>'
                : '<div class="pa-src">该接口没有解析到参数</div>') +
            '<h4>请求头（' + headers.length + '，值已脱敏）</h4>' +
            (headers.length
                ? '<table class="pa-param-table"><thead><tr><th>名称</th><th>值</th></tr></thead>' +
                '<tbody>' + hRows + '</tbody></table>'
                : '<div class="pa-src">无自定义请求头</div>') +
            '<h4>原始请求体（截断预览）</h4>' +
            (it.postDataRaw
                ? '<pre class="pa-raw">' + esc(truncate(it.postDataRaw, MAX_RAW)) + '</pre>'
                : '<div class="pa-src">无请求体</div>') +
            '<h4>响应样本（安全 GET / 页面加载）</h4>' +
            (it.responseSample
                ? '<pre class="pa-raw">' + esc(truncate(it.responseSample, MAX_RAW)) + '</pre>'
                : '<div class="pa-src">无响应样本（危险请求已取消，不会读取响应）</div>') +
            '<div class="pa-detail-actions">' +
            '<button class="pa-btn" id="paCopyUrl">复制地址</button>' +
            '<button class="pa-btn" id="paCopyCurl">复制 cURL</button>' +
            '</div>';

        $('paCopyUrl').addEventListener('click', function () { copy(it.url); });
        $('paCopyCurl').addEventListener('click', function () {
            copy('curl -X ' + (it.method || 'GET') + " '" + (it.url || '') + "'");
        });
    }

    function copy(text) {
        if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(text).then(function () {
                setCurrent('已复制到剪贴板');
            }).catch(function () { setCurrent('复制失败'); });
        } else {
            var ta = document.createElement('textarea');
            ta.value = text;
            document.body.appendChild(ta);
            ta.select();
            try { document.execCommand('copy'); setCurrent('已复制到剪贴板'); } catch (e) { setCurrent('复制失败'); }
            document.body.removeChild(ta);
        }
    }

    // ==================== 渲染：页面内容 / JS 内容 ====================

    function assetsOfType(type) {
        return state.assets.filter(function (a) { return a.type === type; });
    }

    function renderAssetSources() {
        fillAssetSelect('paHtmlSelect', assetsOfType('HTML'), state.selectedHtml);
        fillAssetSelect('paJsSelect', assetsOfType('JS'), state.selectedJs);
        renderSourceCode('html');
        renderSourceCode('js');
    }

    function fillAssetSelect(id, list, keepId) {
        var sel = $(id);
        var keep = list.some(function (a) { return String(a.id) === String(keepId); }) ? keepId:'';
        sel.innerHTML = '<option value="">（暂无资源）</option>' + list.map(function (a) {
            return '<option value="' + esc(a.id) + '">' +
                esc(a.title || pathOf(a.url) || a.url || '(无地址)') + '</option>';
        }).join('');
        sel.value = keep;
    }

    function renderSourceCode(kind) {
        var isHtml = kind === 'html';
        var list = assetsOfType(isHtml ? 'HTML' : 'JS');
        var selId = isHtml ? 'paHtmlSelect' : 'paJsSelect';
        var codeId = isHtml ? 'paHtmlCode' : 'paJsCode';
        var metaId = isHtml ? 'paHtmlMeta' : 'paJsMeta';
        var chosen = $(selId).value;
        var a = list.filter(function (x) { return String(x.id) === String(chosen); })[0] || list[0] || null;
        if (isHtml) state.selectedHtml = a ? a.id:'';
        else state.selectedJs = a ? a.id:'';
        if (a) $(selId).value = a.id;
        var code = $(codeId);
        var meta = $(metaId);
        if (!a) {
            code.textContent = isHtml ? '暂无 HTML 内容，分析完成后可在此查看页面源码'
                : '暂无 JS 内容，分析完成后可在此查看脚本源码';
            meta.textContent = '';
            return;
        }
        // 只以纯文本展示，绝不执行目标页面 JS
        code.textContent = a.content || '';
        var parts = [a.type, fmtSize(a.size), a.frameUrl ? ('iframe:' + a.frameUrl) : '', a.note];
        meta.textContent = parts.filter(function (p) { return !!p; }).join(' · ');
    }

    // ==================== 历史 / 导出 ====================

    function loadHistory() {
        API.get('/tasks').then(function (data) {
            var tasks = Array.isArray(data) ? data:((data && data.tasks) || []);
            var sel = $('paHistory');
            var keep = sel.value;
            sel.innerHTML = '<option value="">（当前会话）</option>';
            tasks.forEach(function (t) {
                var opt = document.createElement('option');
                opt.value = t.id;
                var when = t.createdAt ? new Date(t.createdAt) : null;
                var time = when && !isNaN(when.getTime())
                    ? (String(when.getMonth() + 1).padStart(2, '0') + '-' +
                        String(when.getDate()).padStart(2, '0') + ' ' +
                        String(when.getHours()).padStart(2, '0') + ':' +
                        String(when.getMinutes()).padStart(2, '0')) : '';
                opt.textContent = (t.name || t.startUrl || t.id) + ' · ' +
                    (STATE_LABEL[t.state] || t.state || '') + (time ? ' · ' + time:'');
                sel.appendChild(opt);
            });
            if (keep) sel.value = keep;
        }).catch(function () { /* ignore */ });
    }

    function loadTask(id) {
        stopPolling();
        API.get('/task?id=' + encodeURIComponent(id)).then(function (res) {
            if (!res || res.success === false) {
                setCurrent('读取历史任务失败');
                return;
            }
            state.taskId = id;
            state.status = null;
            applyResult(res);
            setStateLabel(STATE_LABEL[res.state] || res.state || '已完成',
                res.state === 'ERROR' ? 'err' : 'done');
            var s = res.summary || {};
            $('paCounters').textContent = '接口 ' + fmtNum(s.apis) +
                ' · 静态 ' + fmtNum(s.staticApis) +
                ' · 交互接口 ' + fmtNum(s.interactionApis) +
                ' · 参数 ' + fmtNum(s.params) +
                ' · 资源 ' + fmtNum(s.assets) +
                ' · 交互动作 ' + fmtNum(s.interactions);
            $('paElapsed').textContent = fmtElapsed(s.elapsedMs);
            $('paBar').classList.remove('running');
            $('paBarFill').style.width = '100%';
            setCurrent((res.startUrl || '') + (res.loginMessage ? ' · ' + res.loginMessage:''));
            if (res.startUrl) $('paStartUrl').value = res.startUrl;
            if (res.name) $('paName').value = res.name;
            if (res.connectorId && findConnector(res.connectorId)) {
                $('paConnector').value = res.connectorId;
                updateConnectorHint();
            }
            $('paStartBtn').disabled = false;
            $('paStopBtn').disabled = true;
        }).catch(function () { setCurrent('读取历史任务失败'); });
    }

    function deleteTask() {
        var id = $('paHistory').value;
        if (!id) {
            setCurrent('请先选择一个历史任务');
            return;
        }
        if (!window.confirm('确定删除选中的历史任务？此操作不可恢复。')) return;
        API.post('/delete', { id:id }).then(function (data) {
            if (data && data.success === false) {
                setCurrent(data.error || '删除失败');
                return;
            }
            if (state.taskId === id) resetResults();
            $('paHistory').value = '';
            loadHistory();
            setCurrent('历史任务已删除');
        }).catch(function () { setCurrent('删除请求发送失败'); });
    }

    function updateExportNote() {
        $('paExportNote').textContent = state.taskId
            ? ('当前任务：' + state.taskId +
                (state.result && state.result.name ? ' · ' + state.result.name:''))
            : '还没有可导出的任务，请先分析或选择历史任务';
    }

    function switchPane(name) {
        document.querySelectorAll('#paTabs .pa-tab').forEach(function (b) {
            b.classList.toggle('active', b.getAttribute('data-pane') === name);
        });
        document.querySelectorAll('#paPanes .pa-pane').forEach(function (p) {
            p.classList.toggle('active', p.getAttribute('data-pane') === name);
        });
    }

    // ==================== 事件绑定 ====================

    function bind() {
        $('paStartBtn').addEventListener('click', start);
        $('paStopBtn').addEventListener('click', stop);
        $('paDeleteBtn').addEventListener('click', deleteTask);

        $('paConfigToggle').addEventListener('click', function () {
            var card = $('paConfigToggle').closest('.pa-card');
            card.classList.toggle('collapsed');
            try {
                localStorage.setItem('wa_pageanalysis_collapsed', card.classList.contains('collapsed') ? '1' : '');
            } catch (e) { /* ignore */ }
        });

        $('paSearch').addEventListener('input', function () {
            state.filter.q = this.value;
            renderTable();
        });

        $('paKindFilter').addEventListener('click', function (e) {
            var btn = e.target.closest('button[data-kind]');
            if (!btn) return;
            state.filter.kind = btn.getAttribute('data-kind');
            document.querySelectorAll('#paKindFilter button').forEach(function (b) {
                b.classList.toggle('active', b === btn);
            });
            renderTable();
        });

        $('paClearFilter').addEventListener('click', function () {
            state.filter = { kind:'all', q: '' };
            $('paSearch').value = '';
            document.querySelectorAll('#paKindFilter button').forEach(function (b) {
                b.classList.toggle('active', b.getAttribute('data-kind') === 'all');
            });
            renderTable();
        });

        $('paRows').addEventListener('click', function (e) {
            var tr = e.target.closest('tr[data-id]');
            if (!tr) return;
            var id = tr.getAttribute('data-id');
            state.selected = state.items.filter(function (it) { return String(it.id) === String(id); })[0] || null;
            renderTable();
            renderDetail();
        });

        $('paTabs').addEventListener('click', function (e) {
            var tab = e.target.closest('.pa-tab');
            if (!tab || tab.hidden) return;
            switchPane(tab.getAttribute('data-pane'));
        });

        $('paConnector').addEventListener('change', function () {
            updateConnectorHint();
            saveConfig();
            loadCatalogPages();
            var id = $('paConnector').value;
            try { localStorage.setItem('wa_connector', id); } catch (e) { /* ignore */ }
            try {
                window.parent.postMessage({ type:'wa-connector-changed', connectorId: id }, '*');
            } catch (e) { /* ignore */ }
        });

        $('paCatalogPage').addEventListener('change', applyCatalogPage);

        $('paShowJs').addEventListener('change', function () {
            syncShowJs();
            saveConfig();
        });

        $('paHistory').addEventListener('change', function () {
            var id = this.value;
            if (!id) {
                resetResults();
                setStateLabel('空闲', '');
                setCurrent('等待开始…');
                return;
            }
            loadTask(id);
        });

        $('paHtmlSelect').addEventListener('change', function () {
            state.selectedHtml = this.value;
            renderSourceCode('html');
        });
        $('paJsSelect').addEventListener('change', function () {
            state.selectedJs = this.value;
            renderSourceCode('js');
        });

        $('paPaneExport').addEventListener('click', function (e) {
            var btn = e.target.closest('button[data-format]');
            if (!btn) return;
            if (!state.taskId) {
                setCurrent('还没有可导出的任务，请先分析或选择历史任务');
                return;
            }
            window.location.href = API.exportUrl(state.taskId, btn.getAttribute('data-format'));
        });

        ['paStartUrl', 'paName', 'paUseBrowser', 'paInteractions', 'paIncludeIframes',
            'paMaxInteractions', 'paInteractionWaitMs', 'paTimeout', 'paHeaders'].forEach(function (id) {
            var el = $(id);
            if (el) el.addEventListener('change', saveConfig);
        });

        window.addEventListener('message', function (e) {
            var data = e.data || {};
            if (data.type === 'catalog-changed') {
                onCatalogChanged(data);
                return;
            }
            if (data.type !== 'wa-connector-changed') return;
            var id = data.connectorId || '';
            if (id === $('paConnector').value) {
                // 连接器没变也要刷新目录：网站分析可能刚写入了新页面
                loadCatalogPages();
                return;
            }
            state.pendingConnector = id;
            $('paConnector').value = id;
            if (!state.connectors.length) {
                loadConnectors(function () { updateConnectorHint(); saveConfig(); loadCatalogPages(); });
            } else {
                $('paConnector').value = id;
                updateConnectorHint();
                saveConfig();
                loadCatalogPages();
            }
        });
    }

    // ==================== 初始化 ====================

    function init() {
        bind();
        watchCatalogChanges();
        try {
            var cfg = JSON.parse(localStorage.getItem('wa_pageanalysis_config') || 'null');
            if (cfg) writeConfig(cfg);
        } catch (e) { /* ignore */ }
        try {
            if (localStorage.getItem('wa_pageanalysis_collapsed') === '1') {
                $('paConfigToggle').closest('.pa-card').classList.add('collapsed');
            }
        } catch (e) { /* ignore */ }
        syncShowJs();
        loadConnectors();
        loadHistory();
        API.get('/config').then(function (data) {
            var c = data && data.config;
            if (!c) return;
            var b = $('paUseBrowser');
            var hint = $('paBrowserHint');
            if (!c.browserAvailable) {
                b.checked = true;
                b.disabled = false;
                b.title = '浏览器引擎暂未就绪，启动分析时会自动重试';
                hint.textContent = '浏览器引擎暂未就绪；已保留勾选，开始分析时会自动重试，若仍失败则仅做静态解析。';
            } else {
                b.disabled = false;
                b.title = '';
                hint.textContent = '';
            }
        }).catch(function () { /* ignore */ });
        renderSummary();
        renderAssetSources();
        updateExportNote();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
