import * as THREE from 'three';

/** 统一交互管理：悬停高亮、选中事件、画布拖拽移动、详情面板。 */
export class InteractionManager {
    constructor(container, camera, domElement, objectMap) {
        this.container = container;
        this.camera = camera;
        this.domElement = domElement;
        this.objectMap = objectMap;
        this.raycaster = new THREE.Raycaster();
        this.mouse = new THREE.Vector2();
        this.plane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0);
        this.hovered = null;
        this.selected = null;
        this.dragging = null;
        this.controls = null;
        this.onMove = null;
        this.handlers = {};
        this._targets = [];
        this._onMouseMove = this._onMouseMove.bind(this);
        this._onClick = this._onClick.bind(this);
        this._onPointerDown = this._onPointerDown.bind(this);
        this._onPointerUp = this._onPointerUp.bind(this);
    }

    bind(interactions) {
        this.handlers = interactions || {};
        this.domElement.addEventListener('mousemove', this._onMouseMove);
        this.domElement.addEventListener('click', this._onClick);
    }

    enableDrag(controls, onMove) {
        this.controls = controls;
        this.onMove = onMove;
        this.domElement.addEventListener('pointerdown', this._onPointerDown);
        window.addEventListener('pointerup', this._onPointerUp);
    }

    refreshTargets() {
        const targets = [];
        this.objectMap.forEach(obj => {
            obj.traverse(o => { if (o.isMesh) targets.push(o); });
        });
        this._targets = targets;
    }

    _onMouseMove(e) {
        if (this.dragging) {
            const point = this._planePoint(e);
            if (point) {
                this.dragging.position.x = point.x;
                this.dragging.position.z = point.z;
                if (this.onMove) {
                    this.onMove(this.dragging.userData.id, {
                        position: [point.x, this.dragging.position.y, point.z]
                    });
                }
            }
            return;
        }
        if (!this.handlers.hover) return;
        const hit = this.pick(e.clientX, e.clientY);
        if (hit !== this.hovered) {
            if (this.hovered) this._setEmissive(this.hovered, null);
            this.hovered = hit;
            if (hit) this._setEmissive(hit, this.handlers.hover.color || '#ff6b6b');
            this._updateCursor(!!hit);
        }
    }

    _onClick(e) {
        if (this.dragging) return;
        const hit = this.pick(e.clientX, e.clientY);
        this.selected = hit;
        window.dispatchEvent(new CustomEvent('scene:select', {
            detail: hit ? { id: hit.userData.id, data: hit.userData.data || {}, object: hit } : null
        }));
        if (!hit || !this.handlers.click) return;
        const cfg = this.handlers.click;
        if (cfg.type === 'panel') {
            const data = hit.userData.data || {};
            const content = String(cfg.content || '').replace(/\{(\w+)\}/g, (_, k) => data[k] ?? '');
            this._showPanel(cfg.title || hit.userData.id, content);
        } else if (cfg.type === 'emit') {
            window.dispatchEvent(new CustomEvent(cfg.event, { detail: hit.userData }));
        }
    }

    _onPointerDown(e) {
        if (e.button !== 0) return;
        const hit = this.pick(e.clientX, e.clientY);
        if (!hit || !hit.userData.id) return;
        this.dragging = hit;
        if (this.controls) this.controls.enabled = false;
        this.domElement.style.cursor = 'grabbing';
        e.preventDefault();
    }

    _onPointerUp() {
        if (!this.dragging) return;
        const moved = { id: this.dragging.userData.id, object: this.dragging };
        this.dragging = null;
        if (this.controls) this.controls.enabled = true;
        this.domElement.style.cursor = '';
        window.dispatchEvent(new CustomEvent('scene:dragend', { detail: moved }));
    }

    pick(clientX, clientY) {
        const rect = this.domElement.getBoundingClientRect();
        this.mouse.x = ((clientX - rect.left) / rect.width) * 2 - 1;
        this.mouse.y = -((clientY - rect.top) / rect.height) * 2 + 1;
        this.raycaster.setFromCamera(this.mouse, this.camera);
        if (!this._targets.length) this.refreshTargets();
        const intersects = this.raycaster.intersectObjects(this._targets, false);
        if (!intersects.length) return null;
        let node = intersects[0].object;
        while (node.parent && !node.userData.id) node = node.parent;
        return node.userData.id ? node : null;
    }

    _planePoint(e) {
        const rect = this.domElement.getBoundingClientRect();
        this.mouse.x = ((e.clientX - rect.left) / rect.width) * 2 - 1;
        this.mouse.y = -((e.clientY - rect.top) / rect.height) * 2 + 1;
        this.raycaster.setFromCamera(this.mouse, this.camera);
        const point = new THREE.Vector3();
        return this.raycaster.ray.intersectPlane(this.plane, point) ? point : null;
    }

    _setEmissive(obj, color) {
        obj.traverse(o => {
            if (!o.isMesh || !o.material) return;
            if (!o.material.__originalEmissive) {
                o.material.__originalEmissive = o.material.emissive ? o.material.emissive.getHex() : 0x000000;
            }
            if (color && o.material.emissive) o.material.emissive = new THREE.Color(color);
            else if (o.material.emissive) o.material.emissive.setHex(o.material.__originalEmissive);
        });
    }

    _updateCursor(isHover) {
        if (!this.dragging) this.domElement.style.cursor = isHover ? 'pointer' : '';
    }

    _showPanel(title, content) {
        let panel = document.getElementById('__scene_panel__');
        if (!panel) {
            panel = document.createElement('div');
            panel.id = '__scene_panel__';
            panel.style.cssText = `
                position: absolute; right: 20px; top: 20px; min-width: 240px; max-width: 340px;
                background: rgba(28, 28, 28, .94); backdrop-filter: blur(12px);
                border: 1px solid rgba(109, 109, 109, .5); border-radius: 14px; padding: 14px 16px;
                color: #ececec; font-size: 13px; z-index: 60;
                box-shadow: 0 12px 32px rgba(0,0,0,.45);
            `;
            this.container.appendChild(panel);
        }
        panel.innerHTML = `
            <div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px;">
                <strong style="color:#7f7f7f;">${title}</strong>
                <span style="cursor:pointer;color:#838383;" onclick="this.closest('#__scene_panel__').remove()">✖</span>
            </div><div>${content}</div>`;
    }

    destroy() {
        this.domElement.removeEventListener('mousemove', this._onMouseMove);
        this.domElement.removeEventListener('click', this._onClick);
        this.domElement.removeEventListener('pointerdown', this._onPointerDown);
        window.removeEventListener('pointerup', this._onPointerUp);
        const panel = document.getElementById('__scene_panel__');
        if (panel && panel.parentNode) panel.parentNode.removeChild(panel);
    }
}
