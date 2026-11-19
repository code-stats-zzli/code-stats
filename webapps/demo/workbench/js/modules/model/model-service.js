/* ============================================================
 * OmniCode · services/model-service.js
 * 模型领域：模型列表渲染选项、应用/保存选择。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events;

    OC.services.model = {
        /** 用后端返回的模型列表填充输入框下拉 + 右栏展示 */
        renderOptions: function () {
            var models = store.get('models') || [];
            var sel = U.$('ocModelSelect');
            if (sel) {
                sel.innerHTML = models.map(function (m) {
                    return '<option value="' + U.escapeHtml(m.value) + '" data-backend="' +
                        U.escapeHtml(m.backend) + '"' + (m.isDefault ? ' selected' : '') + '>' +
                        U.escapeHtml(m.label) + '</option>';
                }).join('');
            }
            var def = models.find(function (m) { return m.isDefault; });
            if (def) this.apply(def);
        },

        /** 应用某个模型到 store 与右栏 UI */
        apply: function (m) {
            store.patch({
                selectedModel: m.value,
                backend: m.backend,
                temperature: store.get('temperature') || 0.7
            }, true);
            var desc = m.desc || '';
            if (U.$('ocModelDesc')) U.$('ocModelDesc').textContent = desc;
            var local = m.backend === 'ollama' || m.backend === 'project';
            if (U.$('ocModelTag')) {
                U.$('ocModelTag').textContent = local ? '本地 · 免费' : '云端 API';
                U.$('ocModelTag').style.background = local ? 'var(--success-soft)' : 'var(--brand-50)';
                U.$('ocModelTag').style.color = local ? 'var(--success)' : 'var(--brand-700)';
            }
            if (U.$('ocModelName')) U.$('ocModelName').textContent = m.label;
            if (U.$('ocComposerModel')) U.$('ocComposerModel').textContent = m.label;
            if (U.$('ocBackendSelect')) U.$('ocBackendSelect').value = m.backend;
            OC.bus.emit(E.MODEL_CHANGED, m);
        },

        /** 从下拉当前选中项同步 */
        syncFromSelect: function () {
            var sel = U.$('ocModelSelect');
            if (!sel || !sel.options.length) return;
            var opt = sel.options[sel.selectedIndex];
            var m = {
                value: opt.value,
                backend: opt.dataset.backend || 'ollama',
                label: opt.textContent,
                desc: ''
            };
            var found = (store.get('models') || []).find(function (x) { return x.value === m.value; });
            if (found) m.desc = found.desc;
            this.apply(m);
        }
    };
})(window.OC);
