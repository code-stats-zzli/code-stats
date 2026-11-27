// 3D 工作台统一 API 入口，自动带 context path。
export async function getJson(path) {
    const res = await fetch(window.apiUrl(path), { headers: { 'Accept': 'application/json' } });
    if (!res.ok) throw new Error('HTTP ' + res.status + ' ' + path);
    const text = await res.text();
    if (!text.trim()) return {};
    let json;
    try { json = JSON.parse(text); }
    catch (e) { throw new Error('响应不是 JSON: ' + path); }
    if (json && json.success === false) throw new Error(json.error || '请求失败');
    return json;
}

export async function postJson(path, body) {
    const res = await fetch(window.apiUrl(path), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
        body: JSON.stringify(body || {})
    });
    if (!res.ok) throw new Error('HTTP ' + res.status + ' ' + path);
    const text = await res.text();
    if (!text.trim()) return {};
    let json;
    try { json = JSON.parse(text); }
    catch (e) { throw new Error('响应不是 JSON: ' + path); }
    if (json && json.success === false) throw new Error(json.error || '请求失败');
    return json;
}

export function q(value) { return encodeURIComponent(value == null ? '' : String(value)); }
