const callbacks = [];
let pending = false;
function flush() {
    pending = false;
    const copies = callbacks.slice(0);
    callbacks.length = 0;
    copies.forEach(cb => { try { cb(); } catch (e) { console.error(e); } });
}
export function nextTick(cb, ctx) {
    let _resolve;
    callbacks.push(() => { if (cb) cb.call(ctx); else if (_resolve) _resolve(ctx); });
    if (!pending) { pending = true; Promise.resolve().then(flush); }
    if (!cb) return new Promise(r => { _resolve = r; });
}
const queue = [];
const queued = new Set();
let flushing = false, waiting = false;
export function queueWatcher(w) {
    if (queued.has(w.id)) return;
    queued.add(w.id);
    if (!flushing) queue.push(w);
    else { let i = queue.length - 1; while (i > 0 && queue[i].id > w.id) i--; queue.splice(i + 1, 0, w); }
    if (!waiting) { waiting = true; nextTick(flushQueue); }
}
function flushQueue() {
    flushing = true;
    queue.sort((a, b) => a.id - b.id);
    for (let i = 0; i < queue.length; i++) {
        const w = queue[i]; queued.delete(w.id);
        try { w.run(); } catch (e) { console.error(e); }
    }
    queue.length = 0; flushing = false; waiting = false;
}