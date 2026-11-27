import { SceneEngine } from '../../engine/SceneEngine.js';
import {
    defaultEngineConfig, deepMerge, clone, loadEngineConfig, saveEngineConfig,
    fillEngineForm, readEngineForm, applyPreset
} from './engine-config.js';
import { listScenes, saveScene, loadScene, deleteScene } from './scene-store.js';
import {
    uid, primitiveConfig, defaultModelObjects, bindPalette, fillProps, readProps,
    bindPropEvents, screenPointToGround, TYPE_LABELS
} from './modeling.js';
import { loadClasses, loadGraph, buildGraphScene, graphInfoHtml, typeColor } from './dependency.js';

const $ = id => document.getElementById(id);
const viewport = $('viewport');
const state = {
    mode: 'graph',
    engineConfig: defaultEngineConfig(),
    scenesByMode: {
        graph: { objects: [], edges: [] },
        model: { objects: defaultModelObjects(), edges: [] }
    },
    objects: [],
    edges: [],
    graph: null,
    graphScene: null,
    selectedId: null,
    sceneId: null,
    history: [],
    historyIndex: -1,
    dragSnapshot: null
};
let engine = null;

// ==================== 通用 UI ====================

function status(text) {
    const el = $('status');
    if (arguments.length === 0) return el.textContent;
    el.textContent = text;
}
function toast(text) {
    const el = $('toast');
    el.textContent = text;
    el.classList.add('show');
    clearTimeout(toast._timer);
    toast._timer = setTimeout(() => el.classList.remove('show'), 2600);
}

function snapshot() { return JSON.stringify({ objects: state.objects, edges: state.edges }); }

function pushHistory() {
    const current = snapshot();
    if (state.history[state.historyIndex] === current) return;
    state.history = state.history.slice(0, state.historyIndex + 1);
    state.history.push(current);
    if (state.history.length > 60) state.history.shift();
    state.historyIndex = state.history.length - 1;
    updateHistoryButtons();
}

function updateHistoryButtons() {
    $('undoBtn').disabled = state.historyIndex <= 0;
    $('redoBtn').disabled = state.historyIndex >= state.history.length - 1;
}

function restoreState(json) {
    const data = JSON.parse(json);
    state.objects = data.objects || [];
    state.edges = data.edges || [];
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
    state.selectedId = null;
    updateSelectionUI();
    rebuild();
}

// ==================== 渲染引擎生命周期 ====================

async function rebuild() {
    if (engine) engine.destroy();
    const cfg = {
        ...clone(state.engineConfig),
        objects: clone(state.objects),
        edges: clone(state.edges),
        edgeStyle: { color: '#60a5fa', opacity: 0.42 },
        interactions: {
            hover: { type: 'emissive', color: '#ff6b6b' },
            click: { type: 'panel', title: '对象详情', content: '<div><b>{name}</b></div><div>类型：{type}</div><div>关联度：{degree}</div>' }
        },
        animations: state.mode === 'model' ? [{ target: 'demo-core', type: 'rotate', axis: 'y', speed: 0.008 }] : []
    };
    engine = new SceneEngine(viewport);
    try {
        await engine.load(cfg);
        engine.enableDrag(onDragMove);
    } catch (e) {
        status('渲染失败：' + e.message);
        toast('渲染失败：' + e.message);
    }
}

function onDragMove(id, patch) {
    if (!state.dragSnapshot) state.dragSnapshot = snapshot();
    const obj = state.objects.find(o => o.id === id);
    if (obj && patch.position) obj.position = patch.position;
    if (engine) engine.updateObject(id, patch);
}

function onDragEnd() {
    if (!state.dragSnapshot) return;
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
    const snap = state.dragSnapshot;
    state.dragSnapshot = null;
    if (state.history[state.historyIndex] !== snap) {
        state.history = state.history.slice(0, state.historyIndex + 1);
        state.history.push(snap);
        state.historyIndex = state.history.length - 1;
        updateHistoryButtons();
    }
    if (state.selectedId) {
        const obj = state.objects.find(o => o.id === state.selectedId);
        if (obj) fillProps(obj);
    }
}

