import { get, post, apiUrl } from '../../../vue/shared/http.js';

export const analysisApi = {
    getCodeConfig: () => get('/face/api/code/config'),
    analyzeCode:   body => post('/face/api/code/analyze', body),
    browse:        path => get('/face/api/code/browse', { path: path || '' }),
    downloadMergeUrl: token => apiUrl('/face/api/code/download?token=' + encodeURIComponent(token)),
    parseImport:   content => post('/face/api/code/import/parse', { content: content }),
    executeImport: body => post('/face/api/code/import/execute', body),
    /** ★ 新增：扫描根目录下的模块列表 */
    getModules:    rootDir => get('/face/api/code/modules', { rootDir: rootDir || '' })
};