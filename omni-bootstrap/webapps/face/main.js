import { Component } from '../vue/core/Component.js';
import '../vue/ui/index.js';          // 全局注册 15 个 UI 组件（ui-table/ui-modal/ui-form 等）
import { App } from './layout/App.js';

const app = new Component(App);
app.mount('#app');