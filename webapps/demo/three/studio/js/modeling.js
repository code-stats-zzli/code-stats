export const TYPE_LABELS = {
    box: '立方体', sphere: '球体', cylinder: '圆柱',
    cone: '圆锥', torus: '圆环', plane: '平面'
};

const COLORS = ['#6d6d6d', '#22c55e', '#f59e0b', '#a855f7', '#737373', '#ef4444'];
let counter = 0;

export function uid(prefix) {
    counter++;
    return prefix + '-' + Date.now().toString(36) + '-' + counter;
}

export function geometryFor(type) {
    switch (type) {
        case 'sphere': return { type: 'sphere', radius: 0.7, segments: 28 };
        case 'cylinder': return { type: 'cylinder', radiusTop: 0.6, radiusBottom: 0.6, height: 1.6, segments: 28 };
        case 'cone': return { type: 'cone', radius: 0.7, height: 1.6, segments: 28 };
        case 'torus': return { type: 'torus', radius: 0.7, tube: 0.22, segments: 28 };
        case 'plane': return { type: 'plane', width: 1.8, height: 1.8 };
        default: return { type: 'box', width: 1.2, height: 1.2, depth: 1.2 };
    }
}

export function primitiveConfig(type, id, name, position) {
    return {
        id: id || uid(type),
        type: 'primitive',
        geometry: geometryFor(type),
        material: {
            type: 'standard',
            color: COLORS[Math.floor(Math.random() * COLORS.length)],
            metalness: 0.35,
            roughness: 0.42,
            opacity: 1
        },
        position: position || [0, 0.6, 0],
        label: { text: name || TYPE_LABELS[type] || '对象', offset: [0, 1.1, 0] },
        data: { name: name || TYPE_LABELS[type] || '对象', kind: 'primitive', primitive: type }
    };
}

export function defaultModelObjects() {
    return [
        { ...primitiveConfig('box', 'demo-core', '核心引擎', [0, 0.8, 0]), material: { type: 'standard', color: '#6d6d6d', metalness: 0.5, roughness: 0.3, opacity: 1 } },
        { ...primitiveConfig('sphere', 'demo-web', 'Web 渲染', [-3.5, 0.9, 1.5]), material: { type: 'standard', color: '#22c55e', metalness: 0.3, roughness: 0.4, opacity: 1 } },
        { ...primitiveConfig('cylinder', 'demo-data', '数据服务', [3.6, 0.9, 1.2]), material: { type: 'standard', color: '#f59e0b', metalness: 0.3, roughness: 0.4, opacity: 1 } },
        { ...primitiveConfig('torus', 'demo-link', '统一入口', [0.8, 1.0, -4.2]), material: { type: 'standard', color: '#a855f7', metalness: 0.4, roughness: 0.4, opacity: 1 } }
    ];
}

export function bindPalette(viewport, onAdd) {
    viewport.addEventListener('dragover', e => {
        const type = e.dataTransfer && e.dataTransfer.types.includes('application/x-omni3d-primitive');
        if (!type) return;
        e.preventDefault();
        e.dataTransfer.dropEffect = 'copy';
        viewport.classList.add('drag-over');
    });
    viewport.addEventListener('dragleave', e => {
        if (!viewport.contains(e.relatedTarget)) viewport.classList.remove('drag-over');
    });
    viewport.addEventListener('drop', e => {
        viewport.classList.remove('drag-over');
        const type = e.dataTransfer && e.dataTransfer.getData('application/x-omni3d-primitive');
        if (!type || !TYPE_LABELS[type]) return;
        e.preventDefault();
        const rect = viewport.getBoundingClientRect();
        const ndc = {
            x: ((e.clientX - rect.left) / rect.width) * 2 - 1,
            y: -((e.clientY - rect.top) / rect.height) * 2 + 1
        };
        onAdd(type, ndc);
    });

    document.querySelectorAll('.palette-item').forEach(item => {
        item.addEventListener('dragstart', e => {
            e.dataTransfer.setData('application/x-omni3d-primitive', item.dataset.primitive);
            e.dataTransfer.effectAllowed = 'copy';
        });
    });
}

