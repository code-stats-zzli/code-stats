/**
 * 网页预览（SimpleVue 组件版）
 *
 * 从 codestats 原版 webapps/demo/webpreview 移植：
 *  - 预览配置列表 (/webpreview/api/profiles)
 *  - 编辑/保存配置 (/webpreview/api/profile/save)、删除 (/profile/delete)
 *  - 通过网关打开预览 (/webpreview/api/gw?profileId=&url=)
 */
import { get, post, apiUrl } from '../../../vue/shared/http.js';

const API = '/webpreview/api';

function emptyProfile() {
    return {
        id: '', name: '', url: '', fakeIp: '', spoofEnabled: false,
        spoofHeaders: 'X-Forwarded-For,X-Real-IP', forwardedFor: '',
        replaceRules: [], headers: {}, rewrite: true, passCookie: true,
        timeoutSeconds: 20, maxBodyMb: 20
    };
}

export const WebPreviewModule = {
    name: 'webpreview-module',

    data() {
        return {
            profiles: [],
            form: emptyProfile(),
            editing: false,
            ruleText: '',
            headerText: '',
            error: '',
            saving: false
        };
    },

    computed: {
        previewUrl() {
            if (!this.form.url) return '';
            const p = new URLSearchParams();
            if (this.form.id) p.set('profileId', this.form.id);
            p.set('url', this.form.url);
            return apiUrl(API + '/gw?' + p.toString());
        }
    },

    mounted() { this.load(); },

    methods: {
        async load() {
            try {
                const res = await get(API + '/profiles');
                if (res && Array.isArray(res.profiles)) this.profiles = res.profiles;
            } catch (e) {
                this.error = '加载配置失败：' + (e.message || e);
            }
        },

        edit(p) {
            this.form = Object.assign(emptyProfile(), JSON.parse(JSON.stringify(p || {})));
            this.editing = true;
            this.ruleText = (this.form.replaceRules || []).map(r =>
                typeof r === 'string' ? r : (r.pattern + '=>' + (r.replacement || ''))).join('\n');
            this.headerText = Object.entries(this.form.headers || {}).map(([k, v]) => k + ':' + v).join('\n');
            this.error = '';
        },

        newProfile() { this.form = emptyProfile(); this.editing = true; this.error = ''; this.ruleText = ''; this.headerText = ''; },

        cancelEdit() { this.editing = false; this.form = emptyProfile(); },

        parseRules() {
            return (this.ruleText || '').split('\n').map(s => s.trim()).filter(Boolean).map(line => {
                const i = line.indexOf('=>');
                if (i >= 0) return { pattern: line.substring(0, i).trim(), replacement: line.substring(i + 2).trim() };
                return line;
            });
        },

        parseHeaders() {
            const h = {};
            (this.headerText || '').split('\n').forEach(line => {
                const i = line.indexOf(':');
                if (i > 0) h[line.substring(0, i).trim()] = line.substring(i + 1).trim();
            });
            return h;
        },

        async save() {
            if (!this.form.name.trim()) { this.error = '请输入配置名'; return; }
            this.saving = true;
            this.error = '';
            const payload = Object.assign({}, this.form, {
                replaceRules: this.parseRules(),
                headers: this.parseHeaders(),
                timeoutSeconds: Number(this.form.timeoutSeconds) || 20,
                maxBodyMb: Number(this.form.maxBodyMb) || 20
            });
            try {
                const res = await post(API + '/profile/save', payload);
                if (res && (res.success !== false)) {
                    this.editing = false;
                    this.form = emptyProfile();
                    await this.load();
                } else this.error = (res && res.error) || '保存失败';
            } catch (e) {
                this.error = '保存失败：' + (e.message || e);
            } finally {
                this.saving = false;
            }
        },

        async del(p) {
            if (!window.confirm('确定删除配置「' + p.name + '」？')) return;
            try {
                const res = await post(API + '/profile/delete', { id: p.id });
                if (res && res.success !== false) await this.load();
                else this.error = (res && res.error) || '删除失败';
            } catch (e) {
                this.error = '删除失败：' + (e.message || e);
            }
        },

        openPreview() {
            if (!this.previewUrl) { this.error = '请先填写目标 URL'; return; }
            window.open(this.previewUrl, '_blank');
        },

        fmtTime(ts) { return ts ? new Date(Number(ts)).toLocaleString('zh-CN') : '-'; }
    },

    template: `
        <div class="wp-page">
            <div class="wp-toolbar">
                <span class="wp-title">预览配置（{{ profiles.length }}）</span>
                <button class="face-btn xs primary" @click="newProfile">+ 新建配置</button>
            </div>
            <div class="wp-error" v-if="error">{{ error }}</div>

            <div class="wp-list" v-if="!editing">
                <div class="wp-card" v-for="p in profiles" :key="p.id">
                    <div class="wp-card-head">
                        <span class="wp-card-name">{{ p.name }}</span>
                        <span class="wp-card-actions">
                            <button @click="edit(p)">编辑</button>
                            <button @click="del(p)">删除</button>
                        </span>
                    </div>
                    <div class="wp-card-row"><span>目标地址</span><span class="wp-url">{{ p.url || '(未设置)' }}</span></div>
                    <div class="wp-card-row"><span>伪造IP</span><span>{{ p.fakeIp || '-' }}</span><span>超时</span><span>{{ p.timeoutSeconds }}s</span></div>
                    <div class="wp-card-row"><span>重写</span><span>{{ p.rewrite?'开':'关' }}</span><span>Cookie</span><span>{{ p.passCookie?'传递':'不传' }}</span></div>
                    <div class="wp-card-time">更新于 {{ fmtTime(p.updatedAt) }}</div>
                </div>
                <div class="wp-empty" v-if="!profiles.length">暂无配置，点击"新建配置"创建</div>
            </div>

            <div class="wp-form" v-else>
                <div class="wp-form-head">{{ form.id ? '编辑配置' : '新建配置' }}</div>
                <div class="wp-form-grid">
                    <label>配置名 <input v-model="form.name" placeholder="如：测试预览"></label>
                    <label>目标 URL <input v-model="form.url" placeholder="https://example.com" class="wp-wide"></label>
                    <label>伪造 IP <input v-model="form.fakeIp" placeholder="如 1.2.3.4"></label>
                    <label>转发 IP <input v-model="form.forwardedFor" placeholder="X-Forwarded-For 值"></label>
                    <label class="wp-chk"><input type="checkbox" v-model="form.spoofEnabled"> 启用 IP 伪造</label>
                    <label class="wp-chk"><input type="checkbox" v-model="form.rewrite"> 重写响应</label>
                    <label class="wp-chk"><input type="checkbox" v-model="form.passCookie"> 传递 Cookie</label>
                    <label>超时(秒) <input type="number" v-model.number="form.timeoutSeconds" min="1"></label>
                    <label>最大体积(MB) <input type="number" v-model.number="form.maxBodyMb" min="1"></label>
                    <label>伪造请求头 <input v-model="form.spoofHeaders" class="wp-wide"></label>
                </div>
                <div class="wp-form-section">
                    <div class="wp-sec-title">替换规则（每行一条：匹配=&gt;替换）</div>
                    <textarea v-model="ruleText" rows="4" placeholder="example.com=>localhost:8080" spellcheck="false"></textarea>
                </div>
                <div class="wp-form-section">
                    <div class="wp-sec-title">自定义请求头（每行一条：Key:Value）</div>
                    <textarea v-model="headerText" rows="4" placeholder="Authorization:Bearer xxx" spellcheck="false"></textarea>
                </div>
                <div class="wp-form-actions">
                    <button class="face-btn xs" @click="cancelEdit">取消</button>
                    <button class="face-btn xs" @click="openPreview" :disabled="!form.url">打开预览</button>
                    <button class="face-btn xs primary" :disabled="saving" @click="save">{{ saving?'保存中...':'保存' }}</button>
                </div>
            </div>
        </div>
    `,

    style: `
        .wp-page { padding:4px; }
        .wp-toolbar { display:flex; align-items:center; justify-content:space-between; margin-bottom:12px; }
        .wp-title { font-weight:600; font-size:15px; }
        .face-btn.xs { padding:6px 12px; font-size:12px; border-radius:6px; border:1px solid var(--border,#2a3441); background:var(--bg-btn,#222c3a); color:var(--text,#dbe4f0); cursor:pointer; }
        .face-btn.xs.primary { background:var(--accent,#3b82f6); border-color:var(--accent,#3b82f6); color:#fff; }
        .face-btn.xs:disabled { opacity:.5; cursor:not-allowed; }
        .wp-error { padding:10px; margin-bottom:10px; border-radius:8px; background:rgba(248,113,113,.12); color:#f87171; }
        .wp-list { display:grid; grid-template-columns:repeat(auto-fill,minmax(360px,1fr)); gap:12px; }
        .wp-card { border:1px solid var(--border,#2a3441); border-radius:10px; padding:14px; background:var(--bg-card,#141922); }
        .wp-card-head { display:flex; justify-content:space-between; align-items:center; margin-bottom:10px; }
        .wp-card-name { font-size:16px; font-weight:700; }
        .wp-card-actions button { border:none; background:transparent; color:var(--accent,#3b82f6); cursor:pointer; font-size:12px; margin-left:8px; }
        .wp-card-row { display:flex; gap:8px; padding:4px 0; font-size:12px; }
        .wp-card-row span:first-child, .wp-card-row span:nth-child(3) { color:var(--text-dim,#8b9bb0); min-width:56px; }
        .wp-url { color:var(--accent-glow,#60a5fa); overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
        .wp-card-time { margin-top:8px; color:var(--text-dim,#8b9bb0); font-size:11px; }
        .wp-empty { padding:40px; text-align:center; color:var(--text-dim,#8b9bb0); grid-column:1/-1; }
        .wp-form { border:1px solid var(--border,#2a3441); border-radius:10px; padding:16px; background:var(--bg-card,#141922); }
        .wp-form-head { font-weight:600; font-size:16px; margin-bottom:14px; }
        .wp-form-grid { display:grid; grid-template-columns:1fr 1fr; gap:12px; }
        .wp-form-grid label { display:flex; flex-direction:column; gap:5px; font-size:12px; color:var(--text-dim,#8b9bb0); }
        .wp-form-grid input:not([type=checkbox]) { padding:7px 10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); }
        .wp-form-grid .wp-wide { grid-column:1/-1; }
        .wp-chk { flex-direction:row !important; align-items:center; color:var(--text,#dbe4f0) !important; }
        .wp-form-section { margin-top:14px; }
        .wp-sec-title { font-size:12px; color:var(--text-dim,#8b9bb0); margin-bottom:6px; }
        .wp-form-section textarea { width:100%; padding:10px; background:var(--bg-input,#0f1420); border:1px solid var(--border,#2a3441); border-radius:6px; color:var(--text,#dbe4f0); font:12px/1.5 ui-monospace,Consolas,monospace; resize:vertical; }
        .wp-form-actions { display:flex; justify-content:flex-end; gap:8px; margin-top:14px; }
        @media (max-width:900px) { .wp-form-grid { grid-template-columns:1fr; } }
    `
};
