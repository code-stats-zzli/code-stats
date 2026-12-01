(function () {
    'use strict';
    var $ = function (id) { return document.getElementById(id); };
    var state = { users: [], roles: [], config: null, current: null };

    function esc(s) {
        return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
            return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
        });
    }
    function json(body) {
        return { 'Content-Type': 'application/json', body: JSON.stringify(body || {}) };
    }
    function request(path, options) {
        return window.Auth.apiFetch(path, options).then(function (r) {
            return r.json().catch(function () { return {}; }).then(function (d) {
                return { status: r.status, data: d };
            });
        });
    }
    function message(text, kind) {
        var el = $('umMessage');
        el.textContent = text || '';
        el.className = 'um-panel-foot' + (kind ? ' ' + kind : '');
    }
    function time(ts) {
        if (!ts) return '—';
        var d = new Date(ts);
        return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0')
            + '-' + String(d.getDate()).padStart(2, '0') + ' '
            + String(d.getHours()).padStart(2, '0') + ':' + String(d.getMinutes()).padStart(2, '0');
    }
    function roleLabel(code) {
        for (var i = 0; i < state.roles.length; i++) {
            if (state.roles[i].code === code) return state.roles[i].name;
        }
        return code || '普通用户';
    }

    function renderUsers() {
        var body = $('umTableBody');
        if (!state.users.length) {
            body.innerHTML = '<tr><td colspan="7" class="um-empty">暂无用户</td></tr>';
            return;
        }
        body.innerHTML = state.users.map(function (u) {
            var cls = 'um-tag role-' + esc(u.role);
            return '<tr>'
                + '<td><b>' + esc(u.username) + '</b></td>'
                + '<td>' + esc(u.displayName) + '</td>'
                + '<td><span class="' + cls + '">' + esc(u.roleName || roleLabel(u.role)) + '</span></td>'
                + '<td><span class="um-dot ' + (u.enabled ? 'on' : '') + '"></span>' + (u.enabled ? '启用' : '停用') + '</td>'
                + '<td>' + (u.noPassword ? '无需密码' : 'MD5 已设置') + '</td>'
                + '<td>' + time(u.updatedAt) + '</td>'
                + '<td><div class="um-row-actions">'
                + '<button class="um-btn" data-edit="' + esc(u.id) + '">编辑</button>'
                + '<button class="um-btn danger" data-del="' + esc(u.id) + '">删除</button>'
                + '</div></td></tr>';
        }).join('');

        body.querySelectorAll('[data-edit]').forEach(function (b) {
            b.addEventListener('click', function () {
                var u = state.users.filter(function (x) { return x.id === b.getAttribute('data-edit'); })[0];
                if (u) fillUser(u);
            });
        });
        body.querySelectorAll('[data-del]').forEach(function (b) {
            b.addEventListener('click', function () {
                var id = b.getAttribute('data-del');
                var u = state.users.filter(function (x) { return x.id === id; })[0];
                if (!u) return;
                if (!window.confirm('确认删除用户「' + u.username + '」？此操作不可恢复。')) return;
                request('/auth/api/user/delete', { method: 'POST', headers: json({ id: id }) })
                    .then(function (out) {
                        message(out.data.success ? '已删除用户 ' + u.username : (out.data.error || '删除失败'),
                            out.data.success ? 'ok' : 'err');
                        return loadAll();
                    })
                    .catch(function (e) { message('删除失败：' + e.message, 'err'); });
            });
        });
    }

    function fillRoles() {
        $('umRole').innerHTML = state.roles.map(function (r) {
            return '<option value="' + esc(r.code) + '">' + esc(r.name) + '</option>';
        }).join('');
        $('umRole').addEventListener('change', updateRoleHint);
    }
    function updateRoleHint() {
        var role = $('umRole').value;
        var r = state.roles.filter(function (x) { return x.code === role; })[0];
        $('umRoleHint').textContent = r ? r.description : '';
    }

    function fillUser(u) {
        $('umId').value = u.id || '';
        $('umUsername').value = u.username || '';
        $('umDisplayName').value = u.displayName || '';
        $('umRole').value = u.role || 'USER';
        $('umDescription').value = u.description || '';
        $('umEnabled').checked = !!u.enabled;
        $('umPassword').value = '';
        $('umFormTitle').textContent = '编辑：' + u.username;
        updateRoleHint();
        $('umUsername').focus();
    }
    function resetForm() {
        $('umId').value = '';
        $('umUsername').value = '';
        $('umDisplayName').value = '';
        $('umRole').value = 'USER';
        $('umDescription').value = '';
        $('umEnabled').checked = true;
        $('umPassword').value = '';
        $('umFormTitle').textContent = '新增用户';
        updateRoleHint();
    }

    function renderConfig() {
        var c = state.config;
        if (!c) return;
        $('umAuthEnabled').checked = !!c.enabled;
        $('umRuntimeMode').value = c.runtimeMode === 'deploy' ? 'deploy' : 'dev';
        $('umAuthMode').value = c.mode === 'cookie' ? 'cookie' : 'token';
        $('umTokenName').value = c.tokenName || 'omniToken';
        $('umTtl').value = c.ttlSeconds || 7200;
        $('umDevNoPass').checked = !!c.developerNoPassword;
        var runtime = c.runtimeMode === 'deploy' ? '部署模式' : '开发模式';
        var access = c.enabled
            ? (runtime + ' · ' + (c.mode === 'cookie' ? 'HttpOnly Cookie' : '请求头 Token') + ' · ' + c.tokenName)
            : '认证已关闭（任意页面可直接访问）';
        $('umAccessHint').textContent = access;
        $('umConfigHint').textContent = '当前生效方式：' + access;
    }

    function renderCurrent() {
        var d = state.current;
        if (!d || !d.user) { $('umCurrent').textContent = '未登录'; return; }
        $('umCurrent').textContent = d.user.displayName + '（' + d.user.roleName + '）';
    }

    function loadAll() {
        return Promise.all([
            request('/auth/api/users'),
            request('/auth/api/roles'),
            request('/auth/api/config'),
            request('/auth/api/current')
        ]).then(function (out) {
            if (out.some(function (x) { return x.status === 401; })) {
                window.location.href = window.apiUrl('/login/index.html') + '?redirect='
                    + encodeURIComponent(location.pathname + location.search);
                return;
            }
            state.users = (out[0].data && out[0].data.users) || [];
            state.roles = (out[1].data && out[1].data.roles) || [];
            state.config = (out[2].data && out[2].data.config) || null;
            state.current = out[3].data || null;
            renderUsers();
            renderConfig();
            renderCurrent();
        }).catch(function (e) { message('加载失败：' + e.message, 'err'); });
    }

    $('umUserForm').addEventListener('submit', function (e) {
        e.preventDefault();
        var payload = {
            id: $('umId').value.trim(),
            username: $('umUsername').value.trim(),
            displayName: $('umDisplayName').value.trim(),
            role: $('umRole').value,
            description: $('umDescription').value.trim(),
            enabled: $('umEnabled').checked,
            newPassword: $('umPassword').value
        };
        request('/auth/api/user/save', { method: 'POST', headers: json(payload) })
            .then(function (out) {
                if (!out.data.success) { message(out.data.error || '保存失败', 'err'); return; }
                message('已保存用户 ' + payload.username, 'ok');
                resetForm();
                return loadAll();
            })
            .catch(function (err) { message('保存失败：' + err.message, 'err'); });
    });

    $('umConfigForm').addEventListener('submit', function (e) {
        e.preventDefault();
        var payload = {
            enabled: $('umAuthEnabled').checked,
            runtimeMode: $('umRuntimeMode').value,
            mode: $('umAuthMode').value,
            tokenName: $('umTokenName').value.trim() || 'omniToken',
            ttlSeconds: parseInt($('umTtl').value, 10) || 7200,
            developerNoPassword: $('umDevNoPass').checked
        };
        request('/auth/api/config/save', { method: 'POST', headers: json(payload) })
            .then(function (out) {
                if (!out.data.success) { message(out.data.error || '配置保存失败', 'err'); return; }
                state.config = out.data.config;
                window.Auth.apiFetch('/auth/api/current')
                    .then(function (r) { return r.json(); })
                    .then(function (d) { if (d && d.tokenName) localStorage.setItem('omni.auth.tokenName', d.tokenName); })
                    .catch(function () { });
                return loadAll().then(function () {
                    message('认证配置已保存到 application.properties', 'ok');
                });
            })
            .catch(function (err) { message('配置保存失败：' + err.message, 'err'); });
    });

    $('umNewBtn').addEventListener('click', resetForm);
    $('umResetBtn').addEventListener('click', resetForm);
    $('umRefreshBtn').addEventListener('click', function () { loadAll(); });
    $('umLogoutBtn').addEventListener('click', function () {
        request('/auth/api/logout', { method: 'POST', headers: json({}) }).catch(function () { })
            .then(function () {
                window.Auth.clear();
                window.location.href = window.apiUrl('/login/index.html');
            });
    });

    window.Auth.require().then(function () { loadAll(); });
})();
