/* ============================================================
 * omniCode · controllers/inspector-controller.js
 * 负责：右栏工作流折叠、动作点击写入输入框、模型后端/温度、用量重置。
 * ============================================================ */
(function (OC) {
    'use strict';
    var store = OC.store, U = OC.util, E = OC.Events, bus = OC.bus, S = OC.services;

    function InspectorController() {}

    InspectorController.prototype.init = function () {
        var self = this;

        // 工作流折叠（默认折叠）
        U.$('ocWorkflowHead').addEventListener('click', function () {
            var panel = U.$('ocWorkflow');
            var open = !panel.classList.contains('is-open');
            panel.classList.toggle('is-open', open);
            U.$('ocWorkflowBody').hidden = !open;
            U.$('ocWorkflowHead').setAttribute('aria-expanded', String(open));
        });

        // 工作流动作 → 写入输入框（不直接执行）
        U.$('ocWorkflowGrid').addEventListener('click', function (e) {
            var btn = e.target.closest('.oc-action');
            if (!btn) return;
            var action = btn.dataset.action;
            S.workflow.promptFor(action).then(function (res) {
                OC.controllers.composer.fillInput(res.text);
                U.setStatus('已填入「' + (btn.querySelector('b') || {}).textContent + '」动作', true);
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

        // 用量重置
        U.$('ocUsageReset').addEventListener('click', function () {
            S.usage.reset().then(function () { U.toast('用量统计已重置'); });
        });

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
