/**
 * 编译期纯函数（不依赖 Compiler，避免循环引用）
 * Compiler 内部通过 import 使用；compileDetached 作为 Compiler 实例方法实现。
 */
import { evalExpr, splitArgs } from '../core/utils.js';

/**
 * 解析 "method(a, 'b', $event, 1)" → { name, argList }
 * 不匹配返回 null
 */
export function parseMethodCall(expr) {
    const m = String(expr || '').match(/^([A-Za-z_$][\w$]*)(?:\((.*)\))?$/);
    if (!m) return null;
    const name = m[1];
    const rawArgs = m[2] ? m[2].trim() : '';
    const argList = rawArgs ? splitArgs(rawArgs) : null;
    return { name, argList };
}

/**
 * 将 argList 解析为实际参数值
 * @param {string[]|null} argList
 * @param {object} vm
 * @param {Event} event
 * @returns {any[]|null} null 表示原样透传 event
 */
export function resolveArgValues(argList, vm, event) {
    if (!argList) return null;
    return argList.map(a => {
        if (a === '$event') return event;
        if (/^['"].*['"]$/.test(a)) return a.slice(1, -1);
        if (/^-?\d+(\.\d+)?$/.test(a)) return Number(a);
        if (a === 'true') return true;
        if (a === 'false') return false;
        if (a === 'null') return null;
        return evalExpr(a, vm);
    });
}