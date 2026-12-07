/* 端口探测：复用 MUCP 只读探测接口，逐端口抓 TCP 横幅并识别系统 */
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

    var running = false;
    var cancelled = false;
    var host = '';
    var results = [];
    var queue = [];
    var active = 0;
    var done = 0;
    var total = 0;

    function esc(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }

    function log(text) {
        var box = $('psLogs');
        var line = '[' + new Date().toLocaleTimeString() + '] ' + text;
        box.textContent = (box.textContent === '探测日志会实时显示在这里。' ? '' : box.textContent) + line + '\n';
        box.scrollTop = box.scrollHeight;
    }

    function badge(text, kind) {
        return '<span class="mp-badge ' + (kind || '') + '">' + text + '</span>';
    }

    function portsFromPolicy() {
        var policy = $('psPolicy').value;
        if (policy === 'custom') {
            return ($('psCustom').value || '').split(/[\s,，]+/)
                .map(function (v) { return parseInt(v, 10); })
                .filter(function (v) { return v >= 1 && v <= 65535; })
                .filter(function (v, i, arr) { return arr.indexOf(v) === i; });
        }
        return (policy === 'top100' ? TOP100 : COMMON).slice();
    }

    function normalizeHost(raw) {
        var value = (raw || '').trim().replace(/^https?:\/\//i, '').replace(/\/+$/, '');
        return value.split(':')[0];
    }

    function probePort(port) {
        // system=generic-http 让未编目端口也能通过 RESOLVE，真正的判定仍由 MUCP 探测器给出。
        return MucpApi.post('/mucp/api/probe', {
            url: host + ':' + port,
            props: { system: 'generic-http' }
        }).then(function (res) {
            if (res.success) {
                var d = res.data || {};
                return {
                    port: port, state: 'open',
                    system: d.verdictSystem || d.system || '-',
                    protocol: d.protocol || '-',
                    confidence: d.confidence == null ? '-' : d.confidence,
                    evidence: d.evidence || '-',
                    probeId: d.probeId || '-',
                    recognized: !!d.recognized
                };
            }
            var err = res.error || {};
            var code = err.type || err.code || '';
            var msg = err.message || (typeof err === 'string' ? err : '探测失败');
            var unreachable = /NOT_REACHABLE/i.test(code) ||
                /不可达|TCP 探测失败|refused|timed ?out|超时|timeout/i.test(msg);
            return {
                port: port, state: unreachable ? 'closed' : 'unknown',
                system: '-', protocol: '-', confidence: '-',
                evidence: msg, probeId: '-', recognized: false
            };
        }).catch(function (e) {
            return {
                port: port, state: 'unknown', system: '-', protocol: '-', confidence: '-',
                evidence: e && e.message ? e.message : '请求异常', probeId: '-', recognized: false
            };
        });
    }

    function render() {
        var kw = ($('psFilter').value || '').trim().toLowerCase();
        var list = results.filter(function (r) {
            if (!kw) return true;
            return [r.port, r.state, r.system, r.protocol, r.evidence].join(' ').toLowerCase().indexOf(kw) >= 0;
        });
        if ($('psSort').value === 'confidence') {
            list.sort(function (a, b) { return (Number(b.confidence) || 0) - (Number(a.confidence) || 0) || a.port - b.port; });
        } else {
            list.sort(function (a, b) { return a.port - b.port; });
        }
        var label = { open: '可达', closed: '不可达', unknown: '未判定' };
        var kind = { open: 'ok', closed: '', unknown: 'warn' };
        $('psBody').innerHTML = list.length ? list.map(function (r) {
            return '<tr><td>' + r.port + '</td><td>' + badge(label[r.state], kind[r.state]) + '</td>' +
                '<td>' + esc(r.system) + '</td><td>' + esc(r.protocol) + '</td>' +
                '<td>' + esc(r.confidence) + '</td><td>' + esc(r.evidence) + '</td></tr>';
        }).join('') : '<tr><td colspan="6" class="mp-muted">没有匹配的结果</td></tr>';
        var open = results.filter(function (r) { return r.state === 'open'; }).length;
        var unknown = results.filter(function (r) { return r.state === 'unknown'; }).length;
        $('psCount').textContent = '显示 ' + list.length + ' / ' + results.length + ' 个结果';
        $('psStats').innerHTML = '<span>端口 <b>' + done + '/' + total + '</b></span>' +
            '<span>可达 <b>' + open + '</b></span>' +
            '<span>不可达 <b>' + (results.length - open - unknown) + '</b></span>' +
            '<span>未判定 <b>' + unknown + '</b></span>';
        $('psBar').style.width = (total ? Math.round(done * 100 / total) : 0) + '%';
        $('psReprobeBtn').hidden = !(open > 0 && !running);
    }

    function update(item) {
        var idx = -1;
        for (var i = 0; i < results.length; i++) {
            if (results[i].port === item.port) { idx = i; break; }
        }
        if (idx >= 0) results[idx] = item; else results.push(item);
        if (item.state === 'open') {
            log(item.port + ' 可达 · ' + item.system + ' · ' + item.protocol + ' · 置信度 ' + item.confidence);
        } else if (item.state === 'closed') {
            log(item.port + ' 不可达');
        } else {
            log(item.port + ' 未判定：' + item.evidence);
        }
    }

    function finish() {
        running = false;
        cancelled = false;
        $('psStartBtn').disabled = false;
        $('psStartBtn').textContent = '开始探测';
        $('psStopBtn').hidden = true;
        render();
        log('探测结束。');
    }

    function pump() {
        if (cancelled || (!queue.length && active === 0)) { finish(); return; }
        while (!cancelled && active < 4 && queue.length) {
            (function (port) {
                active++;
                probePort(port).then(function (item) {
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

    function start(ports) {
        if (running) return;
        var rawHost = $('psHost').value.trim();
        if (!rawHost) { log('请先填写目标主机。'); return; }
        if (!$('psAuthorized').checked) { log('请先确认：仅探测本人拥有或已获明确授权的目标。'); return; }
        if (!ports || !ports.length) { log('没有可探测的端口，请检查端口策略或自定义端口。'); return; }

        host = normalizeHost(rawHost);
        results = [];
        queue = ports.slice();
        done = 0;
        active = 0;
        total = queue.length;
        cancelled = false;
        running = true;
        $('psStartBtn').disabled = true;
        $('psStartBtn').textContent = '探测中…';
        $('psStopBtn').hidden = false;
        $('psReprobeBtn').hidden = true;
        log('开始探测 ' + host + '，共 ' + total + ' 个端口，并发 4 路（MUCP 只读探测）。');
        render();
        pump();
    }

    $('psStartBtn').addEventListener('click', function () { start(portsFromPolicy()); });
    $('psStopBtn').addEventListener('click', function () {
        cancelled = true;
        log('已请求停止：不再发起新的端口探测，已发出的请求仍会返回。');
    });
    $('psReprobeBtn').addEventListener('click', function () {
        start(results.filter(function (r) { return r.state === 'open'; }).map(function (r) { return r.port; }));
    });
    $('psPolicy').addEventListener('change', function () {
        $('psCustom').hidden = $('psPolicy').value !== 'custom';
    });
    $('psFilter').addEventListener('input', render);
    $('psSort').addEventListener('change', render);
})();
