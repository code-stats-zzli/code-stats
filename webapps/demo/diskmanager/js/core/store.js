/* 单一状态源 */
(function (global) {
    'use strict';
    var DM = global.DM;

    var state = {
        view: 'search',
        disks: [],
        selectedDisk: null,        // rootType 字符串，如 disk:C:\
        files: [],                 // 当前检索结果
        selection: new Set(),      // 选中的 path 集合
        report: null,              // 扫描报告
        trashBatches: [],
        toastTimer: null
    };

    DM.store = {
        get: function (key) { return state[key]; },
        set: function (key, value) { state[key] = value; },
        state: state,
        /** 切换选中集合同步 */
        toggleSelection: function (path) {
            if (state.selection.has(path)) state.selection.delete(path);
            else state.selection.add(path);
            DM.bus.emit(DM.Events.SELECTION_CHANGED, state.selection);
        },
        clearSelection: function () {
            state.selection.clear();
            DM.bus.emit(DM.Events.SELECTION_CHANGED, state.selection);
        },
        selectedPaths: function () { return Array.from(state.selection); }
    };
})(window);
