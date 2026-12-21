(function () {
    'use strict';

    var API = window.apiUrl ? window.apiUrl('/transfer/api') : '/omni/transfer/api';
    var listEl = document.getElementById('wcList');
    var countEl = document.getElementById('wcCount');
    var statusEl = document.getElementById('wcStatus');
    var formTitle = document.getElementById('wcFormTitle');
    var deleteBtn = document.getElementById('wcDeleteBtn');

    var current = null;
    var connectors = [];

    function el(id) { return document.getElementById(id); }

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"]/g, function (m) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[m];
        });
    }

    function setStatus(text, kind) {
        statusEl.textContent = text || '';
        statusEl.className = 'wc-status' + (kind ? ' ' + kind:'');
    }

    function baseUrlOf(c) {
        var host = (c.ip || '').trim();
        if (!host) return c.address || '';
        if (!/^https?:\/\//.test(host)) host = 'http://' + host;
        if (c.port && !/:\d+/.test(host.replace(/^https?:\/\//, ''))) host += ':' + c.port;
        if (c.address) host += (c.address.charAt(0) === '/' ? '' : '/') + c.address;
        return host;
    }

    function render() {
        countEl.textContent = connectors.length;
        if (!connectors.length) {
            listEl.innerHTML = '<div class="wc-empty">暂无连接器，点击右上角「新增连接器」创建</div>';
            return;
        }
        listEl.innerHTML = connectors.map(function (c) {
            var ok = c.lastTestMessage && /成功|已获取/.test(c.lastTestMessage);
            var chips = '';
            if (c.loginUrl) chips += '<span class="wc-chip">登录地址</span>';
            if (c.key) chips += '<span class="wc-chip ok">已有 token</span>';
            chips += '<span class="wc-chip ' + (ok ? 'ok' : '') + '">' +
                esc(c.lastTestMessage || '未测试') + '</span>';
            return '<div class="wc-item' + (current && current.id === c.id ? ' active' : '') +
                '" data-id="' + esc(c.id) + '">' +
                '<div class="wc-item-top"><span class="wc-item-name">' + esc(c.name || c.id) + '</span></div>' +
                '<div class="wc-item-url">' + esc(baseUrlOf(c)) + '</div>' +
                '<div class="wc-item-meta">' + chips + '</div>' +
                '</div>';
        }).join('');
    }

    function fill(c) {
        current = c || null;
        el('wcId').value = c ? c.id:'';
        el('wcName').value = c ? (c.name || '') : '';
        el('wcIp').value = c ? (c.ip || '') : '';
        el('wcPort').value = c && c.port ? c.port:'';
        el('wcAddress').value = c ? (c.address || '') : '';
        el('wcLoginUrl').value = c ? (c.loginUrl || '') : '';
        el('wcLoginType').value = c ? (c.loginType || 'auto') : 'auto';
        el('wcUsername').value = c ? (c.loginUsername || '') : '';
        el('wcPassword').value = '';
        el('wcTokenField').value = c ? (c.tokenField || 'token') : 'token';
        el('wcKeyName').value = c ? (c.keyName || 'Authorization') : 'Authorization';
        el('wcKeyPlacement').value = c ? (c.keyPlacement || 'header') : 'header';
        el('wcKeyPrefix').value = c ? (c.keyPrefix || 'Bearer ') : 'Bearer ';
        el('wcHeaders').value = c && c.headers ? c.headers.filter(function (h) { return h && h.name; })
            .map(function (h) { return h.name + ': ' + (h.value || ''); }).join('\n') : '';
        formTitle.textContent = c ? ('编辑：' + (c.name || c.id)) : '新增连接器';
        deleteBtn.disabled = !c;
        setStatus('');
        if (c && (c.authMode || c.lastVerifyMessage)) showDetection(c, null);
        else el('wcDetect').hidden = true;
        render();
    }

    function parseHeaders() {
        var out = [];
        el('wcHeaders').value.split('\n').forEach(function (line) {
            var t = line.trim();
            if (!t) return;
            var idx = t.indexOf(':');
            if (idx <= 0) return;
            out.push({ enabled:true, name: t.slice(0, idx).trim(), value: t.slice(idx + 1).trim() });
        });
        return out;
    }

    function collect() {
        var body = {
            name:el('wcName').value.trim(),
            ip: el('wcIp').value.trim(),
            port: parseInt(el('wcPort').value, 10) || 0,
            address: el('wcAddress').value.trim(),
            loginUrl: el('wcLoginUrl').value.trim(),
            loginType: el('wcLoginType').value || 'auto',
            loginUsername: el('wcUsername').value.trim(),
            tokenField: el('wcTokenField').value.trim() || 'token',
            keyName: el('wcKeyName').value.trim() || 'Authorization',
            keyPlacement: el('wcKeyPlacement').value,
            keyPrefix: el('wcKeyPrefix').value,
            headers: parseHeaders()
        };
        if (current && current.id) {
            body.id = current.id;
            body.key = current.key || '';
            body.homeUrl = current.homeUrl || '';
            body.authMode = current.authMode || '';
            body.cookieHeader = current.cookieHeader || '';
            body.probeInfo = current.probeInfo || '';
            body.lastVerifyMessage = current.lastVerifyMessage || '';
            body.lastTestAt = current.lastTestAt || 0;
            body.lastTestMessage = current.lastTestMessage || '';
        }
        var pwd = el('wcPassword').value;
        if (pwd) body.loginPassword = pwd;
        else if (current && current.loginPassword) body.loginPassword = current.loginPassword;
        return body;
    }

    function load() {
        fetch(API + '/connectors', { credentials:'same-origin' })
            .then(function (r) { return r.json(); })
            .then(function (data) {
                connectors = (data && data.connectors) || [];
                if (current && current.id) {
                    var found = connectors.filter(function (c) { return c.id === current.id; })[0];
                    current = found || null;
                }
                render();
            })
            .catch(function (e) {
                listEl.innerHTML = '<div class="wc-empty">加载失败：' + esc(e.message) + '</div>';
            });
    }

    function save(silent) {
        var body = collect();
        if (!body.name) { setStatus('请填写连接器名称', 'err'); return Promise.resolve(false); }
        return fetch(API + '/connectors/save', {
            method:'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials:'same-origin',
            body: JSON.stringify(body)
        }).then(function (r) { return r.json(); }).then(function (data) {
            if (!data.success) {
                setStatus(data.error || '保存失败', 'err');
                return false;
            }
            current = data.connector;
            if (!silent) setStatus('已保存', 'ok');
            load();
            try { window.parent.postMessage({ type:'wa-connector-changed' }, '*'); } catch (e) {}
            return true;
        }).catch(function (e) {
            setStatus('保存失败：' + e.message, 'err');
            return false;
        });
    }

    function requestTarget() {
        var url = el('wcIp').value.trim();
        if (!url) url = el('wcAddress').value.trim();
        if (!url) url = el('wcLoginUrl').value.trim();
        return url;
    }

    function test() {
        var body = collect();
        if (!body.ip && !body.address && !body.loginUrl && !body.homeUrl) {
            setStatus('请至少填写 IP / 根路径 / 首页 / 登录地址', 'err');
            return;
        }
        setStatus('测试中：自动识别 Cookie / Token…');
        fetch(API + '/connectors/test', {
            method:'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials:'same-origin',
            body: JSON.stringify(body)
        }).then(function (r) { return r.json(); }).then(function (data) {
            if (data.success) {
                // 自动回填：登录方式 / token 字段 / 位置 / 名称 / 前缀 / Cookie 全部由服务端识别
                if (data.connector) {
                    current = data.connector;
                    fill(data.connector);
                    showDetection(data.connector, data.detected);
                }
                var miss = (data.needsInfo || []);
                setStatus((data.message || '识别成功') + (miss.length ? '；仍需补充：' + miss.join('、') : ''),
                    miss.length ? 'warn' : 'ok');
                save(true).then(function () { load(); });
            } else {
                setStatus((data.error || '测试失败') + ((data.needsInfo || []).length
                    ? '；请补充：' + data.needsInfo.join('、') : ''), 'err');
                showNeedsInfo(data.needsInfo || []);
            }
        }).catch(function (e) { setStatus('测试失败：' + e.message, 'err'); });
    }

    /** 智能探测：跟随跳转（含统一认证）→ 解析登录页表单 / JS → 找出登录接口 */
    function probe() {
        var url = requestTarget();
        if (!url) { setStatus('请先填写 IP / 根路径，或填首页地址，再点智能探测', 'err'); return; }
        setStatus('智能探测中：跟踪跳转并解析登录页…');
        fetch(API + '/connectors/probe', {
            method:'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials:'same-origin',
            body: JSON.stringify({ url:url, headers:parseHeaders(), timeoutSeconds:12 })
        }).then(function (r) { return r.json(); }).then(function (data) {
            if (!data.success) { setStatus(data.error || '探测失败', 'err'); return; }
            var p = data.probe || {};
            // 探测结果自动回填到表单，用户无需手工找登录接口
            if (p.loginUrl) el('wcLoginUrl').value = p.loginUrl;
            if (p.actionUrl && p.actionUrl !== p.loginUrl) {
                // 表单 action 与登录页不同时，保留登录页地址供解析 CSRF，action 作为接口候选提示
                el('wcTokenField').value = el('wcTokenField').value || 'token';
            }
            if (p.loginType === 'form') el('wcLoginType').value = 'form';
            else if (p.loginType === 'json') el('wcLoginType').value = 'json';
            var api = (p.apiCandidates || []).filter(function (a) { return a.verified; })[0]
                || (p.apiCandidates || [])[0];
            if (api && !el('wcLoginUrl').value) el('wcLoginUrl').value = api.url;
            setStatus(p.message || '探测完成', 'ok');
            showProbe(p);
        }).catch(function (e) { setStatus('探测失败：' + e.message, 'err'); });
    }

    function showNeedsInfo(list) {
        var box = el('wcDetect');
        box.hidden = false;
        el('wcDetectMode').textContent = '需要补充信息';
        el('wcDetectBody').innerHTML = '<div class="wc-detect-need">' +
            (list.length ? list.map(esc).join('、') : '请检查地址 / 凭据 / 登录接口') + '</div>';
    }

    function showDetection(c, detected) {
        var box = el('wcDetect');
        box.hidden = false;
        var mode = (detected && detected.authMode) || c.authMode || '未识别';
        el('wcDetectMode').textContent = mode;
        var rows = [];
        rows.push(['验证结果', c.lastVerifyMessage || (detected && detected.loginMessage) || '—']);
        rows.push(['生效凭据', ((detected && detected.keyPlacement) || c.keyPlacement || '—')
            + ' · ' + ((detected && detected.keyName) || c.keyName || '—')]);
        if (detected && detected.keyMasked) rows.push(['Token', detected.keyMasked]);
        rows.push(['Cookie', (detected && detected.cookieCount != null ? detected.cookieCount
            : (c.cookieCount != null ? c.cookieCount : '—')) + ' 个' +
            ((detected && detected.cookieNames && detected.cookieNames.length)
                ? '（' + detected.cookieNames.map(esc).join(', ') + '）' : '')]);
        var names = (detected && detected.headerNames) || (c.headers || []).filter(function (h) {
            return h && h.name;
        }).map(function (h) { return h.name; });
        rows.push(['请求头', names.length ? names.map(esc).join(', ') : '无']);
        var miss = (detected && detected.needsInfo) || [];
        if (miss.length) rows.push(['仍需补充', miss.map(esc).join('、')]);
        el('wcDetectBody').innerHTML = rows.map(function (r) {
            return '<div class="wc-detect-row"><span>' + r[0] + '</span><code>' + r[1] + '</code></div>';
        }).join('');
    }

    function showProbe(p) {
        var box = el('wcDetect');
        box.hidden = false;
        el('wcDetectMode').textContent = p.authType || 'UNKNOWN';
        var rows = [];
        rows.push(['跳转链', (p.redirectChain || []).map(function (h) {
            return esc(h.status + ' ' + h.url + (h.location ? ' → ' + h.location : ''));
        }).join('<br>') || '无跳转']);
        if (p.loginUrl) rows.push(['登录地址', esc(p.loginUrl)]);
        if (p.actionUrl) rows.push(['表单提交', esc(p.actionUrl + '（' + p.method + '）')]);
        rows.push(['账号字段', esc(p.userField + ' / 密码字段 ' + p.passField)]);
        if (Object.keys(p.hiddenFields || {}).length) {
            rows.push(['隐藏字段', Object.keys(p.hiddenFields).map(esc).join(', ')]);
        }
        rows.push(['接口候选', (p.apiCandidates || []).slice(0, 6).map(function (a) {
            return esc(a.method + ' ' + a.url + (a.verified ? ' ✓' : ''));
        }).join('<br>') || '未发现']);
        rows.push(['Cookie', (p.cookieNames || []).map(esc).join(', ') || '无']);
        rows.push(['说明', (p.suggestions || []).map(esc).join('；') || p.message || '—']);
        el('wcDetectBody').innerHTML = rows.map(function (r) {
            return '<div class="wc-detect-row"><span>' + r[0] + '</span><code>' + r[1] + '</code></div>';
        }).join('');
    }

    listEl.addEventListener('click', function (e) {
        var item = e.target.closest('.wc-item');
        if (!item) return;
        var id = item.getAttribute('data-id');
        var c = connectors.filter(function (x) { return x.id === id; })[0];
        if (c) fill(c);
    });

    el('wcProbeBtn').addEventListener('click', probe);
    el('wcNewBtn').addEventListener('click', function () { fill(null); });
    el('wcRefreshBtn').addEventListener('click', load);
    el('wcSaveBtn').addEventListener('click', function () { save(false); });
    el('wcTestBtn').addEventListener('click', test);
    deleteBtn.addEventListener('click', function () {
        if (!current || !current.id) return;
        if (!confirm('确定删除连接器「' + (current.name || current.id) + '」？')) return;
        fetch(API + '/connectors/delete', {
            method:'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials:'same-origin',
            body: JSON.stringify({ id: current.id })
        }).then(function (r) { return r.json(); }).then(function () {
            fill(null);
            load();
            setStatus('已删除', 'ok');
        });
    });

    window.addEventListener('message', function (e) {
        if (e.data && e.data.type === 'wa-connector-changed') load();
    });

    load();
})();
