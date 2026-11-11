/**
 * 统一下载工具
 * 支持：Blob / 文本 / JSON / CSV / Excel(CSV) / URL / Response
 *
 * 所有函数都返回 Promise，便于串行控制或错误处理
 */

/**
 * 下载 Blob
 */
export function downloadBlob(blob, filename = 'download') {
    return new Promise((resolve, reject) => {
        try {
            const url = URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.href = url;
            a.download = filename;
            document.body.appendChild(a);
            a.click();
            document.body.removeChild(a);
            setTimeout(() => {
                URL.revokeObjectURL(url);
                resolve();
            }, 1000);
        } catch (e) {
            reject(e);
        }
    });
}

/**
 * 下载文本
 */
export function downloadText(text, filename = 'download.txt', mime = 'text/plain;charset=utf-8') {
    const blob = new Blob([text], { type: mime });
    return downloadBlob(blob, filename);
}

/**
 * 下载 JSON
 */
export function downloadJson(obj, filename = 'download.json') {
    let text;
    try {
        text = JSON.stringify(obj, null, 2);
    } catch (e) {
        return Promise.reject(new Error('JSON 序列化失败：' + e.message));
    }
    return downloadText(text, filename, 'application/json;charset=utf-8');
}

function escapeCsvCell(v) {
    if (v == null) return '';
    let s = String(v);
    if (s.includes(',') || s.includes('"') || s.includes('\n') || s.includes('\r')) {
        s = '"' + s.replace(/"/g, '""') + '"';
    }
    return s;
}

/**
 * 下载 CSV
 * @param {Array<Object>|Array<Array>} rows
 * @param {string} filename
 * @param {Array<{key, title}>} headers  可选
 */
export function downloadCsv(rows, filename = 'download.csv', headers = null) {
    if (!Array.isArray(rows) || rows.length === 0) {
        return Promise.reject(new Error('无数据可导出'));
    }

    let columns = headers;
    if (!columns) {
        if (Array.isArray(rows[0])) {
            columns = rows[0].map((_, i) => ({ key: i, title: String(i + 1) }));
        } else {
            columns = Object.keys(rows[0]).map(k => ({ key: k, title: k }));
        }
    }

    const lines = [];
    lines.push(columns.map(c => escapeCsvCell(c.title)).join(','));
    rows.forEach(row => {
        if (Array.isArray(row)) {
            lines.push(row.map(escapeCsvCell).join(','));
        } else {
            lines.push(columns.map(c => escapeCsvCell(row[c.key])).join(','));
        }
    });

    const text = '\uFEFF' + lines.join('\r\n');
    return downloadText(text, filename, 'text/csv;charset=utf-8');
}

/**
 * 下载 Excel（简化为 CSV，避免引入 xlsx 库）
 * 如需要真正的 .xlsx，请调用后端接口
 */
export function downloadExcel(rows, filename = 'download.csv', headers = null) {
    if (!filename.endsWith('.csv')) {
        filename = filename.replace(/\.xlsx?$/, '') + '.csv';
    }
    return downloadCsv(rows, filename, headers);
}

/**
 * 通过 URL 下载（用于后端直接返回文件流）
 */
export function downloadUrl(url) {
    return new Promise((resolve, reject) => {
        try {
            const a = document.createElement('a');
            a.href = url;
            a.target = '_blank';
            a.rel = 'noopener';
            document.body.appendChild(a);
            a.click();
            document.body.removeChild(a);
            setTimeout(resolve, 500);
        } catch (e) {
            reject(e);
        }
    });
}

/**
 * 从 fetch Response 直接下载
 */
export async function downloadResponse(response, fallbackName = 'download') {
    if (!response.ok) {
        throw new Error('HTTP ' + response.status + ' ' + response.statusText);
    }
    const disposition = response.headers.get('content-disposition') || '';
    let filename = fallbackName;
    const m1 = disposition.match(/filename\*=UTF-8''([^;]+)/i);
    const m2 = disposition.match(/filename="?([^";]+)"?/i);
    if (m1 && m1[1]) {
        try { filename = decodeURIComponent(m1[1]); } catch (e) { filename = m1[1]; }
    } else if (m2 && m2[1]) {
        filename = m2[1];
    }
    const blob = await response.blob();
    return downloadBlob(blob, filename);
}