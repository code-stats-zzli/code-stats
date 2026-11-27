import { getJson, postJson, q } from './studio-api.js';

const LOCAL_KEY = 'omni3d.engine.default.v1';

export function defaultEngineConfig() {
    return {
        version: 1,
        scene: {
            background: '#08101f',
            fog: { enabled: true, color: '#08101f', near: 22, far: 70 }
        },
        camera: {
            type: 'perspective', fov: 48, near: 0.1, far: 1000,
            position: [14, 10, 18], lookAt: [0, 0, 0],
            controls: { damping: 0.08, autoRotate: false, autoRotateSpeed: 1.2 }
        },
        render: { antialias: true, shadow: false, pixelRatioCap: 2, fpsCap: 60 },
        helpers: {
            grid: { enabled: true, size: 40, divisions: 20, color: '#3b82f6', color2: '#1e3a5f', y: -3 },
            axes: { enabled: false, size: 5 }
        },
        lights: [
            { type: 'ambient', color: '#8ba0c0', intensity: 0.9 },
            { type: 'directional', color: '#ffffff', intensity: 1.3, position: [8, 14, 10], castShadow: true },
            { type: 'point', color: '#4da6ff', intensity: 0.9, position: [-8, 6, -8] }
        ]
    };
}

export function clone(value) { return JSON.parse(JSON.stringify(value)); }

export function deepMerge(base, patch) {
    const out = clone(base);
    for (const [k, v] of Object.entries(patch || {})) {
        if (v && typeof v === 'object' && !Array.isArray(v) && out[k] && typeof out[k] === 'object' && !Array.isArray(out[k])) {
            out[k] = deepMerge(out[k], v);
        } else if (v !== undefined) {
            out[k] = clone(v);
        }
    }
    return out;
}

export async function loadEngineConfig() {
    try {
        const res = await getJson('/3d/api/engine/config?name=' + q('default'));
        if (res.config) return { config: deepMerge(defaultEngineConfig(), res.config), source: 'server' };
        throw new Error('配置响应为空');
    } catch (e) {
        try {
            const local = JSON.parse(localStorage.getItem(LOCAL_KEY) || 'null');
            if (local) return { config: deepMerge(defaultEngineConfig(), local), source: 'local', error: e.message };
        } catch (_) { /* ignore */ }
        return { config: defaultEngineConfig(), source: 'default', error: e.message };
    }
}

export async function saveEngineConfig(config) {
    localStorage.setItem(LOCAL_KEY, JSON.stringify(config));
    try {
        await postJson('/3d/api/engine/config/save', { name: 'default', config });
        return { source: 'server' };
    } catch (e) {
        return { source: 'local', error: e.message };
    }
}

const $ = id => document.getElementById(id);

function set(id, value) {
    const el = $(id);
    if (!el) return;
    if (el.type === 'checkbox') el.checked = !!value;
    else el.value = value;
}

function setNumber(id, value, fallback) {
    const n = Number(value);
    set(id, Number.isFinite(n) ? n : fallback);
}

export function fillEngineForm(config) {
    const cfg = deepMerge(defaultEngineConfig(), config);
    set('cfgBackground', cfg.scene.background);
    set('cfgFogEnabled', cfg.scene.fog.enabled !== false);
    set('cfgFogColor', cfg.scene.fog.color);
    setNumber('cfgFogNear', cfg.scene.fog.near, 22);
    setNumber('cfgFogFar', cfg.scene.fog.far, 70);
    set('cfgGridEnabled', cfg.helpers.grid.enabled !== false);
    set('cfgGridColor', cfg.helpers.grid.color);
    setNumber('cfgGridSize', cfg.helpers.grid.size, 40);
    setNumber('cfgGridDivisions', cfg.helpers.grid.divisions, 20);
    setNumber('cfgGridY', cfg.helpers.grid.y, -3);
    set('cfgAxesEnabled', cfg.helpers.axes.enabled !== false);
    setNumber('cfgFov', cfg.camera.fov, 48);
    setNumber('cfgCamX', cfg.camera.position[0], 14);
    setNumber('cfgCamY', cfg.camera.position[1], 10);
    setNumber('cfgCamZ', cfg.camera.position[2], 18);
    set('cfgAutoRotate', !!cfg.camera.controls.autoRotate);
    setNumber('cfgAutoRotateSpeed', cfg.camera.controls.autoRotateSpeed, 1.2);
    setNumber('cfgDamping', cfg.camera.controls.damping, 0.08);
    set('cfgAntialias', cfg.render.antialias !== false);
    set('cfgShadow', !!cfg.render.shadow);
    setNumber('cfgPixelRatio', cfg.render.pixelRatioCap, 2);
    setNumber('cfgFpsCap', cfg.render.fpsCap, 60);
    const light = (type) => cfg.lights.find(l => l.type === type) || {};
    const ambient = light('ambient'), dir = light('directional'), point = light('point');
    setNumber('cfgAmbientIntensity', ambient.intensity, 0.9);
    set('cfgAmbientColor', ambient.color || '#8ba0c0');
    setNumber('cfgDirIntensity', dir.intensity, 1.3);
    set('cfgDirColor', dir.color || '#ffffff');
    setNumber('cfgDirX', (dir.position || [8, 14, 10])[0], 8);
    setNumber('cfgDirY', (dir.position || [8, 14, 10])[1], 14);
    setNumber('cfgDirZ', (dir.position || [8, 14, 10])[2], 10);
    setNumber('cfgPointIntensity', point.intensity, 0.9);
    set('cfgPointColor', point.color || '#4da6ff');
}

