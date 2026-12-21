/* MUCP 目标范围解析：IP/CIDR/IP 区间 + 端口区间/逗号分段，前后端共用同一套输入约定。
 * 输入示例：
 *   hosts: 127.0.0.1, 192.168.1.10-192.168.1.20, 10.0.0.0/24
 *   ports: 22,80,443, 8000-8100, 1-60000
 * 上限：单次 256 个主机 / 65535 个端口（单主机全端口）/ 65535 个任务。 */
(function () {
    'use strict';

    var MAX_HOSTS = 256;
    var MAX_PORTS = 65535;
    var MAX_TASKS = 65535;

    function split(raw) {
        return String(raw == null ? '' : raw).split(/[\s,，;；]+/).filter(function (v) { return !!v; });
    }

    function ipToLong(ip) {
        var p = String(ip || '').trim().split('.');
        if (p.length !== 4) throw new Error('IPv4 格式错误：' + ip);
        var v = 0;
        for (var i = 0; i < 4; i++) {
            if (!/^\d+$/.test(p[i]) || Number(p[i]) < 0 || Number(p[i]) > 255) {
                throw new Error('IPv4 段超出 0-255：' + ip);
            }
            v = (v * 256) + Number(p[i]);
        }
        return v >>> 0;
    }

    function longToIp(v) {
        return ((v >>> 24) & 255) + '.' + ((v >>> 16) & 255) + '.' + ((v >>> 8) & 255) + '.' + (v & 255);
    }

    function expandCidr(cidr) {
        var parts = String(cidr || '').split('/');
        if (parts.length !== 2 || !parts[0].trim()) throw new Error('CIDR 格式错误，应为 192.168.1.0/24');
        var text = parts[1].trim();
        var prefix = Number(text);
        if (!/^\d+$/.test(text) || prefix < 0 || prefix > 32) throw new Error('CIDR 前缀必须在 0-32');
        var ip = ipToLong(parts[0]);
        var mask = prefix === 0 ? 0 : ((0xFFFFFFFF << (32 - prefix)) >>> 0);
        var network = (ip & mask) >>> 0;
        var broadcast = (network | (~mask >>> 0)) >>> 0;
        var first = prefix >= 31 ? network : ((network + 1) >>> 0);
        var last = prefix >= 31 ? broadcast : ((broadcast - 1) >>> 0);
        var out = [];
        for (var i = first; i <= last; i++) out.push(longToIp(i));
        return out;
    }

    function normalizeHost(raw) {
        var v = String(raw || '').trim()
            .replace(/^https?:\/\//i, '').replace(/^tcp:\/\//i, '')
            .replace(/\/.*$/, '');
        if (v.indexOf('[') === 0) {
            var end = v.indexOf(']');
            return end > 0 ? v.substring(1, end) : v;
        }
        var idx = v.lastIndexOf(':');
        if (idx > 0 && /^\d+$/.test(v.substring(idx + 1))) v = v.substring(0, idx);
        return v;
    }

    function hosts(raw) {
        var result = [];
        split(raw).forEach(function (token) {
            var value = token.trim();
            if (value.indexOf('/') > 0) {
                expandCidr(value).forEach(function (ip) { if (result.indexOf(ip) < 0) result.push(ip); });
                return;
            }
            var dash = value.indexOf('-');
            if (dash > 0 && /^\d+\.\d+\.\d+\.\d+$/.test(value.substring(0, dash).trim()) &&
                /^\d+\.\d+\.\d+\.\d+$/.test(value.substring(dash + 1).trim())) {
                var s = ipToLong(value.substring(0, dash).trim());
                var e = ipToLong(value.substring(dash + 1).trim());
                if (e < s) throw new Error('结束 IP 不能小于起始 IP：' + value);
                for (var i = s; i <= e; i++) {
                    var ip = longToIp(i);
                    if (result.indexOf(ip) < 0) result.push(ip);
                }
                return;
            }
            var host = normalizeHost(value);
            if (!host) throw new Error('目标不能为空');
            if (result.indexOf(host) < 0) result.push(host);
        });
        if (!result.length) throw new Error('请填写探测目标');
        if (result.length > MAX_HOSTS) throw new Error('主机数 ' + result.length + ' 超过单次上限 ' + MAX_HOSTS);
        return result;
    }

    function ports(raw) {
        var result = [];
        split(raw).forEach(function (token) {
            var value = token.trim().toLowerCase();
            if (value === '*' || value === 'all' || value === 'full') value = '1-65535';
            var parts = value.split('-');
            if (parts.length === 2) {
                var a = parseInt(parts[0].trim(), 10);
                var b = parseInt(parts[1].trim(), 10);
                if (!/^\d+$/.test(parts[0].trim()) || !/^\d+$/.test(parts[1].trim()) ||
                    a < 1 || b > 65535 || a > b) {
                    throw new Error('端口范围无效：' + token);
                }
                for (var p = a; p <= b; p++) if (result.indexOf(p) < 0) result.push(p);
                return;
            }
            if (parts.length === 1) {
                var one = parseInt(value, 10);
                if (!/^\d+$/.test(value) || one < 1 || one > 65535) {
                    throw new Error('端口无效：' + token);
                }
                if (result.indexOf(one) < 0) result.push(one);
                return;
            }
            throw new Error('端口格式无效：' + token);
        });
        if (!result.length) throw new Error('请填写探测端口');
        if (result.length > MAX_PORTS) throw new Error('端口数超过单次上限 ' + MAX_PORTS);
        result.sort(function (a, b) { return a - b; });
        return result;
    }

    function tasks(hostExpr, portExpr) {
        var hs = hosts(hostExpr);
        var ps = ports(portExpr);
        var list = [];
        hs.forEach(function (h) {
            ps.forEach(function (p) {
                list.push({ host: h, port: p });
            });
        });
        if (list.length > MAX_TASKS) {
            throw new Error('任务量 ' + list.length + ' 超过单次上限 ' + MAX_TASKS + '，请缩小主机或端口范围');
        }
        return list;
    }

    window.MucpRange = {
        hosts: hosts,
        ports: ports,
        tasks: tasks,
        MAX_HOSTS: MAX_HOSTS,
        MAX_PORTS: MAX_PORTS,
        MAX_TASKS: MAX_TASKS
    };
})();
