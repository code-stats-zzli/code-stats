/**
 * 统一确认对话框（Promise 化）
 * 替代 window.confirm / window.alert / window.prompt
 *
 * 用法：
 *   if (!await ConfirmDialog.confirm({ title: '确定删除？', type: 'warning' })) return;
 *   const text = await ConfirmDialog.prompt({ title: '请输入名称', defaultValue: 'foo' });
 *   await ConfirmDialog.alert({ title: '操作完成' });
 */

let _styleInjected = false;
function ensureStyle() {
    if (_styleInjected) return;
    _styleInjected = true;
    const style = document.createElement('style');
    style.id = '__face_confirm_style__';
    style.textContent = `
        .face-cd-mask {
            position: fixed; inset: 0;
            background: rgba(0, 0, 0, 0.45);
            backdrop-filter: blur(4px);
            z-index: 100005;
            display: flex; align-items: center; justify-content: center;
            animation: face-cd-fade 0.15s ease;
        }
        @keyframes face-cd-fade { from { opacity: 0 } to { opacity: 1 } }
        .face-cd-box {
            background: #fff;
            border-radius: 16px;
            box-shadow: 0 20px 60px rgba(0, 0, 0, 0.25);
            width: 400px;
            max-width: 92vw;
            overflow: hidden;
            animation: face-cd-pop 0.18s ease;
        }
        @keyframes face-cd-pop {
            from { transform: scale(0.95) translateY(-10px); opacity: 0 }
            to { transform: scale(1) translateY(0); opacity: 1 }
        }
        .face-cd-head {
            padding: 18px 22px 10px;
            display: flex; gap: 10px; align-items: flex-start;
        }
        .face-cd-icon {
            font-size: 22px; flex-shrink: 0; margin-top: 1px;
        }
        .face-cd-title {
            font-size: 15px; font-weight: 600; color: #1e293b; line-height: 1.5;
            flex: 1; word-break: break-word;
        }
        .face-cd-body {
            padding: 0 22px 14px 54px;
            font-size: 13px; color: #64748b; line-height: 1.6;
            max-height: 300px; overflow-y: auto;
            word-break: break-word;
        }
        .face-cd-input {
            width: 100%;
            padding: 8px 12px;
            border: 1px solid rgba(0, 102, 255, 0.3);
            border-radius: 8px;
            font-size: 13px;
            font-family: inherit;
            outline: none;
            box-sizing: border-box;
            transition: 0.15s;
        }
        .face-cd-input:focus {
            border-color: #0066ff;
            box-shadow: 0 0 0 3px rgba(0, 102, 255, 0.12);
        }
        .face-cd-foot {
            padding: 12px 22px 18px;
            display: flex; justify-content: flex-end; gap: 10px;
        }
        .face-cd-btn {
            padding: 7px 20px;
            border-radius: 20px;
            font-size: 13px;
            font-weight: 500;
            cursor: pointer;
            font-family: inherit;
            transition: 0.15s;
            border: 1px solid transparent;
        }
        .face-cd-btn-cancel {
            background: #f1f5f9;
            color: #475569;
            border-color: #e2e8f0;
        }
        .face-cd-btn-cancel:hover {
            background: #e2e8f0;
        }
        .face-cd-btn-ok {
            background: #0066ff;
            color: #fff;
            border-color: #0066ff;
        }
        .face-cd-btn-ok:hover {
            background: #0050cc;
        }
        .face-cd-btn-danger {
            background: #ef4444;
            color: #fff;
            border-color: #ef4444;
        }
        .face-cd-btn-danger:hover {
            background: #dc2626;
        }
    `;
    document.head.appendChild(style);
}

const ICONS = {
    info: 'ℹ️',
    warning: '⚠️',
    danger: '❌',
    success: '✅',
    question: '❓'
};

function open(options) {
    ensureStyle();
    const {
        type = 'question',
        title = '提示',
        content = '',
        confirmText = '确定',
        cancelText = '取消',
        showCancel = true,
        showInput = false,
        defaultValue = '',
        danger = false
    } = options || {};

    return new Promise((resolve) => {
        const mask = document.createElement('div');
        mask.className = 'face-cd-mask';
        const box = document.createElement('div');
        box.className = 'face-cd-box';

        box.innerHTML = `
            <div class="face-cd-head">
                <div class="face-cd-icon">${ICONS[type] || ICONS.question}</div>
                <div class="face-cd-title"></div>
            </div>
            ${content ? '<div class="face-cd-body"></div>' : ''}
            ${showInput ? '<div class="face-cd-body"><input type="text" class="face-cd-input" /></div>' : ''}
            <div class="face-cd-foot">
                ${showCancel ? `<button class="face-cd-btn face-cd-btn-cancel" data-action="cancel"></button>` : ''}
                <button class="face-cd-btn ${danger ? 'face-cd-btn-danger' : 'face-cd-btn-ok'}" data-action="ok"></button>
            </div>
        `;

        box.querySelector('.face-cd-title').textContent = title;
        if (content) box.querySelector('.face-cd-body').textContent = content;
        const input = box.querySelector('.face-cd-input');
        if (input) input.value = defaultValue;
        const cancelBtn = box.querySelector('[data-action="cancel"]');
        if (cancelBtn) cancelBtn.textContent = cancelText;
        box.querySelector('[data-action="ok"]').textContent = confirmText;

        mask.appendChild(box);
        document.body.appendChild(mask);

        const finish = (value) => {
            if (mask.parentNode) mask.parentNode.removeChild(mask);
            document.removeEventListener('keydown', onKey);
            resolve(value);
        };
        const ok = () => finish(showInput ? (input ? input.value : '') : true);
        const cancel = () => finish(showInput ? null : false);

        box.querySelector('[data-action="ok"]').addEventListener('click', ok);
        if (cancelBtn) cancelBtn.addEventListener('click', cancel);

        mask.addEventListener('click', (e) => {
            if (e.target === mask) cancel();
        });

        const onKey = (e) => {
            if (e.key === 'Escape') cancel();
            else if (e.key === 'Enter' && !showInput) ok();
        };
        document.addEventListener('keydown', onKey);

        if (input) {
            setTimeout(() => { input.focus(); input.select(); }, 50);
        }
    });
}

export const ConfirmDialog = {
    open,
    confirm(options) {
        return open(Object.assign({ showCancel: true, type: 'question' }, options || {}));
    },
    alert(options) {
        return open(Object.assign({
            showCancel: false,
            type: 'info',
            confirmText: '我知道了'
        }, typeof options === 'string' ? { title: options } : options));
    },
    prompt(options) {
        return open(Object.assign({
            showInput: true,
            showCancel: true,
            type: 'question',
            confirmText: '确定'
        }, options || {}));
    },
    danger(options) {
        return open(Object.assign({
            showCancel: true,
            type: 'danger',
            danger: true,
            confirmText: '删除'
        }, options || {}));
    }
};

export default ConfirmDialog;