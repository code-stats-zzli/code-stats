/* RepoArch · modules/scan/scan-controller.js
 * 扫描执行：触发分析、更新统计、广播 SCAN_DONE 由图/排行/详情模块消费。
 */
(function (RA) {
    'use strict';
    function ScanController() {}

    ScanController.prototype.init = function () {
        var self = this;
        document.getElementById('raScanBtn').addEventListener('click', function () { self.scan(); });
    };

    ScanController.prototype.scan = function () {
        var self = this;
        var btn = document.getElementById('raScanBtn');
        var options = RA.controllers.config.collect();
        btn.disabled = true;
        RA.util.setStatus('扫描中…', 'busy');
        btn.textContent = '扫描中…';
        var start = Date.now();

        RA.services.scan.analyze(options).then(function (res) {
            var graph = res.data;
            graph._elapsed = Date.now() - start;
            RA.store.graph = graph;
            RA.store.selected = null;
            self._renderStats(graph);
            RA.util.setStatus('分析完成', 'ok');
            RA.util.toast('已分析 ' + graph.fileCount + ' 个文件，' + graph.components.length + ' 个组件');
            RA.bus.emit(RA.Events.SCAN_DONE, graph);
        }).catch(function (e) {
            RA.util.setStatus('扫描失败', 'error');
            RA.util.toast('扫描失败：' + e.message);
        }).finally(function () {
            btn.disabled = false;
            btn.textContent = '▶ 开始扫描';
        });
    };

    ScanController.prototype._renderStats = function (g) {
        document.getElementById('raStatComponents').textContent = g.components.length;
        document.getElementById('raStatFiles').textContent = g.fileCount;
        document.getElementById('raStatEdges').textContent = g.edges.length;
        document.getElementById('raStatImports').textContent = g.totalImports;
        document.getElementById('raStatTime').textContent = (g._elapsed || 0) + 'ms';
    };

    RA.controllers.scan = new ScanController();
})(window.RA);