const $ = id => document.getElementById(id);

export function fillProps(obj) {
    if (!obj) return;
    $('propName').value = obj.data?.name || obj.label?.text || obj.id;
    $('propGeometry').value = obj.geometry?.type || 'box';
    $('propColor').value = normalizeColor(obj.material?.color, '#6d6d6d');
    $('propEmissive').value = normalizeColor(obj.material?.emissive, '#000000');
    const opacity = obj.material?.opacity ?? 1;
    $('propOpacity').value = Math.round(opacity * 100);
    $('propOpacityText').textContent = Math.round(opacity * 100) + '%';
    $('propWireframe').checked = !!obj.material?.wireframe;
    const pos = obj.position || [0, 0, 0];
    $('propX').value = pos[0]; $('propY').value = pos[1]; $('propZ').value = pos[2];
    const rotY = Array.isArray(obj.rotation) ? (obj.rotation[1] || 0) : (obj.rotation?.y || 0);
    $('propRotY').value = Math.round(rotY * 180 / Math.PI);
    const scale = obj.scale;
    $('propScale').value = Array.isArray(scale) ? scale[0] : (typeof scale === 'number' ? scale : 1);
}

function normalizeColor(value, fallback) {
    if (typeof value !== 'string') return fallback;
    if (/^#[0-9a-fA-F]{6}$/.test(value)) return value;
    return fallback;
}

export function readProps(obj) {
    const name = $('propName').value.trim() || obj.id;
    const material = { ...(obj.material || {}) };
    const geometryType = $('propGeometry').value;
    const geometryChanged = geometryType !== (obj.geometry?.type || 'box');
    const geometry = geometryChanged ? geometryFor(geometryType) : { ...(obj.geometry || {}) };
    material.color = $('propColor').value;
    material.emissive = $('propEmissive').value === '#000000' ? undefined : $('propEmissive').value;
    material.opacity = Number($('propOpacity').value) / 100;
    material.wireframe = $('propWireframe').checked;
    const patch = {
        geometry,
        material,
        position: [Number($('propX').value) || 0, Number($('propY').value) || 0, Number($('propZ').value) || 0],
        rotation: { y: (Number($('propRotY').value) || 0) * Math.PI / 180 },
        scale: Number($('propScale').value) || 1,
        labelText: name,
        data: { ...(obj.data || {}), name }
    };
    patch.label = { ...(obj.label || {}), text: name };
    return { patch, geometryChanged };
}

export function bindPropEvents(handlers) {
    ['propName', 'propColor', 'propEmissive', 'propOpacity', 'propWireframe',
     'propX', 'propY', 'propZ', 'propRotY', 'propScale'].forEach(id => {
        $(id).addEventListener('change', () => handlers.onChange());
    });
    $('propGeometry').addEventListener('change', () => handlers.onChange());
    $('deleteObjBtn').addEventListener('click', () => handlers.onDelete());
    $('duplicateObjBtn').addEventListener('click', () => handlers.onDuplicate());
    $('focusObjBtn').addEventListener('click', () => handlers.onFocus());
}

import * as THREE from 'three';

/** 将画布 NDC 坐标投射到 y=0 地面，用于拖放建模。 */
export function screenPointToGround(engine, ndc) {
    const raycaster = new THREE.Raycaster();
    raycaster.setFromCamera(new THREE.Vector2(ndc.x, ndc.y), engine.camera);
    const point = new THREE.Vector3();
    const plane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0);
    if (!raycaster.ray.intersectPlane(plane, point)) return [ndc.x * 6, 0.6, -ndc.y * 6];
    return [Number(point.x.toFixed(2)), 0.6, Number(point.z.toFixed(2))];
}