window.addEventListener('scene:dragend', onDragEnd);
window.addEventListener('scene:select', e => {
    const detail = e.detail;
    state.selectedId = detail ? detail.id : null;
    updateSelectionUI();
    if (state.mode === 'graph' && detail?.data?.kind === 'dependency') {
        $('graphInfo').innerHTML = graphInfoHtml(detail.data);
        const btn = $('focusClassBtn');
        if (btn) btn.addEventListener('click', () => loadGraphData(detail.data.classId));
    }
});

function updateSelectionUI() {
    const obj = state.objects.find(o => o.id === state.selectedId);
    const isModel = state.mode === 'model';
    $('modelProps').classList.toggle('hidden', !isModel);
    $('graphProps').classList.toggle('hidden', isModel);
    $('emptyProps').classList.toggle('hidden', !isModel || !obj);
    $('modelPropFields').classList.toggle('hidden', !isModel || !obj);
    if (isModel && obj) fillProps(obj);
}

// ==================== 模式切换 ====================

function persistCurrentMode() {
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
}

function updateModeUI(mode) {
    document.querySelectorAll('.mode-nav button').forEach(b => b.classList.toggle('active', b.dataset.mode === mode));
    $('graphTools').classList.toggle('hidden', mode !== 'graph');
    $('modelTools').classList.toggle('hidden', mode !== 'model');
    $('engineTools').classList.toggle('hidden', mode !== 'engine');
    $('modeBadge').textContent = { graph: '真实依赖图', model: '建模工作台', engine: '引擎配置' }[mode];
    updateSelectionUI();
}

async function switchMode(mode) {
    if (state.mode !== mode) persistCurrentMode();
    state.mode = mode;
    const target = state.scenesByMode[mode] || { objects: [], edges: [] };
    state.objects = clone(target.objects);
    state.edges = clone(target.edges);
    state.selectedId = null;
    updateModeUI(mode);
    if (mode === 'engine') selectRightPanel('engine');
    if (mode === 'graph' && !state.graph) await loadGraphData(null);
    else {
        await rebuild();
        if (mode === 'model') status('建模工作台就绪');
        if (mode === 'engine') status('引擎配置就绪');
    }
}

function selectRightPanel(panel) {
    document.querySelectorAll('.right-tabs button').forEach(b => b.classList.toggle('active', b.dataset.panel === panel));
    ['props', 'scenes', 'engine'].forEach(p => $('panel-' + p).classList.toggle('hidden', p !== panel));
}

// ==================== 真实依赖图 ====================

function renderLegend() {
    const types = [...new Set(state.objects.map(o => o.data?.type).filter(Boolean))].slice(0, 8);
    $('graphLegend').innerHTML = types.map(t =>
        '<span><i style="background:' + typeColor(t) + '"></i>' + t + '</span>'
    ).join('');
}

async function loadGraphData(className) {
    status('正在分析依赖…');
    try {
        const data = await loadGraph({
            rootDir: $('rootDir').value.trim(),
            className,
            limit: Number($('graphLimit').value) || 160
        });
        const built = buildGraphScene(data);
        state.graph = data;
        state.graphScene = built;
        state.scenesByMode.graph = { objects: built.objects, edges: built.edges };
        if (state.mode === 'graph') {
            state.objects = clone(built.objects);
            state.edges = clone(built.edges);
            state.selectedId = null;
            updateSelectionUI();
            await rebuild();
        }
        renderLegend();
        const s = built.stats;
        status('真实分析：' + s.renderedNodes + ' 类 / ' + s.renderedEdges + ' 边' + (s.truncated ? '（已截取）' : ''));
        toast('依赖分析完成：' + s.renderedNodes + ' 个真实类节点');
    } catch (e) {
        state.graph = null;
        status('依赖分析失败：' + e.message);
        toast('依赖分析失败：' + e.message + '（后端接口需重启后生效）');
        if (state.mode === 'graph') {
            state.scenesByMode.graph = { objects: [], edges: [] };
            state.objects = [];
            state.edges = [];
            await rebuild();
        }
    }
}

