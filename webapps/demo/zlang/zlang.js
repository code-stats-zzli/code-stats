(function () {
    'use strict';

    var API = '/zlang/api';
    var state = { examples: [], source: '', view: 'source' };

    function $(id) { return document.getElementById(id); }

    function api(path, options) {
        options = options || {};
        var init = { method: options.method || 'GET', headers: { 'Accept': 'application/json' } };
        if (options.body) {
            init.headers['Content-Type'] = 'application/json';
            init.body = JSON.stringify(options.body);
        }
        var request = (window.Auth && typeof window.Auth.apiFetch === 'function')
            ? window.Auth.apiFetch(API + path, init)
            : fetch((window.apiUrl ? window.apiUrl(API + path) : '/omni' + API + path), init);
        return request.then(function (r) {
            if (!r.ok) throw new Error('HTTP ' + r.status);
            return r.json();
        }).then(function (json) {
            if (!json.success) throw new Error(json.error || '请求失败');
            return json.data;
        });
    }

    function init() {
        bindEvents();
        loadOverview();
    }

    function bindEvents() {
        $('btnRefresh').addEventListener('click', loadOverview);
        $('btnToggleIntro').addEventListener('click', function () {
            var body = $('introBody');
            body.classList.toggle('collapsed');
            $('btnToggleIntro').textContent = body.classList.contains('collapsed') ? '展开' : '收起';
        });

        Array.prototype.forEach.call(document.querySelectorAll('.zl-tab'), function (btn) {
            btn.addEventListener('click', function () {
                state.view = btn.getAttribute('data-view');
                Array.prototype.forEach.call(document.querySelectorAll('.zl-tab'), function (b) {
                    b.classList.toggle('active', b === btn);
                });
                Array.prototype.forEach.call(document.querySelectorAll('.zl-view'), function (v) {
                    v.classList.toggle('active', v.id === 'view-' + state.view);
                });
            });
        });

        $('sourceExamples').addEventListener('change', function (e) {
            var ex = findExample(e.target.value);
            if (ex && ex.kind === 'source') { $('sourceEditor').value = ex.content; e.target.value = ''; }
        });
        $('sqlExamples').addEventListener('change', function (e) {
            var ex = findExample(e.target.value);
            if (ex && ex.kind === 'sql') { $('sqlEditor').value = ex.content; e.target.value = ''; }
        });

        $('btnResetSource').addEventListener('click', function () {
            api('/reset', { method: 'POST', body: {} }).then(function (data) {
                return api('/source').then(function (s) { $('sourceEditor').value = s.source; return data; });
            }).then(function (data) {
                renderSourceOutput(data.output || []);
                $('sourceStatus').textContent = '已重置为内置示例';
            }).catch(showError);
        });
        $('btnLoadSource').addEventListener('click', function () {
            api('/load', { method: 'POST', body: { source: $('sourceEditor').value } }).then(function (data) {
                renderSourceOutput(data.output || []);
                $('sourceStatus').textContent = '已加载：' + data.functions + ' 函数 / ' + data.classes + ' 类（reload ' + data.reloadCount + '）';
            }).catch(function (e) { $('sourceStatus').textContent = '加载失败：' + e.message; });
        });
        $('btnRunSource').addEventListener('click', runSource);
        $('sourceEditor').addEventListener('keydown', function (e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); runSource(); }
        });
        $('btnInvoke').addEventListener('click', function () {
            var name = $('invokeName').value.trim();
            if (!name) { toast('请填写函数名'); return; }
            var args = $('invokeArgs').value.split(',').map(function (s) { return s.trim(); })
                .filter(function (s) { return s.length > 0; })
                .map(function (s) { return isNaN(Number(s)) ? s : Number(s); });
            api('/invoke', { method: 'POST', body: { name: name, args: args } }).then(function (data) {
                renderSourceOutput((data.output || []).concat(['=> ' + (data.return == null ? 'null' : data.return)]));
                $('sourceStatus').textContent = 'invoke ' + name + '(' + args.join(',') + ') 完成';
            }).catch(function (e) { $('sourceStatus').textContent = 'invoke 失败：' + e.message; });
        });
        $('btnClearSourceOut').addEventListener('click', function () {
            $('sourceOutput').innerHTML = '<div class="zl-empty">运行源码后，print 输出显示在这里</div>';
        });

        $('btnRunSql').addEventListener('click', runSql);
        $('sqlEditor').addEventListener('keydown', function (e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); runSql(); }
        });
        $('btnCheckpoint').addEventListener('click', function () {
            api('/checkpoint', { method: 'POST', body: {} }).then(function (data) {
                $('sqlStatus').textContent = data.ok ? ('已落盘：' + (data.message || 'OK')) : ('落盘失败：' + data.error);
            }).catch(showError);
        });
        $('btnClearSqlOut').addEventListener('click', function () {
            $('sqlOutput').innerHTML = '<div class="zl-empty">执行 SQL 后，逐条结果显示在这里</div>';
        });
    }

    function findExample(id) {
        for (var i = 0; i < state.examples.length; i++) {
            if (state.examples[i].id === id) return state.examples[i];
        }
        return null;
    }

    function loadOverview() {
        return api('/overview').then(function (data) {
            state.examples = data.examples || [];
            fillExamples('sourceExamples', 'source');
            fillExamples('sqlExamples', 'sql');
            var src = data.sourceEngine || {};
            var sql = data.sqlEngine || {};
            $('engineBadge').textContent = '源码引擎 ' + (src.loaded ? '已加载' : '未加载')
                + ' · SQL 引擎 ' + (sql.open ? '就绪' : '待初始化');
            $('sourceStatus').textContent = src.lastRun
                ? ('上次运行：' + src.lastRun + (src.lastError ? ' · ' + src.lastError : ''))
                : '—';
            renderHistory(sql.history || []);
            if (!$('sourceEditor').value) return api('/source').then(function (s) { $('sourceEditor').value = s.source; });
        }).catch(showError);
    }

    function fillExamples(id, kind) {
        var sel = $(id);
        sel.innerHTML = '<option value="">加载示例…</option>';
        state.examples.filter(function (e) { return e.kind === kind; }).forEach(function (e) {
            var opt = document.createElement('option');
            opt.value = e.id; opt.textContent = e.title;
            sel.appendChild(opt);
        });
    }

    function runSource() {
        $('sourceOutput').innerHTML = '<div class="zl-empty">运行中…</div>';
        api('/execute', { method: 'POST', body: { source: $('sourceEditor').value } }).then(function (data) {
            renderSourceOutput(data.output || []);
            $('sourceStatus').textContent = '运行完成' + (data.return ? ' · 返回 ' + data.return : '');
        }).catch(function (e) {
            $('sourceOutput').innerHTML = '<div class="zl-line err">' + esc(e.message) + '</div>';
            $('sourceStatus').textContent = '运行失败：' + e.message;
        });
    }

    function renderSourceOutput(lines) {
        $('sourceOutput').innerHTML = lines.length
            ? lines.map(function (l) { return '<div class="zl-line">' + esc(String(l)) + '</div>'; }).join('')
            : '<div class="zl-empty">（无输出）</div>';
    }

    function runSql() {
        $('sqlOutput').innerHTML = '<div class="zl-empty">执行中…</div>';
        api('/sql', { method: 'POST', body: { sql: $('sqlEditor').value } }).then(function (data) {
            var html = '';
            data.forEach(function (r) {
                html += '<div class="zl-result">';
                html += '<div class="zl-result-head">' + (r.ok ? '✓' : '✗') + ' ' + esc(r.command)
                    + (r.message ? ' · ' + esc(r.message) : '') + '</div>';
                if (!r.ok) html += '<div class="zl-line err">' + esc(r.error || '执行失败') + '</div>';
                if ((r.rows || []).length) {
                    var keys = Object.keys(r.rows[0]);
                    html += '<table class="zl-table"><thead><tr>' + keys.map(function (k) {
                        return '<th>' + esc(k) + '</th>';
                    }).join('') + '</tr></thead><tbody>' + r.rows.map(function (row) {
                        return '<tr>' + keys.map(function (k) {
                            return '<td>' + esc(short(String(row[k] == null ? '' : row[k]))) + '</td>';
                        }).join('') + '</tr>';
                    }).join('') + '</tbody></table>';
                }
                html += '</div>';
            });
            $('sqlOutput').innerHTML = html || '<div class="zl-empty">（无结果）</div>';
            $('sqlStatus').textContent = '执行 ' + data.length + ' 条，成功 '
                + data.filter(function (r) { return r.ok; }).length + ' 条';
            return loadOverview();
        }).catch(function (e) {
            $('sqlOutput').innerHTML = '<div class="zl-line err">' + esc(e.message) + '</div>';
            $('sqlStatus').textContent = '执行失败：' + e.message;
        });
    }

    function renderHistory(list) {
        $('sqlHistory').innerHTML = '<div class="zl-history-head">最近执行</div>' + (list.length
            ? list.map(function (h) {
                return '<div class="zl-history-item' + (h.ok ? '' : ' err') + '" title="' + esc(h.sql) + '">'
                    + esc(h.sql) + '</div>';
            }).join('')
            : '<div class="zl-history-item">暂无记录</div>');
        Array.prototype.forEach.call($('sqlHistory').querySelectorAll('.zl-history-item'), function (item) {
            item.addEventListener('click', function () {
                if (item.title) { $('sqlEditor').value = item.title; state.view = 'sql'; }
            });
        });
    }

    function esc(s) {
        return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
            .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }
    function short(s) { return s && s.length > 300 ? s.substring(0, 300) + '…' : s; }
    function showError(e) { console.error(e); toast('错误：' + e.message); }
    function toast(msg) {
        var el = document.createElement('div');
        el.style.cssText = 'position:fixed;right:20px;bottom:20px;background:#1f2329;color:#fff;'
            + 'padding:10px 16px;border-radius:6px;z-index:2000;font-size:12px;';
        el.textContent = msg;
        document.body.appendChild(el);
        setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 2600);
    }

    init();
})();
