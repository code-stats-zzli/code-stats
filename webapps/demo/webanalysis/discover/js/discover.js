(function () {
    'use strict';

    var BASE = (function () {
        if (typeof window.apiUrl === 'function') return window.apiUrl('/discover/api');
        var p = window.location.pathname;
        var i = p.indexOf('/webanalysis/');
        return (i > 0 ? p.substring(0, i) : '') + '/discover/api';
    })();

    var state = {
        mode: 'preset',
        presetId: '',
        sessionId: '',
        timer: null,
        ports: [],
        types: [],
        savingPort: 0
    };

    var TYPE_LABEL = {
        WEB: 'Web', SSH: 'SSH', DATABASE: '数据库', MAIL: '邮箱',
        FTP: 'FTP', SMB: 'SMB', RDP: 'RDP', MQ: '消息队列', CUSTOM: '自定义'
    };

    function $(id) { return document.getElementById(id); }

    function get(path) {
        return fetch(BASE + path, { credentials: 'same-origin' }).then(function (r) { return r.json(); });
    }

    function post(path, body) {
        return fetch(BASE + path, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'same-origin',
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

    function findPort(port) {
        for (var i = 0; i < state.ports.length; i++) {
            if (state.ports[i].port === port) return state.ports[i];
        }
        return null;
    }

    // ==================== 预置目标 ====================

    function loadPresets() {
        get('/presets').then(function (r) {
            if (r && r.success) renderPresets(r.presets || []);
        }).catch(function (e) { console.warn('加载预置目标失败', e); });
    }

    function renderPresets(list) {
        var byCat = {};
        list.forEach(function (p) { (byCat[p.category] = byCat[p.category] || []).push(p); });
        var html = '';
        Object.keys(byCat).forEach(function (cat) {
            html += '<div class="dv-preset-group"><div class="dv-preset-cat">' + esc(cat)
                + '</div><div class="dv-preset-grid">';
            byCat[cat].forEach(function (p) {
                html += '<button type="button" class="dv-preset" data-id="' + esc(p.id) + '">'
                    + '<span class="dv-preset-name">' + esc(p.name) + '</span>'
                    + '<span class="dv-preset-host">' + esc(p.host) + ':' + p.port + '</span>'
                    + '<span class="dv-preset-note">' + esc(p.note || '') + '</span></button>';
            });
            html += '</div></div>';
        });
        $('dvPresetList').innerHTML = html || '<div class="dv-muted">没有预置目标</div>';
    }

    function loadTypes() {
        get('/types').then(function (r) {
            if (r && r.success) state.types = r.types || [];
        }).catch(function () {});
    }

    // ==================== 模式与扫描 ====================

    function setMode(mode) {
        state.mode = mode;
        Array.prototype.forEach.call(document.querySelectorAll('.dv-mode'), function (b) {
            b.classList.toggle('active', b.getAttribute('data-mode') === mode);
        });
        $('dvPresetPanel').hidden = mode !== 'preset';
        $('dvIpPanel').hidden = mode !== 'ip';
        $('dvRangePanel').hidden = mode !== 'range';
    }

    function start() {
        if (!$('dvAuthorized').checked) { alert('请先勾选授权确认'); return; }

        var body = { mode: state.mode, authorized: true, portPolicy: $('dvPortPolicy').value };
        if (state.mode === 'preset') {
            if (!state.presetId) { alert('请选择一个预置目标'); return; }
            body.target = state.presetId;
        } else if (state.mode === 'ip') {
            body.target = $('dvIp').value.trim();
            if (!body.target) { alert('请填写 IP 或域名'); return; }
        } else {
            body.cidr = $('dvCidr').value.trim();
            body.startIp = $('dvStartIp').value.trim();
            body.endIp = $('dvEndIp').value.trim();
            if (!body.cidr && (!body.startIp || !body.endIp)) { alert('请填写 CIDR 或起止 IP'); return; }
        }
        if (body.portPolicy === 'custom') {
            body.customPorts = ($('dvCustomPorts').value || '').split(/[,\s]+/)
                .map(Number).filter(function (n) { return n >= 1 && n <= 65535; });
            if (!body.customPorts.length) { alert('请填写自定义端口'); return; }
        }

        $('dvStart').disabled = true;
        $('dvStop').hidden = false;
        $('dvProgressCard').hidden = false;
        $('dvLogs').textContent = '创建会话…';
        $('dvStats').innerHTML = '';

        post('/session', body).then(function (r) {
            if (!r.success) throw new Error(r.error || '创建会话失败');
            state.sessionId = r.sessionId;
            return post('/scan', { sessionId: r.sessionId });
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
            + '<span>' + (s.elapsedMs / 1000).toFixed(1) + 's</span>';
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

    function renderPorts() {
        if (!state.ports.length) { $('dvPortBody').innerHTML = ''; return; }
        $('dvPortBody').innerHTML = state.ports.map(function (p) {
            var conf = p.confidence || 0;
            return '<tr>'
                + '<td class="dv-muted">' + esc(p.host) + '</td>'
                + '<td><b>' + p.port + '</b></td>'
                + '<td>' + esc(p.serviceName)
                + (p.product ? ' <span class="dv-muted">' + esc(p.product) + '</span>' : '') + '</td>'
                + '<td><span class="dv-tag">' + esc(typeLabel(p.serviceType)) + '</span></td>'
                + '<td><span class="dv-conf ' + (conf >= 80 ? 'high' : 'low') + '">' + conf + '%</span></td>'
                + '<td>' + (p.latencyMs || 0) + 'ms</td>'
                + '<td><button type="button" class="dv-mini" data-probe="' + p.port + '">识别</button>'
                + '<button type="button" class="dv-mini primary" data-save="' + p.port + '">保存连接器</button></td>'
                + '</tr>';
        }).join('');
    }

    function probePorts(ports) {
        if (!state.sessionId) return;
        post('/probe', { sessionId: state.sessionId, ports: ports || [] }).then(function (r) {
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

    function openSave(port) {
        var p = findPort(port);
        if (!p) return;
        state.savingPort = port;
        var type = (p.serviceType || 'CUSTOM').toUpperCase();
        var name = (p.serviceName || '服务') + ' ' + p.host + ':' + p.port;

        $('dvModalTitle').textContent = '保存连接器 · ' + p.host + ':' + p.port;
        var html = typeField(type) + field('名称', 'name', name);
        if (type === 'WEB') {
            html += field('登录地址', 'loginUrl', p.loginUrl || '')
                + field('用户名', 'username', '')
                + field('密码', 'password', '', 'password');
        } else if (type === 'DATABASE') {
            html += selectField('数据库类型', 'dbType', [
                ['mysql', 'MySQL'], ['oracle', 'Oracle'], ['postgresql', 'PostgreSQL'],
                ['sqlserver', 'SQL Server'], ['mongodb', 'MongoDB']
            ], guessDb(p.port))
                + field('数据库名', 'database', '')
                + field('用户名', 'username', '')
                + field('密码', 'password', '', 'password');
        } else if (type === 'SSH') {
            html += field('用户名', 'username', '')
                + field('密码', 'password', '', 'password');
        } else {
            html += field('用户名', 'username', '')
                + field('密码', 'password', '', 'password')
                + field('备注', 'note', '');
        }
        html += '<div class="dv-hint">识别结果：' + esc(p.serviceName) + ' · 置信度 ' + (p.confidence || 0)
            + '%<br>密码使用 SM4 加密保存，接口不会回显明文。</div>';
        $('dvModalBody').innerHTML = html;
        $('dvModal').hidden = false;
    }

    function submitSave() {
        var p = findPort(state.savingPort);
        var body = { sessionId: state.sessionId, port: state.savingPort };
        Array.prototype.forEach.call($('dvModalBody').querySelectorAll('[data-field]'), function (el) {
            body[el.getAttribute('data-field')] = el.value;
        });
        if (!body.type) body.type = (p && p.serviceType) || 'CUSTOM';

        post('/save-connector', body).then(function (r) {
            if (!r.success) { alert(r.error || '保存失败'); return; }
            $('dvModal').hidden = true;

            var name = body.name || '';
            if (String(body.type).toUpperCase() === 'WEB' && r.connector && r.connector.id) {
                var proto = (p.port === 443 || p.port === 8443) ? 'https' : 'http';
                var startUrl = proto + '://' + p.host + ':' + p.port;
                var go = confirm('已保存 Web 连接器：' + name + '\n\n是否立即从该站点开始爬取？');
                if (go) {
                    post('/crawl', {
                        connectorId: r.connector.id,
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

        $('dvPresetList').addEventListener('click', function (e) {
            var btn = e.target.closest('.dv-preset');
            if (!btn) return;
            state.presetId = btn.getAttribute('data-id');
            Array.prototype.forEach.call(document.querySelectorAll('.dv-preset'), function (x) {
                x.classList.toggle('active', x === btn);
            });
        });

        $('dvPortPolicy').addEventListener('change', function () {
            $('dvCustomPorts').hidden = $('dvPortPolicy').value !== 'custom';
        });

        $('dvStart').addEventListener('click', start);

        $('dvStop').addEventListener('click', function () {
            if (!state.sessionId) return;
            post('/cancel', { sessionId: state.sessionId }).then(function () {
                $('dvStop').hidden = true;
            });
        });

        $('dvProbeAll').addEventListener('click', function () { probePorts([]); });

        $('dvPortBody').addEventListener('click', function (e) {
            var probe = e.target.getAttribute('data-probe');
            var save = e.target.getAttribute('data-save');
            if (probe) probePorts([Number(probe)]);
            if (save) openSave(Number(save));
        });

        $('dvModalCancel').addEventListener('click', function () { $('dvModal').hidden = true; });
        $('dvModalSave').addEventListener('click', submitSave);
        $('dvModal').addEventListener('click', function (e) {
            if (e.target === $('dvModal')) $('dvModal').hidden = true;
        });
    }

    function init() {
        bind();
        loadPresets();
        loadTypes();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
