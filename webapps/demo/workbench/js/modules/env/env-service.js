/* ============================================================
 * OmniCode · services/env-service.js
 * 环境领域：扫描本机 JDK / Maven 安装路径，供「运行与构建配置」直接选用。
 * ============================================================ */
(function (OC) {
    'use strict';
    var http = OC.http, store = OC.store, bus = OC.bus, E = OC.Events;

    OC.services.env = {
        /** 扫描环境（结果缓存在 store.envScan） */
        scan: function (root, force) {
            var cached = store.get('envScan');
            if (cached && !force) return Promise.resolve(cached);
            return http.post('/workbench/api/env/scan', { root: root || '' }).then(function (d) {
                if (!d || d.success === false) return { jdks: [], mavens: [], project: {} };
                store.set('envScan', d, true);
                bus.emit(E.ENV_SCANNED, d);
                return d;
            }).catch(function () {
                return { jdks: [], mavens: [], project: {} };
            });
        },

        /** 挑选最合适的 JDK：优先当前运行环境 */
        bestJdk: function (data) {
            var list = (data && data.jdks) || [];
            var current = data && data.current ? (data.current.javaHome || '') : '';
            var hit = list.filter(function (j) {
                return current && j.path.replace(/\\/g, '/').indexOf(current.replace(/\\/g, '/')) === 0;
            })[0];
            return hit || list[0] || null;
        },

        /** 挑选最合适的 Maven：优先环境变量，其次最新扫描结果 */
        bestMaven: function (data) {
            var list = (data && data.mavens) || [];
            var env = data && data.current ? (data.current.envMavenHome || '') : '';
            var hit = list.filter(function (m) {
                return env && m.path.replace(/\\/g, '/').indexOf(env.replace(/\\/g, '/')) === 0;
            })[0];
            return hit || list[0] || null;
        }
    };
})(window.OC);
