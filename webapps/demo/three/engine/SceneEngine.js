import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { CSS2DRenderer } from 'three/addons/renderers/CSS2DRenderer.js';
import { ResourceManager } from './ResourceManager.js';
import { ObjectFactory } from './ObjectFactory.js';
import { InteractionManager } from './InteractionManager.js';
import { AnimationManager } from './AnimationManager.js';
import { applyLayout } from './Layouts.js';

/**
 * 统一渲染引擎。
 *
 * 所有 3D 场景（真实依赖图 / 建模场景 / 数据可视化）都使用同一份配置驱动：
 * scene / camera / render / helpers / lights / objects / edges / interactions / animations。
 * 运行时支持动态增删对象、更新属性、替换边集合，以及拖拽交互。
 */
export class SceneEngine {
    constructor(container, options = {}) {
        this.container = typeof container === 'string'
            ? document.querySelector(container)
            : container;
        this.options = options;
        this.config = null;
        this.scene = null;
        this.camera = null;
        this.renderer = null;
        this.labelRenderer = null;
        this.controls = null;
        this.objectMap = new Map();
        this.resourceManager = new ResourceManager();
        this.objectFactory = null;
        this.interactionManager = null;
        this.animationManager = new AnimationManager();
        this.clock = new THREE.Clock();
        this.edgeGroup = null;
        this.edges = [];
        this.helperObjects = [];
        this.lightObjects = [];
        this.fps = 0;
        this._frames = 0;
        this._fpsTime = 0;
        this._lastRender = 0;
        this._raf = null;
        this._resizeObserver = null;
        this._onWindowResize = () => this.resize();
    }

    async load(configOrUrl) {
        this.config = typeof configOrUrl === 'string'
            ? await fetch(configOrUrl).then(r => {
                if (!r.ok) throw new Error('场景配置加载失败: HTTP ' + r.status);
                return r.json();
            })
            : configOrUrl;
        await this._build();
        return this;
    }

