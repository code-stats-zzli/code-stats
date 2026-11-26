/* RepoArch · modules/config/config-controller.js
 * 扫描配置表单：加载默认值、收集表单值、填充排除目录。
 */
(function (RA) {
    'use strict';
    function ConfigController() {}

    ConfigController.prototype.init = function () {
        var self = this;
        RA.services.config.load().then(function (res) {
            RA.store.config = res.data;
            self.fillForm(res.data);
        }).catch(function (e) {
            RA.util.setStatus('配置加载失败', 'error');
            RA.util.toast(e.message);
        });
    };

    ConfigController.prototype.fillForm = function (cfg) {
        if (!cfg) return;
        document.getElementById('raExcludeDirs').value = cfg.excludeDirs || '';
        // 首次进入时根目录默认用当前项目（相对路径 . 也有效）
        var root = document.getElementById('raRootDir');
        if (!root.value || root.value === '.') {
            root.value = (window.RA_DEFAULT_ROOT || '.');
        }
    };

    ConfigController.prototype.collect = function () {
        return {
            rootDir: document.getElementById('raRootDir').value.trim() || '.',
            maxDepth: parseInt(document.getElementById('raMaxDepth').value, 10) || 12,
            maxFiles: parseInt(document.getElementById('raMaxFiles').value, 10) || 4000,
            groupDepth: parseInt(document.getElementById('raGroupDepth').value, 10) || 1,
            excludeDirs: document.getElementById('raExcludeDirs').value.trim(),
            includeExts: document.getElementById('raIncludeExts').value.trim()
        };
    };

    RA.controllers.config = new ConfigController();
})(window.RA);
