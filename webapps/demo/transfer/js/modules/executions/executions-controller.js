/* 执行记录控制器：编号 / 状态 / 网速 / 事件 / 确认 / 停止 / 重跑 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;
    var expanded = {};

    function speed(bps) {
        var b = Number(bps) || 0;
        if (b <= 0) return '0 B/s';
        if (b < 1024) return b.toFixed(0) + ' B/s';
        if (b < 1048576) return (b / 1024).toFixed(1) + ' KB/s';
        return (b / 1048576).toFixed(2) + ' MB/s';
    }

    function render(list, status) {
        var host = U.$('execList');
        if (!host) return;
        var summary = U.$('trExecSummary');
        if (summary && status) {
            summary.textContent = '运行中 ' + (status.running || 0) + ' · 待确认 ' + (status.pending || 0)
                + ' · 成功 ' + (status.success || 0) + ' · 失败 ' + (status.failed || 0)
                + ' · 扫描 ' + (status.scanIntervalSeconds || 10) + 's';
        }
        if (!list || !list.length) {
            host.innerHTML = '<div class="tr-empty" style="padding:30px;text-align:center;color:var(--tr-ink-3)">暂无执行记录</div>';
            return;
        }
        host.innerHTML = list.map(function (e) {
            var events = e.events || [];
            var show = !!expanded[e.id];
            var actions = '';
            if (e.status === 'PENDING') {
                actions += '<button class="tr-btn tr-btn-primary tr-btn-sm ex-confirm" data-id="' + U.esc(e.id) + '">确认</button> ';
                actions += '<button class="tr-btn tr-btn-ghost tr-btn-sm ex-reject" data-id="' + U.esc(e.id) + '">取消</button> ';
            }
            var running = e.status === 'RUNNING' || e.status === 'STOPPING';
            if (running) {
                actions += '<button class="tr-btn tr-btn-ghost tr-btn-sm ex-stop" data-id="' + U.esc(e.id) + '">停止</button> ';
            }
            actions += '<button class="tr-btn tr-btn-ghost tr-btn-sm ex-retry" data-id="' + U.esc(e.id) + '">重新执行</button> ';
            actions += '<button class="tr-btn tr-btn-ghost tr-btn-sm ex-toggle" data-id="' + U.esc(e.id) + '">' + (show ? '收起事件' : '事件(' + events.length + ')') + '</button>';

            var eventHtml = '';
            if (show) {
                eventHtml = '<ul class="tr-exec-events">' + events.map(function (ev) {
                    return '<li class="E-' + U.esc(ev.level || 'INFO') + '">' + U.time(ev.at)
                        + ' [' + U.esc(ev.level) + '] ' + U.esc(ev.text) + '</li>';
                }).join('') + '</ul>';
            }

            return '<div class="tr-job" data-exec="' + U.esc(e.id) + '">' +
                '<div class="tr-job-head">' +
                '<span class="tr-badge ' + U.esc(e.status) + '">' + U.esc(e.status) + '</span>' +
                '<span class="tr-job-title">' + U.esc(e.id) + '</span>' +
                '<span class="tr-job-time">' + U.esc(e.taskName || '') + ' · ' + U.esc(e.action) + ' · ' + U.esc(e.trigger) + '</span>' +
                '<span class="tr-job-actions">' + actions + '</span>' +
                '</div>' +
                '<div class="tr-metrics">' +
                '<span>配置：<b>' + U.esc(e.configName || e.configId || '-') + '</b></span>' +
                '<span>已传：<b>' + U.size(e.transferredBytes) + '</b></span>' +
                '<span>网速：<b>' + speed(e.speedBps) + '</b></span>' +
                '<span>进度：<b>' + (e.progress || 0) + '%</b></span>' +
                '<span>开始：<b>' + U.time(e.startedAt) + '</b></span>' +
                '<span>结束：<b>' + U.time(e.finishedAt) + '</b></span>' +
                '</div>' +
                '<div class="tr-bar"><i style="width:' + Math.max(0, Math.min(100, e.progress || 0)) + '%"></i></div>' +
                '<div class="tr-job-msg">' + U.esc(e.message || '') + '</div>' +
                eventHtml +
                '</div>';
        }).join('');

        bindActions();
    }

    function bindActions() {
        U.qsa('#execList .ex-confirm').forEach(function (b) {
            b.addEventListener('click', function () { TR.services.executions.confirm(b.getAttribute('data-id'), true).then(refresh); });
        });
        U.qsa('#execList .ex-reject').forEach(function (b) {
            b.addEventListener('click', function () { TR.services.executions.confirm(b.getAttribute('data-id'), false).then(refresh); });
        });
        U.qsa('#execList .ex-stop').forEach(function (b) {
            b.addEventListener('click', function () {
                if (!window.confirm('确定停止该执行？当前文件传输完成后即中止。')) return;
                TR.services.executions.stop(b.getAttribute('data-id')).then(refresh);
            });
        });
        U.qsa('#execList .ex-retry').forEach(function (b) {
            b.addEventListener('click', function () { TR.services.executions.retry(b.getAttribute('data-id')).then(refresh); });
        });
        U.qsa('#execList .ex-toggle').forEach(function (b) {
            b.addEventListener('click', function () {
                var id = b.getAttribute('data-id');
                expanded[id] = !expanded[id];
                refresh();
            });
        });
    }

    function refresh() { TR.controllers.executions.load(); }

    TR.controllers.executions = {
        init: function () {
            U.$('execRefresh').addEventListener('click', refresh);
            U.$('execResetState').addEventListener('click', function () {
                TR.services.executions.resetState().then(function (r) {
                    U.toast('已清空 ' + (r.cleared || 0) + ' 条上传记录');
                });
            });
        },
        load: function () {
            return TR.services.executions.list().then(function (r) {
                if (!r || !r.success) return;
                render(r.executions || [], r.status || {});
            });
        }
    };
})(window);