async function loadClassList() {
    status('正在加载类列表…');
    try {
        const classes = await loadClasses($('rootDir').value.trim());
        state._classes = classes;
        renderClassList(classes);
        status('类列表已加载：' + classes.length + ' 个类');
    } catch (e) {
        $('classList').innerHTML = '<div class="empty">加载失败：' + e.message + '<br />后端接口需重启后生效</div>';
        status('类列表加载失败：' + e.message);
    }
}

function renderClassList(classes) {
    const keyword = $('classSearch').value.trim().toLowerCase();
    const list = classes.filter(c => !keyword || c.toLowerCase().includes(keyword)).slice(0, 200);
    $('classList').innerHTML = list.length
        ? list.map(c => '<button type="button" data-class="' + escapeAttr(c) + '">' + escapeHtml(c) + '</button>').join('')
        : '<div class="empty">没有匹配的类</div>';
}

$('classSearch').addEventListener('input', () => {
    const classes = state._classes || [];
    if (classes.length) renderClassList(classes);
});
$('classList').addEventListener('click', e => {
    const btn = e.target.closest('button[data-class]');
    if (!btn) return;
    $('classSearch').value = btn.dataset.class;
    loadGraphData(btn.dataset.class);
});

// ==================== 建模工作台 ====================

async function addPrimitive(type, ndc) {
    if (state.mode !== 'model') await switchMode('model');
    const position = screenPointToGround(engine, ndc || { x: 0, y: 0 });
    const cfg = primitiveConfig(type, uid(type), TYPE_LABELS[type], position);
    pushHistory();
    state.objects.push(cfg);
    state.scenesByMode.model = { objects: clone(state.objects), edges: clone(state.edges) };
    if (engine) await engine.addObject(cfg);
    state.selectedId = cfg.id;
    updateSelectionUI();
    $('sceneName').value = $('sceneName').value || '建模场景';
    status('已添加 ' + TYPE_LABELS[type]);
}

function selectedObject() { return state.objects.find(o => o.id === state.selectedId); }

async function replaceSelected(newCfg) {
    const oldId = state.selectedId;
    const idx = state.objects.findIndex(o => o.id === oldId);
    if (idx < 0) return;
    pushHistory();
    state.objects[idx] = newCfg;
    state.selectedId = newCfg.id;
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
    if (engine) engine.removeObject(oldId);
    if (engine) await engine.addObject(newCfg);
    updateSelectionUI();
}

function deleteSelected() {
    const obj = selectedObject();
    if (!obj) return;
    pushHistory();
    state.objects = state.objects.filter(o => o.id !== obj.id);
    state.edges = state.edges.filter(e => e.source !== obj.id && e.target !== obj.id);
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
    if (engine) engine.removeObject(obj.id);
    state.selectedId = null;
    updateSelectionUI();
    status('已删除对象');
}

async function duplicateSelected() {
    const obj = selectedObject();
    if (!obj) return;
    const copy = clone(obj);
    copy.id = uid('copy');
    copy.data = { ...(copy.data || {}), name: (copy.data?.name || '对象') + ' 副本' };
    copy.label = { ...(copy.label || {}), text: copy.data.name };
    copy.position = [(obj.position?.[0] || 0) + 2, obj.position?.[1] || 0.6, (obj.position?.[2] || 0) + 2];
    pushHistory();
    state.objects.push(copy);
    state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
    if (engine) await engine.addObject(copy);
    state.selectedId = copy.id;
    updateSelectionUI();
    status('已复制对象');
}

