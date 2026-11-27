/* 配置控制器：表单 <-> 配置对象 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    function setVal(id, v) {
        var el = U.$(id);
        if (el) el.value = (v === null || v === undefined) ? '' : v;
    }

    function setCheck(id, v) {
        var el = U.$(id);
        if (el) el.checked = !!v;
    }

    function fill(cfg) {
        var d = cfg.download || {}, up = cfg.upload || {}, em = up.email || {}, sc = cfg.schedule || {};
        setVal('cfgName', cfg.name);
        setVal('cfgConnector', cfg.connectorId || '');
        setVal('dlUrl', d.url);
        setVal('dlMethod', (d.method || 'GET').toUpperCase());
        setVal('dlParamPlacement', d.paramPlacement || 'body');
        setVal('dlFilename', d.filename);
        setVal('dlTokenPlacement', d.tokenPlacement || 'header');
        setVal('dlTokenName', d.tokenName || 'Authorization');
        setVal('dlTokenPrefix', d.tokenPrefix);
        setVal('dlToken', d.token);
        setVal('dlLoginUrl', d.loginUrl);
        setVal('dlLoginUser', d.loginUsername);
        setVal('dlLoginPass', d.loginPassword);
        setVal('dlTokenField', d.loginTokenField || 'token');
        setCheck('dlSubdir', d.subDirEnabled);
        setVal('dlTimeFormat', d.timeFormat || 'yyyyMMdd-HHmmss');
        setCheck('dlClean', d.cleanOldEnabled);
        setVal('dlKeepDays', d.keepDays || 7);
        renderParams('dlParams', d.params || []);
        renderHeaders('dlHeaders', d.headers || []);
        setVal('dlBodyType', d.bodyType || '');
        setVal('dlBodyRaw', d.bodyRaw || '');

        setMode(up.mode || 'HTTP');
        setVal('upUrl', up.url);
        setVal('upMethod', (up.method || 'POST').toUpperCase());
        setVal('upParamPlacement', up.paramPlacement || 'body');
        setVal('upFileField', up.fileField || 'file');
        setVal('upTokenPlacement', up.tokenPlacement || 'header');
        setVal('upTokenName', up.tokenName || 'Authorization');
        setVal('upTokenPrefix', up.tokenPrefix);
        setVal('upToken', up.token);
        setVal('upLoginUrl', up.loginUrl);
        setVal('upLoginUser', up.loginUsername);
        setVal('upLoginPass', up.loginPassword);
        setVal('upTokenField', up.loginTokenField || 'token');
        setCheck('upZip', up.zipEnabled);
        setVal('upZipPassword', up.zipPassword);
        setVal('upSplitMb', up.splitSizeMb || 0);
        setCheck('upSkipUploaded', up.skipUploaded);

        setVal('emHost', em.host);
        setVal('emPort', em.port || 465);
        setCheck('emSsl', em.ssl);
        setCheck('emStarttls', em.starttls);
        setVal('emUser', em.username);
        setVal('emPass', em.password);
        setVal('emFrom', em.from);
        setVal('emTo', em.to);
        setVal('emSubject', em.subject || '文件传输 {name}');
        setVal('emBody', em.body || '您好，附件为 {name}，请查收。');
        setVal('emMaxMb', em.maxAttachmentMb || 20);
        setCheck('emMerge', em.mergeBeforeSend);

        setCheck('schEnabled', sc.enabled);
        setVal('schInterval', sc.intervalMinutes || 30);
        setVal('schAction', sc.action || 'BOTH');
        setCheck('schConfirm', sc.requireConfirm);

        renderParams('upParams', up.params || []);
        renderHeaders('upHeaders', up.headers || []);
        renderRules(up.rules || []);
    }

    function setMode(mode) {
        var m = mode || 'HTTP';
        var radios = U.qsa('input[name="upMode"]');
        radios.forEach(function (r) { r.checked = (r.value === m); });
        var emailCard = U.$('upEmailCard');
        if (emailCard) emailCard.hidden = (m !== 'EMAIL');
        var httpCard = U.$('upHttpCard');
        if (httpCard) httpCard.hidden = (m === 'EMAIL');
    }

    function currentMode() {
        var checked = U.qsa('input[name="upMode"]').filter(function (r) { return r.checked; })[0];
        return checked ? checked.value : 'HTTP';
    }

    // ---------- 请求参数（默认写入请求体）----------
    function addParamRow(host, p) {
        var row = document.createElement('div');
        row.className = 'tr-param';
        row.innerHTML =
            '<label class="tr-check" title="启用"><input type="checkbox" class="param-enabled"></label>' +
            '<input type="text" class="tr-input param-name" placeholder="参数名">' +
            '<input type="text" class="tr-input param-value" placeholder="参数值">' +
            '<button type="button" class="tr-btn tr-btn-ghost tr-btn-sm param-del">删除</button>';
        row.querySelector('.param-enabled').checked = p.enabled !== false;
        row.querySelector('.param-name').value = p.name || '';
        row.querySelector('.param-value').value = (p.value === null || p.value === undefined) ? '' : p.value;
        row.querySelector('.param-del').addEventListener('click', function () { row.remove(); });
        host.appendChild(row);
    }

    function renderParams(hostId, params) {
        var host = U.$(hostId);
        if (!host) return;
        host.innerHTML = '';
        (params || []).forEach(function (p) { addParamRow(host, p); });
    }

    function collectParams(hostId) {
        var out = [];
        U.qsa('#' + hostId + ' .tr-param').forEach(function (row) {
            var nameEl = row.querySelector('.param-name');
            var name = nameEl ? nameEl.value.trim() : '';
            if (!name) return;
            var valEl = row.querySelector('.param-value');
            out.push({
                enabled: !!row.querySelector('.param-enabled').checked,
                name: name,
                value: valEl ? valEl.value : ''
            });
        });
        return out;
    }

    // ---------- 额外请求头 ----------
    function addHeaderRow(host, h) {
        var row = document.createElement('div');
        row.className = 'tr-param';
        row.innerHTML =
            '<label class="tr-check" title="启用"><input type="checkbox" class="header-enabled"></label>' +
            '<input type="text" class="tr-input header-name" placeholder="请求头名称">' +
            '<input type="text" class="tr-input header-value" placeholder="请求头值">' +
            '<button type="button" class="tr-btn tr-btn-ghost tr-btn-sm header-del">删除</button>';
        row.querySelector('.header-enabled').checked = h.enabled !== false;
        row.querySelector('.header-name').value = h.name || '';
        row.querySelector('.header-value').value = (h.value === null || h.value === undefined) ? '' : h.value;
        row.querySelector('.header-del').addEventListener('click', function () { row.remove(); });
        host.appendChild(row);
    }

    function renderHeaders(hostId, headers) {
        var host = U.$(hostId);
        if (!host) return;
        host.innerHTML = '';
        (headers || []).forEach(function (h) { addHeaderRow(host, h); });
    }

    function collectHeaders(hostId) {
        var out = [];
        U.qsa('#' + hostId + ' .tr-param').forEach(function (row) {
            var nameEl = row.querySelector('.header-name');
            var name = nameEl ? nameEl.value.trim() : '';
            if (!name) return;
            var valEl = row.querySelector('.header-value');
            out.push({
                enabled: !!row.querySelector('.header-enabled').checked,
                name: name,
                value: valEl ? valEl.value : ''
            });
        });
        return out;
    }

    function collectRules() {
        var rules = [];
        U.qsa('#trRuleList .tr-rule').forEach(function (row) {
            var enabled = row.querySelector('.rule-enabled');
            var dir = row.querySelector('.rule-dir');
            var patterns = row.querySelector('.rule-patterns');
            var recursive = row.querySelector('.rule-recursive');
            rules.push({
                enabled: !!(enabled && enabled.checked),
                dir: dir ? dir.value.trim() : '',
                patterns: patterns ? patterns.value.trim() : '*',
                recursive: !!(recursive && recursive.checked)
            });
        });
        return rules;
    }

    function collect() {
        // ★ 深拷贝：绝不原地修改 TR.store.configs 里的配置对象，
        //   否则编辑 A 会在保存前就污染内存中的 A，并被新建/复制/切换带进 B。
        var base = TR.store.get('config') || {};
        var cfg;
        try { cfg = JSON.parse(JSON.stringify(base)); } catch (e) { cfg = {}; }
        cfg.name = U.val('cfgName') || cfg.name || '';
        cfg.connectorId = U.val('cfgConnector') || '';
        cfg.workDirs = cfg.workDirs || [];
        cfg.download = {
            url: U.val('dlUrl'),
            method: (U.val('dlMethod') || 'GET').toUpperCase(),
            paramPlacement: U.val('dlParamPlacement') || 'body',
            params: collectParams('dlParams'),
            filename: U.val('dlFilename'),
            tokenPlacement: U.val('dlTokenPlacement') || 'header',
            tokenName: U.val('dlTokenName') || 'Authorization',
            tokenPrefix: U.raw('dlTokenPrefix'),
            token: U.val('dlToken'),
            loginUrl: U.val('dlLoginUrl'),
            loginUsername: U.val('dlLoginUser'),
            loginPassword: U.val('dlLoginPass'),
            loginTokenField: U.val('dlTokenField') || 'token',
            subDirEnabled: U.checked('dlSubdir'),
            timeFormat: U.val('dlTimeFormat') || 'yyyyMMdd-HHmmss',
            cleanOldEnabled: U.checked('dlClean'),
            keepDays: U.num('dlKeepDays', 7),
            headers: collectHeaders('dlHeaders'),
            bodyType: U.val('dlBodyType'),
            bodyRaw: U.raw('dlBodyRaw')
        };
        cfg.upload = {
            mode: currentMode(),
            url: U.val('upUrl'),
            method: (U.val('upMethod') || 'POST').toUpperCase(),
            paramPlacement: U.val('upParamPlacement') || 'body',
            params: collectParams('upParams'),
            fileField: U.val('upFileField') || 'file',
            tokenPlacement: U.val('upTokenPlacement') || 'header',
            tokenName: U.val('upTokenName') || 'Authorization',
            tokenPrefix: U.raw('upTokenPrefix'),
            token: U.val('upToken'),
            loginUrl: U.val('upLoginUrl'),
            loginUsername: U.val('upLoginUser'),
            loginPassword: U.val('upLoginPass'),
            loginTokenField: U.val('upTokenField') || 'token',
            zipEnabled: U.checked('upZip'),
            zipPassword: U.val('upZipPassword'),
            splitSizeMb: U.num('upSplitMb', 0),
            skipUploaded: U.checked('upSkipUploaded'),
            headers: collectHeaders('upHeaders'),
            rules: collectRules(),
            email: {
                host: U.val('emHost'),
                port: U.num('emPort', 465),
                ssl: U.checked('emSsl'),
                starttls: U.checked('emStarttls'),
                username: U.val('emUser'),
                password: U.val('emPass'),
                from: U.val('emFrom'),
                to: U.val('emTo'),
                subject: U.val('emSubject') || '文件传输 {name}',
                body: U.val('emBody'),
                maxAttachmentMb: U.num('emMaxMb', 20),
                mergeBeforeSend: U.checked('emMerge')
            }
        };
        cfg.schedule = {
            enabled: U.checked('schEnabled'),
            intervalMinutes: U.num('schInterval', 30),
            action: U.val('schAction') || 'BOTH',
            requireConfirm: U.checked('schConfirm')
        };
        return cfg;
    }

    function renderRules(rules) {
        var host = U.$('trRuleList');
        if (!host) return;
        host.innerHTML = '';
        if (!rules.length) rules = [{ enabled: true, dir: '', patterns: '*', recursive: true }];
        rules.forEach(addRuleRow);
    }

    function addRuleRow(rule) {
        var host = U.$('trRuleList');
        var row = document.createElement('div');
        row.className = 'tr-rule';
        row.innerHTML =
            '<label class="tr-check" title="启用"><input type="checkbox" class="rule-enabled"></label>' +
            '<input type="text" class="tr-input rule-dir" placeholder="目录（相对工作目录或绝对路径）">' +
            '<input type="text" class="tr-input rule-patterns" placeholder="*.pdf,*.docx 或 *">' +
            '<label class="tr-check"><input type="checkbox" class="rule-recursive"> 子目录</label>' +
            '<button class="tr-btn tr-btn-ghost tr-btn-sm rule-del">删除</button>';
        row.querySelector('.rule-enabled').checked = rule.enabled !== false;
        row.querySelector('.rule-dir').value = rule.dir || '';
        row.querySelector('.rule-patterns').value = rule.patterns || '*';
        row.querySelector('.rule-recursive').checked = !!rule.recursive;
        row.querySelector('.rule-del').addEventListener('click', function () { row.remove(); });
        host.appendChild(row);
    }

    TR.controllers.config = {
        init: function () {
            var self = this;
            U.$('trSaveBtn').addEventListener('click', function () { self.save(); });
            U.$('trAddDirBtn').addEventListener('click', function () {
                var input = U.$('trNewDir');
                var value = input.value.trim();
                if (!value) { U.toast('请输入目录路径'); return; }
                var cfg = TR.store.get('config');
                cfg.workDirs = cfg.workDirs || [];
                if (cfg.workDirs.indexOf(value) >= 0) { U.toast('目录已存在'); return; }
                cfg.workDirs.push(value);
                input.value = '';
                TR.controllers.files.renderDirs();
                U.toast('已添加目录，保存配置后生效');
            });
            U.$('trNewDir').addEventListener('keydown', function (e) {
                if (e.key === 'Enter') U.$('trAddDirBtn').click();
            });
            U.$('trAddRule').addEventListener('click', function () {
                addRuleRow({ enabled: true, dir: '', patterns: '*', recursive: true });
            });
            U.qsa('input[name="upMode"]').forEach(function (r) {
                r.addEventListener('change', function () { setMode(currentMode()); });
            });
            U.qsa('.tr-param-add').forEach(function (btn) {
                btn.addEventListener('click', function () {
                    var host = U.$(btn.getAttribute('data-host'));
                    if (host) addParamRow(host, { enabled: true, name: '', value: '' });
                });
            });
            U.qsa('.tr-header-add').forEach(function (btn) {
                btn.addEventListener('click', function () {
                    var key = btn.getAttribute('data-host');
                    if (key !== 'dlHeaders' && key !== 'upHeaders') return;
                    var host = U.$(key);
                    if (host) addHeaderRow(host, { enabled: true, name: '', value: '' });
                });
            });
        },

        load: function () {
            // 由配置管理模块统一加载多套配置；此处仅把当前配置填入表单
            var cfg = TR.store.get('config');
            if (cfg) {
                fill(cfg);
                TR.bus.emit(TR.Events.CONFIG_LOADED, cfg);
            }
            return Promise.resolve(cfg);
        },

        removeDir: function (dir) {
            var cfg = TR.store.get('config');
            cfg.workDirs = (cfg.workDirs || []).filter(function (d) { return d !== dir; });
            TR.controllers.files.renderDirs();
        },

        save: function () {
            var cfg = collect();
            TR.store.set('config', cfg);
            var btn = U.$('trSaveBtn');
            btn.disabled = true;
            btn.textContent = '保存中…';
            return TR.services.config.save(cfg).then(function (resp) {
                btn.disabled = false;
                btn.textContent = '保存配置';
                if (!resp || !resp.success) {
                    U.toast('保存失败: ' + ((resp && resp.error) || '未知错误'));
                    return false;
                }
                TR.store.set('config', resp.config);
                U.toast('配置「' + (resp.config.name || '') + '」已保存');
                if (TR.controllers.configs) TR.controllers.configs.load();
                TR.controllers.files.load();
                return true;
            }).catch(function (e) {
                btn.disabled = false;
                btn.textContent = '保存配置';
                U.toast('保存异常: ' + e.message);
                return false;
            });
        },

        fill: fill,
        collect: collect,
        setMode: setMode,
        renderParams: renderParams,
        collectParams: collectParams,
        renderHeaders: renderHeaders,
        collectHeaders: collectHeaders
    };
})(window);
