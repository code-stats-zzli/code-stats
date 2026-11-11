/**
 * UI 组件总入口
 *
 * ⚠️ 关键约束（2024-XX 修复）：
 *   本目录下【不存在 advanced.js】。任何 `import ... from './advanced.js'`
 *   都会让本文件加载失败，进而导致 face/main.js 失败、页面白屏。
 *
 *   如需启用 LoadingBar 等全局服务：
 *     1. 先在 vue/ui/ 下创建 advanced.js
 *     2. 再放开下方标注 [ADVANCED] 的三处代码
 *
 * 同理，`loadQRCode` 也不在 other.js 里，已从导出列表移除。
 */

import { Component } from '../index.js';

// ---- 分类导入（全部文件已确认存在） ----
import * as base           from './base.js';
import * as layout         from './layout.js';
import * as layoutAdvanced from './layout-advanced.js';
import * as form           from './form.js';
import * as data           from './data.js';
import * as feedback       from './feedback.js';
import * as nav            from './nav.js';
import * as other          from './other.js';
import * as code           from './code.js';
import * as interactive    from './interactive.js';
import * as chat           from './chat.js';
import * as file           from './file.js';
import * as chart          from './chart.js';
import * as datePicker     from './date-picker.js';
import * as dragCanvas     from './drag-canvas.js';
// [ADVANCED] import * as advanced from './advanced.js';   ← 文件不存在，勿放开

// 暴露 Component 构造器，供 Compiler 运行时兜底
if (typeof window !== 'undefined') {
    window.__SimpleVueComponentCtor__ = Component;
}

export const AllComponents = Object.assign(
    {},
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, chart, datePicker, dragCanvas
    // [ADVANCED] , advanced
);

// 全局注册：UiXxx → ui-xxx
Object.keys(AllComponents).forEach(key => {
    if (!key.startsWith('Ui')) return;
    const comp = AllComponents[key];
    const tagName = key
        .replace(/^Ui/, 'ui-')
        .replace(/([A-Z])/g, c => '-' + c.toLowerCase());
    Component.register(tagName, comp);
});

// 分类导出（供内部按需 import）
export {
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, chart, datePicker, dragCanvas
    // [ADVANCED] , advanced
};

// ⚠️ 已删除的导出（原文件不存在对应实现，会导致加载失败）：
//   export { LoadingBar } from './advanced.js';
//   export { loadQRCode } from './other.js';
//
// 需要这些服务时，请从对应文件按需 import：
//   Message / Notification      → ../vue/ui/feedback.js
//   initSplitter                → ../vue/ui/layout-advanced.js
//   loadCodeMirror / loadMarked → ../vue/ui/code.js
//   loadECharts                 → ../vue/ui/chart.js