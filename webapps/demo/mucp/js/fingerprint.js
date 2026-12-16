/* 指纹识别：/mucp/api/probe 只读探测 */
(function () {
    'use strict';

    var examples = [
        '127.0.0.1:22', '127.0.0.1:3306', '127.0.0.1:8080', 'github.com:443'
    ];
    var $ = function (id) { return document.getElementById(id); };
    var chips = $('fpExamples');
    var address = $('fpAddress');
    var btn = $('fpProbeBtn');

    examples.forEach(function (value) {
        var el = document.createElement('button');
        el.type = 'button';
        el.className = 'mp-chip';
        el.textContent = value;
        el.addEventListener('click', function () { address.value = value; });
        chips.appendChild(el);
    });

    function badge(text, kind) {
        return '<span class="mp-badge ' + (kind || '') + '">' + text + '</span>';
    }

    function esc(value) {
        return String(value == null ? '' : value)
            .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }

    $('fpProbeBtn').addEventListener('click', function () {
        var url = address.value.trim();
        if (!url) { $('fpHint').textContent = '请先填写目标地址。'; return; }
        btn.disabled = true;
        $('fpSummary').innerHTML = badge('探测中…', 'warn');
        $('fpHint').textContent = '正在调用 MUCP 只读探测…';

        MucpApi.post('/mucp/api/probe', { url: url, props: {} }).then(function (res) {
            if (!res.success) {
                $('fpSummary').innerHTML = badge('探测失败', 'err');
                $('fpBasis').textContent = MucpApi.errorText(res.error);
                $('fpProbeResp').textContent = JSON.stringify(res, null, 2);
                $('fpHint').textContent = '探测失败：' + MucpApi.errorText(res.error);
                return;
            }
            var d = res.data || {};
            $('fpSummary').innerHTML =
                badge('端点 ' + (d.endpoint || url), 'ok') +
                badge('识别 ' + (d.recognized ? (d.verdictSystem || d.system || '是') : '未识别'), d.recognized ? 'ok' : 'warn') +
                badge('协议 ' + (d.protocol || '-')) +
                badge('置信度 ' + (d.confidence == null ? '-' : d.confidence)) +
                badge('探测器 ' + (d.probeId || '-'));
            var sources = d.sources && typeof d.sources === 'object'
                ? Object.keys(d.sources).map(function (k) { return k + '=' + d.sources[k]; }).join('\n')
                : '';
            $('fpBasis').textContent = '证据：' + (d.evidence || '-') + '\n字段来源：\n' + (sources || '-');
            // 统一底层探测：完整流程 + 结论
            if (window.MucpZprobeView) {
                $('fpZprobe').innerHTML = window.MucpZprobeView(d.zprobe || null);
            }
            $('fpProbeResp').textContent = JSON.stringify(res, null, 2);
            $('fpHint').textContent = '探测完成。结果只描述"看到了什么"，建连需到「场景测试」或「在线试跑」。';
        }).then(function () { btn.disabled = false; }, function () { btn.disabled = false; });
    });

    $('fpResetBtn').addEventListener('click', function () {
        $('fpSummary').innerHTML = '';
        $('fpZprobe').innerHTML = '';
        $('fpBasis').textContent = '探测后逐条列出端口规则、原始横幅、服务规则、字段来源与置信度。';
        $('fpProbeResp').textContent = '点「探测」查看系统、认证与依据。';
        $('fpHint').textContent = '选择公共地址或输入任意 host:port 后点「探测」。';
    });
})();
