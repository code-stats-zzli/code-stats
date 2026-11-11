/**
 * JSON 展示组件（封装 ui-json-viewer 场景化使用）
 */
export const JsonViewer = {
    props: {
        value: { type: [Object, Array, String], default: null },
        height: { type: String, default: '400px' }
    },
    template: `<ui-json-viewer :value="value" :max-height="height" theme="dark"></ui-json-viewer>`
};