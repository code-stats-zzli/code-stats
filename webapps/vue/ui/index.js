import * as base from './base.js';
import * as layout from './layout.js';
import * as form from './form.js';
import * as data from './data.js';
import * as feedback from './feedback.js';
import * as nav from './nav.js';
import * as other from './other.js';

export const AllComponents = {
    ...base, ...layout, ...form, ...data, ...feedback, ...nav, ...other
};

export function installAll(ComponentFactory, registerName) {
    Object.keys(AllComponents).forEach(key => {
        const name = key.replace(/^Ui/, 'ui-').replace(/([A-Z])/g, c => '-' + c.toLowerCase()).replace(/^-/, '');
        const comp = AllComponents[key];
        comp.name = name;
        // 注册为全局组件（通过扩展 Component 的 _renderTemplate 可以支持）
    });
}

export { base, layout, form, data, feedback, nav, other };