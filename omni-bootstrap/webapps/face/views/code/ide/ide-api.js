import { get, post } from '../../../../vue/shared/http.js';

export const ideApi = {
    listProjects:   () => get('/face/api/ide/projects'),

    browse:         path => get('/face/api/ide/tree', { path: path || '' }),

    readFile:       path => get('/face/api/ide/file', { path }),
    saveFile:       body => post('/face/api/ide/file', body),

    getRunConfig:   () => get('/face/api/ide/run-config'),
    saveRunConfig:  body => post('/face/api/ide/run-config', body),

    getJdkMaven:    () => get('/face/api/ide/jdk-maven'),
    saveJdkMaven:   body => post('/face/api/ide/jdk-maven', body),

    runLifecycle:   body => post('/face/api/ide/lifecycle', body),
    
    // 执行启动命令的核心接口
    runMain:        body => post('/face/api/ide/run', body),
    stopProcess:    sessionId => post('/face/api/ide/stop', { sessionId }),

    getConsole:     sessionId => get('/face/api/ide/console', { sessionId })
};