package com.omni.business.assistance.repoarch.exporter;

import com.omni.business.assistance.repoarch.model.ArchGraph;
import com.omni.framework.util.JsonUtil;

/**
 * 自包含 HTML 导出：数据 + 轻量 SVG 依赖图渲染逻辑全部内嵌到一个 HTML 文件。
 * 借鉴 repoarch 的部署模式——无服务器、无 AI，双击即可在浏览器打开查看。
 */
public class HtmlExporter implements GraphExporter {

    @Override public String format() { return "html"; }

    @Override
    public String export(ArchGraph graph) {
        String data = JsonUtil.toJson(graph);
        return HTML_HEAD
                + "const GRAPH = " + data + ";\n"
                + HTML_SCRIPT
                + HTML_TAIL;
    }

    private static final String HTML_HEAD =
            "<!DOCTYPE html>\n<html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">\n" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n" +
            "<title>RepoArch · 架构依赖图</title>\n" +
            "<style>\n" +
            "*{box-sizing:border-box;margin:0;padding:0}\n" +
            "body{font-family:-apple-system,'Segoe UI',sans-serif;background:#f6f8fb;color:#B9CEEA;padding:28px}\n" +
            "h1{font-size:22px;margin-bottom:4px} .sub{color:#87CEEB;font-size:12px;margin-bottom:20px}\n" +
            ".stats{display:flex;gap:14px;margin-bottom:20px;flex-wrap:wrap}\n" +
            ".stat{background:#fff;border:1px solid #e3e8f0;border-radius:10px;padding:12px 18px;min-width:110px}\n" +
            ".stat b{display:block;font-size:22px;color:#87CEEB} .stat span{font-size:11px;color:#87CEEB}\n" +
            ".wrap{display:flex;gap:18px;flex-wrap:wrap}\n" +
            ".panel{background:#fff;border:1px solid #e3e8f0;border-radius:12px;box-shadow:0 2px 10px rgba(30,50,90,.04)}\n" +
            ".graph-panel{flex:1;min-width:560px;height:600px;position:relative;overflow:hidden}\n" +
            ".side-panel{width:300px;padding:16px;max-height:600px;overflow:auto}\n" +
            ".side-panel h3{font-size:13px;margin:0 0 12px;color:#87CEEB}\n" +
            ".node-row{display:flex;align-items:center;gap:8px;padding:7px 8px;border-radius:8px;font-size:12px;cursor:default}\n" +
            ".node-row:hover{background:#f3f6fc} .node-row .rank{width:20px;color:#B9CEEA;font-variant-numeric:tabular-nums}\n" +
            ".node-row .nm{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}\n" +
            ".node-row .sc{font-weight:700;color:#87CEEB}\n" +
            ".node-row.top .nm{color:#c0392b;font-weight:700}\n" +
            "svg{width:100%;height:100%;display:block}\n" +
            ".edge{stroke:#B9CEEA;stroke-width:1.4;fill:none;marker-end:url(#arrow)}\n" +
            ".node-box{fill:#fff;stroke:#B9CEEA;stroke-width:1.4;rx:8}\n" +
            ".node-box.top{fill:#fff0f0;stroke:#d94a4a;stroke-width:2}\n" +
            ".node-label{font-size:11px;fill:#B9CEEA;font-weight:600}\n" +
            ".node-sub{font-size:9px;fill:#B9CEEA}\n" +
            ".legend{font-size:11px;color:#87CEEB;margin-top:10px}\n" +
            ".empty{padding:30px;color:#87CEEB;text-align:center}\n" +
            "</style></head><body>\n" +
            "<h1>◈ RepoArch · 架构依赖图</h1>\n" +
            "<div class=\"sub\" id=\"meta\"></div>\n" +
            "<div class=\"stats\" id=\"stats\"></div>\n" +
            "<div class=\"wrap\">\n" +
            "  <div class=\"panel graph-panel\"><svg id=\"svg\"></svg></div>\n" +
            "  <div class=\"panel side-panel\"><h3>核心组件（按中心性）</h3><div id=\"ranking\"></div>\n" +
            "    <div class=\"legend\">评分 = 入度×2 + 出度 + 体量微调</div></div>\n" +
            "</div>\n" +
            "<script>\n";

