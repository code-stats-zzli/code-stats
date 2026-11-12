import { get, post, apiUrl } from '../../../vue/shared/http.js';

export const analysisApi = {
    getCodeConfig: () => get('/face/api/code/config'),
    analyzeCode:   body => post('/face/api/code/analyze', body),
    // 目录浏览：path 为空时后端返回 config.yaml 的 rootDir
    browse:        path => get('/face/api/code/browse', { path: path || '' }),
    downloadMergeUrl: token => apiUrl('/face/api/code/download?token=' + encodeURIComponent(token))
};