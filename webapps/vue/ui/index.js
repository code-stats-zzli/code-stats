/**
 * UI 组件总入口
 *
 * 修复要点：
 *   - Component.register 改为传 plain object，由 register 内部统一包装
 *   - 不再对函数 .name 赋值（原代码在 ES module 严格模式下抛 TypeError，导致整文件加载失败）
 *   - 暴露 window.__SimpleVueComponentCtor__ 作为全局兜底
 */

import { Component } from '../index.js';
import * as base from './base.js';
import * as layout from './layout.js';
import * as layoutAdvanced from './layout-advanced.js';
import * as form from './form.js';
import * as data from './data.js';
import * as feedback from './feedback.js';
import * as nav from './nav.js';
import * as other from './other.js';
import * as code from './code.js';
import * as interactive from './interactive.js';
import * as chat from './chat.js';
import * as file from './file.js';
import * as advanced from './advanced.js';
import * as chart from './chart.js';
import * as datePicker from './date-picker.js';
import * as dragCanvas from './drag-canvas.js';

// 全局暴露 Component 构造器（供运行时兜底使用）
if (typeof window !== 'undefined') {
    window.__SimpleVueComponentCtor__ = Component;
}

export const AllComponents = Object.assign(
    {},
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, advanced,
    chart, datePicker, dragCanvas
);

// 全局注册 UiXxx → ui-xxx
Object.keys(AllComponents).forEach(key => {
    if (!key.startsWith('Ui')) return;
    const comp = AllComponents[key];
    const tagName = key
        .replace(/^Ui/, 'ui-')
        .replace(/([A-Z])/g, c => '-' + c.toLowerCase());
    Component.register(tagName, comp);
});

// 重新导出分类
export {
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, advanced,
    chart, datePicker, dragCanvas
};

// 工具 & 全局服务
export { Message, Notification } from './feedback.js';
export { initSplitter } from './layout-advanced.js';
export { loadCodeMirror, loadMarked } from './code.js';
export { loadECharts } from './chart.js';
export { loadQRCode } from './other.js';
export { LoadingBar } from './advanced.js';