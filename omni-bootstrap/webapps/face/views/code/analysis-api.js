import { get, post, apiUrl } from '../../../vue/shared/http.js';

export const analysisApi = {
    getCodeConfig: () => get('/face/api/code/config'),
    analyzeCode: body => post('/face/api/code/analyze', body),
    downloadMergeUrl: token => apiUrl('/face/api/code/download?token=' + encodeURIComponent(token))
};