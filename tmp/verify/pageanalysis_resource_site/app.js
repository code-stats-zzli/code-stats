// 与 webapps/demo/files/files.js 同构：事件用 addEventListener 绑定、window.open 下载、prompt 新建目录
const API_BASE = window.apiUrl ? window.apiUrl('/files/api') : '/files/api';

const TYPES = { images: '图片', pages: '页面', drivers: '驱动' };
let currentType = 'images';
let currentSubPath = '';

function esc(s) { return String(s == null ? '' : s); }

async function loadResourceTypes() {
    const typesResp = await fetch(`${API_BASE}/resources/types`);
    const countsResp = await fetch(`${API_BASE}/resources/count`);
    const types = await typesResp.json();
    const counts = await countsResp.json();
    const box = document.getElementById('resourceTypeList');
    let html = '';
    for (const key of Object.keys(types)) {
        html += '<div class="resource-type-item" data-type="' + esc(key) + '">'
            + '<span class="name">' + esc(types[key]) + '</span>'
            + '<span class="count">' + (counts[key] || 0) + '</span></div>';
    }
    box.innerHTML = html;
    box.querySelectorAll('.resource-type-item').forEach(function (el) {
        el.addEventListener('click', function () { switchType(el.dataset.type); });
    });
}

function switchType(type) {
    currentType = type;
    currentSubPath = '';
    refreshList();
}

function renderBreadcrumb() {
    const box = document.getElementById('breadcrumb');
    box.innerHTML = '<span class="bc-item bc-type" data-nav="">' + esc(TYPES[currentType]) + '</span>';
    box.querySelectorAll('.bc-item').forEach(function (el) {
        el.addEventListener('click', function () { currentSubPath = el.dataset.nav || ''; refreshList(); });
    });
}

async function refreshList() {
    renderBreadcrumb();
    const url = `${API_BASE}/resources/list?type=${encodeURIComponent(currentType)}&path=${encodeURIComponent(currentSubPath)}`;
    const resp = await fetch(url);
    const list = await resp.json();
    renderResourceList(list);
}

function renderResourceList(list) {
    const box = document.getElementById('resourceListPanel');
    let html = '<div class="resource-grid">';
    for (const item of list) {
        const fullPath = item.fullRelPath || item.name;
        html += '<div class="resource-card ' + (item.isDirectory ? 'is-dir' : 'is-file') + '" '
            + 'data-name="' + esc(item.name) + '" data-full-path="' + esc(fullPath) + '" '
            + 'data-is-dir="' + item.isDirectory + '" title="' + (item.isDirectory ? '双击进入目录' : '双击打开 / 下载') + '">'
            + '<div class="res-name">' + esc(item.name) + '</div>'
            + '<div class="res-actions">'
            + (item.isDirectory ? '' : '<button class="res-action-btn" data-action="download" title="下载">⬇️</button>')
            + '<button class="res-action-btn res-delete" data-action="delete" title="删除">🗑️</button>'
            + '</div></div>';
    }
    box.innerHTML = html + '</div>';

    box.querySelectorAll('.resource-card').forEach(function (card) {
        card.addEventListener('dblclick', function (e) {
            if (e.target.closest('.res-action-btn')) return;
            const isDir = card.dataset.isDir === 'true';
            const path = card.dataset.fullPath;
            if (isDir) { currentSubPath = path; refreshList(); }
            else { window.open(`${API_BASE}/resources/preview?type=${currentType}&path=${encodeURIComponent(path)}`, '_blank'); }
        });
    });
    box.querySelectorAll('.res-action-btn').forEach(function (btn) {
        btn.addEventListener('click', function (e) {
            e.stopPropagation();
            const card = btn.closest('.resource-card');
            const path = card.dataset.fullPath;
            const action = btn.dataset.action;
            if (action === 'download') downloadResource(path);
            else if (action === 'delete') deleteResource(path);
        });
    });
}

function downloadResource(fullPath) {
    window.open(`${API_BASE}/resources/download?type=${currentType}&path=${encodeURIComponent(fullPath)}`, '_blank');
}

async function deleteResource(fullPath) {
    if (!confirm('确定删除「' + fullPath + '」吗？')) return;
    const resp = await fetch(`${API_BASE}/resources/delete`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ type: currentType, path: fullPath })
    });
    await resp.json();
    refreshList();
}

async function createSubDirectory() {
    const name = prompt('请输入子目录名称：');
    if (!name || !name.trim()) return;
    const resp = await fetch(`${API_BASE}/resources/mkdir`, {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ type: currentType, path: currentSubPath, name: name.trim() })
    });
    await resp.json();
    refreshList();
}

async function uploadGenericResources(files) {
    if (!files || files.length === 0) return;
    const fd = new FormData();
    fd.append('file', files[0]);
    fd.append('type', currentType);
    fd.append('path', currentSubPath);
    const resp = await fetch(`${API_BASE}/resources/upload`, { method: 'POST', body: fd });
    await resp.json();
    refreshList();
}

document.getElementById('newSubDirBtn').addEventListener('click', createSubDirectory);
document.getElementById('uploadResourceBtn').addEventListener('click', function () {
    const input = document.getElementById('resourceFileInput');
    input.value = '';
    input.click();
});
document.getElementById('resourceFileInput').addEventListener('change', function (e) {
    uploadGenericResources(Array.from(e.target.files || []));
});
document.getElementById('refreshResourcesBtn').addEventListener('click', function () {
    loadResourceTypes();
    refreshList();
});

loadResourceTypes();
refreshList();