    private static final String HTML_SCRIPT =
            "(function(){\n" +
            "  var G = GRAPH, svg = document.getElementById('svg');\n" +
            "  document.getElementById('meta').textContent = '根目录：' + (G.rootDir||'-') + ' · 生成于 ' + (G.generatedAt||'-');\n" +
            "  var st = [['组件',G.components.length],['文件',G.fileCount],['依赖边',G.edges.length],['导入语句',G.totalImports]];\n" +
            "  document.getElementById('stats').innerHTML = st.map(function(x){return '<div class=\"stat\"><b>'+x[1]+'</b><span>'+x[0]+'</span></div>';}).join('');\n" +
            "  var ns='http://www.w3.org/2000/svg', W=800, H=600;\n" +
            "  svg.setAttribute('viewBox','0 0 '+W+' '+H);\n" +
            "  var defs=document.createElementNS(ns,'defs');\n" +
            "  defs.innerHTML='<marker id=\"arrow\" viewBox=\"0 0 10 10\" refX=\"9\" refY=\"5\" markerWidth=\"6\" markerHeight=\"6\" orient=\"auto-start-reverse\"><path d=\"M0,0 L10,5 L0,10 z\" fill=\"#B9CEEA\"/></marker>';\n" +
            "  svg.appendChild(defs);\n" +
            "  var comps=G.components||[], edges=G.edges||[];\n" +
            "  if(!comps.length){document.getElementById('ranking').innerHTML='<div class=\"empty\">无组件数据</div>';return;}\n" +
            "  // 环形布局\n" +
            "  var n=comps.length, cx=W/2, cy=H/2, R=Math.min(W,H)*0.36;\n" +
            "  var pos={};\n" +
            "  comps.forEach(function(c,i){var a=2*Math.PI*i/n - Math.PI/2;pos[c.name]={x:cx+R*Math.cos(a),y:cy+R*Math.sin(a)};});\n" +
            "  // 边\n" +
            "  var eg=document.createElementNS(ns,'g');svg.appendChild(eg);\n" +
            "  edges.forEach(function(e){\n" +
            "    var a=pos[e.from],b=pos[e.to];if(!a||!b)return;\n" +
            "    var dx=b.x-a.x,dy=b.y-a.y,len=Math.sqrt(dx*dx+dy*dy)||1,ux=dx/len,uy=dy/len;\n" +
            "    var ln=document.createElementNS(ns,'line');\n" +
            "    ln.setAttribute('x1',a.x+ux*54);ln.setAttribute('y1',a.y+uy*20);\n" +
            "    ln.setAttribute('x2',b.x-ux*54);ln.setAttribute('y2',b.y-uy*20);\n" +
            "    ln.setAttribute('class','edge');eg.appendChild(ln);\n" +
            "  });\n" +
            "  // 节点\n" +
            "  var ng=document.createElementNS(ns,'g');svg.appendChild(ng);\n" +
            "  comps.forEach(function(c){\n" +
            "    var p=pos[c.name],top=(c.rank||99)<=3;\n" +
            "    var g=document.createElementNS(ns,'g');\n" +
            "    var r=document.createElementNS(ns,'rect');\n" +
            "    r.setAttribute('x',p.x-52);r.setAttribute('y',p.y-18);r.setAttribute('width',104);r.setAttribute('height',36);\n" +
            "    r.setAttribute('class','node-box'+(top?' top':''));ng.appendChild(r);\n" +
            "    var t1=document.createElementNS(ns,'text');t1.setAttribute('x',p.x);t1.setAttribute('y',p.y-1);\n" +
            "    t1.setAttribute('text-anchor','middle');t1.setAttribute('class','node-label');\n" +
            "    var nm=c.name; t1.textContent=nm.length>14?nm.slice(0,13)+'…':nm; ng.appendChild(t1);\n" +
            "    var t2=document.createElementNS(ns,'text');t2.setAttribute('x',p.x);t2.setAttribute('y',p.y+12);\n" +
            "    t2.setAttribute('text-anchor','middle');t2.setAttribute('class','node-sub');\n" +
            "    t2.textContent=(c.files||0)+' files · '+c.score+'分';ng.appendChild(t2);\n" +
            "  });\n" +
            "  // 排行\n" +
            "  var ranked=comps.slice().sort(function(a,b){return (a.rank||99)-(b.rank||99);});\n" +
            "  document.getElementById('ranking').innerHTML=ranked.map(function(c){\n" +
            "    return '<div class=\"node-row'+((c.rank||99)<=3?' top':'')+'\"><span class=\"rank\">'+c.rank+'</span>'+\n" +
            "      '<span class=\"nm\" title=\"'+c.name+'\">'+c.name+'</span><span class=\"sc\">'+c.score+'</span></div>';\n" +
            "  }).join('');\n" +
            "})();\n";

    private static final String HTML_TAIL = "</script></body></html>\n";
}
