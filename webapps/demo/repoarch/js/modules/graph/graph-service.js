/* RepoArch · modules/graph/graph-service.js
 * 纯函数：布局计算 + SVG 渲染，不碰事件绑定（由 controller 负责）。
 */
(function (RA) {
    'use strict';
    var NS = 'http://www.w3.org/2000/svg';

    function el(name, attrs) {
        var n = document.createElementNS(NS, name);
        if (attrs) Object.keys(attrs).forEach(function (k) { n.setAttribute(k, attrs[k]); });
        return n;
    }

    RA.services.graph = {
        /** 环形布局：返回 {name -> {x,y}} */
        layout: function (nodes, w, h) {
            var pos = {}, n = nodes.length;
            var cx = w / 2, cy = h / 2;
            var r = Math.max(60, Math.min(w, h) * 0.37);
            nodes.forEach(function (node, i) {
                var a = 2 * Math.PI * i / n - Math.PI / 2;
                pos[node.name] = { x: cx + r * Math.cos(a), y: cy + r * Math.sin(a) };
            });
            return pos;
        },

        /** 渲染依赖图到 svg；返回节点 DOM 映射，供 controller 绑定点击 */
        render: function (svg, graph) {
            svg.innerHTML = '';
            var w = svg.clientWidth || 800, h = svg.clientHeight || 600;
            svg.setAttribute('viewBox', '0 0 ' + w + ' ' + h);

            var defs = el('defs');
            defs.innerHTML = '<marker id="raArrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">' +
                '<path d="M0,0 L10,5 L0,10 z" fill="#c5c5c5"/></marker>';
            svg.appendChild(defs);

            var root = el('g', { id: 'raGraphRoot' });
            svg.appendChild(root);

            var nodes = graph.components || [], edges = graph.edges || [];
            if (!nodes.length) return {};

            var pos = this.layout(nodes, w, h);

            // 边
            var eg = el('g');
            edges.forEach(function (e) {
                var a = pos[e.from], b = pos[e.to];
                if (!a || !b) return;
                var dx = b.x - a.x, dy = b.y - a.y;
                var len = Math.sqrt(dx * dx + dy * dy) || 1;
                var ux = dx / len, uy = dy / len;
                var line = el('line', {
                    x1: a.x + ux * 36, y1: a.y + uy * 16,
                    x2: b.x - ux * 36, y2: b.y - uy * 16,
                    'class': 'ra-edge'
                });
                eg.appendChild(line);
            });
            root.appendChild(eg);

            // 节点
            var ng = el('g'), map = {};
            nodes.forEach(function (c) {
                var p = pos[c.name];
                var top = (c.rank || 99) <= 3;
                var g = el('g', { 'class': 'ra-node' + (top ? ' is-top' : ''), 'data-name': c.name });
                g.appendChild(el('rect', {
                    x: p.x - 48, y: p.y - 18, width: 96, height: 36, rx: 9,
                    'class': 'ra-node-box' + (top ? ' is-top' : '')
                }));
                var t1 = el('text', { x: p.x, y: p.y - 1, 'text-anchor': 'middle', 'class': 'ra-node-label' });
                var nm = c.name || '';
                t1.textContent = nm.length > 12 ? nm.slice(0, 11) + '…' : nm;
                g.appendChild(t1);
                var t2 = el('text', { x: p.x, y: p.y + 12, 'text-anchor': 'middle', 'class': 'ra-node-sub' });
                t2.textContent = (c.files || 0) + ' files · ' + c.score + '分';
                g.appendChild(t2);
                ng.appendChild(g);
                map[c.name] = g;
            });
            root.appendChild(ng);
            return map;
        }
    };
})(window.RA);
