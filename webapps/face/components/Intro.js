/**
 * 项目介绍（完美还原原版功能与样式）
 */
import { get } from '../utils/http.js';
import { PageHeader } from './_PageHeader.js';

export const Intro = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="📖 项目介绍" sub="CodeStats 平台 · SimpleVue 重构版"></page-header>
            <div class="cs-page-body" style="flex-direction:row;gap:16px">
                
                <!-- 左侧导航 -->
                <aside class="cs-panel" style="width:280px;flex-shrink:0;overflow-y:auto;padding:12px 8px;">
                    <ul class="intro-nav-list">
                        <li v-for="item in navItems" :key="item.id"
                            :class="['intro-nav-item', { active: currentId === item.id }]"
                            @click="select(item.id)">
                            
                            <div class="intro-nav-text">
                                <strong class="intro-nav-title">{{ item.title }}</strong>
                                <div class="intro-nav-summary">{{ item.summary }}</div>
                            </div>
                            
                            <button class="intro-ask-btn" @click.stop="ask(item.title)">
                                💬 提问
                            </button>
                        </li>
                    </ul>
                    <div v-if="!navItems.length" class="cs-empty">加载中...</div>
                </aside>
                
                <!-- 右侧内容区域 -->
                <main class="cs-panel cs-scroll" style="flex:1;position:relative;padding:24px;">
                    <div v-if="loading" class="cs-loading">加载中...</div>
                    <!-- ★ 关键：使用 v-html 渲染后端返回的 HTML -->
                    <div v-else-if="detailHtml" ref="contentBody" class="project-content-body" v-html="detailHtml"></div>
                    <div v-else class="cs-empty">无内容</div>
                </main>
                
            </div>
        </div>
    `,
    data() {
        return {
            navItems: [],
            currentId: null,
            loading: false,
            detailHtml: ''
        };
    },
    methods: {
        async loadNav() {
            try {
                this.navItems = await get('/api/project/nav');
                if (this.navItems.length) {
                    await this.select(this.navItems[0].id);
                }
            } catch (e) {
                this.detailHtml = '<div class="cs-error">⚠️ 加载导航失败：' + e.message + '</div>';
            }
        },
        async select(id) {
            this.currentId = id;
            this.loading = true;
            this.detailHtml = '';
            try {
                // 后端返回的是 HTML 字符串
                const html = await get('/api/project/detail', { moduleId: id });
                this.detailHtml = typeof html === 'string' ? html : '';

                // 等待 DOM 渲染完成后，执行关键词高亮
                this.$nextTick(() => {
                    this.highlightKeywords();
                });
            } catch (e) {
                this.detailHtml = '<div class="cs-error">⚠️ 加载失败：' + e.message + '</div>';
            } finally {
                this.loading = false;
            }
        },
        // 唤起项目助手
        ask(title) {
            const question = `请详细介绍 ${title} 模块的功能、核心组件和使用方式`;
            if (window.ProjectAssistant && window.ProjectAssistant.sendQuestion) {
                window.ProjectAssistant.sendQuestion(question);
            } else {
                console.warn('项目助手未加载，无法提问');
            }
        },
        // ★ 移植自原版的高亮替换逻辑 (TreeWalker)
        highlightKeywords() {
            const container = this.$refs.contentBody;
            if (!container) return;

            const TECH_KEYWORDS = [
                'IoC', 'DI', '依赖注入', '控制反转', '@Autowired', '@Component', '@Service',
                '@Controller', '@Repository', '@Mapper', '@Select', 'Mapper代理', '动态代理',
                'Connector', 'Pipeline', 'Valve', '责任链', '类加载器', 'WebappClassLoader',
                'DispatcherServlet', 'HandlerMapping', '视图解析', 'ModelAndView', 'ResponseBody',
                'JdbcTemplate', 'RowMapper', '连接池', 'SimpleDataSource', 'maxActive', '连接验证', 'Semaphore',
                'PatternLayout', '日志级别', 'RollingFileAppender', 'AsyncAppender', 'LevelRangeFilter',
                '缓存', 'Caffeine', 'TTL', 'CacheManager', 'LocalCache',
                '表达式引擎', 'Lexer', 'Parser', 'Evaluator', 'FunctionResolver', 'VariableResolver',
                '启动流程', 'Bootstrap', 'Catalina', 'AnnotationConfigApplicationContext', 'SpringApplication'
            ];

            const escapeRegex = (str) => str.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

            // TreeWalker 遍历所有文本节点
            const walker = document.createTreeWalker(
                container,
                NodeFilter.SHOW_TEXT,
                {
                    acceptNode: function(node) {
                        if (node.parentElement && (node.parentElement.tagName === 'SCRIPT' || node.parentElement.tagName === 'STYLE')) {
                            return NodeFilter.FILTER_REJECT;
                        }
                        // 如果是已处理过的高亮节点，跳过
                        if (node.parentElement && node.parentElement.classList && node.parentElement.classList.contains('keyword')) {
                            return NodeFilter.FILTER_REJECT;
                        }
                        return NodeFilter.FILTER_ACCEPT;
                    }
                }
            );

            const nodesToReplace = [];
            while (walker.nextNode()) {
                nodesToReplace.push(walker.currentNode);
            }

            for (let node of nodesToReplace) {
                const originalText = node.textContent;
                if (!originalText.trim()) continue;

                let newHtml = originalText;
                const sortedKeywords = [...TECH_KEYWORDS].sort((a,b) => b.length - a.length);

                for (let kw of sortedKeywords) {
                    const regex = new RegExp(`(${escapeRegex(kw)})`, 'gi');
                    newHtml = newHtml.replace(regex, `<span class="keyword">$1</span>`);
                }

                if (newHtml !== originalText) {
                    const span = document.createElement('span');
                    span.innerHTML = newHtml;
                    node.parentNode.replaceChild(span, node);
                }
            }

            // 绑定高亮标签的点击事件（调用提问）
            container.querySelectorAll('.keyword').forEach(el => {
                el.addEventListener('click', (e) => {
                    e.stopPropagation();
                    const kw = e.target.innerText;
                    this.ask(kw);
                });
            });
        }
    },
    mounted() {
        this.loadNav();
    },
    // 直接将原版 project.css 的样式注入到组件内
    style: `
    /* 列表重置 */
    .intro-nav-list { list-style: none; padding: 0; margin: 0; display: flex; flex-direction: column; gap: 4px; }
    
    /* 导航项布局 */
    .intro-nav-item {
        display: flex; align-items: flex-start; justify-content: space-between; flex-wrap: nowrap;
        padding: 12px 16px; margin: 0 4px; border-radius: 12px; cursor: pointer; transition: 0.2s;
        color: var(--cs-text-dark); border: 1px solid transparent;
    }
    .intro-nav-item:hover { background: rgba(0, 102, 255, 0.06); }
    .intro-nav-item.active {
        background: linear-gradient(135deg, #0066ff, #0050cc);
        color: white; box-shadow: 0 4px 12px rgba(0, 102, 255, 0.3);
    }
    
    /* 文字区域 */
    .intro-nav-text { flex: 1; padding-right: 8px; word-break: break-all; }
    .intro-nav-title { font-size: 14px; display: block; margin-bottom: 4px; font-weight: 600; }
    .intro-nav-summary { font-size: 12px; opacity: 0.8; line-height: 1.4; }
    
    /* 提问按钮 */
    .intro-ask-btn {
        background: rgba(0, 102, 255, 0.1); border: 1px solid rgba(0, 102, 255, 0.3);
        border-radius: 20px; padding: 2px 10px; font-size: 11px; cursor: pointer;
        transition: 0.2s; color: #0066ff; white-space: nowrap; flex-shrink: 0; margin-top: 2px;
    }
    .intro-nav-item.active .intro-ask-btn { background: rgba(255, 255, 255, 0.2); color: white; border-color: rgba(255,255,255,0.4); }
    .intro-ask-btn:hover { background: #0066ff; color: white; transform: translateY(-1px); }

    /* 右侧内容区域 */
    .project-content-body { line-height: 1.6; font-size: 14px; color: var(--cs-text-dark); }
    .project-content-body h2 { color: #0066ff; margin: 24px 0 16px; font-size: 20px; }
    .project-content-body h3 { color: #0066ff; margin: 20px 0 12px; font-size: 16px; }
    .project-content-body p { margin-bottom: 12px; }
    .project-content-body ul, .project-content-body ol { padding-left: 20px; margin-bottom: 16px; }
    .project-content-body li { margin-bottom: 8px; }
    .project-content-body a { color: #0066ff; text-decoration: none; }
    .project-content-body a:hover { text-decoration: underline; }
    
    /* 关键词高亮样式 */
    .keyword {
        background: linear-gradient(120deg, rgba(0,102,255,0.15) 0%, rgba(0,102,255,0.05) 100%);
        border-bottom: 1px dashed #0066ff; cursor: pointer; padding: 0 4px;
        border-radius: 12px; transition: all 0.2s ease; font-weight: 500; color: #0066ff; display: inline-block;
    }
    .keyword:hover {
        background: rgba(0,102,255,0.25); box-shadow: 0 0 4px rgba(0,102,255,0.3);
        transform: translateY(-1px);
    }
    `
};