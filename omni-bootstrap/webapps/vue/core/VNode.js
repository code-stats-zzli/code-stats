export class VNode {
    constructor(tag, data, children, text) {
        this.tag = tag; this.data = data; this.children = children; this.text = text;
        this.elm = null; this.context = undefined; this.key = data ? data.key : undefined;
    }
}
export const createVNode = (tag, data, children, text) => new VNode(tag, data, children, text);
export const createTextVNode = text => new VNode(undefined, undefined, undefined, text);
export const createEmptyVNode = () => new VNode(undefined, undefined, undefined, '');