bindPropEvents({
    onChange: async () => {
        const obj = selectedObject();
        if (!obj) return;
        const { patch, geometryChanged } = readProps(obj);
        if (geometryChanged) {
            const rebuiltCfg = { ...clone(obj) };
            delete rebuiltCfg.position; delete rebuiltCfg.rotation; delete rebuiltCfg.scale;
            Object.assign(rebuiltCfg, patch);
            await replaceSelected(rebuiltCfg);
        } else {
            pushHistory();
            Object.assign(obj, {
                material: patch.material,
                position: patch.position,
                rotation: patch.rotation,
                scale: patch.scale,
                label: patch.label,
                data: patch.data
            });
            state.scenesByMode[state.mode] = { objects: clone(state.objects), edges: clone(state.edges) };
            if (engine) engine.updateObject(obj.id, {
                position: patch.position, rotation: patch.rotation, scale: patch.scale,
                data: patch.data, labelText: patch.labelText,
                color: patch.material.color,
                emissive: patch.material.emissive,
                opacity: patch.material.opacity,
                wireframe: patch.material.wireframe
            });
            updateSelectionUI();
        }
    },
    onDelete: deleteSelected,
    onDuplicate: duplicateSelected,
    onFocus: () => { if (engine && state.selectedId) { engine.focus(state.selectedId); status('已聚焦选中对象'); } }
});

bindPalette(viewport, addPrimitive);

// ==================== 引擎配置 ====================

$('enginePreset').addEventListener('change', async () => {
    state.engineConfig = applyPreset($('enginePreset').value, state.engineConfig);
    fillEngineForm(state.engineConfig);
    await rebuild();
    toast('预设已应用，点击“保存为默认配置”持久化');
});
$('applyEngineBtn').addEventListener('click', async () => {
    state.engineConfig = readEngineForm();
    await rebuild();
    const res = await saveEngineConfig(state.engineConfig);
    status(res.source === 'server' ? '引擎配置已应用并持久化' : '引擎配置已应用（本地存储，后端需重启）');
    toast(status());
});
$('saveEngineBtn').addEventListener('click', async () => {
    state.engineConfig = readEngineForm();
    const res = await saveEngineConfig(state.engineConfig);
    toast(res.source === 'server' ? '已保存为默认引擎配置' : '已保存到本地（后端需重启）');
});
$('resetEngineBtn').addEventListener('click', async () => {
    state.engineConfig = defaultEngineConfig();
    $('enginePreset').value = 'dark';
    fillEngineForm(state.engineConfig);
    await rebuild();
    toast('已恢复默认渲染配置');
});

// ==================== 场景库 ====================

function scenePayload() {
    return {
        id: state.sceneId,
        name: $('sceneName').value.trim() || '未命名场景',
        mode: state.mode,
        config: {
            version: 1,
            engineConfig: clone(state.engineConfig),
            mode: state.mode,
            objects: clone(state.scenesByMode.model.objects),
            edges: clone(state.scenesByMode.model.edges),
            graphObjects: clone(state.scenesByMode.graph.objects),
            graphEdges: clone(state.scenesByMode.graph.edges),
            graphMeta: state.graph?.stats || null
        }
    };
}

$('saveSceneBtn').addEventListener('click', async () => {
    status('正在保存场景…');
    try {
        const res = await saveScene(scenePayload());
        state.sceneId = res.record.id;
        $('sceneName').value = res.record.name || $('sceneName').value;
        status('场景已保存（' + (res.source === 'server' ? 'JSON 表' : '本地') + '）');
        toast(status());
        refreshScenes();
    } catch (e) {
        status('场景保存失败：' + e.message);
        toast(status());
    }
});

async function refreshScenes() {
    const rows = await listScenes();
    $('sceneList').innerHTML = rows.length ? rows.map(s => `
        <div class="scene-row">
            <div class="name">${escapeHtml(s.name || s.id)}</div>
            <div class="meta">${escapeHtml(s.mode || '-')} · ${s.objectCount || 0} 对象 · ${escapeHtml(s.updatedAt || '')}</div>
            <div class="btn-row">
                <button class="btn small" data-load="${escapeAttr(s.id)}">加载</button>
                <button class="btn small danger" data-delete="${escapeAttr(s.id)}">删除</button>
            </div>
        </div>`).join('') : '<div class="empty">暂无保存的场景</div>';
}

