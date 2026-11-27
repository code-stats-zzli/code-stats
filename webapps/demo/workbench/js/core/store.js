/* ============================================================
 * OmniCode · core/store.js
 * 单一状态源：集中管理应用状态，提供受控读写与变更订阅。
 * Controller 只读/派发，不各自持有全局状态。
 * ============================================================ */
(function (OC) {
    'use strict';

    function Store(initial) {
        this.state = Object.assign({
            sessions: [],
            currentSession: null,
            currentProject: null,
            messages: [],
            models: [],
            usage: null,
            config: {},
            attachments: [],
            projects: [],
            projectList: [],
            permission: 'default',
            sending: false,
            selectedModel: null,
            backend: 'ollama',
            temperature: 0.7,
            connectors: { database: [], ssh: [] },
            // 工作模式：chat / ide / connector
            mode: 'chat',
            inspectorOpen: false,
            // IDE 编辑器状态
            ide: {
                path: null, content: '', dirty: false,
                rootDir: '', mavenDir: '', jdkDir: '', mainClass: 'com.omni.Bootstrap'
            },
            // 连接器操作台当前选中的连接
            activeConn: null
        }, initial || {});
        this._subs = [];
    }

    Store.prototype.subscribe = function (fn) {
        this._subs.push(fn);
        var self = this;
        return function () {
            var i = self._subs.indexOf(fn);
            if (i >= 0) self._subs.splice(i, 1);
        };
    };

    Store.prototype._notify = function (keys) {
        this._subs.forEach(function (fn) {
            try { fn(keys); } catch (e) { console.error('[OC.store] subscriber error:', e); }
        });
    };

    Store.prototype.set = function (key, value, silent) {
        this.state[key] = value;
        if (!silent) this._notify([key]);
        return value;
    };

    Store.prototype.patch = function (obj, silent) {
        var keys = Object.keys(obj);
        keys.forEach(function (k) { this.state[k] = obj[k]; }, this);
        if (!silent) this._notify(keys);
    };

    Store.prototype.get = function (key) { return this.state[key]; };

    OC.store = new Store();
})(window.OC);
