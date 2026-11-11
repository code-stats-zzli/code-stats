/**
 * 系统管理 - 壳组件
 * 4 个子 Tab：日志 / 参数 / 集群 / SSH
 */
import { PageHeader } from './_PageHeader.js';
import { SysLog } from './sys/SysLog.js';
import { SysParams } from './sys/SysParams.js';
import { SysCluster } from './sys/SysCluster.js';
import { SysSSH } from './sys/SysSSH.js';

export const Sys = {
    components: { PageHeader, SysLog, SysParams, SysCluster, SysSSH },
    template: `
        <div class="cs-page">
            <page-header title="🖥️ 系统管理" sub="日志 / 参数 / 集群 / SSH"></page-header>
            <div class="cs-page-body" style="flex-direction:row;gap:16px;min-height:0">
                <aside class="cs-panel sys-nav" style="width:200px;flex-shrink:0;padding:10px 8px;overflow-y:auto">
                    <div class="sys-nav-item" :class="{active: tab==='log'}" @click="switchTab('log')">
                        <span class="icon">📋</span><span>系统日志</span>
                    </div>
                    <div class="sys-nav-item" :class="{active: tab==='params'}" @click="switchTab('params')">
                        <span class="icon">⚙️</span><span>系统参数</span>
                    </div>
                    <div class="sys-nav-item" :class="{active: tab==='cluster'}" @click="switchTab('cluster')">
                        <span class="icon">🖧</span><span>集群管理</span>
                    </div>
                    <div class="sys-nav-item" :class="{active: tab==='ssh'}" @click="switchTab('ssh')">
                        <span class="icon">🔐</span><span>远程 SSH</span>
                    </div>
                </aside>
                <main class="cs-panel" style="flex:1;min-width:0;padding:0;overflow:hidden;display:flex;flex-direction:column;">
                    <sys-log v-if="tab==='log'"></sys-log>
                    <sys-params v-if="tab==='params'"></sys-params>
                    <sys-cluster v-if="tab==='cluster'"></sys-cluster>
                    <sys-ssh v-if="tab==='ssh'"></sys-ssh>
                </main>
            </div>
        </div>
    `,
    data() { return { tab: 'log' }; },
    methods: {
        switchTab(t) { this.tab = t; }
    },
    style: `
        .sys-nav { gap: 2px; }
        .sys-nav-item {
            display: flex; align-items: center; gap: 10px;
            padding: 10px 14px; margin: 2px 4px; border-radius: 12px;
            cursor: pointer; font-size: 13px; color: var(--cs-text-dark, #1e293b);
            transition: 0.15s;
        }
        .sys-nav-item:hover { background: rgba(0,102,255,0.08); }
        .sys-nav-item.active {
            background: var(--cs-accent, #0066ff);
            color: #fff;
            box-shadow: 0 2px 8px rgba(0,102,255,0.3);
        }
        .sys-nav-item .icon { font-size: 16px; width: 20px; text-align: center; }
    `
};