$('sceneList').addEventListener('click', async e => {
    const loadId = e.target.dataset.load;
    const deleteId = e.target.dataset.delete;
    if (loadId) {
        try {
            const { scene, source } = await loadScene(loadId);
            const cfg = scene.config || {};
            state.engineConfig = deepMerge(defaultEngineConfig(), cfg.engineConfig || {});
            fillEngineForm(state.engineConfig);
            state.scenesByMode.model = {
                objects: clone(cfg.objects || []),
                edges: clone(cfg.edges || [])
            };
            state.scenesByMode.graph = {
                objects: clone(cfg.graphObjects || []),
                edges: clone(cfg.graphEdges || [])
            };
            state.sceneId = scene.id;
            $('sceneName').value = scene.name || '已加载场景';
            await switchMode(cfg.mode || 'model');
            status('场景已加载（' + (source === 'server' ? 'JSON 表' : '本地') + '）');
            toast(status());
        } catch (err) { toast('场景加载失败：' + err.message); }
    } else if (deleteId) {
        await deleteScene(deleteId);
        if (state.sceneId === deleteId) state.sceneId = null;
        refreshScenes();
        toast('场景已删除');
    }
});

// ==================== 事件绑定 ====================

document.querySelectorAll('.mode-nav button').forEach(btn => {
    btn.addEventListener('click', () => switchMode(btn.dataset.mode));
});
document.querySelectorAll('.right-tabs button').forEach(btn => {
    btn.addEventListener('click', () => selectRightPanel(btn.dataset.panel));
});
$('openEngineBtn').addEventListener('click', () => selectRightPanel('engine'));
$('loadClassesBtn').addEventListener('click', loadClassList);
$('loadGraphBtn').addEventListener('click', () => loadGraphData(null));
$('clearFocusBtn').addEventListener('click', () => { $('classSearch').value = ''; loadGraphData(null); });
$('quickAddBtn').addEventListener('click', () => addPrimitive('box', {
    x: (Math.random() - 0.5) * 0.6, y: (Math.random() - 0.5) * 0.6
}));
$('clearModelBtn').addEventListener('click', async () => {
    if (state.mode !== 'model') await switchMode('model');
    pushHistory();
    state.objects = [];
    state.edges = [];
    state.scenesByMode.model = { objects: [], edges: [] };
    state.selectedId = null;
    await rebuild();
    updateSelectionUI();
    status('建模场景已清空');
});
$('resetCamBtn').addEventListener('click', () => { if (engine) { engine.resetCamera(); status('视角已重置'); } });
$('undoBtn').addEventListener('click', () => {
    if (state.historyIndex <= 0) return;
    state.historyIndex--;
    restoreState(state.history[state.historyIndex]);
});
$('redoBtn').addEventListener('click', () => {
    if (state.historyIndex >= state.history.length - 1) return;
    state.historyIndex++;
    restoreState(state.history[state.historyIndex]);
});
$('refreshScenesBtn').addEventListener('click', refreshScenes);
window.addEventListener('keydown', e => {
    if (e.key === 'Delete' && state.mode === 'model' && state.selectedId &&
        !['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName)) {
        deleteSelected();
    }
});
setInterval(() => { $('fpsMetric').textContent = engine ? engine.fps || 0 : 0; }, 1000);

function escapeHtml(value) {
    return String(value).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
function escapeAttr(value) { return escapeHtml(value).replace(/`/g, '&#96;'); }

// ==================== 启动 ====================

(async function init() {
    const loaded = await loadEngineConfig();
    state.engineConfig = loaded.config;
    fillEngineForm(state.engineConfig);
    if (loaded.error) status('引擎配置使用本地/默认值（后端需重启）');
    state.scenesByMode.model = { objects: defaultModelObjects(), edges: [] };
    state.objects = [];
    state.edges = [];
    updateModeUI('graph');
    await loadGraphData(null);
    refreshScenes();
})();
