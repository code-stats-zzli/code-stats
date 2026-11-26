/* ============================================================
 * RepoArch · js/core/store.js
 * 单一状态源：保存配置、图数据、选中节点、导出格式。
 * ============================================================ */
(function (RA) {
    'use strict';
    RA.store = {
        config: null,       // 默认配置（来自 /config）
        graph: null,        // 最近一次分析结果 ArchGraph
        selected: null,     // 选中的组件名
        format: 'html',     // 当前导出格式
        inspectorView: 'rank'
    };
})(window.RA);
