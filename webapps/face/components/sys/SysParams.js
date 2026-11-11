/**
 * 系统参数管理
 * 功能：可修改/不可修改两个 Tab / 4 种格式导出 / 导入 / 重新加载
 */
import { get, post } from '../../utils/http.js';
import { PageShell } from '../common/PageShell.js';
import { ConfirmDialog } from '../common/ConfirmDialog.js';
import { Message } from '../../../vue/ui/feedback.js';
import { downloadText } from '../../utils/download.js';

export const SysParams = {
    components: { PageShell },
    template: `
        <page-shell title="⚙️ 系统参数" sub="可修改参数 / 不可修改参数 / 导入导出">
            <template #actions>
                <button class="cs-btn" :class="{active: tab==='modifiable'}" @click="tab='modifiable'">可修改</button>
                <button class="cs-btn" :class="{active: tab==='immutable'}" @click="tab='immutable'">不可修改</button>
                <input class="cs-input" style="width:200px;" v-model="keyword" placeholder="搜索 Key / 描述..." />
                <button class="cs-btn" @click="load">🔄 刷新</button>
                <button class="cs-btn" @click="reloadFromFile">♻ 重新加载</button>
                <select class="cs-input" style="width:180px;" v-model="exportFormat">
                    <option value="omni-pack">omni-pack（可导入项目）</option>
                    <option value="file-block">file-block</option>
                    <option value="merge-file">merge-file</option>
                    <option value="plain-json">纯 JSON</option>
                </select>
                <button class="cs-btn" @click="doExport">⬇ 导出</button>
                <button class="cs-btn" @click="showImport=true">⬆ 导入</button>
            </template>

            <div style="flex:1;display:flex;flex-direction:column;min-height:0;padding:12px 16px;">
                <div class="sys-params-meta" v-if="metaFile">
                    📄 存储文件: <b>{{metaFile}}</b>
                    <span v-if="metaExists" style="color:#22c55e;">✅ 已存在</span>
                    <span v-else style="color:#f59e0b;">⚠ 尚未生成</span>
                    &nbsp;·&nbsp; 读取优先级: JSON &gt; application.properties
                </div>

                <div class="sys-params-table-wrap">
                    <table class="sys-params-table">
                        <thead>
                            <tr>
                                <th style="width:240px;">Key</th>
                                <th style="width:280px;">值</th>
                                <th>描述</th>
                                <th style="width:220px;">涉及文件</th>
                                <th v-if="tab==='modifiable'" style="width:90px;">操作</th>
                            </tr>
                        </thead>
                        <tbody>
                            <tr v-for="(item, idx) in filteredList" :key="item.key">
                                <td class="key-cell">
                                    {{item.key}}
                                    <span v-if="item.sensitive" class="badge badge-sensitive">敏感</span>
                                    <span v-if="item.needRestart" class="badge badge-restart">需重启</span>
                                    <span v-else class="badge badge-live">实时生效</span>
                                </td>
                                <td>
                                    <input v-if="tab==='modifiable' && !item.sensitive"
                                           class="cs-input"
                                           type="text"
                                           :value="item._editValue"
                                           @input="onEditInput(idx, $event)" />
                                    <input v-else-if="tab==='modifiable' && item.sensitive"
                                           class="cs-input"
                                           type="password"
                                           placeholder="留空表示不修改"
                                           :value="item._editValue"
                                           @input="onEditInput(idx, $event)" />
                                    <span v-else class="readonly-val">
                                        {{item.sensitive ? '******' : (item.value || '')}}
                                    </span>
                                </td>
                                <td class="desc-cell">{{item.description || ''}}</td>
                                <td class="file-cell">{{item.file || ''}}</td>
                                <td v-if="tab==='modifiable'">
                                    <button class="cs-btn primary" style="padding:3px 12px;font-size:12px;"
                                            @click="saveOne(item)">保存</button>
                                </td>
                            </tr>
                            <tr v-if="!filteredList.length">
                                <td colspan="5" style="text-align:center;color:#94a3b8;padding:40px 0;">
                                    {{loading ? '加载中...' : '暂无匹配参数'}}
                                </td>
                            </tr>
                        </tbody>
                    </table>
                </div>
            </div>

            <!-- 导入弹窗 -->
            <div v-if="showImport" class="sys-import-mask" @click.self="showImport=false">
                <div class="sys-import-modal">
                    <div class="sys-import-head">
                        <span>⬆ 导入系统参数</span>
                        <span class="close-btn" @click="showImport=false">✖</span>
                    </div>
                    <div class="sys-import-tabs">
                        <button class="cs-btn" :class="{active: importMode==='paste'}" @click="importMode='paste'">📋 粘贴内容</button>
                        <button class="cs-btn" :class="{active: importMode==='file'}" @click="importMode='file'">📂 上传文件</button>
                    </div>
                    <div class="sys-import-body">
                        <textarea v-if="importMode==='paste'"
                                  class="cs-input sys-import-textarea"
                                  v-model="importText"
                                  placeholder="粘贴 4 种格式之一：&#10;  1) omni-pack 围栏 + file 围栏&#10;  2) file 围栏&#10;  3) // ======== resources/others/system-params.json ========&#10;  4) 纯 JSON {&quot;server.port&quot;:&quot;28080&quot;}"></textarea>
                        <div v-else class="sys-import-file">
                            <input type="file" ref="fileInput" accept=".json,.md,.txt,.log"
                                   style="display:none" @change="onFileChange" />
                            <button class="cs-btn" @click="pickFile">📂 选择文件</button>
                            <span style="margin-left:8px;font-size:12px;color:#64748b;">{{importFileName || '未选择文件'}}</span>
                        </div>
                        <div style="margin-top:12px;display:flex;gap:8px;align-items:center;">
                            <label style="font-size:13px;">格式：</label>
                            <select class="cs-input" style="width:180px;" v-model="importFormat">
                                <option value="auto">自动识别</option>
                                <option value="omni-pack">omni-pack</option>
                                <option value="file-block">file-block</option>
                                <option value="merge-file">merge-file</option>
                                <option value="plain-json">纯 JSON</option>
                            </select>
                            <button class="cs-btn" @click="doParsePreview">🔍 解析预览</button>
                        </div>

                        <div v-if="previewResult" class="sys-import-preview">
                            <div class="preview-title">
                                解析结果
                                <span v-if="previewResult.detectedFormat" style="font-size:12px;color:#64748b;">
                                    （格式：{{previewResult.detectedFormat}}）
                                </span>
                            </div>
                            <div v-if="previewResult.success">
                                <div v-if="previewResult.applied && previewResult.applied.length" class="preview-section">
                                    ✅ 将应用 {{previewResult.applied.length}} 个参数：
                                    <ul><li v-for="(k,i) in previewResult.applied" :key="i">{{k}}</li></ul>
                                </div>
                                <div v-if="previewResult.skipped && previewResult.skipped.length" class="preview-section preview-skip">
                                    ⚠ 跳过 {{previewResult.skipped.length}} 项：
                                    <ul><li v-for="(k,i) in previewResult.skipped" :key="i">{{k}}</li></ul>
                                </div>
                            </div>
                            <div v-else class="preview-section" style="color:#ef4444;">
                                ❌ {{previewResult.error || '解析失败'}}
                            </div>
                        </div>
                    </div>
                    <div class="sys-import-foot">
                        <button class="cs-btn" @click="showImport=false">取消</button>
                        <button class="cs-btn primary" :disabled="!previewResult || !previewResult.success" @click="doImport">✅ 确认导入</button>
                    </div>
                </div>
            </div>
        </page-shell>
    `,
    data() {
        return {
            tab: 'modifiable',
            keyword: '',
            loading: false,
            modifiable: [],
            immutable: [],
            metaFile: '',
            metaExists: false,
            exportFormat: 'omni-pack',
            showImport: false,
            importMode: 'paste',
            importText: '',
            importFormat: 'auto',
            importFileName: '',
            importFileContent: '',
            previewResult: null
        };
    },
    computed: {
        filteredList() {
            const list = this.tab === 'modifiable' ? this.modifiable : this.immutable;
            const kw = this.keyword.trim().toLowerCase();
            if (!kw) return list;
            return list.filter(it =>
                (it.key || '').toLowerCase().includes(kw) ||
                (it.description || '').toLowerCase().includes(kw) ||
                (it.file || '').toLowerCase().includes(kw)
            );
        }
    },
    methods: {
        async load() {
            this.loading = true;
            try {
                const d = await get('/sys/api/params/list');
                if (d && d.success) {
                    this.modifiable = (d.modifiable || []).map(x => ({ ...x, _editValue: x.sensitive ? '' : (x.value || '') }));
                    this.immutable = d.immutable || [];
                    this.metaFile = d.jsonFile || '';
                    this.metaExists = !!d.jsonFileExists;
                } else {
                    Message.error('加载失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('加载失败：' + e.message);
            } finally {
                this.loading = false;
            }
        },
        onEditInput(idx, e) {
            const list = this.tab === 'modifiable' ? this.modifiable : this.immutable;
            const target = this.filteredList[idx];
            if (target) target._editValue = e.target.value;
        },
        async saveOne(item) {
            if (item.sensitive && !item._editValue) {
                Message.warning('敏感参数留空表示不修改');
                return;
            }
            try {
                const d = await post('/sys/api/params/update', { key: item.key, value: item._editValue });
                if (d && d.success) {
                    Message.success('已保存: ' + item.key);
                    if (!item.sensitive) item.value = item._editValue;
                } else {
                    Message.error('保存失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('保存失败：' + e.message);
            }
        },
        async reloadFromFile() {
            try {
                const d = await post('/sys/api/params/reload');
                if (d && d.success) {
                    Message.success('已重新加载');
                    await this.load();
                } else {
                    Message.error('重新加载失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('重新加载失败：' + e.message);
            }
        },
        async doExport() {
            const fmt = this.exportFormat;
            try {
                const resp = await fetch(window.apiUrl('/sys/api/params/export?format=' + encodeURIComponent(fmt)), { cache: 'no-store' });
                if (!resp.ok) throw new Error('HTTP ' + resp.status);
                const text = await resp.text();
                const ext = fmt === 'plain-json' ? 'json' : 'md';
                const ts = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
                await downloadText(text, `system-params-${fmt}-${ts}.${ext}`);
                Message.success('已导出 ' + fmt);
            } catch (e) {
                Message.error('导出失败：' + e.message);
            }
        },
        pickFile() {
            const inp = this.$el.querySelector('input[type="file"]');
            if (inp) inp.click();
        },
        onFileChange(e) {
            const f = e.target.files && e.target.files[0];
            if (!f) return;
            this.importFileName = f.name;
            const reader = new FileReader();
            reader.onload = (ev) => {
                this.importFileContent = ev.target.result || '';
                this.previewResult = null;
            };
            reader.readAsText(f, 'UTF-8');
        },
        getImportContent() {
            return this.importMode === 'paste' ? this.importText : this.importFileContent;
        },
        async doParsePreview() {
            const content = this.getImportContent();
            if (!content || !content.trim()) {
                Message.warning('请粘贴内容或选择文件');
                return;
            }
            try {
                const d = await post('/sys/api/params/import', { json: content, format: this.importFormat, preview: true });
                this.previewResult = d || { success: false, error: '无响应' };
            } catch (e) {
                this.previewResult = { success: false, error: e.message };
            }
        },
        async doImport() {
            const content = this.getImportContent();
            if (!content) return;
            try {
                const d = await post('/sys/api/params/import', { json: content, format: this.importFormat });
                if (d && d.success) {
                    Message.success('导入完成：应用 ' + (d.applied || []).length + ' 项');
                    this.showImport = false;
                    await this.load();
                } else {
                    Message.error('导入失败：' + (d && d.error || '未知'));
                }
            } catch (e) {
                Message.error('导入失败：' + e.message);
            }
        }
    },
    mounted() { this.load(); },
    style: `
        .sys-params-meta {
            padding: 8px 12px; margin-bottom: 8px;
            background: rgba(0,102,255,0.06);
            border-radius: 8px; font-size: 12px; color: #64748b;
            font-family: 'JetBrains Mono', monospace;
        }
        .sys-params-table-wrap {
            flex: 1; min-height: 0; overflow: auto;
            border: 1px solid rgba(0,102,255,0.15);
            border-radius: 12px; background: rgba(255,255,255,0.6);
        }
        .sys-params-table { width: 100%; border-collapse: collapse; font-size: 13px; }
        .sys-params-table th {
            position: sticky; top: 0; z-index: 2;
            background: rgba(0,102,255,0.1); color: #0066ff;
            padding: 10px 12px; text-align: left; font-weight: 600;
            white-space: nowrap;
        }
        .sys-params-table td {
            padding: 8px 12px;
            border-bottom: 1px solid rgba(0,0,0,0.05);
            vertical-align: middle;
        }
        .sys-params-table tr:hover td { background: rgba(0,102,255,0.03); }
        .sys-params-table .key-cell { font-family: monospace; font-size: 12px; }
        .sys-params-table .desc-cell { font-size: 12px; }
        .sys-params-table .file-cell {
            font-family: monospace; font-size: 11px;
            color: #64748b; word-break: break-all;
        }
        .readonly-val { font-family: monospace; font-size: 12px; color: #64748b; }
        .badge {
            display: inline-block; padding: 1px 6px; border-radius: 8px;
            font-size: 10px; font-weight: 600; margin-left: 6px;
        }
        .badge-sensitive { background: #fee2e2; color: #c62828; }
        .badge-restart { background: #fef3c7; color: #b45309; }
        .badge-live { background: #d4f4dd; color: #1a7f37; }

        /* 导入弹窗 */
        .sys-import-mask {
            position: fixed; inset: 0;
            background: rgba(0,0,0,0.5); backdrop-filter: blur(4px);
            z-index: 10002;
            display: flex; align-items: center; justify-content: center;
        }
        .sys-import-modal {
            background: #fff; border-radius: 16px;
            width: 720px; max-width: 94%;
            max-height: 86vh;
            display: flex; flex-direction: column;
            overflow: hidden;
            box-shadow: 0 20px 60px rgba(0,0,0,0.25);
        }
        .sys-import-head {
            padding: 14px 20px; border-bottom: 1px solid #e2e8f0;
            display: flex; justify-content: space-between; align-items: center;
            font-weight: 600; color: #0066ff;
        }
        .sys-import-head .close-btn { cursor: pointer; color: #94a3b8; font-size: 18px; }
        .sys-import-head .close-btn:hover { color: #ef4444; }
        .sys-import-tabs {
            display: flex; gap: 6px; padding: 12px 20px 0;
        }
        .sys-import-body {
            padding: 14px 20px; overflow-y: auto; flex: 1;
        }
        .sys-import-textarea {
            width: 100%; min-height: 200px;
            font-family: 'JetBrains Mono', monospace;
            resize: vertical; box-sizing: border-box;
        }
        .sys-import-file {
            padding: 20px; background: #f8fafc;
            border: 2px dashed rgba(0,102,255,0.3);
            border-radius: 12px; text-align: center;
        }
        .sys-import-preview {
            margin-top: 14px; padding: 10px 14px;
            background: #f8fafc; border-radius: 10px;
            font-size: 12.5px;
            max-height: 240px; overflow-y: auto;
        }
        .preview-title {
            font-weight: 600; color: #0066ff; margin-bottom: 8px;
        }
        .preview-section { margin: 6px 0; }
        .preview-section ul {
            padding-left: 20px; margin: 4px 0;
            font-family: 'JetBrains Mono', monospace;
            font-size: 11.5px;
        }
        .preview-skip { color: #b45309; }
        .sys-import-foot {
            padding: 12px 20px; border-top: 1px solid #e2e8f0;
            display: flex; justify-content: flex-end; gap: 10px;
        }
    `
};