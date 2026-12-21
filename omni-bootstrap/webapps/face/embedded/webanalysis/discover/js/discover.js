(function () {
    'use strict';

    // 与 analyze/js/api.js 保持一致：优先用全局 apiUrl（含 context.path），
    // 兜底写死 /omni —— 不能从 location.pathname 截取，否则会把 /demo 带进 API 前缀。
    var BASE = typeof window.apiUrl === 'function'
        ? window.apiUrl('/discover/api')
        : '/omni/discover/api';

    var TRANSFER_BASE = typeof window.apiUrl === 'function'
        ? window.apiUrl('/transfer/api')
        : '/omni/transfer/api';

    var state = {
        mode:'preset',
        sessionId: '',
        timer: null,
        ports: [],
        types: [],
        savingIdx: -1,
        // 预置目录
        presets: {},        // id -> preset
        groups:[],         // [{id,name,icon,desc,items:[]}]
        counts:{},
        selected:{},       // id -> true
        collapsed:{},      // catId -> true 表示折叠
        keyword:'',
        // 端口表过滤 / 排序
        portFilter: '',
        portType: '',
        portSort: 'port',
        // 本机
        local: null
    };

    var TYPE_LABEL = {
        WEB: 'Web', SSH: 'SSH', DATABASE: '数据库', MAIL: '邮箱',
        FTP: 'FTP', SMB: 'SMB', RDP: 'RDP', MQ: '消息队列', CUSTOM: '自定义'
    };

    function $(id) { return document.getElementById(id); }

    function get(path) {
        return fetch(BASE + path, { credentials:'same-origin' }).then(function (r) { return r.json(); });
    }

    function post(path, body) {
        return fetch(BASE + path, {
            method:'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials:'same-origin',
            body: JSON.stringify(body || {})
        }).then(function (r) { return r.json(); });
    }

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }

    function stepLabel(s) {
        var m = {
            CREATED: '已创建', RESOLVED: '目标已解析', ALIVE_PROBE: '存活探测中',
            PORT_SCANNING: '端口扫描中', PROBING: '服务识别中', READY: '就绪',
            FAILED: '失败', CANCELLED: '已取消'
        };
        return m[s] || s || '';
    }

    function typeLabel(t) { return TYPE_LABEL[t] || t || '未知'; }

    function selectedIds() {
        var out = [];
        state.groups.forEach(function (g) {
            (g.items || []).forEach(function (p) {
                if (state.selected[p.id]) out.push(p.id);
            });
        });
        return out;
    }

    function selectedItems() {
        var out = [];
        state.groups.forEach(function (g) {
            (g.items || []).forEach(function (p) {
                if (state.selected[p.id]) out.push(p);
            });
        });
        return out;
    }

    // ==================== 预置目录树 ====================

    function loadPresetTree() {
        get('/presets/tree').then(function (r) {
            if (!r || !r.success) throw new Error(r && r.error || '加载失败');
            state.groups = r.groups || [];
            state.counts = r.counts || {};
            state.presets = {};
            state.groups.forEach(function (g) {
                (g.items || []).forEach(function (p) { state.presets[p.id] = p; });
            });
            // 默认展开数据库与 Web 两类，其余折叠，避免一屏全是条目
            state.groups.forEach(function (g) {
                state.collapsed[g.id] = !(g.id === 'database' || g.id === 'web');
            });
            fillSelect();
            renderTree();
            syncSelection();
        }).catch(function (e) {
            $('dvPresetTree').innerHTML = '<div class="dv-empty">加载预置目录失败：' + esc(e.message) + '</div>';
        });
    }

    function fillSelect() {
        var html = '<option value="">— 下拉快速选择（按服务类型分组）—</option>';
        state.groups.forEach(function (g) {
            html += '<optgroup label="' + esc(g.name) + '（' + (g.items || []).length + '）">';
            (g.items || []).forEach(function (p) {
                html += '<option value="' + esc(p.id) + '">' + esc(p.name)
                    + ' · ' + esc(p.host) + ':' + p.port + '</option>';
            });
            html += '</optgroup>';
        });
        $('dvPresetSelect').innerHTML = html;
    }

    function renderTree() {
        if (!state.groups.length) {
            $('dvPresetTree').innerHTML = '<div class="dv-empty">没有预置目标</div>';
            return;
        }
        var html = '';
        state.groups.forEach(function (g) {
            var open = !state.collapsed[g.id];
            html += '<div class="dv-tree-group' + (open ? ' open' : '') + '" data-cat="' + esc(g.id) + '">'
                + '<div class="dv-tree-head" data-cat="' + esc(g.id) + '">'
                + '<input type="checkbox" class="dv-cat-check" data-cat="' + esc(g.id) + '" title="全选本组">'
                + '<span class="dv-tree-caret">▶</span>'
                + '<span class="dv-tree-icon">' + (g.icon || '') + '</span>'
                + '<span class="dv-tree-name">' + esc(g.name) + '</span>'
                + '<span class="dv-tree-desc">' + esc(g.desc || '') + '</span>'
                + '<span class="dv-tree-count">' + (g.items || []).length + '</span>'
                + '</div><div class="dv-tree-body">';

            (g.items || []).forEach(function (p) {
                var search = [p.name, p.host, p.port, p.product, p.note, p.category].join(' ').toLowerCase();
                html += '<label class="dv-tree-item" data-id="' + esc(p.id) + '" data-search="' + esc(search) + '">'
                    + '<input type="checkbox" class="dv-item-check" data-id="' + esc(p.id) + '">'
                    + '<span class="dv-ti-name">' + esc(p.name) + '</span>'
                    + '<span class="dv-ti-host">' + esc(p.host) + ':' + p.port + '</span>'
                    + (p.local ? '<span class="dv-badge">本机</span>' : '')
                    + (p.publicTarget ? '<span class="dv-badge pub">公网</span>' : '')
                    + '<span class="dv-ti-note" title="' + esc(p.note || '') + '">' + esc(p.note || '') + '</span>'
                    + '</label>';
            });
            html += '</div></div>';
        });
        $('dvPresetTree').innerHTML = html;
        updateToggleText();
        applyKeyword();
    }

    function updateToggleText() {
        var allOpen = state.groups.length > 0 && state.groups.every(function (g) {
            return !state.collapsed[g.id];
        });
        $('dvPresetToggle').textContent = allOpen ? '全部折叠' : '展开全部';
    }

    function syncSelection() {
        var all = 0, sel = 0;
        state.groups.forEach(function (g) {
            var items = g.items || [];
            var n = 0;
            items.forEach(function (p) {
                var el = $('dvPresetTree').querySelector('.dv-item-check[data-id="' + p.id + '"]');
                if (!el) return;
                el.checked = !!state.selected[p.id];
                if (el.checked) n++;
            });
            all += items.length;
            sel += n;
            var cat = $('dvPresetTree').querySelector('.dv-cat-check[data-cat="' + g.id + '"]');
            if (cat) {
                cat.checked = items.length > 0 && n === items.length;
                cat.indeterminate = n > 0 && n < items.length;
            }
        });

        $('dvSelCount').textContent = '已选 ' + sel + ' / ' + all + ' 项';
        var names = selectedItems().map(function (p) { return p.name; });
        $('dvSelPreview').textContent = names.length
            ? (names.slice(0, 6).join('、') + (names.length > 6 ? ' 等 ' + names.length + ' 项' : ''))
            : '勾选目录树或在下方下拉中选择';
    }

    function applyKeyword() {
        var k = (state.keyword || '').trim().toLowerCase();
        Array.prototype.forEach.call($('dvPresetTree').querySelectorAll('.dv-tree-group'), function (gEl) {
            var visible = 0;
            Array.prototype.forEach.call(gEl.querySelectorAll('.dv-tree-item'), function (it) {
                var hit = !k || (it.getAttribute('data-search') || '').indexOf(k) >= 0;
                it.classList.toggle('hidden', !hit);
                if (hit) visible++;
            });
            gEl.style.display = (k && visible === 0) ? 'none' : '';
            if (k && visible > 0) gEl.classList.add('open');
        });
    }

    function selectPreset(id, scroll) {
        var p = state.presets[id];
        if (!p) return;
        state.selected[id] = true;
        state.collapsed[p.categoryId] = false;
        var gEl = $('dvPresetTree').querySelector('.dv-tree-group[data-cat="' + p.categoryId + '"]');
        if (gEl) {
            gEl.classList.add('open');
            if (scroll) {
                var it = gEl.querySelector('.dv-tree-item[data-id="' + id + '"]');
                if (it) it.scrollIntoView({ block:'nearest' });
            }
        }
        syncSelection();
    }

    // ==================== 本机扫描 ====================

    function loadLocal(force) {
        $('dvLocalInfo').textContent = '正在读取本机信息…';
        get('/local').then(function (r) {
            if (!r || !r.success) throw new Error(r && r.error || '读取失败');
            state.local = r;
            renderLocal();
        }).catch(function (e) {
            $('dvLocalInfo').textContent = '读取本机信息失败：' + e.message + '（仍可手动填写 IP）';
            if (!$('dvLocalAddr').options.length) {
                $('dvLocalAddr').innerHTML = '<option value="127.0.0.1">本机回环 127.0.0.1</option>';
            }
        });
        if (force === true) { /* 刷新按钮语义，仅重新请求 */ }
    }

    function renderLocal() {
        var r = state.local || {};
        var addrs = r.addresses || [{ ip:'127.0.0.1', label: '本机回环 127.0.0.1' }];
        var html = '';
        addrs.forEach(function (a) {
            html += '<option value="' + esc(a.ip) + '">' + esc(a.label || a.ip) + '</option>';
        });
        $('dvLocalAddr').innerHTML = html;

        var list = r.listening || [];
        var src = r.source === 'os' ? '系统监听表' : '主动探测';
        var lines = [];
        lines.push('主机名 <code>' + esc(r.hostname || '未知') + '</code> · 监听端口 <b>' + list.length + '</b> 个（来源：' + src + '）');
        if (list.length) {
            var parts = list.slice(0, 24).map(function (p) {
                return '<code>' + p.port + '</code>' + (p.process ? ' ' + esc(p.process) : '');
            });
            lines.push(parts.join('、') + (list.length > 24 ? ' …' : ''));
        } else {
            lines.push('未读取到监听端口，将按端口策略主动探测。');
        }
        $('dvLocalInfo').innerHTML = lines.join('<br>');
    }

    // ==================== 模式与扫描 ====================

    function setMode(mode) {
        state.mode = mode;
        Array.prototype.forEach.call(document.querySelectorAll('.dv-mode'), function (b) {
            b.classList.toggle('active', b.getAttribute('data-mode') === mode);
        });
        $('dvPresetPanel').hidden = mode !== 'preset';
        $('dvLocalPanel').hidden = mode !== 'local';
        $('dvIpPanel').hidden = mode !== 'ip';
        $('dvRangePanel').hidden = mode !== 'range';

        var preset = mode === 'preset';
        $('dvPortPolicy').disabled = preset;
        $('dvPortRow').classList.toggle('muted', preset);
        $('dvPortHint').textContent = preset
            ? '预置目标自带端口，无需选择策略'
            : (mode === 'local' ? '勾选「读取监听端口」时忽略此策略' : '');
        if (preset) $('dvCustomPorts').hidden = true;

        if (mode === 'local' && !state.local) loadLocal();
    }

    function start() {
        if (!$('dvAuthorized').checked) { alert('请先勾选授权确认'); return; }

        var body = { mode:state.mode, authorized: true };
        if (state.mode !== 'preset') body.portPolicy = $('dvPortPolicy').value;
        if (state.mode === 'preset') {
            var ids = selectedIds();
            if (!ids.length) { alert('请在目录树或下拉列表中选择至少一个预置目标'); return; }
            body.presetIds = ids;
        } else if (state.mode === 'local') {
            body.target = $('dvLocalAddr').value || '127.0.0.1';
            body.useListening = $('dvLocalListen').checked;
        } else if (state.mode === 'ip') {
            body.target = $('dvIp').value.trim();
            if (!body.target) { alert('请填写 IP 或域名'); return; }
        } else {
            body.cidr = $('dvCidr').value.trim();
            body.startIp = $('dvStartIp').value.trim();
            body.endIp = $('dvEndIp').value.trim();
            if (!body.cidr && (!body.startIp || !body.endIp)) { alert('请填写 CIDR 或起止 IP'); return; }
        }
        if (body.portPolicy === 'custom' && state.mode !== 'preset') {
            body.customPorts = ($('dvCustomPorts').value || '').split(/[,\s]+/)
                .map(Number).filter(function (n) { return n >= 1 && n <= 65535; });
            if (!body.customPorts.length) { alert('请填写自定义端口'); return; }
        }

        $('dvStart').disabled = true;
        $('dvStop').hidden = false;
        $('dvProgressCard').hidden = false;
        $('dvLogs').textContent = '创建会话…';
        $('dvStats').innerHTML = '';
        $('dvPortsCard').hidden = true;
        $('dvPortBody').innerHTML = '';
        state.ports = [];

        post('/session', body).then(function (r) {
            if (!r.success) throw new Error(r.error || '创建会话失败');
            state.sessionId = r.sessionId;
            return post('/scan', { sessionId:r.sessionId });
        }).then(function () {
            poll();
        }).catch(function (e) {
            alert(e.message || '启动失败');
            $('dvStart').disabled = false;
            $('dvStop').hidden = true;
        });
    }

    function poll() {
        clearInterval(state.timer);
        state.timer = setInterval(function () {
            if (!state.sessionId) return;
            get('/status?sessionId=' + encodeURIComponent(state.sessionId)).then(function (s) {
                if (!s || !s.success) return;
                renderStatus(s);
                if (s.state === 'DONE' || s.state === 'FAILED' || s.state === 'CANCELLED') {
                    clearInterval(state.timer);
                    state.timer = null;
                    $('dvStart').disabled = false;
                    $('dvStop').hidden = true;
                    loadPorts();
                    if (s.state === 'FAILED') alert('扫描失败：' + (s.error || '未知错误'));
                } else if (s.openPorts > 0) {
                    loadPorts();
                }
            });
        }, 800);
    }

    function renderStatus(s) {
        $('dvBar').style.width = Math.max(0, Math.min(100, s.progress || 0)) + '%';
        $('dvStepLabel').textContent = stepLabel(s.step);
        $('dvStats').innerHTML = '<span>主机 ' + s.scannedHosts + '/' + s.totalHosts + '</span>'
            + '<span>端口 ' + s.scannedPorts + '/' + s.totalPorts + '</span>'
            + '<span>开放 ' + s.openPorts + '</span>'
            + '<span>' + (s.elapsedMs / 1000).toFixed(1) + 's</span>'
            + (s.localSource ? '<span>来源 ' + (s.localSource === 'os' ? '系统监听表' : '主动探测') + '</span>' : '');
        $('dvLogs').textContent = (s.logs || []).join('\n');
        $('dvLogs').scrollTop = $('dvLogs').scrollHeight;
    }

    // ==================== 端口列表 ====================

    function loadPorts() {
        if (!state.sessionId) return;
        get('/ports?sessionId=' + encodeURIComponent(state.sessionId)).then(function (r) {
            if (!r || !r.success) return;
            state.ports = r.ports || [];
            $('dvPortsCard').hidden = state.ports.length === 0;
            renderPorts();
        });
    }

    function portKey(p) { return p.host + '|' + p.port; }

    function visiblePorts() {
        var kw = (state.portFilter || '').trim().toLowerCase();
        var list = state.ports.filter(function (p) {
            if (state.portType && String(p.serviceType || '').toUpperCase() !== state.portType) return false;
            if (!kw) return true;
            return [p.host, p.port, p.serviceName, p.product, p.process, p.serviceType, p.banner]
                .some(function (v) { return String(v == null ? '' : v).toLowerCase().indexOf(kw) >= 0; });
        });
        var sort = state.portSort;
        list.sort(function (a, b) {
            if (sort === 'confidence') return (b.confidence || 0) - (a.confidence || 0);
            if (sort === 'latency') return (a.latencyMs || 0) - (b.latencyMs || 0);
            if (sort === 'host') return String(a.host).localeCompare(String(b.host)) || a.port - b.port;
            return a.port - b.port;
        });
        return list;
    }

    function renderPorts() {
        var list = visiblePorts();
        $('dvPortBody').innerHTML = list.map(function (p) {
            var conf = p.confidence || 0;
            var key = portKey(p);
            return '<tr>'
                + '<td class="dv-muted">' + esc(p.host) + '</td>'
                + '<td><b>' + p.port + '</b></td>'
                + '<td>' + esc(p.serviceName)
                + (p.product ? ' <span class="dv-muted">' + esc(p.product) + '</span>' : '') + '</td>'
                + '<td class="dv-muted">' + esc(p.process || '-') + '</td>'
                + '<td><span class="dv-tag">' + esc(typeLabel(p.serviceType)) + '</span></td>'
                + '<td><span class="dv-conf ' + (conf >= 80 ? 'high' : 'low') + '">' + conf + '%</span></td>'
                + '<td>' + (p.latencyMs || 0) + 'ms</td>'
                + '<td><button type="button" class="dv-mini" data-probe="' + esc(key) + '">识别</button>'
                + '<button type="button" class="dv-mini" data-test="' + esc(key) + '">测试</button>'
                + '<button type="button" class="dv-mini primary" data-save="' + esc(key) + '">保存连接器</button></td>'
                + '</tr>';
        }).join('');
        $('dvPortCount').textContent = '显示 ' + list.length + ' / ' + state.ports.length + ' 个端口';
    }

    function probePorts(ports) {
        if (!state.sessionId) return;
        post('/probe', { sessionId:state.sessionId, ports: ports || [] }).then(function (r) {
            if (!r.success) { alert(r.error || '识别失败'); return; }
            loadPorts();
        });
    }

    // ==================== 保存连接器 ====================

    function field(label, name, value, type) {
        return '<label class="dv-field"><span>' + label + '</span><input data-field="' + name
            + '" type="' + (type || 'text') + '" value="' + esc(value || '') + '"></label>';
    }

    function selectField(label, name, options, selected) {
        var opts = (options || []).map(function (o) {
            return '<option value="' + esc(o[0]) + '"' + (o[0] === selected ? ' selected' : '') + '>'
                + esc(o[1]) + '</option>';
        }).join('');
        return '<label class="dv-field"><span>' + label + '</span><select data-field="' + name + '">'
            + opts + '</select></label>';
    }

    function typeField(selected) {
        var opts = state.types.map(function (t) {
            return '<option value="' + esc(t.type) + '"' + (t.type === selected ? ' selected' : '') + '>'
                + esc(t.name) + ' · ' + esc(t.desc || '') + '</option>';
        }).join('');
        if (!opts) opts = '<option value="' + esc(selected) + '">' + esc(selected) + '</option>';
        return '<label class="dv-field"><span>连接器类型</span><select data-field="type">'
            + opts + '</select></label>';
    }

    function guessDb(port) {
        if (port === 3306) return 'mysql';
        if (port === 1521) return 'oracle';
        if (port === 1433) return 'sqlserver';
        if (port === 5432) return 'postgresql';
        if (port === 27017) return 'mongodb';
        return 'mysql';
    }

    /** 登录地址只在探测到登录入口时才有值；留空表示匿名可访问，测试走首页判活 */
    function defaultLoginUrl(p) {
        return p.loginUrl || '';
    }

    function defaultHomeUrl(p) {
        if (p.homeUrl) return p.homeUrl;
        var proto = (p.port === 443 || p.port === 8443) ? 'https' : 'http';
        return proto + '://' + p.host + ':' + p.port;
    }

    /** 按连接器类型渲染表单；切换类型时用 keep 保留已填内容 */
    function renderSaveForm(p, type, keep) {
        keep = keep || {};
        var name = keep.name || ((p.serviceName || '服务') + ' ' + p.host + ':' + p.port);
        var html = typeField(type) + field('名称', 'name', name);
        if (type === 'WEB') {
            html += field('首页地址', 'homeUrl', keep.homeUrl || defaultHomeUrl(p))
                + field('登录地址', 'loginUrl', keep.loginUrl || defaultLoginUrl(p))
                + field('用户名', 'username', keep.username || '')
                + field('密码', 'password', keep.password || '', 'password');
        } else if (type === 'DATABASE') {
            html += selectField('数据库类型', 'dbType', [
                ['mysql', 'MySQL'], ['oracle', 'Oracle'], ['postgresql', 'PostgreSQL'],
                ['sqlserver', 'SQL Server'], ['mongodb', 'MongoDB']
            ], keep.dbType || guessDb(p.port))
                + field('数据库名', 'database', keep.database || '')
                + field('用户名', 'username', keep.username || '')
                + field('密码', 'password', keep.password || '', 'password');
        } else if (type === 'SSH') {
            html += field('用户名', 'username', keep.username || '')
                + field('密码', 'password', keep.password || '', 'password');
        } else {
            html += field('用户名', 'username', keep.username || '')
                + field('密码', 'password', keep.password || '', 'password')
                + field('备注', 'note', keep.note || '');
        }
        html += '<div class="dv-hint" id="dvModalHint">识别结果：' + esc(p.serviceName) + ' · 置信度 '
            + (p.confidence || 0) + '%<br>密码使用 SM4 加密保存，接口不会回显明文。</div>';
        $('dvModalBody').innerHTML = html;
    }

    function openSave(idx, hint) {
        var p = state.ports[idx];
        if (!p) return;
        state.savingIdx = idx;
        $('dvModalTitle').textContent = '保存连接器 · ' + p.host + ':' + p.port;
        renderSaveForm(p, (p.serviceType || 'CUSTOM').toUpperCase(), null);
        if (hint) {
            var warn = document.createElement('div');
            warn.className = 'dv-hint warn';
            warn.textContent = hint;
            $('dvModalBody').appendChild(warn);
        }
        $('dvModal').hidden = false;
    }

    function formBody() {
        var p = state.ports[state.savingIdx];
        if (!p) return null;
        var body = { sessionId:state.sessionId, host: p.host, port: p.port };
        Array.prototype.forEach.call($('dvModalBody').querySelectorAll('[data-field]'), function (el) {
            body[el.getAttribute('data-field')] = el.value;
        });
        if (!body.type) body.type = p.serviceType || 'CUSTOM';
        return body;
    }

    /** 端口表点「测试」：直接测试；需要凭据则弹窗让用户填写后重试 */
    function testFromTable(key) {
        var idx = state.ports.findIndex(function (p) { return portKey(p) === key; });
        if (idx < 0) return;
        var p = state.ports[idx];
        state.savingIdx = idx;
        var type = (p.serviceType || 'CUSTOM').toUpperCase();
        var body = {
            sessionId:state.sessionId, host: p.host, port: p.port, type: type,
            homeUrl: defaultHomeUrl(p),
            loginUrl: type === 'WEB' ? defaultLoginUrl(p) : '',
            username: '', password: ''
        };
        runTest(body, function (r) {
            if (r.needCredentials) {
                openSave(idx, r.error || '该连接器需要凭据，请填写后点「测试连接」');
            } else {
                alert((r.success ? '测试成功：' : '测试失败：') + (r.message || r.error || '未知结果'));
            }
        });
    }

    function runTest(body, done) {
        var hint = $('dvModalHint');
        if (hint) hint.textContent = '正在测试 ' + body.host + ':' + body.port + ' …';
        post('/test-connector', body).then(function (r) {
            done(r);
        }).catch(function (e) {
            done({ success:false, error: '测试请求失败：' + e.message });
        });
    }

    /** 智能探测：扫描到的 WEB 服务无需手工找登录接口 */
    function probeWeb() {
        var p = state.ports[state.savingIdx];
        if (!p) return;
        var body = formBody();
        if (!body) return;
        var url = body.homeUrl || defaultHomeUrl(p);
        var hint = $('dvModalHint');
        if (hint) { hint.textContent = '智能探测中：' + url; hint.className = 'dv-hint'; }
        fetch(TRANSFER_BASE + '/connectors/probe', {
            method:'POST', headers:{'Content-Type':'application/json'}, credentials:'same-origin',
            body: JSON.stringify({ url:url, timeoutSeconds:12 })
        }).then(function (r) { return r.json(); }).then(function (d) {
            if (!d.success) { if (hint) { hint.textContent = d.error || '探测失败'; hint.className = 'dv-hint warn'; } return; }
            var pr = d.probe || {};
            if (pr.loginUrl) setFormField('loginUrl', pr.loginUrl);
            if (pr.homeUrl) setFormField('homeUrl', pr.homeUrl);
            var api = (pr.apiCandidates || []).filter(function (a) { return a.verified; })[0];
            if (api && !pr.loginUrl) setFormField('loginUrl', api.url);
            var text = pr.message || '探测完成';
            if (pr.suggestions && pr.suggestions.length) text += '；' + pr.suggestions.join('；');
            if (hint) { hint.textContent = text; hint.className = 'dv-hint ok'; }
        }).catch(function (e) {
            if (hint) { hint.textContent = '探测失败：' + e.message; hint.className = 'dv-hint warn'; }
        });
    }

    function setFormField(name, value) {
        var el = $('dvModalBody').querySelector('[data-field="' + name + '"]');
        if (el) el.value = value || '';
    }

    function submitTest() {
        var body = formBody();
        if (!body) return;
        runTest(body, function (r) {
            var hint = $('dvModalHint');
            var text = (r.success ? '✓ 测试成功：' : '✗ ' + (r.needCredentials ? '需要凭据：' : '测试失败：'))
                + (r.message || r.error || '未知结果');
            if (r.elapsedMs) text += '（' + r.elapsedMs + 'ms）';
            if (hint) {
                hint.textContent = text;
                hint.className = 'dv-hint ' + (r.success ? 'ok' : 'warn');
            } else {
                alert(text);
            }
        });
    }

    function submitSave() {
        var p = state.ports[state.savingIdx];
        if (!p) { $('dvModal').hidden = true; return; }
        var body = { sessionId:state.sessionId, host: p.host, port: p.port };
        Array.prototype.forEach.call($('dvModalBody').querySelectorAll('[data-field]'), function (el) {
            body[el.getAttribute('data-field')] = el.value;
        });
        if (!body.type) body.type = p.serviceType || 'CUSTOM';

        post('/save-connector', body).then(function (r) {
            if (!r.success) { alert(r.error || '保存失败'); return; }
            $('dvModal').hidden = true;

            var name = body.name || '';
            if (String(body.type).toUpperCase() === 'WEB' && r.connector && r.connector.id) {
                var startUrl = (r.connector.homeUrl && r.connector.homeUrl.trim())
                    ? r.connector.homeUrl:defaultHomeUrl(p);
                var go = confirm('已保存 Web 连接器：' + name + '\n\n是否立即从该站点开始爬取？');
                if (go) {
                    post('/crawl', {
                        connectorId:r.connector.id,
                        startUrl: startUrl,
                        loginFirst: !!(body.username),
                        maxDepth: 3,
                        maxPages: 80
                    }).then(function (cr) {
                        if (cr.success) {
                            alert('爬取任务已启动：' + cr.taskId + '\n可在「网站分析」的历史任务中查看结果');
                        } else {
                            alert('爬取启动失败：' + (cr.error || '未知错误'));
                        }
                    });
                }
            } else {
                alert('已保存连接器：' + name);
            }
        });
    }

    // ==================== 事件绑定 ====================

    function bind() {
        Array.prototype.forEach.call(document.querySelectorAll('.dv-mode'), function (b) {
            b.addEventListener('click', function () { setMode(b.getAttribute('data-mode')); });
        });

        // 目录树：折叠 / 勾选 / 全选
        $('dvPresetTree').addEventListener('click', function (e) {
            var catCheck = e.target.closest('.dv-cat-check');
            if (catCheck) {
                var cat = catCheck.getAttribute('data-cat');
                var group = state.groups.filter(function (g) { return g.id === cat; })[0];
                if (group) {
                    (group.items || []).forEach(function (p) {
                        if (catCheck.checked) state.selected[p.id] = true;
                        else delete state.selected[p.id];
                    });
                }
                syncSelection();
                return;
            }
            var head = e.target.closest('.dv-tree-head');
            if (head && !e.target.closest('input')) {
                var id = head.getAttribute('data-cat');
                state.collapsed[id] = !state.collapsed[id];
                head.parentNode.classList.toggle('open', !state.collapsed[id]);
                return;
            }
            var item = e.target.closest('.dv-tree-item');
            if (item) {
                var pid = item.getAttribute('data-id');
                var box = item.querySelector('.dv-item-check');
                // label 默认会切换 checkbox，这里以点击后的状态为准
                setTimeout(function () {
                    if (box.checked) state.selected[pid] = true;
                    else delete state.selected[pid];
                    syncSelection();
                }, 0);
            }
        });

        $('dvPresetSelect').addEventListener('change', function () {
            var id = this.value;
            if (!id) return;
            selectPreset(id, true);
            this.value = '';
        });

        $('dvPresetSearch').addEventListener('input', function () {
            state.keyword = this.value;
            applyKeyword();
        });

        $('dvPresetToggle').addEventListener('click', function () {
            var allOpen = state.groups.length > 0 && state.groups.every(function (g) {
                return !state.collapsed[g.id];
            });
            var open = !allOpen;
            state.groups.forEach(function (g) { state.collapsed[g.id] = !open; });
            Array.prototype.forEach.call($('dvPresetTree').querySelectorAll('.dv-tree-group'), function (el) {
                el.classList.toggle('open', open);
            });
            updateToggleText();
        });

        $('dvSelClear').addEventListener('click', function () {
            state.selected = {};
            syncSelection();
        });

        $('dvLocalRefresh').addEventListener('click', function () { loadLocal(true); });

        $('dvPortPolicy').addEventListener('change', function () {
            $('dvCustomPorts').hidden = $('dvPortPolicy').value !== 'custom';
        });

        $('dvStart').addEventListener('click', start);

        $('dvStop').addEventListener('click', function () {
            if (!state.sessionId) return;
            post('/cancel', { sessionId:state.sessionId }).then(function () {
                $('dvStop').hidden = true;
            });
        });

        $('dvProbeAll').addEventListener('click', function () { probePorts([]); });

        $('dvPortBody').addEventListener('click', function (e) {
            var probe = e.target.getAttribute('data-probe');
            var test = e.target.getAttribute('data-test');
            var save = e.target.getAttribute('data-save');
            if (probe) {
                var p = state.ports.filter(function (x) { return portKey(x) === probe; })[0];
                if (p) probePorts([p.port]);
            }
            if (test) testFromTable(test);
            if (save) {
                var idx = state.ports.findIndex(function (x) { return portKey(x) === save; });
                if (idx >= 0) openSave(idx);
            }
        });

        $('dvPortFilter').addEventListener('input', function () {
            state.portFilter = this.value;
            renderPorts();
        });
        $('dvPortSort').addEventListener('change', function () {
            state.portSort = this.value;
            renderPorts();
        });
        $('dvPortType').addEventListener('change', function () {
            state.portType = this.value;
            renderPorts();
        });

        $('dvModalCancel').addEventListener('click', function () { $('dvModal').hidden = true; });
        $('dvModalProbe').addEventListener('click', probeWeb);
        $('dvModalTest').addEventListener('click', submitTest);
        $('dvModalSave').addEventListener('click', submitSave);
        // 手动切换连接器类型时重渲染字段，WEB 才会出现首页地址
        $('dvModalBody').addEventListener('change', function (e) {
            if (e.target.getAttribute('data-field') !== 'type') return;
            var p = state.ports[state.savingIdx];
            if (!p) return;
            var keep = formBody();
            renderSaveForm(p, keep.type, keep);
        });
        $('dvModal').addEventListener('click', function (e) {
            if (e.target === $('dvModal')) $('dvModal').hidden = true;
        });
    }

    function init() {
        bind();
        loadPresetTree();
        loadTypes();
        setMode('preset');
    }

    function loadTypes() {
        get('/types').then(function (r) {
            if (r && r.success) state.types = r.types || [];
            $('dvPortType').innerHTML = '<option value="">全部类型</option>' + state.types.map(function (t) {
                return '<option value="' + esc(t.type) + '">' + esc(t.name) + '</option>';
            }).join('');
        }).catch(function () {});
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
