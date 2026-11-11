/** 文件校验（UiUpload / UiDropZone 共用） */

/**
 * @param {File[]} files
 * @param {{accept?:string, maxSize?:number, multiple?:boolean}} opts
 * @returns {{valid: File[], errors: Array<{file: File, message: string}>}}
 */
export function validateFiles(files, opts = {}) {
    const { accept = '', maxSize = 0, multiple = false } = opts;
    let list = Array.from(files || []);
    if (!multiple) list = list.slice(0, 1);

    const patterns = accept
        ? String(accept).split(',').map(s => s.trim()).filter(Boolean)
        : [];

    const valid = [];
    const errors = [];
    list.forEach(f => {
        if (maxSize && f.size > maxSize) {
            errors.push({ file: f, message: '文件过大' });
            return;
        }
        if (patterns.length) {
            const match = patterns.some(p => {
                if (p.startsWith('.')) return f.name.toLowerCase().endsWith(p.toLowerCase());
                return f.type === p;
            });
            if (!match) {
                errors.push({ file: f, message: '文件类型不匹配' });
                return;
            }
        }
        valid.push(f);
    });
    return { valid, errors };
}