/* =============================================================
 * CodeStats 全局样式配置
 * 结构色 + 文字色 + 排版，全部由本文件写入 CSS 变量，不派生、不混色：
 *   --ui-bg      页面底色
 *   --ui-surface 主色 / 卡片 / 面板
 *   --ui-topbar  顶栏
 *   --ui-side    侧边栏
 *   --ui-border  描边
 *   --ui-highlight 高亮（按钮 / 图标 / 链接）
 *   --ui-ink / --ui-muted 文字色与次要文字色
 * - 存储：localStorage['cs.style.v2']
 * - 同步：BroadcastChannel + storage（顶层与各 iframe 实时一致）
 * - 图标：*-brand.svg 是真实图片，改高亮色时按原图换色重绘（仍为纯色，不用滤镜）
 * ============================================================= */
(function () {
    'use strict';

    var KEY = 'cs.style.v2';

    /* ---------- 预置主题 ---------- */
    var PRESETS = [
        { id: 'mist', name: '清雾（默认）', c: { bg: '#f8fbfe', surface: '#ffffff', topbar: '#eef4fb', side: '#f3f8fd', border: '#cadcf0', accent: '#87aaeb', ink: '#1f2328', muted: '#4f5a67' } },
        { id: 'plain', name: '素白', c: { bg: '#f8fbfe', surface: '#ffffff', topbar: '#ffffff', side: '#ffffff', border: '#d8dee7', accent: '#87aaeb', ink: '#1f2328', muted: '#4f5a67' } },
        { id: 'sky', name: '天青', c: { bg: '#e9f2fc', surface: '#ffffff', topbar: '#dceaf9', side: '#eaf2fc', border: '#bfd6ef', accent: '#3f82db', ink: '#1b2733', muted: '#4c5b6b' } },
        { id: 'mint', name: '薄荷', c: { bg: '#ebf6f0', surface: '#ffffff', topbar: '#ddefe5', side: '#eef8f2', border: '#bce0cd', accent: '#2e9c72', ink: '#1c2b25', muted: '#4a5f56' } },
        { id: 'sand', name: '暖沙', c: { bg: '#faf3e6', surface: '#ffffff', topbar: '#f3e7d1', side: '#fbf5ea', border: '#e6d3b2', accent: '#b57c34', ink: '#2c2620', muted: '#6b5c49' } },
        { id: 'lilac', name: '紫雾', c: { bg: '#f3effb', surface: '#ffffff', topbar: '#e8e0f8', side: '#f6f1fd', border: '#d5c9ee', accent: '#7a5fc7', ink: '#241f33', muted: '#5d5470' } },
        { id: 'slate', name: '灰岩', c: { bg: '#eef1f5', surface: '#ffffff', topbar: '#e3e8ee', side: '#f1f4f7', border: '#ccd4de', accent: '#5a6a80', ink: '#1f242b', muted: '#4e5762' } },
        { id: 'midnight', name: '深夜（深色）', c: { bg: '#14181e', surface: '#1b2129', topbar: '#11151a', side: '#171c23', border: '#2c343e', accent: '#7fb0f0', ink: '#eef2f7', muted: '#9aa7b6' } },
        { id: 'graphite', name: '石墨（深灰）', c: { bg: '#23262b', surface: '#2b2f35', topbar: '#1e2126', side: '#262a30', border: '#3a4048', accent: '#9cc1f0', ink: '#eef1f5', muted: '#a7b0ba' } }
    ];

    var FONTS = [
        { v: "'Inter', 'Segoe UI', 'PingFang SC', 'Microsoft YaHei', sans-serif", t: '系统默认（Inter / 苹方 / 微软雅黑）' },
        { v: "'Microsoft YaHei', 'PingFang SC', sans-serif", t: '微软雅黑' },
        { v: "'Source Han Sans SC', 'Noto Sans SC', sans-serif", t: '思源黑体' },
        { v: "'Segoe UI', system-ui, sans-serif", t: 'Segoe UI' },
        { v: "'JetBrains Mono', Consolas, monospace", t: '等宽（JetBrains Mono）' }
    ];

    var DEFAULT_FONT = FONTS[0].v;

    var DEFAULTS = {
        theme: 'mist',
        bg: PRESETS[0].c.bg,
        surface: PRESETS[0].c.surface,
        topbar: PRESETS[0].c.topbar,
        side: PRESETS[0].c.side,
        border: PRESETS[0].c.border,
        accent: PRESETS[0].c.accent,
        ink: PRESETS[0].c.ink,
        muted: PRESETS[0].c.muted,
        font: DEFAULT_FONT,
        size: 14,
        radius: 10
    };

    var COLOR_KEYS = ['bg', 'surface', 'topbar', 'side', 'border', 'accent', 'ink', 'muted'];

    var root = document.documentElement;
    var isTop = window.self === window.top;
    var SELF_SRC = (document.currentScript && document.currentScript.src) || '';

    function hex(v, fb) {
        v = String(v || '').trim();
        if (/^#?[0-9a-fA-F]{6}$/.test(v)) return ('#' + v.replace('#', '')).toLowerCase();
        if (/^#?[0-9a-fA-F]{3}$/.test(v)) {
            var s = v.replace('#', '');
            return ('#' + s[0] + s[0] + s[1] + s[1] + s[2] + s[2]).toLowerCase();
        }
        return fb;
    }

    function read() {
        var out = Object.assign({}, DEFAULTS);
        var raw = null;
        try { raw = localStorage.getItem(KEY); } catch (e) {}
        var o = {};
        try { o = raw ? (JSON.parse(raw) || {}) : {}; } catch (e) { o = {}; }
        if (!raw) {
            // 兼容旧版只存背景色的配置
            try {
                var old = JSON.parse(localStorage.getItem('cs.style.v1') || '{}') || {};
                if (old.bg) {
                    out.bg = hex(old.bg, out.bg);
                    out.theme = 'custom';
                    if (old.font) out.font = old.font;
                    if (old.size) out.size = Number(old.size);
                    if (old.radius === 0 || old.radius) out.radius = Number(old.radius);
                }
            } catch (e) {}
            return out;
        }
        COLOR_KEYS.forEach(function (k) { out[k] = hex(o[k], DEFAULTS[k]); });
        out.theme = o.theme || DEFAULTS.theme;
        out.font = o.font || DEFAULTS.font;
        out.size = Number(o.size) || DEFAULTS.size;
        out.radius = (o.radius === 0 || o.radius) ? Number(o.radius) : DEFAULTS.radius;
        return out;
    }

    function save(cfg) {
        try { localStorage.setItem(KEY, JSON.stringify(cfg)); } catch (e) {}
    }

    /* ---------- 写入变量：只赋值，不计算 ---------- */
    function rgbTriplet(h) {
        var m = /^#([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(String(h));
        if (!m) return '135,170,235';
        return [parseInt(m[1], 16), parseInt(m[2], 16), parseInt(m[3], 16)].join(',');
    }

    function apply(cfg) {
        root.style.setProperty('--ui-bg', cfg.bg);
        root.style.setProperty('--ui-surface', cfg.surface);
        root.style.setProperty('--ui-topbar', cfg.topbar);
        root.style.setProperty('--ui-side', cfg.side);
        root.style.setProperty('--ui-border', cfg.border);
        root.style.setProperty('--ui-border-strong', cfg.border);
        root.style.setProperty('--ui-highlight', cfg.accent);
        root.style.setProperty('--ui-highlight-rgb', rgbTriplet(cfg.accent));
        root.style.setProperty('--ui-icon-brand', cfg.accent);
        root.style.setProperty('--ui-brand-ink', cfg.accent);
        root.style.setProperty('--ui-brand-line', cfg.accent);
        root.style.setProperty('--ui-ink', cfg.ink);
        root.style.setProperty('--ui-heading', cfg.ink);
        root.style.setProperty('--ui-ink-2', cfg.muted);
        root.style.setProperty('--ui-muted', cfg.muted);
        root.style.setProperty('--ui-font', cfg.font);
        root.style.setProperty('--fs-base', cfg.size + 'px');
        root.style.setProperty('--fs-sm', cfg.size + 'px');
        root.style.setProperty('--ui-radius', cfg.radius + 'px');
        root.style.setProperty('--ui-radius-sm', Math.max(0, cfg.radius - 4) + 'px');
        // 让原生控件（select / 复选框 / 滚动条）跟随深浅色
        var t = rgbTriplet(cfg.bg).split(',').map(Number);
        var lum = (0.2126 * t[0] + 0.7152 * t[1] + 0.0722 * t[2]) / 255;
        root.style.colorScheme = lum < 0.5 ? 'dark' : 'light';
        recolorIcons(cfg);
    }

    /* ---------- 图标换色：按原 SVG 纯色替换，不用滤镜 ----------
     *   *-brand.svg → 高亮色    *-ink.svg → 文字色    *-muted.svg → 次要文字色
     * 只有「目标色与原色明暗不同」时才重绘，浅色主题下几乎零开销。 */
    var iconCache = {};

    var ICON_RULES = [
        { re: /-brand\.svg$/i, key: 'accent', src: /#87aaeb/gi, base: '#87aaeb' },
        { re: /-ink\.svg$/i, key: 'ink', src: /#1a1a1a/gi, base: '#1a1a1a' },
        { re: /-muted\.svg$/i, key: 'muted', src: /#666666/gi, base: '#666666' }
    ];

    function lumOf(h) {
        var t = rgbTriplet(h).split(',').map(Number);
        return (0.2126 * t[0] + 0.7152 * t[1] + 0.0722 * t[2]) / 255;
    }

    function ruleFor(src) {
        for (var i = 0; i < ICON_RULES.length; i++) if (ICON_RULES[i].re.test(src)) return ICON_RULES[i];
        return null;
    }

    function iconNodes() {
        return document.querySelectorAll('img[data-cs-icon], img[src*="-brand.svg"], img[src*="-ink.svg"], img[src*="-muted.svg"]');
    }

    function paintIcon(img, svgText, rule, target) {
        if (img.getAttribute('data-cs-paint') === target) return;
        var svg = svgText.replace(rule.src, target);
        img.setAttribute('data-cs-paint', target);
        img.src = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
    }

    function recolorIcons(cfg2) {
        var list = iconNodes();
        if (!list.length) return;

        for (var i = 0; i < list.length; i++) {
            var img = list[i];
            var orig = img.getAttribute('data-cs-icon');
            if (!orig) {
                var raw = img.getAttribute('src') || '';
                var r0 = ruleFor(raw);
                if (!r0) continue;
                orig = img.src;
                img.setAttribute('data-cs-icon', orig);
                img.setAttribute('data-cs-rule', ICON_RULES.indexOf(r0));
            }
            var rule = ICON_RULES[Number(img.getAttribute('data-cs-rule') || 0)] || ICON_RULES[0];
            var target = cfg2[rule.key];

            // 明暗一致就不重绘，浅色主题保持原图零成本
            if (Math.abs(lumOf(target) - lumOf(rule.base)) < 0.35) {
                if (img.src.indexOf('data:') === 0) img.src = orig;
                img.removeAttribute('data-cs-paint');
                continue;
            }

            if (iconCache[orig]) { paintIcon(img, iconCache[orig], rule, target); continue; }
            (function (node, url, rl, tg) {
                fetch(url).then(function (r) { return r.text(); }).then(function (txt) {
                    iconCache[url] = txt;
                    paintIcon(node, txt, rl, tg);
                }).catch(function () {});
            })(img, orig, rule, target);
        }
    }

    var cfg = read();
    apply(cfg);

    /* ---------- 跨页同步 ---------- */
    var bc = null;
    try { if ('BroadcastChannel' in window) bc = new BroadcastChannel('cs-style'); } catch (e) {}

    function push(next, fromRemote) {
        cfg = next;
        apply(cfg);
        if (!fromRemote) save(cfg);
        if (bc && !fromRemote) { try { bc.postMessage(cfg); } catch (e) {} }
        syncUI();
    }

    if (bc) bc.onmessage = function (ev) { if (ev && ev.data) push(ev.data, true); };
    window.addEventListener('storage', function (ev) { if (ev.key === KEY) push(read(), true); });

    /* ---------- 面板 ---------- */
    var els = { colors: {} };

    function presetById(id) {
        for (var i = 0; i < PRESETS.length; i++) if (PRESETS[i].id === id) return PRESETS[i];
        return null;
    }

    function syncUI() {
        if (!els.root) return;
        COLOR_KEYS.forEach(function (k) {
            if (els.colors[k]) {
                els.colors[k].picker.value = cfg[k];
                els.colors[k].text.value = cfg[k];
            }
        });
        els.font.value = cfg.font;
        els.size.value = cfg.size;
        els.sizeVal.textContent = cfg.size + 'px';
        els.radius.value = cfg.radius;
        els.radiusVal.textContent = cfg.radius + 'px';
        els.theme.value = cfg.theme;
        Array.prototype.forEach.call(els.chips.children, function (b) {
            b.classList.toggle('on', b.getAttribute('data-id') === cfg.theme);
        });
    }

    var COLOR_FIELDS = [
        { k: 'bg', t: '页面背景', h: '整页底色，所有页面统一' },
        { k: 'surface', t: '卡片 / 主色', h: '面板、卡片、输入框底色' },
        { k: 'topbar', t: '顶栏', h: '顶部导航条' },
        { k: 'side', t: '侧边栏', h: '左侧栏与图标栏' },
        { k: 'border', t: '描边', h: '分隔线与边框颜色' },
        { k: 'accent', t: '高亮色', h: '按钮、图标、链接' },
        { k: 'ink', t: '文字颜色', h: '标题与正文，深色主题用浅色' },
        { k: 'muted', t: '次要文字', h: '说明、辅助信息、占位符' }
    ];

    function buildPanel() {
        if (!isTop || document.querySelector('.cs-style-panel')) return;

        var css = document.createElement('link');
        css.rel = 'stylesheet';
        css.href = new URL('../css/theme-config.css', SELF_SRC || location.href).href;

        var fab = document.createElement('button');
        fab.type = 'button';
        fab.className = 'cs-style-fab';
        fab.title = '样式配置（主题 / 颜色 / 字体）';
        fab.innerHTML = '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3"/>' +
            '<path d="M19.4 15a1.7 1.7 0 0 0 .3 1.9l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-2.9 1.2V21a2 2 0 1 1-4 0v-.1A1.7 1.7 0 0 0 7 19.3a1.7 1.7 0 0 0-1.9.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0-1.2-2.9H1a2 2 0 1 1 0-4h.1A1.7 1.7 0 0 0 2.7 7a1.7 1.7 0 0 0-.3-1.9l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1A1.7 1.7 0 0 0 7 2.6h.1A1.7 1.7 0 0 0 8.3 1V1a2 2 0 1 1 4 0v.1A1.7 1.7 0 0 0 15 2.7c.6.3 1.3.2 1.9-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0 1.2 2.9h.1a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1.9z"/></svg>';

        var mask = document.createElement('div');
        mask.className = 'cs-style-mask';

        var panel = document.createElement('aside');
        panel.className = 'cs-style-panel';
        panel.innerHTML = '' +
            '<div class="cs-style-head"><div><h3>样式配置</h3><small>全局生效 · 自动保存</small></div>' +
            '<button type="button" class="cs-style-close" title="关闭">×</button></div>' +
            '<div class="cs-style-body">' +
            '  <div class="cs-sec"><div class="cs-sec-title">主题</div>' +
            '    <select class="cs-select" id="csTheme"></select>' +
            '    <div class="cs-chips" id="csChips"></div>' +
            '    <div class="cs-hint">预置方案会同时改背景、卡片、顶栏、侧边栏、描边与高亮；选完仍可逐项微调。</div></div>' +
            '  <div class="cs-sec"><div class="cs-sec-title">颜色</div><div id="csColors"></div></div>' +
            '  <div class="cs-sec"><div class="cs-sec-title">排版</div>' +
            '    <div class="cs-row"><label>界面字体</label><select class="cs-select" id="csFont"></select></div>' +
            '    <div class="cs-row"><label>正文字号</label><div class="cs-range"><input type="range" id="csSize" min="12" max="18" step="1"><span class="val" id="csSizeVal">14px</span></div></div>' +
            '    <div class="cs-row"><label>圆角</label><div class="cs-range"><input type="range" id="csRadius" min="0" max="18" step="1"><span class="val" id="csRadiusVal">10px</span></div></div>' +
            '  </div>' +
            '</div>' +
            '<div class="cs-style-foot"><button type="button" class="cs-style-btn-ghost" id="csReset">恢复默认</button>' +
            '<button type="button" class="cs-style-btn-main" id="csDone">完成</button></div>';

        document.head.appendChild(css);
        document.body.appendChild(fab);
        document.body.appendChild(mask);
        document.body.appendChild(panel);

        els.root = panel;
        els.theme = panel.querySelector('#csTheme');
        els.chips = panel.querySelector('#csChips');
        els.font = panel.querySelector('#csFont');
        els.size = panel.querySelector('#csSize');
        els.sizeVal = panel.querySelector('#csSizeVal');
        els.radius = panel.querySelector('#csRadius');
        els.radiusVal = panel.querySelector('#csRadiusVal');

        PRESETS.forEach(function (p) {
            var o = document.createElement('option');
            o.value = p.id; o.textContent = p.name;
            els.theme.appendChild(o);
        });
        var oc = document.createElement('option');
        oc.value = 'custom'; oc.textContent = '自定义（手动逐项调整）';
        els.theme.appendChild(oc);
        FONTS.forEach(function (f) {
            var o = document.createElement('option');
            o.value = f.v; o.textContent = f.t;
            els.font.appendChild(o);
        });

        // 颜色行
        var box = panel.querySelector('#csColors');
        COLOR_FIELDS.forEach(function (f) {
            var row = document.createElement('div');
            row.className = 'cs-color-row';
            row.innerHTML = '<div class="cs-color-label">' + f.t + '<small>' + f.h + '</small></div>' +
                '<div class="cs-color-input"><input type="color" id="cs-' + f.k + '">' +
                '<input type="text" id="cs-' + f.k + '-hex" spellcheck="false"></div>';
            box.appendChild(row);
            els.colors[f.k] = {
                picker: row.querySelector('input[type="color"]'),
                text: row.querySelector('input[type="text"]')
            };
        });

        // 预设色块
        PRESETS.forEach(function (p) {
            var b = document.createElement('button');
            b.type = 'button';
            b.className = 'cs-chip';
            b.setAttribute('data-id', p.id);
            b.title = p.name;
            b.style.background = 'linear-gradient(90deg,' + p.c.bg + ' 0 34%,' +
                p.c.topbar + ' 34% 67%,' + p.c.ink + ' 67% 100%)';
            els.chips.appendChild(b);
        });

        function open() { mask.classList.add('open'); panel.classList.add('open'); }
        function close() { mask.classList.remove('open'); panel.classList.remove('open'); }
        if (location.hash === '#style' || location.hash === '#theme') open();

        fab.addEventListener('click', open);
        mask.addEventListener('click', close);
        panel.querySelector('.cs-style-close').addEventListener('click', close);
        panel.querySelector('#csDone').addEventListener('click', close);
        document.addEventListener('keydown', function (e) { if (e.key === 'Escape') close(); });

        COLOR_KEYS.forEach(function (k) {
            var c = els.colors[k];
            c.picker.addEventListener('input', function () {
                var v = hex(c.picker.value, DEFAULTS[k]);
                c.text.value = v;
                var patch = { theme: 'custom' };
                patch[k] = v;
                push(Object.assign({}, cfg, patch));
            });
            c.text.addEventListener('change', function () {
                var v = hex(c.text.value, null);
                if (!v) { c.text.value = cfg[k]; return; }
                c.picker.value = v;
                var patch = { theme: 'custom' };
                patch[k] = v;
                push(Object.assign({}, cfg, patch));
            });
        });

        els.theme.addEventListener('change', function () {
            var p = presetById(els.theme.value);
            if (!p) return;
            push(Object.assign({}, cfg, p.c, { theme: p.id }));
        });

        els.chips.addEventListener('click', function (e) {
            var b = e.target.closest('.cs-chip');
            if (!b) return;
            var p = presetById(b.getAttribute('data-id'));
            if (p) push(Object.assign({}, cfg, p.c, { theme: p.id }));
        });

        els.font.addEventListener('change', function () { push(Object.assign({}, cfg, { font: els.font.value })); });
        els.size.addEventListener('input', function () {
            els.sizeVal.textContent = els.size.value + 'px';
            push(Object.assign({}, cfg, { size: Number(els.size.value) }));
        });
        els.radius.addEventListener('input', function () {
            els.radiusVal.textContent = els.radius.value + 'px';
            push(Object.assign({}, cfg, { radius: Number(els.radius.value) }));
        });
        panel.querySelector('#csReset').addEventListener('click', function () {
            push(Object.assign({}, DEFAULTS));
        });

        syncUI();

        // 动态插入的图标也要跟着换色
        if ('MutationObserver' in window) {
            var t = null;
            new MutationObserver(function () {
                clearTimeout(t);
                t = setTimeout(function () { recolorIcons(cfg); }, 180);
            }).observe(document.body, { childList: true, subtree: true });
        }
    }

    function onReady() {
        buildPanel();
        recolorIcons(cfg);
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', onReady);
    } else {
        onReady();
    }

    window.CSTheme = {
        get: function () { return Object.assign({}, cfg); },
        set: function (patch) { push(Object.assign({}, cfg, patch || {})); },
        preset: function (id) {
            var p = presetById(id);
            if (p) push(Object.assign({}, cfg, p.c, { theme: p.id }));
        },
        list: function () { return PRESETS.map(function (p) { return { id: p.id, name: p.name, colors: p.c }; }); },
        reset: function () { push(Object.assign({}, DEFAULTS)); },
        open: function () { var b = document.querySelector('.cs-style-fab'); if (b) b.click(); }
    };
})();
