/* 页面分析 API 目录控制器：连接器 → 页面 → API 目录树 → 填充下载配置 */
(function (global) {
    'use strict';
    var TR = global.TR, U = TR.util;

    var state = {
        connectors: [],
        pages: [],
        apis: [],       // 当前视图的全部 API（单页来自 catalog/page；全部页面来自 catalog）
        selected: null,
        search: ''
    };
    var ALL_PAGES = '__all__';

    // 目录变更广播：网站分析/页面分析写入后立即刷新本页 API 目录
    var CATALOG_CHANNEL = 'omni-catalog';
    var catalogChannel = null;
    try {
        if (global.BroadcastChannel) catalogChannel = new BroadcastChannel(CATALOG_CHANNEL);
    } catch (e) { /* ignore */ }

    function el(id) { return U.$(id); }

    function init() {
        el('pcConnector').addEventListener('change', onConnectorChange);
        el('pcPage').addEventListener('change', onPageChange);
        el('pcRefreshBtn').addEventListener('click', function () { loadConnectors(true); });
        el('pcSearch').addEventListener('input', function () {
            state.search = (this.value || '').trim().toLowerCase();
            renderTree();
        });
        el('pcFillBtn').addEventListener('click', fillDownload);
        // 连接器列表加载完成后同步下拉
        TR.bus.on('connectors-loaded', function () { loadConnectors(); });
        watchCatalogChanges();
    }

    function onCatalogChanged(data) {
        var cid = el('pcConnector').value || '';
        var changedCid = (data && data.connectorId) || '';
        // 当前选中连接器与变更连接器不一致时不打断用户；未选中时直接重载
        if (changedCid && cid && changedCid !== cid) return;
        loadConnectors(true);
        el('pcInfo').textContent = '目录已更新，已重新拉取页面与 API 列表';
    }

    function watchCatalogChanges() {
        if (catalogChannel) {
            catalogChannel.onmessage = function (e) {
                var data = e.data || {};
                if (data.type === 'catalog-changed') onCatalogChanged(data);
            };
        }
        global.addEventListener('storage', function (e) {
            if (e.key !== 'omni_catalog_changed' || !e.newValue) return;
            try { onCatalogChanged(JSON.parse(e.newValue)); } catch (err) { /* ignore */ }
        });
    }

    function loadConnectors(force) {
        var list = TR.services.pageCatalog.connectors() || [];
        if (!list.length && !force) return;
        state.connectors = list;
        var sel = el('pcConnector');
        var keep = sel.value || (TR.store.get('config') || {}).connectorId || '';
        sel.innerHTML = '<option value="">（选择连接器）</option>';
        list.forEach(function (c) {
            var opt = document.createElement('option');
            opt.value = c.id;
            opt.textContent = (c.name || c.id) + (c.ip ? ' · ' + c.ip : '');
            sel.appendChild(opt);
        });
        var exists = list.some(function (c) { return c.id === keep; });
        sel.value = exists ? keep : '';
        if (sel.value) loadPages();
        else resetPages();
    }

    function onConnectorChange() {
        state.selected = null;
        el('pcFillBtn').disabled = true;
        if (el('pcConnector').value) loadPages();
        else resetPages();
    }

    function resetPages() {
        state.pages = [];
        state.apis = [];
        var ps = el('pcPage');
        if (ps) ps.innerHTML = '<option value="">（选择页面）</option>';
        el('pcTree').innerHTML = '<div class="tr-empty">选择连接器后加载已分析页面</div>';
        el('pcDetail').innerHTML = '<div class="tr-empty">选择左侧 API 查看详情并填充</div>';
        el('pcInfo').textContent = '';
    }

    function pageLabel(p) {
        var src = p.source === 'SITE' ? '整站' : '单页';
        return '[' + src + '] ' + (p.name || p.path || p.url)
            + (p.apiCount ? ' · ' + p.apiCount + ' API' : '');
    }

    function loadPages() {
        var cid = el('pcConnector').value;
        el('pcInfo').textContent = '正在加载目录…';
        TR.services.pageCatalog.pages(cid).then(function (r) {
            var list = (r && r.success) ? (r.pages || []) : [];
            state.pages = list;
            var sel = el('pcPage');
            var keep = sel.value;
            sel.innerHTML = '<option value="">（选择页面）</option>'
                + '<option value="' + ALL_PAGES + '">全部页面（汇总所有 API）</option>';
            var totalApis = 0;
            list.forEach(function (p) {
                var opt = document.createElement('option');
                opt.value = p.id;
                opt.textContent = pageLabel(p);
                sel.appendChild(opt);
                totalApis += p.apiCount || 0;
            });
            if (list.some(function (p) { return p.id === keep; }) || keep === ALL_PAGES) sel.value = keep;
            else if (list.length) sel.value = ALL_PAGES; // 默认汇总视图：一眼看全所有 API
            el('pcInfo').textContent = list.length
                ? ('已分析 ' + list.length + ' 个页面 · 共 ' + totalApis + ' 个 API（已排除被页面分析覆盖的重复项）')
                : '该连接器尚无已分析页面，请先在网站分析或页面分析中分析';
            if (sel.value) loadPageDetail();
            else resetTree();
        }).catch(function (e) {
            el('pcInfo').textContent = '目录加载失败：' + (e && e.message ? e.message : '网络错误');
        });
    }

    function onPageChange() {
        state.selected = null;
        el('pcFillBtn').disabled = true;
        if (el('pcPage').value) loadPageDetail();
        else resetTree();
    }

    function resetTree() {
        state.apis = [];
        el('pcTree').innerHTML = '<div class="tr-empty">该页面暂无已分析 API</div>';
        el('pcDetail').innerHTML = '<div class="tr-empty">选择左侧 API 查看详情并填充</div>';
    }

    function loadPageDetail() {
        var cid = el('pcConnector').value, pid = el('pcPage').value;
        if (pid === ALL_PAGES) {
            TR.services.pageCatalog.catalog(cid).then(function (r) {
                var pages = (r && r.success && r.catalog) ? (r.catalog.pages || []) : [];
                var apis = [];
                pages.forEach(function (p) {
                    (p.apis || []).forEach(function (a) {
                        var copy = Object.assign({}, a);
                        copy.pageName = p.name || p.path || p.url;
                        copy.pageSource = p.source || 'PAGE';
                        apis.push(copy);
                    });
                });
                state.apis = apis;
                renderTree();
                el('pcDetail').innerHTML = '<div class="tr-empty">选择左侧 API 查看详情并填充</div>';
                el('pcFillBtn').disabled = true;
                el('pcInfo').textContent = '全部页面共 ' + pages.length + ' 个页面 · ' + apis.length
                    + ' 个 API（按页面分组，点选即可填充下载配置）';
            }).catch(function (e) {
                el('pcInfo').textContent = '目录加载失败：' + (e && e.message ? e.message : '');
            });
            return;
        }
        TR.services.pageCatalog.page(cid, pid).then(function (r) {
            var page = (r && r.success) ? r.page : null;
            state.apis = page ? (page.apis || []) : [];
            renderTree();
            el('pcDetail').innerHTML = '<div class="tr-empty">选择左侧 API 查看详情并填充</div>';
            el('pcFillBtn').disabled = true;
            el('pcInfo').textContent = '页面 ' + (page ? (page.name || page.path) : '')
                + ' · ' + state.apis.length + ' 个 API';
        }).catch(function (e) {
            el('pcInfo').textContent = '页面详情加载失败：' + (e && e.message ? e.message : '');
        });
    }

    function matchApi(a) {
        if (!state.search) return true;
        var text = ((a.method || '') + ' ' + (a.url || '') + ' ' + (a.group || '')
            + ' ' + (a.action || '') + ' ' + paramText(a)).toLowerCase();
        return text.indexOf(state.search) >= 0;
    }

    function paramText(a) {
        return (a.params || []).map(function (p) { return p.name || ''; }).join(' ');
    }

    function renderTree() {
        var host = el('pcTree');
        if (!host) return;
        var apis = state.apis.filter(matchApi);
        if (!apis.length) {
            host.innerHTML = '<div class="tr-empty">' + (state.search ? '无匹配 API' : '该页面暂无已分析 API') + '</div>';
            return;
        }
        var groups = {};
        apis.forEach(function (a) {
            // 汇总模式按「页面 → 分组」分组，单页模式仅按分组
            var key = (a.pageName ? ('[' + (a.pageSource === 'SITE' ? '整站' : '单页') + '] ' + a.pageName + ' · ') : '')
                + (a.kind || 'API') + ' · ' + (a.group || '其他');
            (groups[key] = groups[key] || []).push(a);
        });
        var html = '';
        Object.keys(groups).forEach(function (g) {
            html += '<div class="tr-catalog-group">' + U.esc(g) + ' <span class="tr-ink-3">(' + groups[g].length + ')</span></div>';
            groups[g].forEach(function (a) {
                html += '<div class="tr-catalog-api" data-id="' + U.esc(a.id || '') + '" title="' + U.esc(a.url || '') + '">'
                    + '<span class="tr-catalog-method">' + U.esc((a.method || 'GET').toUpperCase()) + '</span> '
                    + U.esc(shortUrl(a.url)) + '</div>';
            });
        });
        host.innerHTML = html;
        Array.prototype.forEach.call(host.querySelectorAll('.tr-catalog-api'), function (node) {
            node.addEventListener('click', function () {
                var id = node.getAttribute('data-id');
                var api = state.apis.filter(function (a) { return a.id === id; })[0];
                if (api) { state.selected = api; renderDetail(api); el('pcFillBtn').disabled = false; }
            });
        });
    }

    function shortUrl(url) {
        if (!url) return '';
        try {
            var u = new URL(url);
            return (u.pathname || '/') + (u.search || '');
        } catch (e) { return url; }
    }

    function renderDetail(a) {
        var html = '<div class="tr-catalog-detail-h">'
            + '<span class="tr-catalog-method">' + U.esc((a.method || 'GET').toUpperCase()) + '</span> '
            + U.esc(a.url || '') + '</div>';
        html += '<div class="tr-catalog-meta">类型 ' + U.esc(a.kind || 'API')
            + ' · 分组 ' + U.esc(a.group || '其他')
            + ' · 来源 ' + U.esc(a.sourceLabel || a.source || '-')
            + (a.pageName ? ' · 所属页面 ' + U.esc(a.pageName) : '')
            + (a.canceled ? ' · 已取消（仅模拟）' : '') + '</div>';
        if (a.action) html += '<div class="tr-catalog-meta">触发动作：' + U.esc(a.action) + '</div>';
        var params = a.params || [];
        if (params.length) {
            html += '<table class="tr-catalog-table"><thead><tr><th>参数</th><th>位置</th><th>示例值</th><th>类型</th><th>必填</th></tr></thead><tbody>';
            params.forEach(function (p) {
                var sample = p.samples && p.samples.length ? p.samples.join(' / ') : (p.sample || '');
                html += '<tr><td>' + U.esc(p.name || '') + '</td><td>' + U.esc(p.location || 'query')
                    + '</td><td>' + U.esc(truncate(sample, 60)) + '</td><td>' + U.esc(p.type || 'string')
                    + '</td><td>' + U.esc(p.required || 'UNKNOWN') + '</td></tr>';
            });
            html += '</tbody></table>';
        } else {
            html += '<div class="tr-catalog-meta">无参数</div>';
        }
        var headers = a.headers || [];
        if (headers.length) {
            html += '<div class="tr-catalog-meta">请求头：' + U.esc(headers.map(function (h) {
                return (h.name || '') + ': ' + truncate(h.value || '', 30);
            }).join('；')) + '</div>';
        }
        if (a.postDataRaw) {
            html += '<div class="tr-catalog-raw">' + U.esc(truncate(a.postDataRaw, 400)) + '</div>';
        }
        el('pcDetail').innerHTML = html;
    }

    function truncate(s, n) {
        s = String(s == null ? '' : s);
        return s.length > n ? s.slice(0, n) + '…' : s;
    }

    /** 把选中的 API 填充到下载配置表单 */
    function fillDownload() {
        var a = state.selected;
        if (!a) { U.toast('请先选择一个 API'); return; }
        var method = (a.method || 'GET').toUpperCase();
        if (method !== 'GET' && method !== 'POST') method = 'POST';

        // 方法
        var mSel = el('dlMethod');
        if (mSel) {
            var opt = Array.prototype.filter.call(mSel.options, function (o) { return o.value === method; })[0];
            if (!opt) { opt = document.createElement('option'); opt.value = method; opt.textContent = method; mSel.appendChild(opt); }
            mSel.value = method;
        }
        // URL
        el('dlUrl').value = a.url || '';

        // 参数：按 location 分流
        var params = (a.params || []).filter(function (p) { return p.name && p.location !== 'header' && p.location !== 'cookie'; });
        var bodyParams = [], queryParams = [];
        params.forEach(function (p) {
            var row = {
                enabled: true,
                name: p.name,
                value: pickSample(p)
            };
            if (p.location === 'query' || p.location === 'path') queryParams.push(row);
            else bodyParams.push(row);
        });
        var useQuery = queryParams.length > 0 && bodyParams.length === 0 && method === 'GET';
        var placement = el('dlParamPlacement');
        if (placement) placement.value = useQuery ? 'query' : 'body';
        TR.controllers.config.renderParams('dlParams', useQuery ? queryParams : (bodyParams.length ? bodyParams : queryParams));

        // 请求头
        var headers = (a.headers || []).filter(function (h) {
            var n = (h.name || '').toLowerCase();
            return n !== 'authorization' && n !== 'cookie';
        }).map(function (h) {
            return { enabled: true, name: h.name, value: truncate(h.value || '', 300) };
        });
        TR.controllers.config.renderHeaders('dlHeaders', headers);

        // 请求体类型（JSON / form）
        var bt = el('dlBodyType');
        if (bt) bt.value = bodyParams.length ? 'json' : '';
        var raw = el('dlBodyRaw');
        if (raw) raw.value = a.postDataRaw || '';

        U.toast('已填充 API：' + method + ' ' + shortUrl(a.url) + '（' + params.length + ' 个参数）');
    }

    function pickSample(p) {
        if (p.samples && p.samples.length) return p.samples[0];
        return p.sample == null ? '' : p.sample;
    }

    TR.controllers.pageCatalog = {
        init: init,
        reload: function () { loadConnectors(true); }
    };
})(window);
