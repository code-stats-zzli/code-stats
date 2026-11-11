export function getContextPath() {
    const parts = window.location.pathname.split('/');
    return (parts.length > 1 && parts[1]) ? '/' + parts[1] : '';
}
export const CONTEXT_PATH = getContextPath();
export function apiUrl(path) {
    return CONTEXT_PATH + (path.startsWith('/') ? path : '/' + path);
}
export async function apiFetch(path, options = {}) {
    const res = await fetch(apiUrl(path), options);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res;
}