(function () {
    'use strict';

    var API = '/zlang/api';
    var state = { examples: [], source: '', view: 'source', auto: true, timer: null, expanded: {} };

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
                if (state.view === 'runtime') { loadRuntime(); startAuto(); }
                else { stopAuto(); }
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

        $('btnRefreshRuntime').addEventListener('click', loadRuntime);
        $('btnToggleAuto').addEventListener('click', function () {
            state.auto = !state.auto;
            syncAutoButton();
            if (state.auto && state.view === 'runtime') startAuto(); else stopAuto();
        });
        $('btnApplyLimit').addEventListener('click', function () {
            var v = parseInt($('classLimit').value, 10);
            if (isNaN(v) || v < 0) v = 0;
            api('/limit', { method: 'POST', body: { limit: v } }).then(function (data) {
                $('runtimeStatus').textContent = '类上限已设为 ' + (data.classLimit || '不限')
                    + ' · 当前 ' + data.classCount + ' 个类';
                loadRuntime();
            }).catch(showError);
        });
        $('btnClearRuntimeLog').addEventListener('click', function () {
            $('runtimeLog').innerHTML = '<div class="zl-empty">日志已清空（引擎内部记录不受影响）</div>';
        });
        window.addEventListener('beforeunload', stopAuto);
    }

    function startAuto() {
        if (!state.auto || state.timer) return;
        state.timer = setInterval(loadRuntime, 2000);
    }

    function stopAuto() {
        if (state.timer) { clearInterval(state.timer); state.timer = null; }
    }

    function syncAutoButton() {
        $('btnToggleAuto').textContent = state.auto ? '自动刷新 开' : '自动刷新 关';
        $('btnToggleAuto').classList.toggle('primary', state.auto);
    }

    function loadRuntime() {
        return api('/runtime').then(function (data) {
            renderRuntime(data);
            return data;
        }).catch(function (e) { $('runtimeStatus').textContent = '读取运行态失败：' + e.message; });
    }

    function renderRuntime(data) {
        var sql = data.sqlEngine || {}, src = data.sourceEngine || {};
        var at = new Date(data.at || Date.now());
        var clock = pad(at.getHours()) + ':' + pad(at.getMinutes()) + ':' + pad(at.getSeconds());

        var stats = [
            ['类', sql.classCount || 0],
            ['实例', sql.objectCount || 0],
            ['类上限', (sql.classLimit || 0) === 0 ? '不限' : sql.classLimit],
            ['SQL日志序号', sql.logSeq == null ? '—' : sql.logSeq],
            ['源码类', src.classes || 0],
            ['活对象', src.liveObjects || 0]
        ];
        $('runtimeStats').innerHTML = stats.map(function (s) {
            return '<div class="zl-stat"><span class="zl-stat-k">' + esc(s[0]) + '</span>'
                + '<span class="zl-stat-v">' + esc(String(s[1])) + '</span></div>';
        }).join('') + '<div class="zl-stat zl-stat-weak"><span class="zl-stat-k">刷新</span>'
            + '<span class="zl-stat-v">' + clock + '</span></div>';

        if (!$('classLimit').value || $('classLimit').value === '0') {
            $('classLimit').value = sql.classLimit || 0;
        }

        var classes = sql.classes || [];
        if (!classes.length) {
            $('runtimeClasses').innerHTML = '<div class="zl-empty">还没有类。在 SQL 控制台执行 CREATE CLASS 后会实时出现在这里。</div>';
        } else {
            $('runtimeClasses').innerHTML = classes.map(function (c) {
                var open = !!state.expanded[c.name];
                var fields = (c.fields || []).map(function (f) {
                    return '<span class="zl-rt-field" title="字段默认值（实例当前值展开类查看）">'
                        + esc(f.name) + '<i>' + esc(f.type) + '</i> 默认 ' + esc(f.default) + '</span>';
                }).join('');
                var body = '';
                if (open) {
                    var rows = c.objects || [];
                    body = '<div class="zl-rt-inst">' + (rows.length
                        ? '<table class="zl-table"><thead><tr><th>OID</th>'
                            + Object.keys(rows[0].values || {}).map(function (k) { return '<th>' + esc(k) + '</th>'; }).join('')
                            + '</tr></thead><tbody>' + rows.map(function (o) {
                                return '<tr><td>' + esc(o.oid) + '</td>'
                                    + Object.keys(rows[0].values || {}).map(function (k) {
                                        return '<td>' + esc(String(o.values[k] == null ? '' : o.values[k])) + '</td>';
                                    }).join('') + '</tr>';
                            }).join('') + '</tbody></table>' + (c.truncated ? '<div class="zl-empty">实例过多，仅显示前 50 条</div>' : '')
                        : '<div class="zl-empty">该类暂无实例</div>') + '</div>';
                }
                return '<div class="zl-rt-class' + (open ? ' open' : '') + '" data-name="' + esc(c.name) + '">'
                    + '<div class="zl-rt-head">'
                    + '<span class="zl-rt-caret">' + (open ? '▾' : '▸') + '</span>'
                    + '<span class="zl-rt-name">' + esc(c.name) + '</span>'
                    + '<span class="zl-rt-badge">v' + esc(String(c.version)) + '</span>'
                    + '<span class="zl-rt-badge">' + esc(String(c.instances)) + ' 实例</span>'
                    + '<span class="zl-rt-badge weak">' + esc(String(c.methods)) + ' 方法</span>'
                    + '</div>'
                    + (fields ? '<div class="zl-rt-fields">' + fields + '</div>' : '')
                    + body + '</div>';
            }).join('');
            Array.prototype.forEach.call($('runtimeClasses').querySelectorAll('.zl-rt-head'), function (h) {
                h.addEventListener('click', function () {
                    var box = h.parentNode;
                    var name = box.getAttribute('data-name');
                    state.expanded[name] = !state.expanded[name];
                    box.classList.toggle('open', !!state.expanded[name]);
                    box.querySelector('.zl-rt-caret').textContent = state.expanded[name] ? '▾' : '▸';
                    loadRuntime();
                });
            });
        }

        var logLines = [];
        (src.output || []).forEach(function (l) { logLines.push('[源码] ' + l); });
        (sql.history || []).forEach(function (h) {
            var isRun = /^\s*run\b/i.test(h.sql || '');
            var tag = isRun ? (h.ok ? 'RUN ' : 'RUN✗') : (h.ok ? 'SQL ' : 'SQL✗');
            var line = '[' + tag + '] ' + short(h.sql, 72);
            if (h.message) line += ' · ' + h.message;
            if (h.error) line += ' · ' + h.error;
            logLines.push(line);
            if (isRun && h.rows && h.rows.length) {
                h.rows.forEach(function (row) {
                    var parts = [];
                    Object.keys(row).forEach(function (k) { parts.push(k + '=' + (row[k] == null ? '' : row[k])); });
                    logLines.push('    ' + parts.join(' '));
                });
            }
        });
        $('runtimeLog').innerHTML = logLines.length
            ? logLines.slice(-40).map(function (l) { return '<div class="zl-line">' + esc(l) + '</div>'; }).join('')
            : '<div class="zl-empty">引擎每次执行都会刷新这里的日志</div>';

        $('runtimeStatus').textContent = '运行态 · 类 ' + (sql.classCount || 0) + ' / 实例 ' + (sql.objectCount || 0)
            + (src.lastError ? ' · 上次错误：' + src.lastError : '') + ' · ' + clock;
        syncAutoButton();
    }

    function pad(n) { return n < 10 ? '0' + n : String(n); }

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
    function short(s, n) { n = n || 300; return s && s.length > n ? s.substring(0, n) + '…' : s; }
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
