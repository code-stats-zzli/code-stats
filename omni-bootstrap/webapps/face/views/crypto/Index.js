/**
 * 加解密工具模块（SimpleVue 组件版）
 * 复用：ModulePage 外壳 + 组件化工具卡
 */
import { ModulePage } from '../_shared/index.js';
import { cryptoApi } from '../_api/index.js';

export const CryptoModule = {
    name: 'face-crypto-module',
    components: { 'module-page': ModulePage },
    data() {
        return {
            loading: false,
            error: '',
            op: 'hash',
            ops: [
                { value: 'hash', label: '哈希摘要' },
                { value: 'hmac', label: 'HMAC' },
                { value: 'encode', label: '编码转换' },
                { value: 'symmetric', label: '对称加密' },
                { value: 'asymmetric', label: '非对称加密' }
            ],
            algorithms: [],
            algorithm: '',
            input: '',
            key: '',
            result: ''
        };
    },
    mounted() { this.loadAlgorithms(); },
    computed: {
        actions() {
            return [
                { key: 'run', label: '执行', icon: '▶', primary: true, disabled: this.loading || !this.input },
                { key: 'swap', label: '交换', icon: '⇄', disabled: !this.result },
                { key: 'clear', label: '清空', icon: '🗑️' }
            ];
        }
    },
    methods: {
        onAction(key) {
            if (key === 'run') this.run();
            else if (key === 'swap') this.swap();
            else if (key === 'clear') this.clear();
        },
        async loadAlgorithms() {
            try {
                const data = await cryptoApi.algorithms();
                this.algorithms = Array.isArray(data) ? data : (data.algorithms || []);
            } catch (e) { /* 工具页允许无后端时仍可用 */ }
        },
        async run() {
            this.loading = true; this.error = ''; this.result = '';
            try {
                const body = { operation: this.op, algorithm: this.algorithm, input: this.input, key: this.key };
                let data;
                if (this.op === 'hash') data = await cryptoApi.hash(body);
                else if (this.op === 'hmac') data = await cryptoApi.hmac(body);
                else if (this.op === 'encode') data = await cryptoApi.encode(body);
                else if (this.op === 'symmetric') data = await cryptoApi.symmetric(body);
                else data = await cryptoApi.asymmetric(body);
                this.result = typeof data === 'string' ? data : (data.result || data.value || JSON.stringify(data, null, 2));
            } catch (e) { this.error = e.message || String(e); }
            finally { this.loading = false; }
        },
        swap() {
            const t = this.input; this.input = this.result; this.result = t;
        },
        clear() { this.input = ''; this.key = ''; this.result = ''; this.error = ''; }
    },
    template: `
        <module-page title="加解密工具" sub="摘要 / HMAC / 编码 / 对称与非对称加密"
                     icon="🔐" :actions="actions" :loading="loading" :error="error"
                     @action="onAction" @retry="run">

            <div class="cr-toolbar">
                <div class="cr-opts">
                    <button v-for="o in ops" :key="o.value" class="cr-opt"
                            :class="{active:op===o.value}" @click="op=o.value; result=''">{{ o.label }}</button>
                </div>
                <select v-model="algorithm" class="cr-alg" v-if="algorithms.length">
                    <option value="">默认算法</option>
                    <option v-for="a in algorithms" :key="a" :value="a">{{ a }}</option>
                </select>
            </div>

            <div class="cr-grid">
                <div class="cr-pane">
                    <div class="cr-pane-head">输入文本</div>
                    <textarea v-model="input" class="cr-area" placeholder="输入待处理的文本..."></textarea>
                    <div class="cr-key-row" v-if="op==='hmac' || op==='symmetric' || op==='asymmetric'">
                        <label>密钥</label>
                        <input type="text" v-model="key" placeholder="输入密钥（可选）">
                    </div>
                </div>
                <div class="cr-pane">
                    <div class="cr-pane-head">处理结果</div>
                    <pre class="cr-area cr-result" v-if="result">{{ result }}</pre>
                    <div class="cr-empty" v-else>点击「执行」查看结果</div>
                </div>
            </div>
        </module-page>
    `,
    style: ''
};
