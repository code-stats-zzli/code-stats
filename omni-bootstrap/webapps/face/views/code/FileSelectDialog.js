/**
 * 文件目录多选弹窗【子组件：只输出弹窗内容，不处理mask、v‑if】
 * 修复：简易vue直接修改对象子属性无响应，节点整体替换触发视图更新
 */
export const FileSelectDialog = {
    name: 'file-select-dialog',
    props: {
        value: { type: Array, default: () => [] }
    },
    data() {
        return {
            searchKeyword: '',
            localSelected: [],
            treeRoot: null,
            expanded: {},
            loadingNodeMap: {}
        }
    },
    mounted() {
        this.localSelected = [...(this.value || [])];
        this.expanded = {};
        this.loadingNodeMap = {};
    },
    methods: {
        triggerLoadTree(rootPathVal){
            console.log("[FileSelectDialog] triggerLoadTree rootPathVal=", rootPathVal);
            if(!rootPathVal || rootPathVal.trim() === ''){
                console.log("[FileSelectDialog] rootPathVal为空，放弃加载");
                return;
            }
            this.loadTree(rootPathVal, null, null);
        },

        /**
         * @param pathVal 请求路径
         * @param parentRef 父节点原始对象
         * @param parentList 父节点所在的children数组（用于替换，解决响应式失效）
         */
        async loadTree(pathVal, parentRef, parentList){
            const key = pathVal;
            if(this.loadingNodeMap[key]) return;
            this.loadingNodeMap[key] = true;
            try {
                const url = `${CONTEXT_PATH}/face/api/code/browse?path=${encodeURIComponent(pathVal)}`;
                console.log("[FileSelectDialog] 请求browse：", url);
                const resp = await fetch(url);
                if(!resp.ok){
                    console.error("[FileSelectDialog] browse接口异常 status:", resp.status);
                    return;
                }
                const data = await resp.json();
                console.log("[FileSelectDialog] browse返回节点 data=", data);

                if(parentRef === null){
                    // 根节点，直接替换整个treeRoot，触发响应更新
                    this.treeRoot = {...data};
                }else{
                    // ✅简易vue响应式修复：不能直接 parentRef.children = data.children
                    // 需要在父数组里面整体替换这个节点对象
                    const newNodeObj = {...parentRef, children: data.children || []};
                    // 在父children数组找到索引，整体替换元素
                    const idx = parentList.findIndex(item=>item.path === parentRef.path);
                    if(idx >=0){
                        parentList.splice(idx, 1, newNodeObj);
                    }
                }
            } catch (e) {
                console.error("[FileSelectDialog] 加载目录异常", e);
            } finally {
                delete this.loadingNodeMap[key];
            }
        },

        /**
         * 点击展开文件夹
         */
        async toggleExpand(row) {
            if (!row || !row.isDir) return;
            const node = row.sourceNode;
            const path = node.path;
            const needLoad = (node.children === undefined || node.children === null || node.children.length === 0);
            console.log("[FileSelectDialog] toggleExpand needLoad=", needLoad, " node.children=", node.children);

            if(needLoad){
                // 向上查找该节点所在的父children数组
                const findRes = this.findNodeAndParentList(this.treeRoot, path);
                if(findRes){
                    await this.loadTree(path, findRes.node, findRes.parentArr);
                }
            }
            // 切换展开标记，expanded是顶层data属性，修改可以响应
            this.expanded[path] = !this.expanded[path];
        },

        /**
         * 递归查找：返回 {node:目标节点, parentArr:该节点所处的父children数组}
         */
        findNodeAndParentList(currentNode, targetPath){
            if(!currentNode || !currentNode.children) return null;
            for(const item of currentNode.children){
                if(item.path === targetPath){
                    return { node: item, parentArr: currentNode.children };
                }
                const sub = this.findNodeAndParentList(item, targetPath);
                if(sub) return sub;
            }
            return null;
        },

        flatTreeRows(node, depth = 0) {
            const rows = [];
            if (!node || !node.children) return rows;
            const kw = this.searchKeyword.toLowerCase().trim();
            node.children.forEach(child => {
                const name = String(child.name).toLowerCase();
                const match = kw === '' || name.includes(kw);
                if (match) {
                    rows.push({
                        name: child.name,
                        path: child.path,
                        isDir: !!child.directory,
                        depth,
                        sourceNode: child
                    });
                }
                if (child.directory && this.expanded[child.path] && child.children && child.children.length>0) {
                    rows.push(...this.flatTreeRows(child, depth + 1));
                }
            });
            return rows;
        },

        collectAllFilePaths(node) {
            const list = [];
            const walk = (n) => {
                if (!n) return;
                if (!n.isDir) list.push(n.path);
                else if (n.children && n.children.length>0) n.children.forEach(walk);
            };
            walk(node);
            return list;
        },
        isDirAllSelected(row) {
            const paths = this.collectAllFilePaths(row.sourceNode);
            if (paths.length === 0) return false;
            return paths.every(p => this.localSelected.includes(p));
        },
        toggleDir(row) {
            const paths = this.collectAllFilePaths(row.sourceNode);
            const allSel = this.isDirAllSelected(row);
            if (allSel) {
                this.localSelected = this.localSelected.filter(p => !paths.includes(p));
            } else {
                paths.forEach(p => {
                    if (!this.localSelected.includes(p)) this.localSelected.push(p);
                })
            }
        },
        toggleFile(path) {
            const idx = this.localSelected.indexOf(path);
            if (idx >= 0) this.localSelected.splice(idx, 1);
            else this.localSelected.push(path);
        },
        selectAll() {
            const rows = this.flatTreeRows(this.treeRoot);
            rows.forEach(r => {
                if (!r.isDir && !this.localSelected.includes(r.path)) {
                    this.localSelected.push(r.path);
                }
            })
        },
        clearAll() {
            this.localSelected = [];
        },
        close() {
            this.$emit('close');
        },
        confirm() {
            this.$emit('confirm', [...this.localSelected]);
        }
    },
    template: `
<div class="file-select-dialog-inner">
    <div class="dialog-header">
        <span>📂 选择追加完整行级代码（无论输出粒度，均输出原始可导入代码）</span>
        <button class="close-btn" @click="close">✕</button>
    </div>
    <div class="search-bar">
        <input placeholder="🔍 模糊搜索文件名" v-model="searchKeyword"/>
        <button class="face-btn" @click="selectAll">全选</button>
        <button class="face-btn" @click="clearAll">清空</button>
    </div>
    <div class="tree-wrap">
        <div v-if="!treeRoot" class="tree-loading">⏳加载目录树...</div>
        <div v-else class="import-tree">
            <div v-for="row in flatTreeRows(treeRoot)" :key="row.path" class="import-tree-row"
                 :style="{paddingLeft: (row.depth * 18 + 8) + 'px'}">
                <span class="tree-toggle" @click="toggleExpand(row)">
                    <span v-if="row.isDir">
                        {{ expanded[row.path] ? '▼' : '▶' }}
                    </span>
                    <span v-else>&nbsp;</span>
                </span>
                <input v-if="row.isDir" type="checkbox"
                       :checked="isDirAllSelected(row)"
                       @change="toggleDir(row)" />
                <input v-else type="checkbox"
                       :checked="localSelected.indexOf(row.path)>=0"
                       @change="toggleFile(row.path)" />
                <span class="tree-icon">{{ row.isDir ? (expanded[row.path] ? '📂' : '📁') : '📄' }}</span>
                <span class="tree-name">{{ row.name }}</span>
            </div>
        </div>
    </div>
    <div class="hint-text">
        ✅ 已选中条目：{{ localSelected.length }} 个；合并文件末尾追加标记块内完整原始可导入格式代码
    </div>
    <div class="dialog-footer">
        <button class="face-btn" @click="close">取消</button>
        <button class="face-btn primary" @click="confirm">确定</button>
    </div>
</div>
    `,
    style: `
.file-select-dialog-inner{width:min(90vw,800px);height:min(85vh,700px);background:#fff;
    border-radius:16px;display:flex;flex-direction:column;overflow:hidden}
.dialog-header{display:flex;justify-content:space-between;align-items:center;
    padding:14px 18px;border-bottom:1px solid rgba(0,102,255,0.15);
    font-size:14px;font-weight:600;color:#0066ff}
.close-btn{border:none;background:transparent;font-size:16px;cursor:pointer;color:#94a3b8}
.search-bar{display:flex;gap:8px;padding:10px 16px;border-bottom:1px solid #eee}
.search-bar input{flex:1;padding:7px 12px;border:1px solid rgba(0,102,255,.25);border-radius:8px}
.tree-wrap{flex:1;overflow:auto;padding:8px}
.tree-loading{padding:30px;text-align:center;color:#94a3b8}
.import-tree{border:1px solid rgba(0,102,255,0.18);border-radius:12px;background:#fff;
    max-height:100%;overflow-y:auto;font-family:'JetBrains Mono',monospace;font-size:13px}
.import-tree-row{display:flex;align-items:center;gap:6px;padding:4px 8px;border-bottom:1px solid #f1f5f9}
.import-tree-row:last-child { border-bottom:none; }
.import-tree-row:hover { background:rgba(0,102,255,0.05); }
.tree-toggle{width:14px;text-align:center;cursor:pointer;color:#94a3b8;font-size:10px;flex-shrink:0}
.tree-icon{font-size:14px;flex-shrink:0}
.tree-name{flex:1;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:#1e293b}
input[type="checkbox"]{width:14px;height:14px;accent-color:#0066ff;cursor:pointer;flex-shrink:0}
.hint-text{padding:8px 16px;color:#475569;font-size:12.5px;background:#f8fafc}
.dialog-footer{display:flex;gap:10px;padding:12px 18px;border-top:1px solid #eee;justify-content:flex-end}
    `
};
