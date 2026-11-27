import { getJson, postJson, q } from './studio-api.js';

const LOCAL_KEY = 'omni3d.scenes.v1';

export function localScenes() {
    try { return JSON.parse(localStorage.getItem(LOCAL_KEY) || '[]'); }
    catch (e) { return []; }
}

function writeLocal(scenes) {
    localStorage.setItem(LOCAL_KEY, JSON.stringify(scenes));
}

function upsertLocal(record) {
    const scenes = localScenes();
    const idx = scenes.findIndex(s => s.id === record.id);
    if (idx >= 0) scenes[idx] = record; else scenes.unshift(record);
    writeLocal(scenes);
}

export async function listScenes() {
    try {
        const rows = await getJson('/3d/api/scenes');
        if (Array.isArray(rows)) return rows;
        throw new Error('场景列表格式错误');
    } catch (e) {
        return localScenes().map(s => ({
            id: s.id, name: s.name, mode: s.mode,
            objectCount: (s.config?.objects || []).length,
            updatedAt: s.updatedAt
        }));
    }
}

export async function saveScene(record) {
    const payload = { id: record.id, name: record.name, mode: record.mode, config: record.config };
    try {
        const res = await postJson('/3d/api/scene/save', payload);
        const saved = res.scene || payload;
        upsertLocal({ ...payload, updatedAt: saved.updatedAt || new Date().toISOString() });
        return { record: saved, source: 'server' };
    } catch (e) {
        const local = { ...payload, id: payload.id || 'local-' + Date.now(), updatedAt: new Date().toISOString() };
        upsertLocal(local);
        return { record: local, source: 'local', error: e.message };
    }
}

export async function loadScene(id) {
    try {
        const res = await getJson('/3d/api/scene/get?id=' + q(id));
        if (res.scene && res.scene.config) return { scene: res.scene, source: 'server' };
        throw new Error('场景不存在');
    } catch (e) {
        const local = localScenes().find(s => s.id === id);
        if (local) return { scene: local, source: 'local', error: e.message };
        throw e;
    }
}

export async function deleteScene(id) {
    try { await postJson('/3d/api/scene/delete', { id }); }
    catch (e) { /* 本地仍然删除 */ }
    writeLocal(localScenes().filter(s => s.id !== id));
}
