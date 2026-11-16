import { ideApi } from './ide-api.js';
import { Message } from '../../../../vue/shared/message.js';

export const IdeJdkMaven = {
    name: 'ide-jdk-maven',
    data() {
        return {
            config: {
                javaHome:    '',
                mavenHome:   '',
                settingsXml: '',
                localRepo:   '',
                mavenOpts:   ''
            },
            saving: false
        };
    },
    async mounted() {
        try {
            const cfg = await ideApi.getJdkMaven();
            if (cfg && typeof cfg === 'object') Object.assign(this.config, cfg);
        } catch (e) {}
    },
    methods: {
        async save() {
            this.saving = true;
            try {
                await ideApi.saveJdkMaven(this.config);
                Message.success('JDK / Maven 配置已保存');
            } catch (e) {
                Message.error('保存失败: ' + e.message);
            } finally {
                this.saving = false;
            }
        }
    },
    template: `
        <div class="ide-jdk-maven">
            <div class="ide-jdk-form">
                <label>JAVA_HOME</label>
                <input type="text" v-model="config.javaHome"
                       placeholder="如 D:/jdk/jdk-17"/>
                <label>MAVEN_HOME</label>
                <input type="text" v-model="config.mavenHome"
                       placeholder="如 D:/apache-maven-3.9"/>
                <label>settings.xml</label>
                <input type="text" v-model="config.settingsXml"
                       placeholder="留空使用 MAVEN_HOME/conf/settings.xml"/>
                <label>本地仓库</label>
                <input type="text" v-model="config.localRepo"
                       placeholder="如 D:/m2/repository"/>
                <label>MAVEN_OPTS</label>
                <textarea v-model="config.mavenOpts" rows="2"
                          placeholder="-Xmx1024m"></textarea>
            </div>
            <div class="ide-jdk-actions">
                <button class="ide-btn primary" @click="save" :disabled="saving">
                    {{ saving ? '⏳ 保存中' : '💾 保存配置' }}
                </button>
            </div>
        </div>
    `,
    style: `
        .ide-jdk-maven{display:flex;flex-direction:column;height:100%;min-height:0}
        .ide-jdk-form{flex:1;overflow-y:auto;padding:14px;
            display:flex;flex-direction:column;gap:6px;font-size:12.5px}
        .ide-jdk-form label{color:#475569;font-weight:600;margin-top:4px}
        .ide-jdk-form input,
        .ide-jdk-form textarea{
            width:100%;padding:6px 10px;border:1px solid rgba(0,102,255,.3);
            border-radius:8px;font-family:'JetBrains Mono',monospace;
            font-size:12.5px;outline:none;background:#fff;resize:vertical}
        .ide-jdk-form input:focus,
        .ide-jdk-form textarea:focus{border-color:#0066ff;
            box-shadow:0 0 0 3px rgba(0,102,255,.12)}
        .ide-jdk-actions{display:flex;gap:8px;padding:12px 14px;
            border-top:1px solid rgba(0,102,255,.12);flex-shrink:0;
            justify-content:flex-end}
    `
};

