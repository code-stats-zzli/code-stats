/* =============================================================
 * CodeStats 图标引擎
 * 将页面中遗留的图标字符替换为 assets/icons/<页面目录> 下的真实 SVG 图片。
 * 支持静态 HTML 与 JS 动态生成的内容（MutationObserver）。
 * ============================================================= */
(function () {
    'use strict';

    var map = window.CS_ICON_MAP || {};
    var pageMap = window.CS_ICON_PAGES || {};
    var keys = Object.keys(map);
    if (!keys.length) return;

    var pathname = location.pathname.replace(/^\/+/, '');
    var pageKey = 'index';
    // 选择最长匹配：避免 /transfer/index.html 被 /index.html 抢占。
    // 路径可能带应用上下文（/omni/demo/...），因此使用 endsWith 而不是严格相等。
    Object.keys(pageMap).sort(function (a, b) { return b.length - a.length; }).some(function (key) {
        if (pathname === key || pathname.endsWith('/' + key)) {
            pageKey = pageMap[key];
            return true;
        }
        return false;
    });

    // 图标基址必须由 iconify.js 自身的 URL 推导，不能依赖页面层级猜测。
    // 这样在 /omni/index.html、/omni/demo/transfer/index.html 等任意上下文下都正确。
    function resolveAssetsBase() {
        var scripts = document.getElementsByTagName('script');
        for (var i = scripts.length - 1; i >= 0; i--) {
            if (/\/assets\/js\/iconify\.js(?:\?|$)/.test(scripts[i].src || '')) {
                return new URL('../', scripts[i].src).href;
            }
        }
        return new URL('assets/', document.baseURI).href;
    }
    var assetsBase = resolveAssetsBase();
    var pageBase = new URL('icons/' + pageKey + '/', assetsBase).href;
    var commonBase = new URL('icons/common/', assetsBase).href;

    keys.sort(function (a, b) { return b.length - a.length; });
    function escapeRe(s) { return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }
    var pattern = new RegExp('(' + keys.map(escapeRe).join('|') + ')\\uFE0F?', 'g');

    var SKIP = 'script,style,textarea,option,title,code,pre,iframe,object,' +
               '[contenteditable="true"],[data-no-iconify]';
    function shouldSkip(el) {
        return !el || !el.closest || !!el.closest(SKIP);
    }

    function makeIcon(token) {
        var entry = map[token] || map[token.replace(/\uFE0F/g, '')];
        var img = document.createElement('img');
        img.className = 'ico';
        img.alt = '';
        img.setAttribute('aria-hidden', 'true');
        img.setAttribute('data-cs-icon', token);
        img.src = pageBase + entry[0] + '-' + entry[1] + '.svg';
        img.onerror = function () {
            this.onerror = null;
            this.src = commonBase + entry[0] + '-' + entry[1] + '.svg';
        };
        return img;
    }

    function convertTextNode(node) {
        var text = node.nodeValue;
        if (!text || !pattern.test(text)) { pattern.lastIndex = 0; return; }
        pattern.lastIndex = 0;
        var frag = document.createDocumentFragment();
        var last = 0;
        var match;
        while ((match = pattern.exec(text)) !== null) {
            if (match.index > last) {
                frag.appendChild(document.createTextNode(text.slice(last, match.index)));
            }
            frag.appendChild(makeIcon(match[1]));
            last = match.index + match[0].length;
        }
        if (last < text.length) frag.appendChild(document.createTextNode(text.slice(last)));
        if (node.parentNode) node.parentNode.replaceChild(frag, node);
    }

    function scan(root) {
        if (!root || !root.getElementsByTagName) return;
        var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
            acceptNode: function (node) {
                return shouldSkip(node.parentElement) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_ACCEPT;
            }
        });
        var nodes = [];
        while (walker.nextNode()) nodes.push(walker.currentNode);
        for (var i = 0; i < nodes.length; i++) {
            if (nodes[i].parentNode) convertTextNode(nodes[i]);
        }
    }

    function start() {
        scan(document.body);
        var observer = new MutationObserver(function (mutations) {
            mutations.forEach(function (mutation) {
                mutation.addedNodes.forEach(function (node) {
                    if (node.nodeType === 3) {
                        if (!shouldSkip(node.parentElement)) convertTextNode(node);
                    } else if (node.nodeType === 1) {
                        scan(node);
                        if (node.nodeName === 'BUTTON' || node.nodeName === 'A') {
                            if (node.childNodes.length === 1 && node.firstChild.nodeType === 3) {
                                convertTextNode(node.firstChild);
                            }
                        }
                    }
                });
            });
        });
        observer.observe(document.documentElement, { childList: true, subtree: true });
        window.CS_ICONIFY_READY = true;
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', start);
    } else {
        start();
    }
})();
