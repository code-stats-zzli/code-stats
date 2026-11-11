/**
 * 3D 场景：iframe
 */
import { PageHeader } from './_PageHeader.js';

export const Three = {
    components: { PageHeader },
    template: `
        <div class="cs-page">
            <page-header title="🌐 3D 依赖图" sub="调用链拓扑 / 实时监控 / 堆内存"></page-header>
            <div class="cs-page-body" style="margin:0">
                <iframe src="../three/scene/3d-scene.html" class="3d-iframe" title="3D 场景"></iframe>
            </div>
        </div>`,
    style: `.3d-iframe{width:100%;height:100%;border:none;border-radius:16px;background:transparent}`
};