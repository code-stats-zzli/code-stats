/* ============================================================
 * OmniCode · services/config-service.js
 * 配置领域：把模型/后端/温度/权限/最后会话/工作区/构建环境持久化到后端。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, U = OC.util;

    OC.services.config = {
        apply: function (config) {
            if (!config) return;
            store.patch({
                permission: config.permission || 'default',
                temperature: config.temperature != null ? config.temperature : 0.7,
                backend: config.backend || 'ollama',
                agentOn: config.agentOn !== false,
                agentTarget: config.agentTarget || 'auto'
            }, true);
            var ws = config.workspace && config.workspace.path ? config.workspace : null;
            var wsLocal = !!(ws && (!ws.source || ws.source === 'local'));
            if (ws) store.set('workspace', ws, true);
            if (config.ide) {
                var ide = store.get('ide') || {};
                ['rootDir', 'mavenDir', 'jdkDir', 'mainClass'].forEach(function (k) {
                    if (k === 'rootDir' && wsLocal) return;
                    if (config.ide[k]) ide[k] = config.ide[k];
                });
                if (wsLocal) ide.rootDir = String(ws.path).replace(/\\/g, '/');
                store.set('ide', ide, true);
            }
        },

        save: function () {
            var sel = U.$('ocModelSelect');
            var opt = sel && sel.options[sel.selectedIndex];
            var ide = store.get('ide') || {};
            var ws = store.get('workspace');
            if (ws && ws.path && (!ws.source || ws.source === 'local')) {
                ide.rootDir = String(ws.path).replace(/\\/g, '/');
                store.set('ide', ide, true);
            }
            var cfg = {
                model: opt ? opt.value : store.get('selectedModel'),
                backend: U.$('ocBackendSelect') ? U.$('ocBackendSelect').value : store.get('backend'),
                temperature: store.get('temperature') || 0.7,
                permission: store.get('permission') || 'default',
                lastSessionId: store.get('currentSession') ? store.get('currentSession').id : null,
                currentProjectId: store.get('currentProject') ? store.get('currentProject').id : null,
                agentOn: store.get('agentOn') !== false,
                agentTarget: store.get('agentTarget') || 'auto',
                workspace: store.get('workspace') || null,
                ide: {
                    rootDir: ide.rootDir || '',
                    mavenDir: ide.mavenDir || '',
                    jdkDir: ide.jdkDir || '',
                    mainClass: ide.mainClass || 'com.omni.Bootstrap'
                }
            };
            store.set('config', cfg, true);
            return http.post('/workbench/api/config/save', { config: cfg });
        }
    };
})(window.OC);
