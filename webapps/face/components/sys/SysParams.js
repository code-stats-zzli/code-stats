import { get, post } from '../../utils/http.js';

export const SysParams = {
    template: `
    <div class="sys-params-wrap" style="display:flex;flex-direction:column;height:100%">
        <div class="sys-toolbar" style="display:flex;justify-content:space-between;align-items:center;padding:8px 0;flex-wrap:wrap;gap:10px">
            <div class="cs-btn-group" style="display:flex;gap:8px">
                <button class="cs-btn" :class="{active: tab==='modifiable'}" @click="tab='modifiable'">可修改配置</button>
                <button class="cs-btn" :class="{active: tab==='immutable'}" @click="tab='immutable'">不可修改配置</button>
            </div>
            <div style="display:flex;gap:8px">
                <input class="cs-input" v-model="keyword" placeholder="搜索 Key / 描述..." style="width:200px">
                <button class="cs-btn" @click="loadData">🔄 刷新</button>
            </div>
        </div>
        <div class="sys-params-body" style="flex:1;overflow-y:auto;margin-top:12px">
            <table style="width:100%;border-collapse:collapse;font-size:13px">
                <thead>
                    <tr>
                        <th style="background:#f8fafc;padding:10px 12px;text-align:left;color:#0066ff;border-bottom:1px solid #e2e8f0;width:250px">Key</th>
                        <th style="background:#f8fafc;padding:10px 12px;text-align:left;color:#0066ff;border-bottom:1px solid #e2e8f0;width:250px">值</th>
                        <th style="background:#f8fafc;padding:10px 12px;text-align:left;color:#0066ff;border-bottom:1px solid #e2e8f0">描述</th>
                        <th style="background:#f8fafc;padding:10px 12px;text-align:left;color:#0066ff;border-bottom:1px solid #e2e8f0;width:100px">操作</th>
                    </tr>
                </thead>
                <tbody>
                    <tr v-for="item in filteredList" :key="item.key">
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9;font-family:monospace">{{item.key}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9">
                            <input v-if="tab==='modifiable'" class="cs-input" v-model="item._editValue" :type="item.sensitive ? 'password' : 'text'" :placeholder="item.sensitive ? '留空表示不修改' : ''">
                            <span v-else style="font-family:monospace">{{item.sensitive ? '******' : item.value}}</span>
                        </td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9;color:#64748b;font-size:12px">{{item.description}}</td>
                        <td style="padding:8px 12px;border-bottom:1px solid #f1f5f9">
                            <button v-if="tab==='modifiable'" class="cs-btn primary" @click="save(item)">保存</button>
                        </td>
                    </tr>
                    <tr v-if="!filteredList.length"><td colspan="4" style="text-align:center;color:#94a3b8;padding:30px">暂无数据</td></tr>
                </tbody>
            </table>
        </div>
    </div>`,
    data() { return { tab: 'modifiable', keyword: '', modifiable: [], immutable: [] }; },
    computed: {
        filteredList() {
            const list = this.tab === 'modifiable' ? this.modifiable : this.immutable;
            const kw = this.keyword.trim().toLowerCase();
            if (!kw) return list;
            return list.filter(x => (x.key || '').toLowerCase().includes(kw) || (x.description || '').toLowerCase().includes(kw));
        }
    },
    methods: {
        async loadData() {
            try {
                const d = await get('/sys/api/params/list');
                if (d.success) {
                    this.modifiable = (d.modifiable || []).map(x => { x._editValue = x.sensitive ? '' : x.value; return x; });
                    this.immutable = d.immutable || [];
                }
            } catch (e) { alert('加载失败: ' + e.message); }
        },
        async save(item) {
            if (item.sensitive && !item._editValue) { alert('敏感参数留空表示不修改'); return; }
            try {
                const d = await post('/sys/api/params/update', { key: item.key, value: item._editValue });
                if (d.success) { alert('保存成功'); if (!item.sensitive) item.value = item._editValue; }
                else alert('保存失败: ' + (d.error || '未知错误'));
            } catch (e) { alert('请求异常: ' + e.message); }
        }
    },
    mounted() { this.loadData(); }
};