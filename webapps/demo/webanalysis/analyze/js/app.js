(function () {
    'use strict';

    var API = window.WA_API;

    var state = {
        taskId:null,
        status: null,
        result: null,
        items: [],
        groups: [],
        connectors: [],
        filter: { kind: 'all', category: '', group: '', q: '' },
        selected:null,
        collapsedCats: {},
        timer:null,
        tick: 0,
        busy: false,
        startedAt: 0
    };

    var KIND_LABEL = {
        PAGE: '页面', API: '接口', FORM: '表单', SCRIPT: '脚本', STYLE: '样式',
        ASSET: '资源', FILE: '文件', WS: '实时', EXTERNAL: '外部', OTHER: '其它'
    };
    var SOURCE_LABEL = {
        SEED: '种子', LINK: '链接', SCRIPT: '脚本', NETWORK: '网络',
        FORM: '表单', REDIRECT: '跳转', EXTERNAL: '外部'
    };
    var STATE_LABEL = {
        PENDING: '排队中', RUNNING: '分析中', STOPPING: '停止中',
        COMPLETED: '已完成', STOPPED: '已停止', ERROR: '失败'
    };

    function $(id) { return document.getElementById(id); }

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m];
        });
    }

    // 目录变更广播：网站分析完成后，页面分析与下载管理需要立即刷新各自页面列表。
    // BroadcastChannel 用于同源跨 iframe/标签页；localStorage 作为兼容兜底。
    var CATALOG_CHANNEL = 'omni-catalog';
    var catalogChannel = null;
    try {
        if (window.BroadcastChannel) catalogChannel = new BroadcastChannel(CATALOG_CHANNEL);
    } catch (e) { /* ignore */ }

    function notifyCatalogChanged(connectorId, taskId) {
        var msg = { type:'catalog-changed', connectorId: connectorId || '', taskId: taskId || '', at: Date.now() };
        try { if (catalogChannel) catalogChannel.postMessage(msg); } catch (e) { /* ignore */ }
        try { localStorage.setItem('omni_catalog_changed', JSON.stringify(msg)); } catch (e) { /* ignore */ }
        try { window.parent && window.parent.postMessage(msg, '*'); } catch (e) { /* ignore */ }
    }

    function fmtNum(n) { return n == null ? '0' : String(n); }

    function fmtElapsed(ms) {
        if (!ms || ms < 0) return '';
        var s = Math.floor(ms / 1000);
        var m = Math.floor(s / 60);
        return m > 0 ? (m + ' 分 ' + (s % 60) + ' 秒') : (s + ' 秒');
    }

    function hostOf(url) {
        try { return new URL(url).host; } catch (e) { return ''; }
    }

    function pathOf(url) {
        try {
            var u = new URL(url);
            return u.pathname + (u.search || '');
        } catch (e) { return url; }
    }

    function setStateLabel(text, cls) {
        var el = $('anState');
        el.textContent = text;
        el.className = 'an-state' + (cls ? ' ' + cls:'');
    }

    // ==================== 配置 ====================

    function readConfig() {
        return {
            startUrl:$('anStartUrl').value.trim(),
            name: $('anName').value.trim(),
            connectorId: $('anConnector').value,
            loginFirst: $('anLoginFirst').checked,
            loginUrl: $('anLoginUrl').value.trim(),
            username: $('anUsername').value.trim(),
            password: $('anPassword').value,
            loginType: $('anLoginType').value,
            maxDepth: +$('anMaxDepth').value || 0,
            maxPages: +$('anMaxPages').value || 80,
            concurrency: +$('anConcurrency').value || 4,
            delayMs: +$('anDelayMs').value || 0,
            maxApis: +$('anMaxApis').value || 500,
            timeoutSeconds: +$('anTimeout').value || 25,
            sameDomain: $('anSameDomain').checked,
            useBrowser: $('anBrowser').checked,
            captureNetwork: $('anCapture').checked,
            parseJs: $('anParseJs').checked,
            fetchScripts: $('anFetchScripts').checked,
            keepAssets: $('anKeepAssets').checked,
            includePattern: $('anInclude').value.trim(),
            excludePattern: $('anExclude').value.trim(),
            headers: parseHeaderLines($('anHeaders').value)
        };
    }

    function writeConfig(cfg) {
        if (!cfg) return;
        $('anStartUrl').value = cfg.startUrl || '';
        $('anName').value = cfg.name || '';
        if (cfg.connectorId) $('anConnector').value = cfg.connectorId;
        $('anLoginFirst').checked = !!cfg.loginFirst;
        $('anLoginUrl').value = cfg.loginUrl || '';
        $('anUsername').value = cfg.username || '';
        $('anMaxDepth').value = cfg.maxDepth == null ? 2 : cfg.maxDepth;
        $('anMaxPages').value = cfg.maxPages || 80;
        $('anConcurrency').value = cfg.concurrency || 4;
        $('anDelayMs').value = cfg.delayMs == null ? 250 : cfg.delayMs;
        $('anMaxApis').value = cfg.maxApis || 500;
        $('anTimeout').value = cfg.timeoutSeconds || 25;
        $('anSameDomain').checked = cfg.sameDomain !== false;
        $('anBrowser').checked = !!cfg.useBrowser;
        $('anCapture').checked = cfg.captureNetwork !== false;
        $('anParseJs').checked = cfg.parseJs !== false;
        $('anFetchScripts').checked = cfg.fetchScripts !== false;
        $('anKeepAssets').checked = cfg.keepAssets !== false;
        $('anInclude').value = cfg.includePattern || '';
        $('anExclude').value = cfg.excludePattern || '';
        $('anHeaders').value = (cfg.headers || []).map(function (h) {
            return h.name + ': ' + h.value;
        }).join('\n');
        syncLoginVisibility();
    }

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

    function saveConfig() {
        try {
            localStorage.setItem('wa_analyze_config', JSON.stringify(readConfig()));
        } catch (e) { /* ignore */ }
    }

    function syncLoginVisibility() {
        var show = $('anLoginFirst').checked;
        $('anLoginFields').hidden = !show;
        if (!show) return;
        var sel = $('anConnector');
        var c = state.connectors.filter(function (x) { return x.id === sel.value; })[0];
        if (c) {
            var home = c.homeUrl || c.baseUrl || '';
            if (home && !$('anStartUrl').value) $('anStartUrl').value = home;
            if (!$('anLoginUrl').value) $('anLoginUrl').value = c.loginUrl || '';
            if (!$('anUsername').value) $('anUsername').value = c.loginUsername || '';
        }
    }

    function updateConnectorHint() {
        var id = $('anConnector').value;
        var c = state.connectors.filter(function (x) { return x.id === id; })[0];
        var hint = $('anConnectorHint');
        if (!c) {
            hint.textContent = '未选择连接器，按匿名会话抓取';
            return;
        }
        // 连接器带首页地址时自动回填起始页，用户无需再手填
        var home = c.homeUrl || c.baseUrl || '';
        if (home && !$('anStartUrl').value) $('anStartUrl').value = home;
        var parts = ['连接器：' + (c.name || c.id)];
        if (home) parts.push(home);
        // 明确提示「用什么成功访问」，避免用户再手工识别 cookie / token
        var mode = c.authMode || '未识别';
        parts.push('认证=' + mode);
        if (c.keyPlacement) {
            parts.push(c.keyPlacement.toUpperCase() + ' ' + (c.keyName || '') + (c.hasKey ? '=***' : ''));
        }
        if (c.cookieCount) parts.push('Cookie ' + c.cookieCount + ' 个');
        if (c.headerNames && c.headerNames.length) parts.push('Header ' + c.headerNames.length + ' 个');
        if (c.lastTestMessage) parts.push(c.lastTestMessage);
        hint.textContent = parts.join(' · ');
        hint.title = c.accessHint || hint.textContent;
        if (c.loginUrl && !$('anLoginFirst').checked) {
            $('anLoginFirst').checked = true;
            syncLoginVisibility();
        }
        if (c.loginUrl && !$('anLoginUrl').value) $('anLoginUrl').value = c.loginUrl;
        if (c.loginUsername && !$('anUsername').value) $('anUsername').value = c.loginUsername;
    }

    // ==================== 连接器 / 历史 ====================

    function loadConnectors() {
        API.get('/connectors').then(function (data) {
            state.connectors = (data && data.connectors) || [];
            var sel = $('anConnector');
            var keep = sel.value;
            if (!keep) {
                try { keep = localStorage.getItem('wa_connector') || ''; } catch (e) { keep = ''; }
            }
            sel.innerHTML = '<option value="">（不使用 / 匿名抓取）</option>';
            state.connectors.forEach(function (c) {
                var opt = document.createElement('option');
                opt.value = c.id;
                opt.textContent = (c.name || c.id) + (c.loginUrl ? ' · ' + c.loginUrl:'');
                sel.appendChild(opt);
            });
            if (keep) sel.value = keep;
            updateConnectorHint();
        }).catch(function () {
            $('anConnectorHint').textContent = '连接器加载失败，可继续匿名抓取';
        });
    }

    function loadHistory() {
        API.get('/tasks').then(function (data) {
            var tasks = (data && data.tasks) || [];
            var sel = $('anHistory');
            var keep = sel.value;
            sel.innerHTML = '<option value="">（当前会话）</option>';
            tasks.forEach(function (t) {
                var opt = document.createElement('option');
                opt.value = t.id;
                var when = t.createdAt ? new Date(t.createdAt) : null;
                var time = when ? (String(when.getMonth() + 1).padStart(2, '0') + '-' +
                    String(when.getDate()).padStart(2, '0') + ' ' +
                    String(when.getHours()).padStart(2, '0') + ':' +
                    String(when.getMinutes()).padStart(2, '0')) : '';
                opt.textContent = (t.name || t.startUrl) + ' · ' + (STATE_LABEL[t.state] || t.state) +
                    (time ? ' · ' + time:'');
                sel.appendChild(opt);
            });
            if (keep) sel.value = keep;
        }).catch(function () { /* ignore */ });
    }

    // ==================== 任务控制 ====================

    function start() {
        var cfg = readConfig();
        if (!cfg.startUrl) {
            $('anStartUrl').focus();
            setCurrent('请先填写起始网页地址');
            return;
        }
        saveConfig();
        $('anStartBtn').disabled = true;
        $('anStopBtn').disabled = false;
        setStateLabel('启动中', 'running');
        setCurrent('正在创建任务…');
        resetResults();

        API.post('/start', cfg).then(function (data) {
            if (!data || !data.success) {
                setStateLabel('失败', 'err');
                setCurrent(data && data.error ? data.error:'启动失败');
                $('anStartBtn').disabled = false;
                $('anStopBtn').disabled = true;
                return;
            }
            state.taskId = data.taskId;
            state.taskConnectorId = cfg.connectorId || '';
            state.startedAt = Date.now();
            state.result = null;
            state.items = [];
            state.groups = [];
            $('anStopBtn').disabled = false;
            startPolling();
            loadHistory();
        }).catch(function (e) {
            setStateLabel('失败', 'err');
            setCurrent('启动失败：' + e.message);
            $('anStartBtn').disabled = false;
            $('anStopBtn').disabled = true;
        });
    }

    function stop() {
        if (!state.taskId) return;
        $('anStopBtn').disabled = true;
        setCurrent('正在停止…');
        API.post('/stop', { taskId:state.taskId }).catch(function () {});
    }

    function startPolling() {
        stopPolling();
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
            if (!st || st.success === false) {
                stopPolling();
                return;
            }
            state.status = st;
            renderStatus();
            var running = st.state === 'RUNNING' || st.state === 'STOPPING' || st.state === 'PENDING';
            state.tick++;
            if (running && state.tick % 3 === 0) loadResult(false);
            if (!running) {
                stopPolling();
                loadResult(true);
                loadHistory();
                // 任务落盘后通知页面分析/下载管理立即刷新页面+API 目录
                if (st.state === 'COMPLETED') {
                    notifyCatalogChanged(state.taskConnectorId, state.taskId);
                }
                $('anStartBtn').disabled = false;
                $('anStopBtn').disabled = true;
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
            if (showAll && state.status && state.status.state === 'ERROR') {
                setCurrent(state.status.error || '任务失败');
            }
        }).catch(function () { /* ignore */ });
    }

    function applyResult(res) {
        state.result = res;
        var access = $('anAccessHint');
        if (access) {
            var hint = res.credentialHint || res.loginMessage || '';
            if (hint) {
                access.hidden = false;
                access.textContent = '成功访问方式：' + (res.authUsed ? '[' + res.authUsed + '] ' : '')
                    + (res.connectorName ? res.connectorName + ' · ' : '') + hint;
                access.title = hint;
            }
        }
        state.items = res.items || [];
        state.groups = res.groups || [];
        renderGroups();
        renderTable();
        renderSummary();
        if (state.selected) {
            var found = state.items.filter(function (it) {
                return it.url === state.selected.url && it.method === state.selected.method;
            })[0];
            if (found) {
                state.selected = found;
                renderDetail();
            }
        }
    }

    function resetResults() {
        state.items = [];
        state.groups = [];
        state.selected = null;
        state.filter = { kind:'all', category: '', group: '', q: '' };
        $('anSearch').value = '';
        document.querySelectorAll('#anKindFilter button').forEach(function (b) {
            b.classList.toggle('active', b.getAttribute('data-kind') === 'all');
        });
        renderGroups();
        renderTable();
        renderDetail();
        $('anGroupsTotal').textContent = '';
        $('anResultCount').textContent = '';
    }

    // ==================== 渲染 ====================

    function renderStatus() {
        var st = state.status;
        if (!st) return;
        var label = STATE_LABEL[st.state] || st.state;
        var cls = st.state === 'RUNNING' || st.state === 'PENDING' ? 'running'
            : st.state === 'COMPLETED' ? 'done'
                : st.state === 'ERROR' ? 'err' : '';
        setStateLabel(label, cls);
        $('anCounters').textContent = '页面 ' + fmtNum(st.fetched) + ' · 地址 ' + fmtNum(st.discovered) +
            ' · 接口 ' + fmtNum(st.apiCount) + ' · 参数 ' + fmtNum(st.paramCount);
        $('anElapsed').textContent = fmtElapsed(st.elapsedMs);
        var max = +$('anMaxPages').value || 80;
        var pct = Math.min(100, Math.round((st.fetched || 0) * 100 / Math.max(1, max)));
        if (st.state === 'COMPLETED' || st.state === 'STOPPED') pct = 100;
        $('anBarFill').style.width = pct + '%';
        if (st.currentUrl) {
            $('anCurrent').textContent = st.currentUrl;
            $('anCurrent').title = '点击展开/收起实时日志';
        }
        if (st.loginMessage) {
            $('anCurrent').title = st.loginMessage;
        }
        var logs = st.logs || [];
        if (logs.length) {
            $('anLog').textContent = logs.slice(-40).join('\n');
            $('anLog').scrollTop = $('anLog').scrollHeight;
        }
        if (st.state === 'RUNNING') {
            $('anStartBtn').disabled = true;
            $('anStopBtn').disabled = false;
        }
    }

    function renderSummary() {
        var s = (state.result && state.result.summary) || null;
        if (!s) return;
        $('anGroupsTotal').textContent = s.urls + ' 条地址 / ' + s.params + ' 个参数';
        $('anResultCount').textContent = '共 ' + state.items.length + ' 条';
    }

    function renderGroups() {
        var box = $('anGroups');
        if (!state.groups.length) {
            box.innerHTML = '<div class="an-groups-empty">分析完成后按分类聚合展示</div>';
            return;
        }
        var byCat = {};
        var order = [];
        state.groups.forEach(function (g) {
            if (!byCat[g.category]) {
                byCat[g.category] = { total:0, groups: [], kind: g.kind };
                order.push(g.category);
            }
            byCat[g.category].total += g.total || 0;
            byCat[g.category].groups.push(g);
        });
        var html = '';
        order.forEach(function (cat) {
            var info = byCat[cat];
            var collapsed = !!state.collapsedCats[cat];
            html += '<div class="an-group-cat' + (collapsed ? ' collapsed' : '') + '" data-cat="' + esc(cat) + '">';
            html += '<div class="an-group-cat-head" data-cat="' + esc(cat) + '">' +
                '<span class="dot" style="background:' + catColor(cat) + '"></span>' +
                '<span>' + esc(cat) + '</span>' +
                '<span class="count">' + info.total + '</span></div>';
            info.groups.forEach(function (g) {
                var active = state.filter.category === g.category && state.filter.group === g.group;
                html += '<div class="an-group-item' + (active ? ' active' : '') + '" data-cat="' + esc(g.category) +
                    '" data-group="' + esc(g.group) + '">' +
                    '<span>' + esc(shortGroup(g.group)) + '</span>' +
                    '<span class="count">' + g.total + '</span></div>';
            });
            html += '</div>';
        });
        box.innerHTML = html;
    }

    function shortGroup(group) {
        if (!group) return '未分组';
        var idx = group.indexOf(' · ');
        return idx > 0 ? group.slice(idx + 3) : group;
    }

    function catColor(cat) {
        return {
            '页面': '#2f7d6d', '接口': '#535353', '表单': '#d97706', '实时通信': '#B9CEEA',
            '脚本': '#707070', '样式': '#14b8a6', '静态资源': '#838383',
            '文件下载': '#333333', '外部链接': '#a16207'
        }[cat] || '#838383';
    }

    function filteredItems() {
        var q = state.filter.q.trim().toLowerCase();
        return state.items.filter(function (it) {
            if (state.filter.kind !== 'all' && it.kind !== state.filter.kind) return false;
            if (state.filter.category && it.category !== state.filter.category) return false;
            if (state.filter.group && it.group !== state.filter.group) return false;
            if (!q) return true;
            if ((it.url || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.group || '').toLowerCase().indexOf(q) >= 0) return true;
            if ((it.title || '').toLowerCase().indexOf(q) >= 0) return true;
            return (it.params || []).some(function (p) {
                return (p.name || '').toLowerCase().indexOf(q) >= 0;
            });
        });
    }

    function renderTable() {
        var tbody = $('anRows');
        var empty = $('anEmpty');
        var list = filteredItems();
        if (!state.items.length) {
            tbody.innerHTML = '';
            empty.hidden = false;
            empty.textContent = (state.status && state.status.state === 'RUNNING')
                ? '正在抓取，发现的地址会实时出现在这里…'
                : '填写左侧起始地址，点击「开始分析」';
            $('anResultCount').textContent = '';
            return;
        }
        if (!list.length) {
            tbody.innerHTML = '';
            empty.hidden = false;
            empty.textContent = '当前筛选条件下没有匹配的地址';
            $('anResultCount').textContent = '筛选 0 / ' + state.items.length;
            return;
        }
        empty.hidden = true;
        $('anResultCount').textContent = '筛选 ' + list.length + ' / ' + state.items.length;
        var limit = 600;
        var rows = list.slice(0, limit).map(function (it) {
            var params = it.params || [];
            var chips = params.slice(0, 4).map(function (p) {
                var cls = p.location === 'body' ? ' body' : (p.location === 'path' ? ' path' : '');
                return '<span class="an-param' + cls + '" title="' + esc(p.location + ' · ' + (p.sample || '')) +
                    '">' + esc(p.name) + '</span>';
            }).join('');
            if (params.length > 4) chips += '<span class="an-param">+' + (params.length - 4) + '</span>';
            var statusCls = it.status >= 400 ? ' bad' : (it.status >= 200 && it.status < 400 ? ' ok' : '');
            var active = state.selected && state.selected.url === it.url && state.selected.method === it.method;
            return '<tr data-url="' + esc(it.url) + '" data-method="' + esc(it.method) + '"' +
                (active ? ' class="active"' : '') + '>' +
                '<td><span class="an-method ' + esc(it.method) + '">' + esc(it.method) + '</span></td>' +
                '<td><div class="an-url">' +
                '<span class="an-kind-tag ' + esc(it.kind) + '">' + esc(KIND_LABEL[it.kind] || it.kind) + '</span>' +
                '<span class="path">' + esc(pathOf(it.url)) + '</span>' +
                '<span class="host">' + esc(hostOf(it.url)) + '</span>' +
                (it.title ? '<div class="host" style="margin:2px 0 0">' + esc(it.title) + '</div>' : '') +
                '</div></td>' +
                '<td><div class="an-params">' + (chips || '<span class="an-src">—</span>') + '</div></td>' +
                '<td><span class="an-src">' + esc(SOURCE_LABEL[it.source] || it.source) + '</span></td>' +
                '<td><span class="an-status-code' + statusCls + '">' + (it.status || '—') + '</span></td>' +
                '</tr>';
        }).join('');
        if (list.length > limit) {
            rows += '<tr><td colspan="5" class="an-src" style="text-align:center;cursor:default">' +
                '仅显示前 ' + limit + ' 条，请用搜索或分组进一步筛选</td></tr>';
        }
        tbody.innerHTML = rows;
    }

    function renderDetail() {
        var box = $('anDetail');
        var it = state.selected;
        if (!it) {
            box.innerHTML = '<div class="an-detail-empty">点击左侧任意一行，查看接口参数详情</div>';
            return;
        }
        var params = it.params || [];
        var rows = params.map(function (p) {
            var cls = p.location === 'body' ? ' body' : (p.location === 'path' ? ' path' : '');
            return '<tr><td class="name">' + esc(p.name) + '</td>' +
                '<td><span class="an-loc' + cls + '">' + esc(p.location) + '</span></td>' +
                '<td>' + esc(p.type) + '</td>' +
                '<td>' + esc(p.sample || '') + '</td></tr>';
        }).join('');
        var meta = [
            '方法 ' + it.method,
            '类型 ' + (KIND_LABEL[it.kind] || it.kind),
            '来源 ' + (SOURCE_LABEL[it.source] || it.source),
            '深度 ' + it.depth
        ];
        if (it.status) meta.push('状态 ' + it.status);
        if (it.contentType) meta.push(it.contentType.split(';')[0]);

        box.innerHTML = '<h3>' + esc(it.group || '') + '</h3>' +
            '<div class="an-detail-url">' + esc(it.url) + '</div>' +
            '<div class="an-detail-meta">' + meta.map(function (m) {
                return '<span>' + esc(m) + '</span>';
            }).join('') + '</div>' +
            (it.referer ? '<div class="an-src" style="margin-bottom:8px;word-break:break-all">来源页：' +
                esc(it.referer) + '</div>' : '') +
            (it.note ? '<div class="an-src" style="margin-bottom:8px">' + esc(it.note) + '</div>' : '') +
            '<div style="font-size:11px;font-weight:600;margin-top:8px">参数（' + params.length + '）</div>' +
            (params.length
                ? '<table class="an-param-table"><thead><tr><th>名称</th><th>位置</th><th>类型</th><th>示例</th></tr></thead><tbody>'
                    + rows + '</tbody></table>'
                : '<div class="an-src" style="margin-top:6px">该地址没有解析到参数</div>') +
            '<div class="an-detail-actions">' +
            '<button class="an-btn" id="anCopyUrl">复制地址</button>' +
            '<button class="an-btn" id="anCopyCurl">复制 cURL</button>' +
            '</div>';
        var copyUrl = $('anCopyUrl');
        var copyCurl = $('anCopyCurl');
        if (copyUrl) copyUrl.addEventListener('click', function () { copy(it.url); });
        if (copyCurl) copyCurl.addEventListener('click', function () {
            copy('curl -X ' + it.method + " '" + it.url + "'");
        });
    }

    function setCurrent(text) {
        $('anCurrent').textContent = text;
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

    // ==================== 事件绑定 ====================

    function bind() {
        $('anStartBtn').addEventListener('click', start);
        $('anStopBtn').addEventListener('click', stop);

        $('anSearch').addEventListener('input', function () {
            state.filter.q = this.value;
            renderTable();
        });

        $('anKindFilter').addEventListener('click', function (e) {
            var btn = e.target.closest('button[data-kind]');
            if (!btn) return;
            state.filter.kind = btn.getAttribute('data-kind');
            document.querySelectorAll('#anKindFilter button').forEach(function (b) {
                b.classList.toggle('active', b === btn);
            });
            renderTable();
        });

        $('anClearFilter').addEventListener('click', function () {
            state.filter = { kind:'all', category: '', group: '', q: '' };
            $('anSearch').value = '';
            document.querySelectorAll('#anKindFilter button').forEach(function (b) {
                b.classList.toggle('active', b.getAttribute('data-kind') === 'all');
            });
            renderGroups();
            renderTable();
        });

        $('anGroups').addEventListener('click', function (e) {
            var catHead = e.target.closest('.an-group-cat-head');
            if (catHead) {
                var cat = catHead.getAttribute('data-cat');
                state.collapsedCats[cat] = !state.collapsedCats[cat];
                renderGroups();
                return;
            }
            var item = e.target.closest('.an-group-item');
            if (item) {
                var c = item.getAttribute('data-cat');
                var g = item.getAttribute('data-group');
                if (state.filter.category === c && state.filter.group === g) {
                    state.filter.category = '';
                    state.filter.group = '';
                } else {
                    state.filter.category = c;
                    state.filter.group = g;
                }
                renderGroups();
                renderTable();
            }
        });

        $('anRows').addEventListener('click', function (e) {
            var tr = e.target.closest('tr[data-url]');
            if (!tr) return;
            var url = tr.getAttribute('data-url');
            var method = tr.getAttribute('data-method');
            state.selected = state.items.filter(function (it) {
                return it.url === url && it.method === method;
            })[0] || null;
            renderTable();
            renderDetail();
        });

        $('anConfigToggle').addEventListener('click', function () {
            var card = $('anConfigToggle').closest('.an-card');
            card.classList.toggle('collapsed');
            localStorage.setItem('wa_config_collapsed', card.classList.contains('collapsed') ? '1' : '');
        });

        $('anLoginFirst').addEventListener('change', syncLoginVisibility);
        $('anConnector').addEventListener('change', function () {
            updateConnectorHint();
            saveConfig();
        });

        $('anHistory').addEventListener('change', function () {
            var id = this.value;
            if (!id) {
                state.taskId = null;
                state.result = null;
                state.items = [];
                state.groups = [];
                state.selected = null;
                resetResults();
                setStateLabel('空闲', '');
                setCurrent('等待开始…');
                $('anCounters').textContent = '页面 0 · 地址 0 · 接口 0 · 参数 0';
                $('anElapsed').textContent = '';
                $('anBarFill').style.width = '0';
                return;
            }
            stopPolling();
            state.taskId = id;
            API.get('/task?id=' + encodeURIComponent(id)).then(function (res) {
                if (!res || res.success === false) {
                    setCurrent('读取历史任务失败');
                    return;
                }
                state.result = res;
                state.items = res.items || [];
                state.groups = res.groups || [];
                state.selected = null;
                state.filter = { kind:'all', category: '', group: '', q: '' };
                renderGroups();
                renderTable();
                renderSummary();
                renderDetail();
                setStateLabel(STATE_LABEL[res.state] || res.state, res.state === 'ERROR' ? 'err' : 'done');
                var s = res.summary || {};
                $('anCounters').textContent = '页面 ' + (s.pages || 0) + ' · 地址 ' + (s.urls || 0) +
                    ' · 接口 ' + (s.apis || 0) + ' · 参数 ' + (s.params || 0);
                $('anElapsed').textContent = fmtElapsed(s.elapsedMs);
                $('anBarFill').style.width = '100%';
                setCurrent(res.startUrl + (res.loginMessage ? ' · ' + res.loginMessage:''));
                $('anStartUrl').value = res.startUrl || $('anStartUrl').value;
                $('anStartBtn').disabled = false;
                $('anStopBtn').disabled = true;
            }).catch(function () { setCurrent('读取历史任务失败'); });
        });

        $('anExportBtn').addEventListener('click', function (e) {
            e.stopPropagation();
            $('anExportMenu').hidden = !$('anExportMenu').hidden;
        });
        $('anExportMenu').addEventListener('click', function (e) {
            var btn = e.target.closest('button[data-format]');
            if (!btn) return;
            $('anExportMenu').hidden = true;
            if (!state.taskId) {
                setCurrent('还没有可导出的任务，请先分析或选择历史任务');
                return;
            }
            window.location.href = API.exportUrl(state.taskId, btn.getAttribute('data-format'));
        });
        document.addEventListener('click', function () {
            $('anExportMenu').hidden = true;
        });

        $('anCurrent').addEventListener('click', function () {
            $('anLog').classList.toggle('show');
        });

        window.addEventListener('message', function (e) {
            var data = e.data || {};
            if (data.type === 'wa-connector-changed') {
                var id = data.connectorId || '';
                if (id) $('anConnector').value = id;
                if (!state.connectors.length) loadConnectors();
                else updateConnectorHint();
            }
        });

        ['anStartUrl', 'anName', 'anMaxDepth', 'anMaxPages', 'anConcurrency', 'anDelayMs',
            'anMaxApis', 'anTimeout', 'anSameDomain', 'anBrowser', 'anCapture', 'anParseJs',
            'anFetchScripts', 'anKeepAssets', 'anInclude', 'anExclude', 'anHeaders',
            'anLoginUrl', 'anUsername', 'anLoginType'].forEach(function (id) {
            var el = $(id);
            if (el) el.addEventListener('change', saveConfig);
        });
    }

    // ==================== 初始化 ====================

    function init() {
        bind();
        try {
            var cfg = JSON.parse(localStorage.getItem('wa_analyze_config') || 'null');
            if (cfg) writeConfig(cfg);
        } catch (e) { /* ignore */ }
        if (localStorage.getItem('wa_config_collapsed') === '1') {
            $('anConfigToggle').closest('.an-card').classList.add('collapsed');
        }
        try {
            var cid = localStorage.getItem('wa_connector');
            if (cid) $('anConnector').value = cid;
        } catch (e) { /* ignore */ }
        syncLoginVisibility();
        loadConnectors();
        loadHistory();
        API.get('/config').then(function (data) {
            var c = data && data.config;
            if (!c) return;
            if (!c.browserAvailable) {
                var browser = $('anBrowser');
                browser.disabled = true;
                browser.title = '当前服务未启用 Playwright，浏览器渲染不可用';
                browser.closest('.an-check').title = '当前服务未启用 Playwright';
            }
        }).catch(function () { /* ignore */ });
        renderDetail();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
