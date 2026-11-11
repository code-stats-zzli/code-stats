/**
 * UI 组件总入口：合并原有（base/layout/form/data/feedback/nav/other）
 * 与新增（code/layout-advanced/interactive/chat/file/advanced/chart/date-picker/drag-canvas），并统一注册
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

// 全局暴露 Component 构造器，供 Compiler 兼容对象式组件定义
if (typeof window !== 'undefined') {
    window.__SimpleVueComponentCtor__ = Component;
}

export const AllComponents = Object.assign(
    {},
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, advanced,
    chart, datePicker, dragCanvas
);

// 全局注册：UiXxx → ui-xxx
Object.keys(AllComponents).forEach(key => {
    if (key.startsWith('Ui')) {
        const comp = AllComponents[key];
        const tagName = key.replace(/^Ui/, 'ui-').replace(/([A-Z])/g, c => '-' + c.toLowerCase());
        Component.register(tagName, function () { return new Component(comp); });
    }
});

// 重新导出单组件 / 分类
export {
    base, layout, layoutAdvanced, form, data, feedback, nav, other,
    code, interactive, chat, file, advanced,
    chart, datePicker, dragCanvas
};

// 消息与通知
export { Message, Notification } from './feedback.js';

// 工具函数
export { initSplitter } from './layout-advanced.js';
export { loadCodeMirror, loadMarked } from './code.js';
export { loadECharts } from './chart.js';
export { loadQRCode } from './other.js';

// 全局加载条
export { LoadingBar } from './advanced.js';