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
                agentTarget: config.agentTarget || 'local'
            }, true);
            if (config.workspace && config.workspace.path) {
                store.set('workspace', config.workspace, true);
            }
            if (config.ide) {
                var ide = store.get('ide') || {};
                ['rootDir', 'mavenDir', 'jdkDir', 'mainClass'].forEach(function (k) {
                    if (config.ide[k]) ide[k] = config.ide[k];
                });
                store.set('ide', ide, true);
            }
        },

        save: function () {
            var sel = U.$('ocModelSelect');
            var opt = sel && sel.options[sel.selectedIndex];
            var ide = store.get('ide') || {};
            var cfg = {
                model: opt ? opt.value : store.get('selectedModel'),
                backend: U.$('ocBackendSelect') ? U.$('ocBackendSelect').value : store.get('backend'),
                temperature: store.get('temperature') || 0.7,
                permission: store.get('permission') || 'default',
                lastSessionId: store.get('currentSession') ? store.get('currentSession').id : null,
                agentOn: store.get('agentOn') !== false,
                agentTarget: store.get('agentTarget') || 'local',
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
