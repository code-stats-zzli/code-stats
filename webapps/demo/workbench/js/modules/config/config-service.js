/* ============================================================
 * OmniCode · services/config-service.js
 * 配置领域：把模型/后端/温度/权限/最后会话持久化到后端。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store;

    OC.services.config = {
        apply: function (config) {
            if (!config) return;
            store.patch({
                permission: config.permission || 'default',
                temperature: config.temperature != null ? config.temperature : 0.7,
                backend: config.backend || 'ollama'
            }, true);
        },

        save: function () {
            var sel = OC.util.$('ocModelSelect');
            var opt = sel && sel.options[sel.selectedIndex];
            var cfg = {
                model: opt ? opt.value : store.get('selectedModel'),
                backend: OC.util.$('ocBackendSelect') ? OC.util.$('ocBackendSelect').value : store.get('backend'),
                temperature: store.get('temperature') || 0.7,
                permission: store.get('permission') || 'default',
                lastSessionId: store.get('currentSession') ? store.get('currentSession').id : null
            };
            store.set('config', cfg, true);
            return http.post('/workbench/api/config/save', { config: cfg });
        }
    };
})(window.OC);
