/* 任务控制器：立即执行、轮询、人工确认、定时状态 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;
    var timer = null;

    var TYPE_LABEL = { DOWNLOAD: '下载', UPLOAD: '上传' };
    var STATUS_LABEL = {
        PENDING: '待确认', RUNNING: '执行中', SUCCESS: '成功',
        PARTIAL: '部分成功', FAILED: '失败', CANCELED: '已取消', SKIPPED: '跳过'
    };

    function jobHtml(job) {
        var items = (job.items || []).map(function (it) {
            return '<li>' + U.esc(it.name) + ' · ' + U.size(it.size) + ' · '
                + U.esc(STATUS_LABEL[it.status] || it.status) + ' · ' + U.esc(it.message || '') + '</li>';
        }).join('');
        return '<div class="tr-job-head">' +
            '<span class="tr-job-title">' + (TYPE_LABEL[job.type] || job.type) + '任务</span>' +
            '<span class="tr-badge ' + U.esc(job.status) + '">' + U.esc(STATUS_LABEL[job.status] || job.status) + '</span>' +
            '<span class="tr-badge">' + (job.trigger === 'SCHEDULE' ? '定时' : '手动') + '</span>' +
            '<span class="tr-job-time">' + U.time(job.createdAt) + '</span>' +
            '</div>' +
            '<div class="tr-job-msg">' + U.esc(job.message || '') + '</div>' +
            (items ? '<ul class="tr-job-items">' + items + '</ul>' : '');
    }

    function renderJobs() {
        var jobs = TR.store.get('jobs') || [];
        var status = TR.store.get('status') || {};

        var pending = jobs.filter(function (j) { return j.status === 'PENDING'; });
        var pendingHost = U.$('trPendingList');
        pendingHost.innerHTML = '';
        if (!pending.length) {
            pendingHost.innerHTML = '<div class="tr-note">暂无待确认任务</div>';
        } else {
            pending.forEach(function (job) {
                var el = document.createElement('div');
                el.className = 'tr-job';
                el.innerHTML = jobHtml(job) +
                    '<div class="tr-job-actions">' +
                    '<button class="tr-btn tr-btn-primary tr-btn-sm" data-act="ok">批准执行</button>' +
                    '<button class="tr-btn tr-btn-ghost tr-btn-sm" data-act="no">取消</button>' +
                    '</div>';
                el.querySelector('[data-act="ok"]').addEventListener('click', function () { confirmJob(job.id, true); });
                el.querySelector('[data-act="no"]').addEventListener('click', function () { confirmJob(job.id, false); });
                pendingHost.appendChild(el);
            });
        }

        var host = U.$('trJobList');
        host.innerHTML = '';
        if (!jobs.length) {
            host.innerHTML = '<div class="tr-note">还没有任务记录</div>';
        } else {
            jobs.slice(0, 30).forEach(function (job) {
                var el = document.createElement('div');
                el.className = 'tr-job';
                el.innerHTML = jobHtml(job);
                host.appendChild(el);
            });
        }

        var meta = '';
        if (status.scheduleEnabled) {
            meta = '定时已启用，每 ' + status.intervalMinutes + ' 分钟检查一次，下次约 '
                + (status.nextRunAt ? U.time(status.nextRunAt) : '-');
        } else {
            meta = '定时未启用';
        }
        meta += ' · 运行中：' + (status.running ? '是' : '否');
        meta += ' · 待确认：' + (status.pending || 0);
        meta += ' · 已记录上传：' + (status.uploadedStateCount || 0) + ' 个文件';
        U.$('trScheduleMeta').textContent = meta;

        var headerStatus = U.$('trStatus');
        if (status.running) {
            headerStatus.textContent = '执行中…';
        } else if ((status.pending || 0) > 0) {
            headerStatus.textContent = '待确认 ' + status.pending;
        } else {
            headerStatus.textContent = '就绪';
        }
    }

    function confirmJob(id, approve) {
        TR.services.task.confirm(id, approve).then(function (resp) {
            if (!resp || !resp.success) {
                U.toast('操作失败: ' + ((resp && resp.error) || '未知错误'));
                return;
            }
            U.toast(approve ? '已批准执行' : '已取消任务');
            setTimeout(loadJobs, 600);
        }).catch(function (e) { U.toast('操作异常: ' + e.message); });
    }

    function loadJobs() {
        return TR.services.task.jobs().then(function (resp) {
            if (!resp || !resp.success) return;
            TR.store.set('jobs', resp.jobs || []);
            TR.store.set('status', resp.status || {});
            renderJobs();
            TR.bus.emit(TR.Events.JOBS_LOADED, resp);
        }).catch(function (e) {
            console.warn('任务轮询失败', e);
        });
    }

    function run(kind) {
        var fn = kind === 'download' ? TR.services.task.download : TR.services.task.upload;
        var btn = U.$(kind === 'download' ? 'trDownloadBtn' : 'trUploadBtn');
        var old = btn.textContent;
        btn.disabled = true;
        btn.textContent = '保存配置…';
        // 先落盘当前表单，避免改了配置但未保存就开始执行
        TR.controllers.config.save().then(function (ok) {
            if (!ok) {
                btn.disabled = false;
                btn.textContent = old;
                return;
            }
            btn.textContent = '执行中…';
            fn().then(function (resp) {
                btn.disabled = false;
                btn.textContent = old;
                if (!resp || !resp.success) {
                    U.toast('启动失败: ' + ((resp && resp.error) || '未知错误'));
                    return;
                }
                U.toast((kind === 'download' ? '下载' : '上传') + '任务已提交');
                setTimeout(loadJobs, 800);
            }).catch(function (e) {
                btn.disabled = false;
                btn.textContent = old;
                U.toast('启动异常: ' + e.message);
            });
        });
    }

    TR.controllers.task = {
        init: function () {
            var self = this;
            U.$('trDownloadBtn').addEventListener('click', function () { run('download'); });
            U.$('trUploadBtn').addEventListener('click', function () { run('upload'); });
            U.$('trResetState').addEventListener('click', function () {
                if (!confirm('清空上传去重记录？下次上传会重新上传所有匹配文件。')) return;
                TR.services.task.resetState().then(function (resp) {
                    U.toast((resp && resp.message) || '已重置');
                    loadJobs();
                });
            });
            loadJobs();
            if (timer) clearInterval(timer);
            timer = setInterval(function () {
                if (TR.store.get('view') === 'jobs') loadJobs();
            }, 5000);
        },

        loadJobs: loadJobs,
        renderJobs: renderJobs
    };
})(window);