    async _build() {
        const cfg = this.config || {};
        const W = Math.max(1, this.container.clientWidth);
        const H = Math.max(1, this.container.clientHeight);

        this.scene = new THREE.Scene();
        this.scene.background = new THREE.Color(cfg.scene?.background || '#0a0f1a');
        if (cfg.scene?.fog && cfg.scene.fog.enabled !== false) {
            const f = cfg.scene.fog;
            this.scene.fog = new THREE.Fog(f.color || '#0a0f1a', f.near ?? 20, f.far ?? 60);
        }

        this.camera = this._buildCamera(cfg.camera, W, H);

        this.renderer = new THREE.WebGLRenderer({ antialias: cfg.render?.antialias !== false, alpha: false });
        this.renderer.setSize(W, H);
        this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, cfg.render?.pixelRatioCap || 2));
        this.renderer.shadowMap.enabled = !!cfg.render?.shadow;
        this.renderer.domElement.className = 'scene-canvas';
        this.container.appendChild(this.renderer.domElement);

        this.labelRenderer = new CSS2DRenderer();
        this.labelRenderer.setSize(W, H);
        this.labelRenderer.domElement.className = 'scene-label-layer';
        this.labelRenderer.domElement.style.position = 'absolute';
        this.labelRenderer.domElement.style.top = '0';
        this.labelRenderer.domElement.style.left = '0';
        this.labelRenderer.domElement.style.pointerEvents = 'none';
        this.container.appendChild(this.labelRenderer.domElement);

        if (cfg.camera?.controls !== false) {
            this.controls = new OrbitControls(this.camera, this.renderer.domElement);
            const c = cfg.camera.controls || {};
            this.controls.enableDamping = true;
            this.controls.dampingFactor = c.damping ?? 0.08;
            this.controls.autoRotate = !!c.autoRotate;
            this.controls.autoRotateSpeed = c.autoRotateSpeed ?? 1.5;
            this.controls.screenSpacePanning = false;
            this.controls.target.set(...(cfg.camera.lookAt || [0, 0, 0]));
            this.controls.update();
        }

        this.lightObjects = [];
        (cfg.lights || []).forEach(l => {
            const light = this._buildLight(l);
            if (light) { this.scene.add(light); this.lightObjects.push(light); }
        });

        this.helperObjects = [];
        const gridCfg = cfg.helpers?.grid;
        if (gridCfg && gridCfg.enabled !== false) {
            const grid = new THREE.GridHelper(
                gridCfg.size || 20, gridCfg.divisions || 20,
                gridCfg.color || 0x8faac4, gridCfg.color2 || 0xb9cee0
            );
            grid.position.y = gridCfg.y ?? -2.5;
            this.scene.add(grid);
            this.helperObjects.push(grid);
        }
        const axesCfg = cfg.helpers?.axes;
        if (axesCfg && axesCfg.enabled !== false) {
            const axes = new THREE.AxesHelper(axesCfg.size || 5);
            this.scene.add(axes);
            this.helperObjects.push(axes);
        }

        this.objectFactory = new ObjectFactory(this.scene, this.resourceManager);
        await this.resourceManager.preload(cfg.resources || {});
        this.objectMap = new Map();
        const built = [];
        for (const objCfg of (cfg.objects || [])) {
            const obj = await this.objectFactory.create(objCfg);
            if (!obj) continue;
            this.scene.add(obj);
            this.objectMap.set(objCfg.id, obj);
            built.push(objCfg);
        }
        if (cfg.layout) applyLayout(cfg.layout, built, this.objectMap);

        this.setEdges(cfg.edges || [], cfg.edgeStyle);

        if (cfg.interactions) {
            this.interactionManager = new InteractionManager(
                this.container, this.camera, this.renderer.domElement, this.objectMap
            );
            this.interactionManager.bind(cfg.interactions);
        }
        this.animationManager.register(cfg.animations || [], this.objectMap);

        if (typeof ResizeObserver !== 'undefined') {
            this._resizeObserver = new ResizeObserver(() => this.resize());
            this._resizeObserver.observe(this.container);
        } else {
            window.addEventListener('resize', this._onWindowResize);
        }
        this._animate();
        return this;
    }

    _buildCamera(cfg, W, H) {
        cfg = cfg || {};
        const aspect = W / H;
        let cam;
        if (cfg.type === 'orthographic') {
            const s = cfg.frustumSize || 20;
            cam = new THREE.OrthographicCamera(
                -s * aspect / 2, s * aspect / 2, s / 2, -s / 2, cfg.near || 0.1, cfg.far || 1000
            );
        } else {
            cam = new THREE.PerspectiveCamera(cfg.fov || 45, aspect, cfg.near || 0.1, cfg.far || 1000);
        }
        cam.position.set(...(cfg.position || [15, 10, 20]));
        cam.lookAt(...(cfg.lookAt || [0, 0, 0]));
        return cam;
    }

    _buildLight(cfg) {
        const color = cfg.color || '#ffffff';
        const intensity = cfg.intensity !== undefined ? cfg.intensity : 1;
        switch (cfg.type) {
            case 'ambient': return new THREE.AmbientLight(color, intensity);
            case 'directional': {
                const l = new THREE.DirectionalLight(color, intensity);
                l.position.set(...(cfg.position || [5, 10, 7]));
                l.castShadow = !!cfg.castShadow;
                return l;
            }
            case 'point': {
                const l = new THREE.PointLight(color, intensity, cfg.distance || 0);
                l.position.set(...(cfg.position || [0, 5, 0]));
                return l;
            }
            case 'spot': {
                const l = new THREE.SpotLight(color, intensity);
                l.position.set(...(cfg.position || [0, 10, 0]));
                return l;
            }
            case 'hemisphere':
                return new THREE.HemisphereLight(cfg.sky || '#ffffff', cfg.ground || '#000000', intensity);
            default: return null;
        }
    }

    // ==================== 动态对象操作 ====================

    async addObject(cfg) {
        const obj = await this.objectFactory.create(cfg);
        if (!obj) return null;
        this.scene.add(obj);
        this.objectMap.set(cfg.id, obj);
        if (this.interactionManager) this.interactionManager.refreshTargets();
        return obj;
    }

    removeObject(id) {
        const obj = this.objectMap.get(id);
        if (!obj) return false;
        this.scene.remove(obj);
        this.objectMap.delete(id);
        this._disposeTree(obj);
        if (this.interactionManager) this.interactionManager.refreshTargets();
        return true;
    }

    updateObject(id, patch = {}) {
        const obj = this.objectMap.get(id);
        if (!obj) return false;
        if (patch.position) obj.position.set(...patch.position);
        if (patch.rotation !== undefined) {
            if (Array.isArray(patch.rotation)) obj.rotation.set(...patch.rotation);
            else if (patch.rotation.y !== undefined) obj.rotation.y = patch.rotation.y;
        }
        if (patch.scale !== undefined) {
            if (Array.isArray(patch.scale)) obj.scale.set(...patch.scale);
            else obj.scale.setScalar(patch.scale);
        }
        if (patch.visible !== undefined) obj.visible = patch.visible;
        const data = patch.data;
        if (data) obj.userData.data = { ...(obj.userData.data || {}), ...data };
        obj.traverse(o => {
            if (!o.isMesh || !o.material) return;
            const m = o.material;
            if (patch.color && m.color) m.color.set(patch.color);
            if (patch.emissive && m.emissive) m.emissive.set(patch.emissive);
            if (patch.opacity !== undefined) { m.opacity = patch.opacity; m.transparent = patch.opacity < 1; }
            if (patch.wireframe !== undefined && m.wireframe !== undefined) m.wireframe = !!patch.wireframe;
        });
        const label = obj.getObjectByName('__label__');
        if (label && label.element && patch.labelText !== undefined) {
            label.element.textContent = patch.labelText;
            obj.userData.labelTemplate = patch.labelText;
        }
        return true;
    }

    _disposeTree(root) {
        root.traverse(o => {
            if (o.geometry) o.geometry.dispose();
            if (o.material) {
                const mats = Array.isArray(o.material) ? o.material : [o.material];
                mats.forEach(m => m.dispose());
            }
            if (o.isCSS2DObject && o.element && o.element.parentNode) {
                o.element.parentNode.removeChild(o.element);
            }
        });
    }

    // ==================== 边 / 关系线 ====================

    setEdges(edges = [], style = {}) {
        if (this.edgeGroup) {
            this.scene.remove(this.edgeGroup);
            this.edgeGroup.geometry.dispose();
            this.edgeGroup.material.dispose();
            this.edgeGroup = null;
        }
        this.edges = edges || [];
        if (!this.edges.length) return;
        const geometry = new THREE.BufferGeometry();
        geometry.setAttribute('position', new THREE.BufferAttribute(new Float32Array(this.edges.length * 6), 3));
        const material = new THREE.LineBasicMaterial({
            color: style.color || '#6d6d6d',
            transparent: true,
            opacity: style.opacity ?? 0.45
        });
        this.edgeGroup = new THREE.LineSegments(geometry, material);
        this.edgeGroup.frustumCulled = false;
        this.scene.add(this.edgeGroup);
        this._syncEdges();
    }

    _syncEdges() {
        if (!this.edgeGroup) return;
        const attr = this.edgeGroup.geometry.getAttribute('position');
        const arr = attr.array;
        for (let i = 0; i < this.edges.length; i++) {
            const e = this.edges[i];
            const a = this.objectMap.get(e.source);
            const b = this.objectMap.get(e.target);
            const o = i * 6;
            if (a) { arr[o] = a.position.x; arr[o + 1] = a.position.y; arr[o + 2] = a.position.z; }
            if (b) { arr[o + 3] = b.position.x; arr[o + 4] = b.position.y; arr[o + 5] = b.position.z; }
        }
        attr.needsUpdate = true;
    }

    // ==================== 相机 / 交互 ====================

    resetCamera() {
        const c = this.config?.camera || {};
        this.camera.position.set(...(c.position || [15, 10, 20]));
        if (this.controls) {
            this.controls.target.set(...(c.lookAt || [0, 0, 0]));
            this.controls.update();
        } else {
            this.camera.lookAt(...(c.lookAt || [0, 0, 0]));
        }
    }

    focus(id, distance = 8) {
        const obj = this.objectMap.get(id);
        if (!obj || !this.controls) return;
        const target = obj.position.clone();
        const dir = this.camera.position.clone().sub(this.controls.target).normalize();
        this.controls.target.copy(target);
        this.camera.position.copy(target.clone().add(dir.multiplyScalar(distance)));
        this.controls.update();
    }

    enableDrag(onMove) {
        if (!this.interactionManager) return false;
        this.interactionManager.enableDrag(this.controls, onMove);
        return true;
    }

    // ==================== 渲染循环 ====================

    _animate() {
        this._raf = requestAnimationFrame(() => this._animate());
        const delta = this.clock.getDelta();
        const now = performance.now();
        this._frames++;
        if (now - this._fpsTime >= 1000) {
            this.fps = Math.round(this._frames * 1000 / (now - this._fpsTime));
            this._frames = 0;
            this._fpsTime = now;
        }
        if (this.controls) this.controls.update();
        this.animationManager.update(delta);
        this._syncEdges();
        const minGap = 1000 / (this.config?.render?.fpsCap || 60);
        if (now - this._lastRender < minGap) return;
        this._lastRender = now;
        this.renderer.render(this.scene, this.camera);
        this.labelRenderer.render(this.scene, this.camera);
    }

    resize() {
        if (!this.renderer || !this.container) return;
        const W = Math.max(1, this.container.clientWidth);
        const H = Math.max(1, this.container.clientHeight);
        if (this.camera.isPerspectiveCamera) {
            this.camera.aspect = W / H;
        } else {
            const s = this.config?.camera?.frustumSize || 20;
            const aspect = W / H;
            this.camera.left = -s * aspect / 2;
            this.camera.right = s * aspect / 2;
            this.camera.top = s / 2;
            this.camera.bottom = -s / 2;
        }
        this.camera.updateProjectionMatrix();
        this.renderer.setSize(W, H);
        this.labelRenderer.setSize(W, H);
    }

    updateData(dataMap) {
        for (const [id, data] of Object.entries(dataMap || {})) {
            const obj = this.objectMap.get(id);
            if (!obj) continue;
            obj.userData.data = { ...(obj.userData.data || {}), ...data };
            if (data.position) obj.position.set(...data.position);
            const labelObj = obj.getObjectByName('__label__');
            if (labelObj && labelObj.element) {
                const text = obj.userData.labelTemplate || '';
                labelObj.element.textContent = this._interpolate(text, obj.userData.data);
            }
        }
    }

    _interpolate(tpl, data) {
        return String(tpl).replace(/\{(\w+)\}/g, (_, k) => data?.[k] ?? '');
    }

    destroy() {
        if (this._raf) cancelAnimationFrame(this._raf);
        if (this._resizeObserver) this._resizeObserver.disconnect();
        else window.removeEventListener('resize', this._onWindowResize);
        this.animationManager.clear();
        this.resourceManager.dispose();
        if (this.interactionManager) this.interactionManager.destroy();
        if (this.edgeGroup) {
            this.scene.remove(this.edgeGroup);
            this.edgeGroup.geometry.dispose();
            this.edgeGroup.material.dispose();
        }
        if (this.renderer) {
            this.renderer.dispose();
            if (this.renderer.domElement.parentNode === this.container) {
                this.container.removeChild(this.renderer.domElement);
            }
        }
        if (this.labelRenderer && this.labelRenderer.domElement.parentNode === this.container) {
            this.container.removeChild(this.labelRenderer.domElement);
        }
        this.container.querySelectorAll('.scene-hint').forEach(el => el.remove());
    }
}
