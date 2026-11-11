import { isElement } from './utils.js';
const BOOL_ATTRS = new Set(['checked', 'selected', 'disabled', 'readonly', 'multiple', 'hidden', 'autofocus', 'required']);
const PROP_ATTRS = new Set(['value', 'innerHTML', 'textContent']);

export function createElm(vnode, parentElm) {
    if (vnode.tag === undefined) {
        vnode.elm = document.createTextNode(vnode.text == null ? '' : vnode.text);
        if (parentElm) parentElm.appendChild(vnode.elm);
        return vnode.elm;
    }
    const elm = vnode.tag === 'svg' ? document.createElementNS('http://www.w3.org/2000/svg', 'svg') : document.createElement(vnode.tag);
    vnode.elm = elm;
    if (vnode.data) updateDomProps(elm, {}, vnode.data);
    if (Array.isArray(vnode.children)) vnode.children.forEach(c => createElm(c, elm));
    else if (vnode.text != null) elm.textContent = vnode.text;
    if (parentElm) parentElm.appendChild(elm);
    return elm;
}

export function patchVnode(oldV, v) {
    if (oldV === v) return;
    const elm = v.elm = oldV.elm;
    if (!elm) return createElm(v);
    if (v.tag === undefined) {
        if (oldV.text !== v.text) elm.nodeValue = v.text == null ? '' : v.text;
        return elm;
    }
    updateDomProps(elm, oldV.data || {}, v.data || {});
    const oldCh = oldV.children, ch = v.children;
    if (Array.isArray(ch) && Array.isArray(oldCh)) updateChildren(elm, oldCh, ch);
    else if (Array.isArray(ch)) { elm.textContent = ''; ch.forEach(c => createElm(c, elm)); }
    else if (v.text != null && oldV.text !== v.text) elm.textContent = v.text;
    return elm;
}

export function patch(oldV, v) {
    if (!v) return;
    if (!oldV || !oldV.elm) return createElm(v);
    if (oldV.tag !== v.tag) {
        const newElm = createElm(v);
        if (oldV.elm.parentNode) oldV.elm.parentNode.replaceChild(newElm, oldV.elm);
        return newElm;
    }
    return patchVnode(oldV, v);
}

function updateDomProps(elm, oldD, newD) {
    const keys = new Set([...Object.keys(oldD), ...Object.keys(newD)]);
    keys.forEach(k => {
        if (k === 'key' || k === '_listeners' || k.startsWith('on') || k.startsWith('_')) return;
        const ov = oldD[k], nv = newD[k];
        if (ov === nv) return;
        if (k === 'class' || k === 'className') elm.className = nv == null ? '' : String(nv);
        else if (k === 'style') applyStyle(elm, ov, nv);
        else if (BOOL_ATTRS.has(k)) { if (nv) elm.setAttribute(k, k); else elm.removeAttribute(k); }
        else if (PROP_ATTRS.has(k)) { try { elm[k] = nv == null ? '' : nv; } catch (e) {} }
        else if (nv === false || nv == null) elm.removeAttribute(k);
        else elm.setAttribute(k, nv === true ? '' : String(nv));
    });
}

function applyStyle(elm, os, ns) {
    const o = normalizeStyle(os), n = normalizeStyle(ns);
    const keys = new Set([...Object.keys(o || {}), ...Object.keys(n || {})]);
    keys.forEach(k => {
        if (o && o[k] === n?.[k]) return;
        if (!n || n[k] == null) elm.style[k] = '';
        else elm.style[k] = n[k];
    });
}

function normalizeStyle(s) {
    if (!s) return {};
    if (typeof s === 'string') {
        const o = {};
        s.split(';').forEach(p => {
            const [k, ...v] = p.split(':');
            if (k && v.length) {
                const key = k.trim().replace(/-([a-z])/g, (_, c) => c.toUpperCase());
                o[key] = v.join(':').trim();
            }
        });
        return o;
    }
    return s;
}

function updateChildren(parentElm, oldCh, newCh) {
    const oldMap = new Map();
    oldCh.forEach(v => { if (v.key != null) oldMap.set(v.key, v); });
    const newKeys = new Set(newCh.map(v => v.key).filter(k => k != null));
    oldCh.forEach(v => { if (v.key != null && !newKeys.has(v.key) && v.elm && v.elm.parentNode) v.elm.parentNode.removeChild(v.elm); });
    let refElm = null;
    for (let i = newCh.length - 1; i >= 0; i--) {
        const v = newCh[i];
        let elm;
        if (v.key != null && oldMap.has(v.key)) {
            const ov = oldMap.get(v.key);
            patchVnode(ov, v);
            elm = v.elm;
            if (elm.nextSibling !== refElm) parentElm.insertBefore(elm, refElm);
        } else {
            elm = createElm(v);
            parentElm.insertBefore(elm, refElm);
        }
        refElm = elm;
    }
}