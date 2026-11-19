/* ============================================================
 * OmniCode · modules/inspector/inspector-controller.js
 * 右栏"对话上下文"功能域：快捷动作折叠、动作写入输入框、
 * 模型后端/温度配置、顶栏状态同步。右栏模式显隐由 mode-controller 负责。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function InspectorController() {}

    InspectorController.prototype.init = function () {
        // 快捷动作折叠
        U.$('ocWorkflowHead').addEventListener('click', function () {
            var body = U.$('ocWorkflowBody');
            var open = body.hidden;
            body.hidden = !open;
            this.setAttribute('aria-expanded', String(open));
            this.classList.toggle('is-open', open);
        });

        // 快捷动作 → 切回对话并写入输入框
        U.$('ocWorkflowGrid').addEventListener('click', function (e) {
            var btn = e.target.closest('.oc-action');
            if (!btn) return;
            var action = btn.dataset.action;
            var bLabel = (btn.querySelector('b') || {}).textContent || '动作';
            S.workflow.promptFor(action).then(function (res) {
                bus.emit(E.MODE_CHANGED, { mode: 'chat', fromBus: true });
                setTimeout(function () {
                    OC.controllers.composer.fillInput(res.text);
                    U.setStatus('已填入「' + bLabel + '」动作', true);
                }, 50);
            });
        });

        // 后端切换
        U.$('ocBackendSelect').addEventListener('change', function () {
            store.set('backend', this.value, true);
            U.$('ocCustomCfg').hidden = this.value !== 'custom';
            S.config.save();
        });

        // 温度
        U.$('ocTemperature').addEventListener('input', function () {
            var v = parseFloat(this.value) || 0;
            store.set('temperature', v, true);
            if (U.$('ocTempVal')) U.$('ocTempVal').textContent = v.toFixed(1);
        });
        U.$('ocTemperature').addEventListener('change', function () { S.config.save(); });

        // 状态同步到顶栏
        bus.on(E.STATUS, function (p) {
            var el = U.$('ocStatus');
            if (!el) return;
            el.classList.toggle('is-error', p.ok === false);
            el.querySelector('span').textContent = p.text || '';
        });

        // 配置应用（权限/温度/后端）
        bus.on(E.BOOTSTRAP_OK, function () {
            var cfg = store.get('config') || {};
            if (U.$('ocTemperature')) {
                var t = cfg.temperature != null ? cfg.temperature : 0.7;
                U.$('ocTemperature').value = t;
                store.set('temperature', t, true);
                if (U.$('ocTempVal')) U.$('ocTempVal').textContent = Number(t).toFixed(1);
            }
            if (U.$('ocBackendSelect') && cfg.backend) {
                U.$('ocBackendSelect').value = cfg.backend;
                U.$('ocCustomCfg').hidden = cfg.backend !== 'custom';
            }
            if (cfg.permission) OC.controllers.composer.setPermission(cfg.permission);
        });
    };

    OC.controllers.inspector = new InspectorController();
})(window.OC);
