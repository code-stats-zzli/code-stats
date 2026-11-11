import { PageHeader } from './_PageHeader.js';
import { SysLog } from './sys/SysLog.js';
import { SysParams } from './sys/SysParams.js';
import { SysCluster } from './sys/SysCluster.js';
import { SysSSH } from './sys/SysSSH.js';

export const Sys = {
    components: { PageHeader, SysLog, SysParams, SysCluster, SysSSH },
    template: `
        <div class="cs-page">
            <page-header title="🖥️ 系统管理" sub="日志 / 集群 / SSH / 参数"></page-header>
            
            <div class="cs-page-body" style="flex-direction:row;gap:16px;min-height:0">
                <!-- 侧边导航 -->
                <aside class="cs-panel" style="width:200px;flex-shrink:0;padding:12px 8px;overflow-y:auto">
                    <div class="sys-menu-item" :class="{active: tab==='log'}" @click="tab='log'">
                        <span class="icon">📋</span><span>系统日志</span>
                    </div>
                    <div class="sys-menu-item" :class="{active: tab==='cluster'}" @click="tab='cluster'">
                        <span class="icon">🖧</span><span>集群管理</span>
                    </div>
                    <div class="sys-menu-item" :class="{active: tab==='ssh'}" @click="tab='ssh'">
                        <span class="icon">🖥️</span><span>远程 SSH</span>
                    </div>
                    <div class="sys-menu-item" :class="{active: tab==='params'}" @click="tab='params'">
                        <span class="icon">⚙️</span><span>系统参数</span>
                    </div>
                </aside>
                
                <!-- 内容区 -->
                <main class="cs-panel" style="flex:1;min-width:0;padding:16px;overflow:hidden;display:flex;flex-direction:column;">
                    <sys-log v-if="tab==='log'"></sys-log>
                    <sys-cluster v-if="tab==='cluster'"></sys-cluster>
                    <sys-ssh v-if="tab==='ssh'"></sys-ssh>
                    <sys-params v-if="tab==='params'"></sys-params>
                </main>
            </div>
        </div>
    `,
    data() {
        return { tab: 'log' };
    },
    style: `
        .sys-menu-item { display: flex; align-items: center; gap: 10px; padding: 10px 14px; margin: 2px 0; border-radius: 12px; cursor: pointer; font-size: 13px; color: var(--cs-text-dark); transition: 0.15s; }
        .sys-menu-item:hover { background: rgba(0,102,255,0.08); }
        .sys-menu-item.active { background: var(--cs-accent); color: #fff; box-shadow: 0 2px 8px rgba(0,102,255,0.3); }
        .sys-menu-item .icon { font-size: 16px; }
    `
};