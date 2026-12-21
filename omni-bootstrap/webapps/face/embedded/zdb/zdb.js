(function () {
    'use strict';

    var API = '/zdb/api';
    var state = {
        tables: [],
        group: null,
        table: null,
        idField: 'id',
        keys: [],
        rows: [],
        total: 0,
        offset: 0,
        limit: 500,
        filter: '',
        view: 'data',
        editing: null
    };

    function $(id) { return document.getElementById(id); }

    function api(path, options) {
        options = options || {};
        var init = {
            method: options.method || 'GET',
            headers: { 'Accept': 'application/json' }
        };
        if (options.body) {
            init.headers['Content-Type'] = 'application/json';
            init.body = JSON.stringify(options.body);
        }
        // 优先复用全局鉴权封装（自动带 context path + token）；独立打开时回退原生 fetch。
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

    // ===== 初始化 =====

    function init() {
        bindEvents();
        loadOverview();
    }

    function bindEvents() {
        $('btnRefresh').addEventListener('click', loadOverview);
        $('btnPersist').addEventListener('click', function () {
            api('/persist', { method: 'POST' }).then(function () {
                toast('已持久化到磁盘');
                loadOverview();
            }).catch(showError);
        });
        $('btnToggleIntro').addEventListener('click', function () {
            var body = $('introBody');
            body.classList.toggle('collapsed');
            $('btnToggleIntro').textContent = body.classList.contains('collapsed') ? '展开' : '收起';
        });

        Array.prototype.forEach.call(document.querySelectorAll('.zdb-tab'), function (btn) {
            btn.addEventListener('click', function () {
                state.view = btn.getAttribute('data-view');
                Array.prototype.forEach.call(document.querySelectorAll('.zdb-tab'), function (b) {
                    b.classList.toggle('active', b === btn);
                });
                Array.prototype.forEach.call(document.querySelectorAll('.zdb-view'), function (v) {
                    v.classList.toggle('active', v.id === 'view-' + state.view);
                });
                if (state.view === 'config') loadConfig();
                if (state.view === 'sql') renderHistory();
            });
        });

        $('rowFilter').addEventListener('input', function (e) {
            state.filter = e.target.value.trim();
            state.offset = 0;
            renderData();
        });
        $('btnPrev').addEventListener('click', function () {
            if (state.offset >= state.limit) { state.offset -= state.limit; loadRows(); }
        });
        $('btnNext').addEventListener('click', function () {
            if (state.offset + state.limit < state.total) { state.offset += state.limit; loadRows(); }
        });
        $('btnAddRow').addEventListener('click', function () { openEditor(null); });

        $('btnRunSql').addEventListener('click', runSql);
        $('sqlInput').addEventListener('keydown', function (e) {
            if (e.ctrlKey && e.key === 'Enter') { e.preventDefault(); runSql(); }
        });
        $('btnSqlExamples').addEventListener('click', function () {
            $('sqlInput').value = '-- 常用查询\nSELECT * FROM database__datasource_config;\nSELECT COUNT(*) FROM user__user;';
            $('sqlInput').focus();
        });

        $('btnCloseModal').addEventListener('click', closeEditor);
        $('btnCancelRow').addEventListener('click', closeEditor);
        $('btnSaveRow').addEventListener('click', saveRow);
    }

    function loadOverview() {
        return api('/overview').then(function (data) {
            state.tables = data.tables || [];
            var status = data.status || {};
            var enabled = !!status.enabled;
            $('backendBadge').textContent = enabled
                ? 'ZDB 内存库 · ' + (status.tableCount || 0) + ' 表 / ' + (status.rowCount || 0) + ' 行'
                : '磁盘模式（SQL/CRUD 不可用）';
            $('backendBadge').classList.toggle('off', !enabled);
            $('btnPersist').disabled = !enabled;
            $('tableCount').textContent = state.tables.length + ' 张';

            $('statusBox').innerHTML = enabled
                ? '数据库：<b>' + esc(status.database) + '</b><br>' +
                  '版本：<b>' + esc(status.version) + '</b><br>' +
                  '持久化周期：<b>' + esc(status.persistIntervalSeconds) + 's</b><br>' +
                  '上次持久化：<b>' + (status.lastPersistAt ? new Date(status.lastPersistAt).toLocaleString() : '未执行') + '</b>'
                : esc(status.hint || '未启用');

            renderTree();
            if (!state.table && state.tables.length) {
                selectTable(state.tables[0].group, state.tables[0].table, state.tables[0].idField);
            }
        }).catch(showError);
    }

    function renderTree() {
        var groups = {};
        state.tables.forEach(function (t) {
            (groups[t.group] = groups[t.group] || []).push(t);
        });
        var html = '';
        Object.keys(groups).forEach(function (g) {
            html += '<div class="zdb-group" data-group="' + esc(g) + '">';
            html += '<div class="zdb-group-title"><span>▾</span><span>' + esc(g) + '</span></div>';
            html += '<div class="zdb-group-items">';
            groups[g].forEach(function (t) {
                var active = t.group === state.group && t.table === state.table;
                html += '<div class="zdb-table-item' + (active ? ' active' : '') + '" ' +
                    'data-group="' + esc(t.group) + '" data-table="' + esc(t.table) + '" ' +
                    'data-idfield="' + esc(t.idField) + '">' +
                    '<span>' + esc(t.table) + '</span><span class="cnt">' + t.rowCount + '</span></div>';
            });
            html += '</div></div>';
        });
        $('tableTree').innerHTML = html || '<div class="zdb-empty">无表</div>';

        Array.prototype.forEach.call($('tableTree').querySelectorAll('.zdb-group-title'), function (title) {
            title.addEventListener('click', function () {
                title.parentNode.classList.toggle('collapsed');
                title.firstChild.textContent = title.parentNode.classList.contains('collapsed') ? '▸' : '▾';
            });
        });
        Array.prototype.forEach.call($('tableTree').querySelectorAll('.zdb-table-item'), function (item) {
            item.addEventListener('click', function () {
                selectTable(item.getAttribute('data-group'), item.getAttribute('data-table'), item.getAttribute('data-idfield'));
            });
        });
    }

    function selectTable(group, table, idField) {
        state.group = group;
        state.table = table;
        state.idField = idField || 'id';
        state.offset = 0;
        renderTree();
        loadRows();
    }

    function loadRows() {
        if (!state.group || !state.table) return;
        var qs = '?group=' + encodeURIComponent(state.group) + '&table=' + encodeURIComponent(state.table) +
            '&limit=' + state.limit + '&offset=' + state.offset;
        return api('/rows' + qs).then(function (data) {
            state.rows = data.rows || [];
            state.keys = data.keys || [];
            state.total = data.total || 0;
            $('crumb').textContent = state.group + ' / ' + state.table + '  （主键：' + state.idField + '）';
            renderData();
        }).catch(showError);
    }

    function filteredRows() {
        if (!state.filter) return state.rows;
        var f = state.filter.toLowerCase();
        return state.rows.filter(function (row) {
            return Object.keys(row).some(function (k) {
                return String(k).toLowerCase().indexOf(f) >= 0 ||
                    String(row[k]).toLowerCase().indexOf(f) >= 0;
            });
        });
    }

    function renderData() {
        var rows = filteredRows();
        var keys = state.keys.slice();
        if (state.editing && state.editing.row) {
            Object.keys(state.editing.row).forEach(function (k) { if (keys.indexOf(k) < 0) keys.push(k); });
        }
        if (!keys.length) {
            $('dataHead').innerHTML = '';
            $('dataBody').innerHTML = '';
            $('dataEmpty').style.display = 'block';
            $('dataEmpty').textContent = state.table ? '该表暂无数据' : '左侧选择一张表查看数据';
            $('rowSummary').textContent = '—';
            return;
        }
        $('dataEmpty').style.display = 'none';
        $('dataHead').innerHTML = '<tr>' + keys.map(function (k) {
            return '<th>' + esc(k) + '</th>';
        }).join('') + '<th>操作</th></tr>';

        $('dataBody').innerHTML = rows.map(function (row, idx) {
            return '<tr>' + keys.map(function (k) {
                return '<td title="' + esc(String(row[k])) + '">' + esc(short(String(row[k]))) + '</td>';
            }).join('') + '<td class="zdb-ops">' +
                '<button class="zdb-btn small" data-edit="' + idx + '">编辑</button>' +
                '<button class="zdb-btn small" data-del="' + idx + '">删除</button></td></tr>';
        }).join('');

        Array.prototype.forEach.call($('dataBody').querySelectorAll('[data-edit]'), function (btn) {
            btn.addEventListener('click', function () { openEditor(rows[Number(btn.getAttribute('data-edit'))]); });
        });
        Array.prototype.forEach.call($('dataBody').querySelectorAll('[data-del]'), function (btn) {
            btn.addEventListener('click', function () { deleteRow(rows[Number(btn.getAttribute('data-del'))]); });
        });
        $('rowSummary').textContent = '显示 ' + rows.length + ' / ' + state.total + ' 行' +
            (state.filter ? '（已过滤）' : '');
    }

    // ===== 增删改 =====

    function openEditor(row) {
        state.editing = { original: row, row: row ? JSON.parse(JSON.stringify(row)) : {} };
        $('modalTitle').textContent = row ? '编辑行' : '新增行';
        $('modalError').textContent = '';
        var keys = state.keys.slice();
        Object.keys(state.editing.row).forEach(function (k) { if (keys.indexOf(k) < 0) keys.push(k); });
        if (!row) keys = [state.idField];

        $('modalBody').innerHTML = keys.map(function (k) {
            var value = state.editing.row[k];
            var isObj = value !== null && typeof value === 'object';
            var text = isObj ? JSON.stringify(value, null, 2) : (value == null ? '' : String(value));
            return '<div class="zdb-field"><label>' + esc(k) + '</label>' +
                '<textarea data-key="' + esc(k) + '" rows="' + (isObj ? 4 : 1) + '">' + esc(text) + '</textarea></div>';
        }).join('');
        $('rowModal').classList.add('show');
    }

    function closeEditor() {
        state.editing = null;
        $('rowModal').classList.remove('show');
    }

    function saveRow() {
        if (!state.editing) return;
        var row = {};
        Array.prototype.forEach.call($('modalBody').querySelectorAll('textarea[data-key]'), function (ta) {
            var key = ta.getAttribute('data-key');
            var raw = ta.value.trim();
            if (raw === '') { row[key] = ''; return; }
            try { row[key] = JSON.parse(raw); }
            catch (e) { row[key] = raw; }
        });
        var id = row[state.idField];
        if (id === undefined || id === '' || id === null) {
            $('modalError').textContent = '必须填写主键：' + state.idField;
            return;
        }
        api('/save', {
            method: 'POST',
            body: { group: state.group, table: state.table, idField: state.idField, row: row }
        }).then(function () {
            closeEditor();
            return loadRows();
        }).then(function () {
            return loadOverview();
        }).catch(function (e) { $('modalError').textContent = e.message; });
    }

    function deleteRow(row) {
        var id = row[state.idField];
        if (id === undefined || id === null) { showError(new Error('该行缺少主键字段 ' + state.idField)); return; }
        if (!window.confirm('确认删除 ' + state.table + ' 中 id = ' + id + ' 的行？')) return;
        api('/delete', {
            method: 'POST',
            body: { group: state.group, table: state.table, idField: state.idField, id: id }
        }).then(function () { return loadRows(); }).then(function () {
            return loadOverview();
        }).catch(showError);
    }

    // ===== SQL =====

    function runSql() {
        var sql = $('sqlInput').value;
        if (!sql.trim()) return;
        $('sqlOutput').innerHTML = '<div class="zdb-empty">执行中…</div>';
        api('/sql', { method: 'POST', body: { sql: sql } }).then(function (data) {
            var html = '';
            (data.results || []).forEach(function (r, i) {
                html += '<div class="zdb-sql-result"><div class="zdb-sql-result-head">结果 ' + (i + 1) +
                    ' · ' + r.type + ' · ' + (r.type === 'update'
                    ? r.updateCount + ' 行受影响' : r.rowCount + ' 行') + '</div>';
                if (r.type === 'select' && (r.columns || []).length) {
                    html += '<table class="zdb-table"><thead><tr>' +
                        r.columns.map(function (c) { return '<th>' + esc(c) + '</th>'; }).join('') +
                        '</tr></thead><tbody>' +
                        (r.rows || []).map(function (cells) {
                            return '<tr>' + cells.map(function (c) {
                                return '<td>' + esc(short(String(c))) + '</td>';
                            }).join('') + '</tr>';
                        }).join('') + '</tbody></table>';
                }
                html += '</div>';
            });
            html += '<div class="zdb-sql-result-head">耗时 ' + data.elapsedMs + ' ms</div>';
            $('sqlOutput').innerHTML = html || '<div class="zdb-empty">无结果</div>';
            renderHistory();
            loadOverview();
        }).catch(function (e) {
            $('sqlOutput').innerHTML = '<div class="zdb-sql-error">' + esc(e.message) + '</div>';
        });
    }

    function renderHistory() {
        api('/overview').then(function (data) {
            var history = data.history || [];
            $('sqlHistory').innerHTML = history.map(function (h) {
                return '<div class="zdb-history-item" title="' + esc(h.sql) + '">' + esc(h.sql) + '</div>';
            }).join('') || '<div class="zdb-history-item">暂无记录</div>';
            Array.prototype.forEach.call($('sqlHistory').querySelectorAll('.zdb-history-item'), function (item) {
                item.addEventListener('click', function () {
                    if (item.title) $('sqlInput').value = item.title;
                });
            });
        }).catch(function () { });
    }

    // ===== 配置 =====

    function loadConfig() {
        api('/config').then(function (cfg) {
            function rows(obj, prefix) {
                return Object.keys(obj).map(function (k) {
                    var v = obj[k];
                    var key = prefix ? prefix + '.' + k : k;
                    if (v && typeof v === 'object' && !Array.isArray(v)) return rows(v, key);
                    return '<div class="zdb-config-row"><span class="zdb-config-key">' + esc(key) +
                        '</span><span class="zdb-config-val">' + esc(JSON.stringify(v)) + '</span></div>';
                }).join('');
            }
            $('configBox').innerHTML = rows(cfg, '');
        }).catch(function (e) { $('configBox').textContent = e.message; });
    }

    // ===== 工具 =====

    function esc(s) {
        return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
            .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }
    function short(s) { return s && s.length > 300 ? s.substring(0, 300) + '…' : s; }
    function showError(e) { console.error(e); toast('错误：' + e.message); }
    function toast(msg) {
        var el = document.createElement('div');
        el.style.cssText = 'position:fixed;right:20px;bottom:20px;background:#1f2329;color:#fff;' +
            'padding:10px 16px;border-radius:6px;z-index:2000;font-size:12px;';
        el.textContent = msg;
        document.body.appendChild(el);
        setTimeout(function () { el.parentNode.removeChild(el); }, 2600);
    }

    init();
})();
