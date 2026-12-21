/**
 * 登录管理（SimpleVue 标准组件版）
 * 按 demo/login 真实功能：读取认证配置（开发/部署模式、Token/Cookie）、登录表单、消息提示。
 */
import { authApi, unwrap } from '../_api/index.js';
import demoCss from './demo.js';

export const LoginModule = {
    name: 'login-module',
    data() {
        return {
            username: 'admin',
            password: '',
            runtimeMode: 'dev',
            authEnabled: true,
            mode: 'token',
            tokenName: 'omniToken',
            hint: '正在读取认证配置…',
            devHint: '',
            message: '',
            ok: false,
            busy: false
        };
    },
    computed: {
        isDev() { return this.runtimeMode === 'dev'; }
    },
    mounted() { this.loadConfig(); },
    methods: {
        async loadConfig() {
            try {
                const d = await unwrap(authApi.current());
                this.applyConfig(d);
            } catch (e) {
                this.applyConfig({ runtimeMode: 'dev', mode: 'token', tokenName: 'omniToken' });
            }
        },
        applyConfig(d) {
            if (!d) return;
            this.runtimeMode = d.runtimeMode === 'deploy' ? 'deploy' : 'dev';
            this.authEnabled = d.enabled !== false;
            this.mode = d.mode === 'cookie' ? 'cookie' : 'token';
            this.tokenName = d.tokenName || 'omniToken';
            this.hint = (this.authEnabled ? '' : '认证已关闭 · ') +
                (this.isDev ? '开发模式' : '部署模式') + ' · ' +
                (this.mode === 'cookie' ? 'HttpOnly Cookie' : '请求头 Token') + ' · ' + this.tokenName;
            this.devHint = this.isDev
                ? '开发模式：admin 为开发者角色，无需密码即可登录。'
                : '部署模式：请使用管理员账号密码登录。';
        },
        setMsg(text, ok) { this.message = text || ''; this.ok = !!ok; },
        async submit() {
            if (this.busy) return;
            this.busy = true;
            this.setMsg('');
            try {
                const res = await unwrap(authApi.login({
                    username: this.username.trim() || 'admin',
                    password: this.password
                }));
                if (res && res.success === false) throw new Error(res.error || '登录失败');
                this.setMsg('登录成功，欢迎进入工作台。', true);
            } catch (e) {
                this.setMsg((e && e.message) || '登录失败', false);
            } finally { this.busy = false; }
        }
    },
    template: `
        <div class="login-stage">
            <div class="login-grid" aria-hidden="true"></div>
            <div class="login-glow" aria-hidden="true"></div>
            <div class="login-shell">
                <section class="login-aside">
                    <div class="login-brand"><span class="login-brand-icon">🔷</span><span>CodeStats</span></div>
                    <h1 class="login-title">本地智能工作台</h1>
                    <p class="login-desc">代码分析 · 网页分析 · 3D 建模 · 自动化工具<br>统一入口，安全访问。</p>
                    <div class="login-features">
                        <span>🛡 统一认证</span><span>👥 四级角色</span><span>🔑 Token / Cookie</span>
                    </div>
                </section>
                <section class="login-card">
                    <div class="login-card-head">
                        <div class="login-card-icon">🔐</div>
                        <div><h2>账号登录</h2><p>{{ hint }}</p></div>
                    </div>
                    <form @submit.prevent="submit" autocomplete="on">
                        <label class="login-field"><span>账号</span>
                            <div class="login-input-wrap"><span>👤</span>
                                <input type="text" v-model="username" :readonly="isDev" autocomplete="username" spellcheck="false"></div>
                        </label>
                        <label class="login-field" v-show="!isDev"><span>密码</span>
                            <div class="login-input-wrap"><span>🔑</span>
                                <input type="password" v-model="password" placeholder="请输入登录密码" autocomplete="current-password"></div>
                        </label>
                        <p class="login-tip">{{ devHint }}</p>
                        <div class="login-message" :class="{ show: message, ok: ok }">{{ message }}</div>
                        <button class="login-submit" type="submit" :disabled="busy">
                            <span>{{ busy ? '登录中…' : '登录工作台' }}</span><span>→</span>
                        </button>
                    </form>
                </section>
            </div>
            <footer class="login-footer">CodeStats Platform · 本地化部署 · 认证由 AuthProvider 抽象实现</footer>
        </div>
    `,
    style: demoCss
};
