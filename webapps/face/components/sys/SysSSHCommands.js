/**
 * SSH 常用命令文档（纯前端静态）
 * 4 个步骤 × 多个命令 × 复制按钮
 */
import { Message } from '../../../vue/ui/feedback.js';

const STEPS = [
    {
        title: '打开终端 / 建立 SSH 连接',
        icon: '🖥️',
        blocks: [
            {
                title: 'Windows · PowerShell',
                commands: [
                    { label: '直接启动', cmd: 'powershell' },
                    { label: '跳过配置文件', cmd: 'powershell -NoProfile' }
                ]
            },
            {
                title: 'SSH 连接',
                commands: [
                    { label: '默认端口', cmd: 'ssh user@host' },
                    { label: '指定端口', cmd: 'ssh user@host -p 2222' },
                    { label: '指定私钥', cmd: 'ssh -i /path/to/key user@host' }
                ]
            }
        ]
    },
    {
        title: '探测 SSH 服务',
        icon: '🔌',
        blocks: [
            {
                title: 'PowerShell',
                commands: [
                    { label: '探测端口', cmd: 'Test-NetConnection -ComputerName <host> -Port 22' },
                    { label: '静默模式', cmd: 'Test-NetConnection -ComputerName 192.168.1.10 -Port 22 -InformationLevel Quiet' }
                ]
            },
            {
                title: 'Linux',
                commands: [
                    { label: 'nc 探测', cmd: 'nc -zv <host> 22' },
                    { label: '查看监听', cmd: 'ss -tlnp | grep :22' }
                ]
            }
        ]
    },
    {
        title: '启动 / 关闭服务',
        icon: '⚙️',
        blocks: [
            {
                title: 'Windows · PowerShell',
                commands: [
                    { label: '查看状态', cmd: 'Get-Service MySQL80' },
                    { label: '启动', cmd: 'Start-Service MySQL80' },
                    { label: '停止', cmd: 'Stop-Service MySQL80' },
                    { label: '自动启动', cmd: 'Set-Service MySQL80 -StartupType Automatic' }
                ]
            },
            {
                title: 'Linux · systemctl',
                commands: [
                    { label: '查看状态', cmd: 'systemctl status nginx' },
                    { label: '启动', cmd: 'systemctl start nginx' },
                    { label: '停止', cmd: 'systemctl stop nginx' }
                ]
            }
        ]
    },
    {
        title: '端口探测',
        icon: '🔍',
        blocks: [
            {
                title: 'PowerShell',
                commands: [
                    { label: '探测端口', cmd: 'Test-NetConnection -ComputerName <host> -Port <port>' }
                ]
            },
            {
                title: 'Linux',
                commands: [
                    { label: 'nc', cmd: 'nc -zv <host> <port>' },
                    { label: '查看占用', cmd: 'lsof -i :<port>' }
                ]
            }
        ]
    }
];

export const SysSSHCommands = {
    template: `
        <div class="sys-cmd-doc">
            <div class="sys-cmd-intro">
                📖 提供打开终端、探测 SSH 服务、启停服务、端口探测的常用命令。点击 📋 复制。
            </div>
            <div v-for="(step, si) in steps" :key="si" class="sys-cmd-step">
                <div class="sys-cmd-step-head">
                    <span class="step-num">{{si + 1}}</span>
                    <span class="step-title">{{step.icon}} {{step.title}}</span>
                </div>
                <div v-for="(block, bi) in step.blocks" :key="bi" class="sys-cmd-block">
                    <div class="block-title">{{block.title}}</div>
                    <div v-for="(c, ci) in block.commands" :key="ci" class="cmd-row">
                        <span class="cmd-label">{{c.label}}</span>
                        <code class="cmd-code">{{c.cmd}}</code>
                        <button class="copy-btn" @click="copyText(c.cmd)">📋</button>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() { return { steps: STEPS }; },
    methods: {
        copyText(text) {
            try {
                if (navigator.clipboard && navigator.clipboard.writeText) {
                    navigator.clipboard.writeText(text).then(() => Message.success('已复制'));
                } else {
                    const ta = document.createElement('textarea');
                    ta.value = text;
                    ta.style.cssText = 'position:fixed;left:-9999px;';
                    document.body.appendChild(ta);
                    ta.select();
                    document.execCommand('copy');
                    document.body.removeChild(ta);
                    Message.success('已复制');
                }
            } catch (e) {
                Message.error('复制失败');
            }
        }
    },
    style: `
        .sys-cmd-doc { padding: 12px 16px; overflow-y: auto; height: 100%; }
        .sys-cmd-intro {
            padding: 10px 14px; margin-bottom: 14px;
            background: rgba(0,102,255,0.06);
            border-left: 3px solid #0066ff;
            border-radius: 8px;
            font-size: 12.5px; color: #64748b; line-height: 1.6;
        }
        .sys-cmd-step {
            background: rgba(255,255,255,0.6);
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 12px;
            margin-bottom: 16px;
            overflow: hidden;
        }
        .sys-cmd-step-head {
            display: flex; align-items: center; gap: 10px;
            padding: 10px 16px;
            background: rgba(0,102,255,0.07);
            border-bottom: 1px solid rgba(0,102,255,0.15);
        }
        .step-num {
            width: 22px; height: 22px; border-radius: 50%;
            background: #0066ff; color: #fff;
            display: flex; align-items: center; justify-content: center;
            font-size: 12px; font-weight: 700;
        }
        .step-title {
            font-size: 14px; font-weight: 600; color: #0066ff;
        }
        .sys-cmd-block {
            padding: 10px 16px 12px;
            border-top: 1px dashed rgba(0,102,255,0.12);
        }
        .sys-cmd-block:first-child { border-top: none; }
        .block-title {
            font-size: 13px; font-weight: 600;
            color: #1e293b; margin-bottom: 6px;
        }
        .cmd-row {
            display: flex; align-items: center; gap: 8px;
            padding: 6px 10px;
            background: #0a0f1a; color: #a5d6ff;
            border-radius: 8px; margin: 4px 0;
        }
        .cmd-label { font-size: 11px; color: #94a3b8; min-width: 80px; }
        .cmd-code {
            flex: 1; font-family: 'JetBrains Mono', monospace;
            font-size: 12px; word-break: break-all;
            white-space: pre-wrap;
        }
        .copy-btn {
            background: rgba(0,102,255,0.2);
            border: 1px solid rgba(0,102,255,0.4);
            color: #a5d6ff;
            border-radius: 6px; padding: 2px 8px;
            font-size: 12px; cursor: pointer;
        }
        .copy-btn:hover { background: #0066ff; color: #fff; }
    `
};