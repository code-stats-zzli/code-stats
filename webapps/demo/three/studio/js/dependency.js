import { getJson, q } from './studio-api.js';

const TYPE_COLORS = {
    controller: '#60a5fa', service: '#22c55e', mapper: '#f59e0b', repository: '#f59e0b',
    entity: '#a855f7', model: '#a855f7', util: '#06b6d4', config: '#ec4899',
    component: '#14b8a6', framework: '#ef4444', other: '#94a3b8'
};

export function typeColor(type) {
    const key = String(type || '').toLowerCase();
    if (TYPE_COLORS[key]) return TYPE_COLORS[key];
    for (const k of Object.keys(TYPE_COLORS)) if (key.includes(k)) return TYPE_COLORS[k];
    let hash = 0;
    for (let i = 0; i < key.length; i++) hash = (hash * 31 + key.charCodeAt(i)) >>> 0;
    return ['#60a5fa', '#22c55e', '#f59e0b', '#a855f7', '#06b6d4', '#ec4899'][hash % 6];
}

export function classLabel(fullName) {
    const parts = String(fullName || '').split(/[.\/]/);
    return parts[parts.length - 1].replace(/\$/, '·');
}

export async function loadClasses(rootDir) {
    const res = await getJson('/3d/api/classes?rootDir=' + q(rootDir || ''));
    return Array.isArray(res.classes) ? res.classes : [];
}

export async function loadGraph({ rootDir, className, limit }) {
    let path = '/3d/api/graph?rootDir=' + q(rootDir || '') + '&limit=' + q(limit || 160);
    if (className) path += '&className=' + q(className);
    const data = await getJson(path);
    if (data.error) throw new Error(data.error);
    return data;
}

/** 将真实依赖分析结果转换为统一引擎可渲染的 objects / edges。 */
export function buildGraphScene(graph) {
    const nodes = Array.isArray(graph?.nodes) ? graph.nodes.slice() : [];
    const links = Array.isArray(graph?.links) ? graph.links : [];
    const degree = new Map();
    const deps = new Map();
    const callers = new Map();
    for (const link of links) {
        const s = String(link.source), t = String(link.target);
        degree.set(s, (degree.get(s) || 0) + 1);
        degree.set(t, (degree.get(t) || 0) + 1);
        if (!deps.has(s)) deps.set(s, []);
        if (!callers.has(t)) callers.set(t, []);
        deps.get(s).push(t);
        callers.get(t).push(s);
    }
    nodes.sort((a, b) => {
        const da = degree.get(String(a.id)) || 0;
        const db = degree.get(String(b.id)) || 0;
        if (da !== db) return db - da;
        return String(a.id).localeCompare(String(b.id));
    });

    const classToNode = new Map();
    const objects = nodes.map((node, i) => {
        const classId = String(node.id);
        const nodeId = 'g' + i;
        classToNode.set(classId, nodeId);
        const deg = degree.get(classId) || 0;
        return {
            id: nodeId,
            type: 'primitive',
            geometry: {
                type: deg > 12 ? 'cylinder' : 'sphere',
                radius: Math.min(0.4 + deg * 0.045, 1.15),
                height: 1.4,
                segments: 22
            },
            material: {
                type: 'standard',
                color: typeColor(node.type),
                emissive: deg > 12 ? typeColor(node.type) : undefined,
                metalness: 0.35,
                roughness: 0.42,
                opacity: 0.95
            },
            position: layoutPosition(i, nodes.length),
            label: { text: classLabel(classId), offset: [0, 1, 0] },
            data: {
                name: classLabel(classId),
                classId,
                type: node.type || 'other',
                degree: deg,
                dependencyCount: (deps.get(classId) || []).length,
                callerCount: (callers.get(classId) || []).length,
                deps: (deps.get(classId) || []).slice(0, 12).map(classLabel),
                callers: (callers.get(classId) || []).slice(0, 12).map(classLabel),
                kind: 'dependency'
            }
        };
    });

    const edges = [];
    for (const link of links) {
        const s = classToNode.get(String(link.source));
        const t = classToNode.get(String(link.target));
        if (s && t && s !== t) edges.push({ source: s, target: t });
    }

    return {
        objects,
        edges,
        nodeMap: classToNode,
        stats: {
            totalClasses: graph.totalClasses ?? nodes.length,
            totalEdges: graph.totalEdges ?? links.length,
            renderedNodes: nodes.length,
            renderedEdges: edges.length,
            analysisTimeMs: graph.analysisTimeMs ?? 0,
            truncated: !!graph.truncated
        }
    };
}

function layoutPosition(index, total) {
    if (index === 0) return [0, 1.2, 0];
    let ring = 1, start = 1, count = 8;
    while (index >= start + count) { start += count; ring++; count = 8 * ring; }
    const i = index - start;
    const radius = 5.2 * ring;
    const angle = (i / Math.max(1, count)) * Math.PI * 2 + ring * 0.32;
    return [
        Number((Math.cos(angle) * radius).toFixed(2)),
        Number(((i % 3) - 1) * 1.15 + 1.2),
        Number((Math.sin(angle) * radius).toFixed(2))
    ];
}

export function graphInfoHtml(data) {
    if (!data) return '<div class="empty">点击画布中的类节点查看详情</div>';
    const list = arr => arr.length ? arr.map(x => '<li>' + escapeHtml(x) + '</li>').join('') : '<li>无</li>';
    return `
        <div style="font-size:15px;font-weight:700;color:#bfdbfe;margin-bottom:4px">${escapeHtml(data.name)}</div>
        <div style="color:#64748b;word-break:break-all;margin-bottom:10px;font-size:11px">${escapeHtml(data.classId)}</div>
        <div class="graph-stat">
            <div><b>${data.degree}</b><span>关联度</span></div>
            <div><b>${data.dependencyCount}</b><span>依赖数</span></div>
            <div><b>${data.callerCount}</b><span>被依赖</span></div>
            <div><b>${escapeHtml(String(data.type))}</b><span>类型</span></div>
        </div>
        <div style="color:#93c5fd;margin:8px 0 4px">依赖（前 12）</div><ul style="color:#94a3b8;padding-left:18px;margin:0 0 10px">${list(data.deps || [])}</ul>
        <div style="color:#93c5fd;margin:8px 0 4px">被依赖（前 12）</div><ul style="color:#94a3b8;padding-left:18px;margin:0">${list(data.callers || [])}</ul>
        <div class="btn-row"><button class="btn small primary" id="focusClassBtn">聚焦该类子图</button></div>
    `;
}

function escapeHtml(value) {
    return String(value).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}
