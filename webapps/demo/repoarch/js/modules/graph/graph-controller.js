/* RepoArch · modules/graph/graph-controller.js
 * 依赖图渲染、节点选中、缩放平移、榜单渲染、详情面板。
 */
(function (RA) {
    'use strict';
    function GraphController() {
        this.zoom = 1;
        this.nodeMap = {};
        this.pan = { x: 0, y: 0 };
    }

    GraphController.prototype.init = function () {
        var self = this;
        RA.bus.on(RA.Events.SCAN_DONE, function (g) { self.onScanDone(g); });
        RA.bus.on(RA.Events.GRAPH_SELECT, function (name) { self.selectNode(name); });

        document.getElementById('raZoomIn').addEventListener('click', function () { self.setZoom(self.zoom + 0.15); });
        document.getElementById('raZoomOut').addEventListener('click', function () { self.setZoom(self.zoom - 0.15); });
        document.getElementById('raZoomReset').addEventListener('click', function () {
            self.zoom = 1; self.pan = { x: 0, y: 0 }; self.setZoom(1);
        });

        this._bindPan();
    };

    GraphController.prototype.onScanDone = function (graph) {
        document.getElementById('raGraphEmpty').hidden = true;
        var svg = document.getElementById('raSvg');
        svg.hidden = false;
        this.nodeMap = RA.services.graph.render(svg, graph);
        Object.keys(this.nodeMap).forEach(function (name) {
            this.nodeMap[name].addEventListener('click', function () {
                RA.bus.emit(RA.Events.GRAPH_SELECT, name);
            });
        }, this);
        this._renderRank(graph);
        this._clearDetail();
        this.zoom = 1; this.pan = { x: 0, y: 0 };
        this.setZoom(1);
    };

    GraphController.prototype._renderRank = function (graph) {
        var list = document.getElementById('raRankList');
        var comps = (graph.components || []).slice().sort(function (a, b) {
            return (a.rank || 99) - (b.rank || 99);
        });
        if (!comps.length) { list.innerHTML = '<div class="ra-empty">无组件</div>'; return; }
        list.innerHTML = comps.map(function (c) {
            var top = (c.rank || 99) <= 3;
            return '<div class="ra-rank-item' + (top ? ' top' : '') + '" data-name="' + RA.util.escapeHtml(c.name) + '">' +
                '<span class="ra-rank-num">' + c.rank + '</span>' +
                '<span class="ra-rank-name" title="' + RA.util.escapeHtml(c.name) + '">' + RA.util.escapeHtml(c.name) + '</span>' +
                '<span class="ra-rank-score">' + c.score + '</span></div>';
        }).join('');
        var self = this;
        Array.prototype.forEach.call(list.querySelectorAll('.ra-rank-item'), function (item) {
            item.addEventListener('click', function () {
                RA.bus.emit(RA.Events.GRAPH_SELECT, item.getAttribute('data-name'));
            });
        });
    };

    GraphController.prototype.selectNode = function (name) {
        RA.store.selected = name;
        // 高亮图节点
        Object.keys(this.nodeMap).forEach(function (k) {
            this.nodeMap[k].classList.toggle('is-selected', k === name);
        }, this);
        // 高亮排行
        Array.prototype.forEach.call(document.querySelectorAll('.ra-rank-item'), function (item) {
            item.classList.toggle('is-selected', item.getAttribute('data-name') === name);
        });
        this._renderDetail(name);
        // 自动切到详情 tab
        var tabs = document.querySelectorAll('#raInspectorTabs .ra-tab');
        for (var i = 0; i < tabs.length; i++) {
            if (tabs[i].getAttribute('data-view') === 'detail') tabs[i].click();
        }
    };

    GraphController.prototype._renderDetail = function (name) {
        var g = RA.store.graph;
        if (!g) return;
        var comp = (g.components || []).find(function (c) { return c.name === name; });
        if (!comp) return;
        var out = (g.edges || []).filter(function (e) { return e.from === name; });
        var inn = (g.edges || []).filter(function (e) { return e.to === name; });

        document.getElementById('raDetailEmpty').hidden = true;
        document.getElementById('raDetailBody').hidden = false;
        document.getElementById('raDetailName').textContent = comp.name;

        document.getElementById('raDetailGrid').innerHTML =
            cell(comp.rank, '排名') + cell(comp.score, '评分') +
            cell(comp.in, '入度') + cell(comp.out, '出度') +
            cell(comp.files, '文件数') + cell(comp.imports, '导入数');

        this._chips('raDetailOut', out.map(function (e) { return e.to + ' (' + e.weight + ')'; }));
        this._chips('raDetailIn', inn.map(function (e) { return e.from + ' (' + e.weight + ')'; }));
        this._chips('raDetailLangs', comp.languages || [], 'lang');
    };

    GraphController.prototype._chips = function (id, items, cls) {
        var el = document.getElementById(id);
        if (!items || !items.length) { el.innerHTML = '<span class="ra-chip-empty">无</span>'; return; }
        el.innerHTML = items.map(function (t) {
            return '<span class="ra-chip ' + (cls || '') + '">' + RA.util.escapeHtml(t) + '</span>';
        }).join('');
    };

    GraphController.prototype._clearDetail = function () {
        document.getElementById('raDetailEmpty').hidden = false;
        document.getElementById('raDetailBody').hidden = true;
    };

    GraphController.prototype.setZoom = function (z) {
        this.zoom = Math.max(0.4, Math.min(2.4, z));
        var root = document.getElementById('raGraphRoot');
        if (root) root.setAttribute('transform',
            'translate(' + this.pan.x + ',' + this.pan.y + ') scale(' + this.zoom + ')');
        document.getElementById('raZoomLabel').textContent = Math.round(this.zoom * 100) + '%';
    };

    GraphController.prototype._bindPan = function () {
        var self = this, svg = document.getElementById('raSvg');
        var dragging = false, sx = 0, sy = 0, ox = 0, oy = 0;
        svg.addEventListener('mousedown', function (e) {
            if (e.target.closest('.ra-node')) return;
            dragging = true; sx = e.clientX; sy = e.clientY; ox = self.pan.x; oy = self.pan.y;
            svg.classList.add('is-drag');
        });
        window.addEventListener('mousemove', function (e) {
            if (!dragging) return;
            self.pan.x = ox + (e.clientX - sx);
            self.pan.y = oy + (e.clientY - sy);
            self.setZoom(self.zoom);
        });
        window.addEventListener('mouseup', function () {
            dragging = false; svg.classList.remove('is-drag');
        });
    };

    function cell(v, label) {
        return '<div class="ra-detail-cell"><b>' + (v == null ? '—' : v) + '</b><span>' + label + '</span></div>';
    }

    RA.controllers.graph = new GraphController();
})(window.RA);
