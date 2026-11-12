import { AnalysisModeSidebar } from './AnalysisModeSidebar.js';
import { ProjectAnalysisPanel } from './ProjectAnalysisPanel.js';

export const AnalysisWorkbench = {
    name: 'analysis-workbench',
    components: {
        'analysis-mode-sidebar': AnalysisModeSidebar,
        'project-analysis-panel': ProjectAnalysisPanel
    },
    data() {
        return {
            activeMode: 'project',
            // ★ 项目分析固定第一位，默认激活；其余按「未实现」占位，后续按需开放
            modes: [
                { id: 'project',  label: '项目分析',   icon: '📊' },
                { id: 'import',   label: '代码导入',   icon: '📥', disabled: true },
                { id: 'server',   label: '服务器分析', icon: '🖥️', disabled: true },
                { id: 'local',    label: '本地分析',   icon: '💻', disabled: true },
                { id: 'crawler',  label: '网页爬虫',   icon: '🕷️', disabled: true },
                { id: 'question', label: '题库分析',   icon: '📚', disabled: true },
                { id: 'check',    label: '系统检查',   icon: '🛡️', disabled: true }
            ]
        };
    },
    template: `
        <div class="analysis-workbench">
            <analysis-mode-sidebar v-model="activeMode" :modes="modes"></analysis-mode-sidebar>
            <main class="analysis-workbench-main">
                <project-analysis-panel v-if="activeMode === 'project'"></project-analysis-panel>
                <div v-else class="analysis-placeholder">该分析模式建设中</div>
            </main>
        </div>
    `,
    style: `
        .analysis-workbench{display:flex;gap:14px;height:100%;min-height:0;padding:12px 0}
        .analysis-workbench-main{flex:1;min-width:0;min-height:0;display:flex;
            flex-direction:column;overflow:hidden}
        .analysis-placeholder{display:flex;align-items:center;justify-content:center;
            height:100%;color:#94a3b8;font-size:14px;
            border:1px dashed rgba(0,102,255,.25);border-radius:18px}
    `
};

// ============================================================
// 📌 CodeStats 可导入合并文件
// ============================================================
// 每个文件以如下分隔头开始：
//     // ======== <相对路径> ========
// 分隔头后紧跟原始内容；二进制文件以 [BASE64] 标记，后接 base64。
// 导入时 targetRoot 设为原项目根目录，即可完整还原多模块结构。
//
// 本次改动清单：
//   1. omni-business/.../face/model/DirectoryNode.java         【新增】
//   2. omni-business/.../face/service/FaceCodeService.java      【修改】defaultConfig 读 config.yaml；新增 browseDirectory
//   3. omni-business/.../face/controller/FaceCodeController.java【修改】新增 /browse
//   4. omni-bootstrap/webapps/face/views/code/analysis-api.js    【修改】新增 browse
//   5. omni-bootstrap/webapps/face/views/code/DirectoryTree.js   【新增】懒加载目录树
//   6. omni-bootstrap/webapps/face/views/code/ProjectAnalysisPanel.js 【重写】三栏：目录树 + 配置/统计/结果
//   7. omni-bootstrap/webapps/face/views/code/AnalysisWorkbench.js     【修改】项目分析置顶
//
// 验证步骤：
//   1. 启动后访问 /omni/face/index.html
//   2. 左侧 tab 第一项「项目分析」默认激活
//   3. 中栏目录树默认展开 config.yaml 的 rootDir，点击目录 → 右侧根目录自动回填
//   4. 右侧配置默认值来自 config.yaml；点击「开始分析」→ 统计总览/语言类型/表格
//   5. 勾选「启用合并」（config.yaml 配了 defaultOutputPath 时默认勾选）→ 分析完成后
//      出现「📥 下载所有文件合并文件（可导入）」按钮，点击即得可导入格式的合并文件
// ============================================================