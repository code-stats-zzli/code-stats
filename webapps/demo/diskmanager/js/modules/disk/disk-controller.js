/* 磁盘控制器：左侧磁盘卡片渲染与选中 */
(function (global) {
    'use strict';
    var DM = global.DM, U = DM.util;

    function renderCards(host, disks, selected, onClick) {
        if (!host) return;
        if (!disks || !disks.length) {
            host.innerHTML = '<div class="dm-side-foot">未检测到磁盘</div>';
            return;
        }
        host.innerHTML = '';
        disks.forEach(function (d) {
            var card = document.createElement('div');
            card.className = 'dm-disk-card' + (selected === d.rootType ? ' active' : '');
            var usage = Number(d.usagePercent) || 0;
            var cls = usage >= 90 ? 'danger' : (usage >= 75 ? 'warn' : '');
            card.innerHTML =
                '<div class="dm-disk-head">' +
                    '<span class="dm-disk-name">' + U.esc(d.name) + '</span>' +
                    '<span class="dm-disk-type">' + U.esc(d.type) + '</span>' +
                '</div>' +
                '<div class="dm-disk-bar"><div class="dm-disk-bar-inner ' + cls + '" style="width:' + usage + '%"></div></div>' +
                '<div class="dm-disk-meta">' +
                    '<span>已用 ' + U.size(d.usedSpace) + ' / ' + U.size(d.totalSpace) + '</span>' +
                    '<span>' + usage + '%</span>' +
                '</div>';
            card.addEventListener('click', function () { onClick(d); });
            host.appendChild(card);
        });
    }

    function bindSearchCards(disks) {
        var selected = DM.store.get('selectedDisk');
        renderCards(U.$('dmDiskList'), disks, selected, function (d) {
            DM.store.set('selectedDisk', d.rootType);
            bindSearchCards(disks);
            U.toast('已选磁盘 ' + d.name + '，点检索按钮查找文件');
        });
    }

    function bindScanCards(disks) {
        var selected = DM.store.get('scanDisk') || DM.store.get('selectedDisk');
        renderCards(U.$('dmScanDiskList'), disks, selected, function (d) {
            DM.store.set('scanDisk', d.rootType);
            bindScanCards(disks);
        });
    }

    DM.controllers.disk = {
        init: function () {
            U.$('dmRefreshDisks').addEventListener('click', this.load.bind(this));
            this.load();
        },

        load: function () {
            DM.services.disk.volumes().then(function (resp) {
                if (!resp || !resp.success) { U.toast('磁盘列表加载失败'); return; }
                var disks = resp.volumes || [];
                DM.store.set('disks', disks);
                U.$('dmDiskCount').textContent = '(' + disks.length + ')';
                if (!DM.store.get('selectedDisk') && disks.length) {
                    DM.store.set('selectedDisk', disks[0].rootType);
                }
                bindSearchCards(disks);
                bindScanCards(disks);
                DM.bus.emit(DM.Events.DISKS_LOADED, disks);
            }).catch(function (e) {
                U.toast('磁盘列表异常: ' + e.message);
            });
        }
    };
})(window);
