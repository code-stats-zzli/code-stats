/**
 * 题库：合并 / 数据预览 / 搜索 / OCR
 * 简洁版，OCR 交由原页面
 */
import { get, post } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const QuestionBank = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="📚 题库分析" sub="合并 / 预览 / 搜索">
                <button class="cs-btn" @click="openOriginal">🔗 原页面（含 OCR）</button>
            </page-header>
            <div class="cs-page-body">
                <div class="cs-panel">
                    <div class="cs-grid cs-grid-2">
                        <ui-form-item label="根目录">
                            <ui-input v-model="cfg.rootDir" placeholder="D:/题库"></ui-input>
                        </ui-form-item>
                        <ui-form-item label="文件名关键字">
                            <ui-input v-model="cfg.keyword" placeholder="真题"></ui-input>
                        </ui-form-item>
                        <ui-form-item label="前缀匹配">
                            <ui-input v-model="cfg.namePrefixes" placeholder="真题,模拟卷"></ui-input>
                        </ui-form-item>
                        <ui-form-item label="输出文件">
                            <ui-input v-model="cfg.outputFile"></ui-input>
                        </ui-form-item>
                    </div>
                    <button class="cs-btn primary" style="margin-top:12px" @click="doMerge">🚀 开始合并</button>
                    <div v-if="mergeMsg" class="cs-muted" style="margin-top:8px">{{mergeMsg}}</div>
                </div>

                <div v-if="mergedFile" class="cs-panel" style="flex:1;min-height:0;display:flex;flex-direction:column">
                    <div style="display:flex;gap:8px;margin-bottom:12px">
                        <ui-input v-model="searchKw" placeholder="题目关键词"></ui-input>
                        <button class="cs-btn" @click="doSearch">🔍 搜索</button>
                        <button class="cs-btn" @click="window.openOriginal">📥 下载合并文件</button>
                    </div>
                    <div class="cs-scroll" style="flex:1">
                        <div v-if="searchResults.length">
                            <div v-for="(r, i) in searchResults" :key="i" class="qb-result-item">
                                <template v-for="(v, k) in r" :key="k">
                                    <div v-if="v" class="qb-field">
                                        <span class="qb-field-label">{{k}}：</span>
                                        <span>{{v}}</span>
                                    </div>
                                </template>
                            </div>
                        </div>
                        <div v-else-if="searched" class="cs-empty">未找到匹配</div>
                        <div v-else class="cs-empty">输入关键词搜索</div>
                    </div>
                </div>
            </div>
        </div>
    `,
    data() {
        return {
            cfg: { rootDir: 'D:/题库', keyword: '', namePrefixes: '', outputFile: '' },
            mergeMsg: '',
            mergedFile: '',
            searchKw: '',
            searchResults: [],
            searched: false
        };
    },
    methods: {
        async doMerge() {
            this.mergeMsg = '⏳ 合并中...';
            try {
                const d = await post('/questionbank/api/merge', this.cfg);
                if (d.success) {
                    this.mergedFile = d.mergedFile;
                    this.mergeMsg = `✅ 合并成功：${d.fileCount} 个文件，${d.totalLines} 行`;
                } else {
                    this.mergeMsg = '❌ ' + (d.error || '合并失败');
                }
            } catch (e) {
                this.mergeMsg = '❌ ' + e.message;
            }
        },
        async doSearch() {
            if (!this.searchKw.trim() || !this.mergedFile) return;
            this.searched = false;
            try {
                const d = await get('/questionbank/api/search', { keyword: this.searchKw });
                this.searchResults = d.success && d.row ? [d.row] : [];
            } catch (e) {
                this.searchResults = [];
            } finally { this.searched = true; }
        },
        openOriginal() { window.open('../questionbank/questionbank.html', '_blank'); }
    },
    style: `
    .qb-result-item{background:rgba(255,255,255,.7);padding:12px 16px;border-radius:12px;border-left:3px solid var(--cs-accent);margin-bottom:10px}
    .qb-field{display:flex;gap:6px;font-size:12.5px;margin:3px 0}
    .qb-field-label{color:var(--cs-accent);font-weight:600;flex-shrink:0}
    `
};