import { Component } from '../index.js';
import * as base from './base.js';
import * as layout from './layout.js';
import * as form from './form.js';
import * as data from './data.js';
import * as feedback from './feedback.js';
import * as nav from './nav.js';
import * as other from './other.js';

export const AllComponents = { ...base, ...layout, ...form, ...data, ...feedback, ...nav, ...other };

// 全局注册：Component.register('ui-button', UiButton) 等
Object.keys(AllComponents).forEach(key => {
    if (key.startsWith('Ui')) {
        const comp = AllComponents[key];
        const tagName = key.replace(/^Ui/, 'ui-').replace(/([A-Z])/g, c => '-' + c.toLowerCase());
        Component.register(tagName, function () { return new Component(comp); });
    }
});

export { base, layout, form, data, feedback, nav, other };
export { Message, Notification } from './feedback.js';