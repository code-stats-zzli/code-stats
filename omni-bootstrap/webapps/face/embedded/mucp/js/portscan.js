/* 端口探测：复用 MUCP 只读探测接口，逐主机逐端口抓 TCP 横幅并识别系统
 * 目标模式对齐网站分析「资产发现」：本机扫描 / 单个 IP·域名 / 网段；
 * 结果只显示探测成功的服务。 */
(function () {
    'use strict';

    var $ = function (id) { return document.getElementById(id); };

    var COMMON = [21, 22, 23, 25, 53, 80, 110, 123, 143, 443, 465, 587, 993, 995,
        1433, 1521, 2049, 3306, 3389, 5432, 5900, 6379, 8080, 8443, 9200, 27017];
    var TOP100 = [7, 9, 13, 19, 20, 21, 22, 23, 25, 37, 49, 53, 67, 68, 69, 79, 80, 88, 110, 111,
        113, 119, 123, 135, 137, 139, 143, 161, 162, 179, 389, 427, 443, 445, 465, 512, 513, 514,
        515, 520, 523, 548, 554, 587, 593, 623, 626, 631, 636, 873, 902, 989, 990, 993, 995,
        1025, 1026, 1027, 1029, 1080, 1099, 1194, 1433, 1434, 1521, 1720, 1723, 1883, 2049,
        2082, 2083, 2086, 2087, 2181, 2375, 2483, 2484, 3128, 3306, 3389, 3690, 4369, 4443,
        4444, 5060, 5432, 5601, 5672, 5900, 5901, 5984, 6000, 6379, 6443, 6666, 7001, 7070,
        8000, 8008, 8009, 8069, 8080, 8081, 8088, 8090, 8161, 8200, 8222, 8443, 8500, 8888,
        9000, 9001, 9042, 9090, 9092, 9200, 9300, 9418, 10000, 11211, 15672, 16379, 27017,
        27018, 50000];

    var MAX_HOSTS = 256;      // 与 MucpTargetRange / IpRangeParser 一致
    var MAX_TASKS = 65535;    // 批量探测最大任务量（单主机全端口）
    var BATCH_THRESHOLD = 600; // 超过该规模改走后端批量探测，避免浏览器发上千个请求
    var CONCURRENCY = 4;
    var LOG_PLACEHOLDER = '探测日志会实时显示在这里。';

    var mode = 'local';
    var localInfo = null;
    var running = false;
    var cancelled = false;
    var hosts = [];
    var results = [];
    var queue = [];
    var active = 0;
    var done = 0;
    var total = 0;
    var batchAbort = null;

    function esc(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }

    function log(text) {
        var box = $('psLogs');
        var line = '[' + new Date().toLocaleTimeString() + '] ' + text;
        box.textContent = (box.textContent === LOG_PLACEHOLDER ? '' : box.textContent) + line + '\n';
        box.scrollTop = box.scrollHeight;
    }

    /* ==================== 目标解析 ==================== */

    function ipToLong(ip) {
        var p = String(ip || '').trim().split('.');
        if (p.length !== 4) throw new Error('IPv4 格式错误：' + ip);
        var v = 0;
        for (var i = 0; i < 4; i++) {
            if (!/^\d+$/.test(p[i]) || Number(p[i]) < 0 || Number(p[i]) > 255) {
                throw new Error('IPv4 段超出 0-255：' + ip);
            }
            v = (v << 8) | Number(p[i]);
        }
        return v >>> 0;
    }

    function longToIp(v) {
        return ((v >>> 24) & 255) + '.' + ((v >>> 16) & 255) + '.' + ((v >>> 8) & 255) + '.' + (v & 255);
    }

    // 与 IpRangeParser.expandCidr 一致：/24 去掉网络号与广播地址
    function expandCidr(cidr) {
        var parts = String(cidr || '').split('/');
        if (parts.length !== 2 || !parts[0].trim()) throw new Error('CIDR 格式错误，应为 192.168.1.0/24');
        var prefixText = parts[1].trim();
        var prefix = Number(prefixText);
        if (!/^\d+$/.test(prefixText) || prefix < 0 || prefix > 32) throw new Error('CIDR 前缀必须在 0-32');
        var ipLong = ipToLong(parts[0]);
        var mask = prefix === 0 ? 0 : ((0xFFFFFFFF << (32 - prefix)) >>> 0);
        var network = (ipLong & mask) >>> 0;
        var broadcast = (network | (~mask >>> 0)) >>> 0;
        var first = prefix >= 31 ? network : ((network + 1) >>> 0);
        var last = prefix >= 31 ? broadcast : ((broadcast - 1) >>> 0);
        var count = last - first + 1;
        if (count > MAX_HOSTS) throw new Error('网段包含 ' + count + ' 个地址，超过单次上限 ' + MAX_HOSTS + '，请缩小范围（如改用 /24）');
        var out = [];
        for (var i = first; i <= last; i++) out.push(longToIp(i));
        return out;
    }

    function expandRange(startIp, endIp) {
        if (!startIp || !endIp) throw new Error('起止 IP 不能为空');
        var s = ipToLong(startIp);
        var e = ipToLong(endIp);
        if (e < s) throw new Error('结束 IP 不能小于起始 IP');
        var count = e - s + 1;
        if (count > MAX_HOSTS) throw new Error('范围包含 ' + count + ' 个地址，超过单次上限 ' + MAX_HOSTS);
        var out = [];
        for (var i = s; i <= e; i++) out.push(longToIp(i));
        return out;
    }

    function normalizeHost(raw) {
        return String(raw || '').trim().replace(/^https?:\/\//i, '').replace(/\/+$/, '').split(':')[0];
    }

    function resolveHosts() {
        if (mode === 'local') {
            var addr = ($('psLocalAddr').value || '127.0.0.1').trim();
            return [normalizeHost(addr)];
        }
        if (mode === 'ip') {
            return window.MucpRange.hosts($('psIp').value);
        }
        var cidr = ($('psCidr').value || '').trim();
        if (cidr) return window.MucpRange.hosts(cidr);
        var start = ($('psStartIp').value || '').trim();
        var end = ($('psEndIp').value || '').trim();
        if (!start && !end) throw new Error('请填写 CIDR 或起止 IP');
        return window.MucpRange.hosts(start + '-' + end);
    }

    function listeningPorts() {
        var list = (localInfo && localInfo.listening) || [];
        return list.map(function (p) { return Number(p.port); })
            .filter(function (p) { return p >= 1 && p <= 65535; })
            .filter(function (p, i, arr) { return arr.indexOf(p) === i; });
    }

    function useListening() {
        return mode === 'local' && $('psLocalListen').checked && listeningPorts().length > 0;
    }

    function portsFromPolicy() {
        if (useListening()) return listeningPorts();
        var policy = $('psPolicy').value;
        if (policy === 'custom') return window.MucpRange.ports($('psCustom').value);
        if (policy === 'full') return window.MucpRange.ports('1-65535');
        return (policy === 'top100' ? TOP100 : COMMON).slice();
    }

    function updateHints() {
        var listening = useListening();
        $('psPortRow').classList.toggle('muted', listening);
        $('psPortHint').textContent = listening
            ? '已读取本机监听端口，忽略端口策略'
            : (mode === 'local' ? '本机扫描将按此策略探测所选地址' : '');
        $('psCustom').hidden = $('psPolicy').value !== 'custom';

        var h = 0;
        try { h = resolveHosts().length; } catch (e) { h = 0; }
        var p = 0;
        try { p = portsFromPolicy().length; } catch (e) { p = 0; }
        $('psTaskHint').textContent = h && p
            ? '任务量：' + h + ' 主机 × ' + p + ' 端口 = ' + (h * p) + ' 个端点' +
                (h * p >= BATCH_THRESHOLD ? '（自动批量探测）' : '')
            : '多主机 × 多端口会放大任务量，网段请优先用精简端口策略';
    }

    /* ==================== 本机信息（复用资产发现接口） ==================== */

    function loadLocal() {
        $('psLocalInfo').textContent = '正在读取本机信息…';
        MucpApi.get('/discover/api/local').then(function (r) {
            if (!r || !r.success) throw new Error((r && r.error && r.error.message) || '读取失败');
            localInfo = r;
            renderLocal();
            updateHints();
        }).catch(function (e) {
            $('psLocalInfo').textContent = '读取本机信息失败：' + e.message + '（可切到「单个 IP / 域名」手动填写）';
            if (!$('psLocalAddr').options.length) {
                $('psLocalAddr').innerHTML = '<option value="127.0.0.1">本机回环 127.0.0.1</option>';
            }
        });
    }

    function renderLocal() {
        var r = localInfo || {};
        var addrs = r.addresses || [{ ip: '127.0.0.1', label: '本机回环 127.0.0.1' }];
        $('psLocalAddr').innerHTML = addrs.map(function (a) {
            return '<option value="' + esc(a.ip) + '">' + esc(a.label || a.ip) + '</option>';
        }).join('');
        var listening = r.listening || [];
        var preview = listening.slice(0, 24).map(function (p) {
            return '<code>' + p.port + '</code>' + (p.process ? ' ' + esc(p.process) : '');
        });
        $('psLocalInfo').innerHTML = '主机名 <code>' + esc(r.hostname || '未知') + '</code> · 监听端口 <b>' +
            listening.length + '</b> 个（' + (r.source === 'os' ? '系统监听表' : '主动探测') + '）<br>' +
            (preview.length ? preview.join('、') + (listening.length > 24 ? ' …' : '') : '未读取到监听端口，将按端口策略探测。');
    }

    function setMode(next) {
        mode = next;
        Array.prototype.forEach.call($('psModes').children, function (b) {
            b.classList.toggle('active', b.getAttribute('data-mode') === next);
        });
        $('psLocalPanel').hidden = next !== 'local';
        $('psIpPanel').hidden = next !== 'ip';
        $('psRangePanel').hidden = next !== 'range';
        updateHints();
        if (next === 'local' && !localInfo) loadLocal();
    }

    /* ==================== 探测 ==================== */

    function probeTask(task) {
        // system=generic-http 让未编目端口也能通过 RESOLVE，真正的判定仍由 MUCP 探测器给出。
        return MucpApi.post('/mucp/api/probe', {
            url: task.host + ':' + task.port,
            props: { system: 'generic-http' }
        }).then(function (res) {
            if (res.success) {
                var d = res.data || {};
                return {
                    host: task.host, port: task.port, state: 'open',
                    system: d.verdictSystem || d.system || '-',
                    protocol: d.protocol || '-',
                    confidence: d.confidence == null ? 0 : d.confidence,
                    evidence: d.evidence || '-',
                    probeId: d.probeId || '-'
                };
            }
            var err = res.error || {};
            var code = err.type || err.code || '';
            var msg = err.message || (typeof err === 'string' ? err : '探测失败');
            var unreachable = /NOT_REACHABLE/i.test(code) ||
                /不可达|TCP 探测失败|refused|timed ?out|超时|timeout/i.test(msg);
            return {
                host: task.host, port: task.port, state: unreachable ? 'closed' : 'unknown',
                system: '-', protocol: '-', confidence: 0, evidence: msg, probeId: '-'
            };
        }).catch(function (e) {
            return {
                host: task.host, port: task.port, state: 'unknown',
                system: '-', protocol: '-', confidence: 0,
                evidence: e && e.message ? e.message : '请求异常', probeId: '-'
            };
        });
    }

    function successList() {
        return results.filter(function (r) { return r.state === 'open'; });
    }

    function taskKey(item) { return item.host + ':' + item.port; }

    // 仅用于结果展示：由系统型号/端口推断四类连接器类型；真正的连接器管理在顶层「连接器」页
    function guessType(item) {
        var s = String(item.system || '').toLowerCase();
        var p = Number(item.port) || 0;
        if (/mysql|mariadb|tidb|postgres|oracle|sqlserver|mongo|redis|database/.test(s)) return 'DATABASE';
        if (/ssh|linux|unix|shell/.test(s)) return 'SSH';
        if (/mail|imap|smtp|pop3|163|qq.*mail/.test(s)) return 'MAIL';
        if (p === 3306 || p === 5432 || p === 1521 || p === 1433 || p === 27017 || p === 6379) return 'DATABASE';
        if (p === 22 || p === 2222) return 'SSH';
        if (p === 25 || p === 110 || p === 143 || p === 465 || p === 587 || p === 993 || p === 995) return 'MAIL';
        return 'WEB';
    }

    function render() {
        var okList = successList();
        var kw = ($('psFilter').value || '').trim().toLowerCase();
        var list = okList.filter(function (r) {
            if (!kw) return true;
            return [r.host, r.port, guessType(r), r.system, r.protocol, r.evidence].join(' ').toLowerCase().indexOf(kw) >= 0;
        });
        if ($('psSort').value === 'confidence') {
            list.sort(function (a, b) {
                return (Number(b.confidence) || 0) - (Number(a.confidence) || 0) ||
                    String(a.host).localeCompare(String(b.host)) || a.port - b.port;
            });
        } else {
            list.sort(function (a, b) {
                return String(a.host).localeCompare(String(b.host)) || a.port - b.port;
            });
        }

        $('psBody').innerHTML = list.length ? list.map(function (r) {
            var conf = Number(r.confidence) || 0;
            var key = taskKey(r);
            return '<tr>' +
                '<td>' + esc(r.host) + '</td>' +
                '<td><b>' + r.port + '</b></td>' +
                '<td><span class="dv-tag">' + esc(guessType(r)) + '</span></td>' +
                '<td>' + esc(r.system) + '</td>' +
                '<td><span class="dv-conf ' + (conf >= 80 ? 'high' : 'low') + '">' + conf + '%</span></td>' +
                '<td class="dv-muted">' + esc(r.evidence) + '</td>' +
                '<td><button type="button" class="dv-mini primary" data-add-conn="' + esc(key) + '">新增连接器</button>' +
                '<button type="button" class="dv-mini" data-reprobe="' + esc(key) + '">复测</button></td>' +
                '</tr>';
        }).join('') : '<tr><td colspan="7" class="dv-empty">没有探测成功的服务</td></tr>';

        var closed = results.filter(function (r) { return r.state === 'closed'; }).length;
        var unknown = results.filter(function (r) { return r.state === 'unknown'; }).length;
        $('psCount').textContent = '显示 ' + list.length + ' / 成功 ' + okList.length + ' 个服务';
        $('psStats').innerHTML = '<span>主机 <b>' + hosts.length + '</b></span>' +
            '<span>端口 <b>' + done + '/' + total + '</b></span>' +
            '<span>成功 <b>' + okList.length + '</b></span>' +
            '<span>不可达 <b>' + closed + '</b></span>' +
            '<span>未判定 <b>' + unknown + '</b></span>';
        $('psBar').style.width = (total ? Math.round(done * 100 / total) : 0) + '%';
        $('psStepLabel').textContent = running ? '探测中' : (total ? '完成' : '就绪');
        $('psReprobeBtn').hidden = !(okList.length > 0 && !running);
    }

    function update(item) {
        var idx = -1;
        for (var i = 0; i < results.length; i++) {
            if (results[i].host === item.host && results[i].port === item.port) { idx = i; break; }
        }
        if (idx >= 0) results[idx] = item; else results.push(item);
        if (item.state === 'open') {
            log(item.host + ':' + item.port + ' 探测成功 · ' + item.system + ' · ' + item.protocol + ' · 置信度 ' + item.confidence);
        } else if (item.state === 'closed') {
            log(item.host + ':' + item.port + ' 不可达（不进入结果表）');
        } else {
            log(item.host + ':' + item.port + ' 未判定：' + item.evidence);
        }
    }

    function finish() {
        running = false;
        cancelled = false;
        batchAbort = null;
        $('psStartBtn').disabled = false;
        $('psStartBtn').textContent = '开始探测';
        $('psStopBtn').hidden = true;
        render();
        log('探测结束：成功 ' + successList().length + ' 个服务。');
    }

    function pump() {
        if (cancelled || (!queue.length && active === 0)) { finish(); return; }
        while (!cancelled && active < CONCURRENCY && queue.length) {
            (function (task) {
                active++;
                probeTask(task).then(function (item) {
                    update(item);
                    done++;
                    render();
                }).then(function () {
                    active--;
                    pump();
                });
            })(queue.shift());
        }
    }

    function batchTargets(tasks) {
        var byHost = {};
        var order = [];
        tasks.forEach(function (t) {
            if (!byHost[t.host]) { byHost[t.host] = []; order.push(t.host); }
            byHost[t.host].push(t.port);
        });
        return order.map(function (h) { return { host: h, ports: byHost[h] }; });
    }

    function startBatch(tasks) {
        batchAbort = (typeof AbortController === 'function') ? new AbortController() : null;
        var payload = {
            targets: batchTargets(tasks).map(function (t) {
                return { host: t.host, ports: t.ports };
            }),
            props: { system: 'generic-http' }
        };
        hosts = [];
        tasks.forEach(function (t) { if (hosts.indexOf(t.host) < 0) hosts.push(t.host); });
        results = [];
        queue = [];
        done = 0;
        active = 0;
        total = tasks.length;
        cancelled = false;
        running = true;
        $('psStartBtn').disabled = true;
        $('psStartBtn').textContent = '批量探测中';
        $('psStopBtn').hidden = false;
        $('psReprobeBtn').hidden = true;
        $('psProgressCard').hidden = false;
        $('psPortsCard').hidden = false;
        $('psLogs').textContent = '';
        log('开始批量探测：' + hosts.length + ' 个主机，共 ' + total + ' 个端点（后端并发 TCP 筛选 + MUCP 指纹识别）。');
        render();
        MucpApi.post('/mucp/api/probe/batch', payload, batchAbort ? { signal: batchAbort.signal } : {}).then(function (res) {
            if (!res.success) throw new Error((res.error && res.error.message) || '批量探测失败');
            var data = res.data || {};
            (data.results || []).forEach(function (item) {
                update({
                    host: item.host, port: item.port, state: item.state || 'open',
                    system: item.system || '-', protocol: item.protocol || '-',
                    confidence: item.confidence == null ? 0 : item.confidence,
                    evidence: item.evidence || '-', probeId: item.probeId || '-'
                });
            });
            done = total;
            active = 0;
            render();
            log('批量筛选完成：开放端点 ' + (data.open || 0) + ' 个，耗时 ' + (data.elapsedMs || 0) + ' ms。');
            finish();
        }).catch(function (e) {
            if (cancelled || (e && e.name === 'AbortError')) log('批量探测已停止。');
            else log('批量探测失败：' + (e && e.message ? e.message : '请求异常'));
            finish();
        });
    }

    function start(tasks) {
        if (running) return;
        if (!$('psAuthorized').checked) { log('请先勾选授权确认。'); return; }
        if (!tasks || !tasks.length) { log('没有可探测的目标，请检查目标模式、端口策略与自定义端口。'); return; }
        if (tasks.length > MAX_TASKS) {
            log('任务量 ' + tasks.length + ' 超过单次上限 ' + MAX_TASKS + '，请缩小网段或改用精简端口策略。');
            return;
        }

        hosts = [];
        tasks.forEach(function (t) { if (hosts.indexOf(t.host) < 0) hosts.push(t.host); });
        results = [];
        queue = tasks.slice();
        done = 0;
        active = 0;
        total = queue.length;
        cancelled = false;
        running = true;
        $('psStartBtn').disabled = true;
        $('psStartBtn').textContent = '探测中';
        $('psStopBtn').hidden = false;
        $('psReprobeBtn').hidden = true;
        $('psProgressCard').hidden = false;
        $('psPortsCard').hidden = false;
        $('psLogs').textContent = '';
        log('开始探测：' + hosts.length + ' 个主机，共 ' + total + ' 次 MUCP 探测，并发 ' + CONCURRENCY + ' 路。');
        render();
        pump();
    }

    function startFromSelection() {
        var hs;
        var ps;
        try {
            hs = resolveHosts();
            ps = portsFromPolicy();
        } catch (e) {
            log(e.message);
            return;
        }
        var count = hs.length * ps.length;
        if (count > MAX_TASKS) {
            log('任务量 ' + count + ' 超过单次上限 ' + MAX_TASKS + '，请缩小主机或端口范围。');
            return;
        }
        var tasks = [];
        hs.forEach(function (h) { ps.forEach(function (p) { tasks.push({ host: h, port: p }); }); });
        if (tasks.length >= BATCH_THRESHOLD) { startBatch(tasks); return; }
        start(tasks);
    }

    $('psStartBtn').addEventListener('click', startFromSelection);
    $('psStopBtn').addEventListener('click', function () {
        cancelled = true;
        if (batchAbort) {
            batchAbort.abort();
            log('已请求停止：批量探测请求已取消。');
        } else {
            log('已请求停止：不再发起新的探测，已发出的请求仍会返回。');
        }
    });
    $('psReprobeBtn').addEventListener('click', function () {
        start(successList().map(function (r) { return { host: r.host, port: r.port }; }));
    });
    function findResult(key) {
        for (var i = 0; i < results.length; i++) {
            if (taskKey(results[i]) === key) return results[i];
        }
        return null;
    }

    function sendToParent(payload) {
        if (window.parent && window.parent !== window) {
            window.parent.postMessage({ source: 'mucp', action: 'add-connector', payload: payload }, '*');
        }
    }

    $('psBody').addEventListener('click', function (ev) {
        var addBtn = ev.target.closest ? ev.target.closest('[data-add-conn]') : null;
        if (addBtn && $('psBody').contains(addBtn)) {
            var item = findResult(addBtn.getAttribute('data-add-conn'));
            if (!item) return;
            var payload = {
                host: item.host, port: item.port, system: item.system,
                type: guessType(item),
                name: item.system && item.system !== '-' ? item.system + '_' + item.port : 'probe_' + item.port
            };
            log('已请求新增连接器：' + payload.host + ':' + payload.port + '（' + payload.type + '）');
            sendToParent(payload);
            return;
        }
        var btn = ev.target.closest ? ev.target.closest('[data-reprobe]') : null;
        if (!btn || !$('psBody').contains(btn)) return;
        var parts = btn.getAttribute('data-reprobe').split(':');
        var port = parseInt(parts.pop(), 10);
        var host = parts.join(':');
        if (host && port) start([{ host: host, port: port }]);
    });
    Array.prototype.forEach.call($('psModes').children, function (b) {
        b.addEventListener('click', function () { setMode(b.getAttribute('data-mode')); });
    });
    $('psLocalRefresh').addEventListener('click', loadLocal);
    $('psLocalListen').addEventListener('change', updateHints);
    $('psPolicy').addEventListener('change', updateHints);
    $('psIp').addEventListener('input', updateHints);
    $('psCustom').addEventListener('input', updateHints);
    $('psCidr').addEventListener('input', updateHints);
    $('psStartIp').addEventListener('input', updateHints);
    $('psEndIp').addEventListener('input', updateHints);
    $('psFilter').addEventListener('input', render);
    $('psSort').addEventListener('change', render);

    setMode('local');
    updateHints();
})();
