import { analysisApi } from './analysis-api.js';
import { DirectoryTree } from './DirectoryTree.js';
import { Message } from '../../../vue/shared/message.js';

export const ImportModePanel = {
    name: 'import-mode-panel',
    components: { 'directory-tree': DirectoryTree },
    data() {
        return {
            inputContent: '',
            parsing: false,
            parseResult: null,
            
            targetRoot: '',
            conflictStrategy: 'overwrite',
            
            importing: false,
            importLogs: []
        };
    },
    mounted() {
        this.loadConfig();
    },
    methods: {
        async loadConfig() {
            try {
                const cfg = await analysisApi.getCodeConfig();
                if (cfg && cfg.rootDir) {
                    this.targetRoot = cfg.rootDir;
                }
            } catch (e) {}
        },
        onDirSelect(node) {
            if (node && node.directory) {
                this.targetRoot = node.path;
            }
        },
        async handleParse() {
            if (!this.inputContent.trim()) {
                Message.warning('请先粘贴代码');
                return;
            }
            this.parsing = true;
            this.parseResult = null;
            this.importLogs = [];
            try {
                const res = await analysisApi.parseImport(this.inputContent);
                if (res.error) {
                    Message.error(res.error);
                } else {
                    this.parseResult = res;
                    if (res.total === 0) Message.warning('未找到任何有效文件分隔符');
                }
            } catch (e) {
                Message.error('解析失败: ' + e.message);
            } finally {
                this.parsing = false;
            }
        },
        async handleImport() {
            if (!this.parseResult || this.parseResult.total === 0) return;
            if (!this.targetRoot) {
                Message.warning('请选择目标根目录');
                return;
            }
            this.importing = true;
            this.importLogs = [];
            try {
                const res = await analysisApi.executeImport({
                    targetRoot: this.targetRoot,
                    conflictStrategy: this.conflictStrategy,
                    content: this.inputContent
                });
                this.importLogs = res.logs || [];
                Message.success(`导入完成：成功 ${res.success} 个，失败 ${res.failed} 个`);
            } catch (e) {
                Message.error('导入失败: ' + e.message);
            } finally {
                this.importing = false;
            }
        },
        clearContent() {
            this.inputContent = '';
            this.parseResult = null;
            this.importLogs = [];
        },
        async pasteContent() {
            try {
                const text = await navigator.clipboard.readText();
                this.inputContent = text;
                Message.success('已粘贴');
            } catch (e) {
                Message.warning('无法访问剪贴板，请手动 Ctrl+V 粘贴');
            }
        },
        generateSample() {
            this.inputContent = 
`// ======== src/main/java/com/example/Demo.java ========
package com.example;
public class Demo {
    public static void main(String[] args) {
        System.out.println("Hello CodeStats!");
    }
}