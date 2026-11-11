/**
 * 兼容旧代码的 api 导出（内部改用 utils/http）
 */
export { apiUrl, getContextPath, CONTEXT_PATH } from './utils/http.js';

export async function apiFetch(path, options = {}) {
    const { apiUrl } = await import('./utils/http.js');
    const res = await fetch(apiUrl(path), options);
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    return res;
}