function num(id, fallback) {
    const v = Number($(id).value);
    return Number.isFinite(v) ? v : fallback;
}
function color(id, fallback) { return $(id).value || fallback; }
function checked(id) { return $(id).checked; }

export function readEngineForm() {
    const cfg = defaultEngineConfig();
    cfg.scene.background = color('cfgBackground', '#08101f');
    cfg.scene.fog = {
        enabled: checked('cfgFogEnabled'),
        color: color('cfgFogColor', '#08101f'),
        near: num('cfgFogNear', 22),
        far: num('cfgFogFar', 70)
    };
    cfg.camera.fov = num('cfgFov', 48);
    cfg.camera.position = [num('cfgCamX', 14), num('cfgCamY', 10), num('cfgCamZ', 18)];
    cfg.camera.controls = {
        damping: num('cfgDamping', 0.08),
        autoRotate: checked('cfgAutoRotate'),
        autoRotateSpeed: num('cfgAutoRotateSpeed', 1.2)
    };
    cfg.render = {
        antialias: checked('cfgAntialias'),
        shadow: checked('cfgShadow'),
        pixelRatioCap: num('cfgPixelRatio', 2),
        fpsCap: num('cfgFpsCap', 60)
    };
    cfg.helpers = {
        grid: {
            enabled: checked('cfgGridEnabled'),
            size: num('cfgGridSize', 40),
            divisions: num('cfgGridDivisions', 20),
            color: color('cfgGridColor', '#3b82f6'),
            color2: '#1e3a5f',
            y: num('cfgGridY', -3)
        },
        axes: { enabled: checked('cfgAxesEnabled'), size: 5 }
    };
    cfg.lights = [
        { type: 'ambient', color: color('cfgAmbientColor', '#8ba0c0'), intensity: num('cfgAmbientIntensity', 0.9) },
        {
            type: 'directional', color: color('cfgDirColor', '#ffffff'), intensity: num('cfgDirIntensity', 1.3),
            position: [num('cfgDirX', 8), num('cfgDirY', 14), num('cfgDirZ', 10)], castShadow: checked('cfgShadow')
        },
        { type: 'point', color: color('cfgPointColor', '#4da6ff'), intensity: num('cfgPointIntensity', 0.9), position: [-8, 6, -8] }
    ];
    return cfg;
}

export function applyPreset(preset, config) {
    const cfg = clone(config || defaultEngineConfig());
    if (preset === 'neon') {
        cfg.scene.background = '#120b24';
        cfg.scene.fog.color = '#120b24';
        cfg.helpers.grid.color = '#a855f7';
        cfg.helpers.grid.color2 = '#4c1d95';
        cfg.lights.find(l => l.type === 'ambient').color = '#c4b5fd';
        cfg.lights.find(l => l.type === 'point').color = '#a855f7';
    } else if (preset === 'light') {
        cfg.scene.background = '#e8eef7';
        cfg.scene.fog.color = '#e8eef7';
        cfg.scene.fog.enabled = false;
        cfg.helpers.grid.color = '#64748b';
        cfg.helpers.grid.color2 = '#cbd5e1';
        cfg.lights.find(l => l.type === 'ambient').intensity = 1.4;
        cfg.lights.find(l => l.type === 'directional').intensity = 1.8;
    } else {
        return defaultEngineConfig();
    }
    return cfg;
}
